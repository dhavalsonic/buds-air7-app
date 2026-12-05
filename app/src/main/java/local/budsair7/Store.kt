package local.budsair7

import android.content.Context

/** Small on-device cache so the tile can show the last known mode without connecting. */
object Store {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("buds", Context.MODE_PRIVATE)

    fun deviceAddress(ctx: Context): String? = prefs(ctx).getString("addr", null)
    fun setDeviceAddress(ctx: Context, addr: String) = prefs(ctx).edit().putString("addr", addr).apply()

    fun setupDone(ctx: Context) = prefs(ctx).getBoolean("setup", false)
    fun setSetupDone(ctx: Context) = prefs(ctx).edit().putBoolean("setup", true).apply()

    fun save(ctx: Context, s: BudsState) {
        prefs(ctx).edit()
            .putString("anc", s.anc?.name)
            .putInt("left", s.left ?: -1)
            .putInt("right", s.right ?: -1)
            .putInt("case", s.case ?: -1)
            .apply()
    }

    fun load(ctx: Context): BudsState {
        val p = prefs(ctx)
        fun i(k: String) = p.getInt(k, -1).takeIf { it >= 0 }
        return BudsState(
            anc = p.getString("anc", null)?.let { n -> Protocol.Anc.entries.firstOrNull { it.name == n } },
            left = i("left"), right = i("right"), case = i("case"),
        )
    }
}
