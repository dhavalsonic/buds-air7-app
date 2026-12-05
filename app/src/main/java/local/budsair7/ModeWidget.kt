package local.budsair7

import android.Manifest
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.widget.RemoteViews

/**
 * Home-screen widget: battery for each bud + case and three noise-mode buttons.
 * No periodic updates (updatePeriodMillis = 0). It only redraws when you tap it,
 * when the buds connect or disconnect, or while the app has the buds open.
 */
class ModeWidget : AppWidgetProvider() {

    override fun onUpdate(ctx: Context, mgr: AppWidgetManager, ids: IntArray) {
        Buds.init(ctx)
        render(ctx, Buds.state, mgr, ids)
    }

    override fun onReceive(ctx: Context, intent: Intent) {
        super.onReceive(ctx, intent)
        if (intent.action != ACTION_MODE) return
        val mode = Protocol.Anc.entries.getOrNull(intent.getIntExtra(EXTRA_MODE, -1)) ?: return
        Buds.init(ctx)
        if (ctx.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            ctx.startActivity(Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        }
        // Show the choice straight away, then confirm with what the buds report back.
        refreshAll(ctx, Buds.state.copy(anc = mode))
        val pending = goAsync()
        Buds.setAnc(mode) { pending.finish() }
    }

    companion object {
        const val ACTION_MODE = "local.budsair7.SET_MODE"
        const val EXTRA_MODE = "mode"

        fun refreshAll(ctx: Context, s: BudsState = Buds.state) {
            val mgr = AppWidgetManager.getInstance(ctx)
            val ids = mgr.getAppWidgetIds(ComponentName(ctx, ModeWidget::class.java))
            if (ids.isNotEmpty()) render(ctx, s, mgr, ids)
        }

        private fun render(ctx: Context, s: BudsState, mgr: AppWidgetManager, ids: IntArray) {
            val v = RemoteViews(ctx.packageName, R.layout.widget_mode)
            v.setTextViewText(R.id.w_left, Fmt.level(s.left, s.leftCharging))
            v.setTextViewText(R.id.w_right, Fmt.level(s.right, s.rightCharging))
            v.setTextViewText(R.id.w_case, Fmt.level(s.case, s.caseCharging))
            v.setTextViewText(R.id.w_status, when {
                s.anc != null -> s.anc.label
                else -> "Tap a mode"
            })
            v.setOnClickPendingIntent(R.id.w_info,
                PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            val buttons = listOf(
                listOf(Protocol.Anc.ANC, R.id.w_anc, R.id.w_anc_a, R.id.w_anc_bg),
                listOf(Protocol.Anc.TRANSPARENCY, R.id.w_trans, R.id.w_trans_a, R.id.w_trans_bg),
                listOf(Protocol.Anc.OFF, R.id.w_off, R.id.w_off_a, R.id.w_off_bg),
            )
            for ((m, g, a, b) in buttons) {
                val mode = m as Protocol.Anc; val glyph = g as Int; val acc = a as Int; val bg = b as Int
                val on = s.anc == mode
                v.setInt(bg, "setBackgroundResource", if (on) R.drawable.w_btn_on else R.drawable.w_btn_off)
                // Colour resources are resolved by the launcher, so they follow wallpaper and light/dark changes.
                v.setColorStateList(glyph, "setImageTintList", if (on) R.color.wg_on_glyph else R.color.wg_text)
                v.setColorStateList(acc, "setImageTintList", if (on) R.color.wg_on_accent else R.color.wg_accent)
                val i = Intent(ctx, ModeWidget::class.java).setAction(ACTION_MODE).putExtra(EXTRA_MODE, mode.ordinal)
                v.setOnClickPendingIntent(bg, PendingIntent.getBroadcast(ctx, 10 + mode.ordinal, i,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            }
            mgr.updateAppWidget(ids, v)
        }
    }
}

object Fmt {
    /** null = bud not connected / unknown. */
    fun level(v: Int?, charging: Boolean) = when (v) {
        null -> "–"
        else -> "$v%" + if (charging) " ⚡" else ""
    }
}
