package local.budsair7

import android.Manifest
import android.content.pm.PackageManager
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
        qsTile?.apply { subtitle = "→ ${next.label}"; updateTile() }
        Buds.setAnc(next)
    }

    private fun render(s: BudsState) {
        val t = qsTile ?: return
        t.label = "Buds Air7"
        t.subtitle = s.anc?.label ?: "Tap to connect"
        t.state = when (s.anc) {
            null, Protocol.Anc.OFF -> Tile.STATE_INACTIVE
            else -> Tile.STATE_ACTIVE
        }
        t.updateTile()
    }
}
