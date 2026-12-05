package local.budsair7

import android.Manifest
import android.app.StatusBarManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/** Quick Settings tile: tap cycles Noise cancellation → Transparency → Off. */
class AncTileService : TileService() {
    private val listener: (BudsState) -> Unit = { render(it) }

    override fun onStartListening() {
        Buds.init(this)
        Buds.addListener(listener)
    }

    override fun onStopListening() {
        Buds.removeListener(listener)
    }

    override fun onClick() {
        Buds.init(this)
        if (checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            render(Buds.state.copy(status = "Open the app once to allow Bluetooth"))
            return
        }
        val next = when (Buds.state.anc) {
            Protocol.Anc.ANC -> Protocol.Anc.TRANSPARENCY
            Protocol.Anc.TRANSPARENCY -> Protocol.Anc.OFF
            else -> Protocol.Anc.ANC
        }
        qsTile?.apply { subtitle = "→ ${next.label}"; icon = Icon.createWithResource(this@AncTileService, next.icon); updateTile() }
        Buds.setAnc(next)
    }

    private fun render(s: BudsState) {
        val t = qsTile ?: return
        t.label = "Noise control"
        t.subtitle = s.anc?.label ?: "Tap to connect"
        t.icon = Icon.createWithResource(this, s.anc?.icon ?: R.drawable.ic_buds)
        t.state = when (s.anc) {
            null, Protocol.Anc.OFF -> Tile.STATE_INACTIVE
            else -> Tile.STATE_ACTIVE
        }
        t.updateTile()
    }

    companion object {
        val canRequest get() = Build.VERSION.SDK_INT >= 33

        /** Shows Android's own "Add tile to Quick Settings?" prompt (Android 13+). */
        fun requestAdd(ctx: Context, done: (String) -> Unit) {
            if (!canRequest) { done("Swipe down twice › edit (pencil) › drag in “Noise control”."); return }
            val sbm = ctx.getSystemService(StatusBarManager::class.java)
            sbm.requestAddTileService(ComponentName(ctx, AncTileService::class.java), "Noise control",
                Icon.createWithResource(ctx, R.drawable.mode_anc), ctx.mainExecutor) { r ->
                done(when (r) {
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ADDED -> "Added to Quick Settings."
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_ALREADY_ADDED -> "It's already in Quick Settings."
                    StatusBarManager.TILE_ADD_REQUEST_RESULT_TILE_NOT_ADDED -> "Not added."
                    else -> "Swipe down twice › edit (pencil) › drag in “Noise control”."
                })
            }
        }
    }
}
