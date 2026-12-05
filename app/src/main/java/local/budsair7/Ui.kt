package local.budsair7

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView

/**
 * Material You palette, read from the system's wallpaper-based colours (Android 12+),
 * so the app follows your wallpaper, theme and light/dark mode. Roles follow Material 3:
 * BG = surface, CARD = surface container, ACCENT = primary, ON_ACCENT = on-primary,
 * ACCENT_CONT = primary container (selected tiles), etc.
 */
object Pal {
    var dark = true; private set
    var BG = 0; private set
    var CARD = 0; private set
    var CARD_HI = 0; private set
    var STROKE = 0; private set
    var TEXT = 0; private set
    var SUB = 0; private set
    var ACCENT = 0; private set
    var ACCENT_2 = 0; private set
    var ON_ACCENT = 0; private set
    var ACCENT_CONT = 0; private set
    var ON_ACCENT_CONT = 0; private set
    var TERTIARY = 0; private set
    var GLOW = 0; private set
    const val GOOD = 0xFF3DDC84.toInt()
    const val WARN = 0xFFFFB020.toInt()
    const val LOW = 0xFFFF5A5F.toInt()

    fun init(ctx: Context) {
        dark = (ctx.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        fun c(id: Int) = ctx.getColor(id)
        val r = android.R.color::class.java
        fun s(name: String) = c(r.getField(name).getInt(null))
        if (dark) {
            BG = s("system_neutral1_900"); CARD = s("system_neutral2_800"); CARD_HI = s("system_neutral2_700")
            STROKE = s("system_neutral2_700"); TEXT = s("system_neutral1_50"); SUB = s("system_neutral2_200")
            ACCENT = s("system_accent1_200"); ACCENT_2 = s("system_accent1_100"); ON_ACCENT = s("system_accent1_800")
            ACCENT_CONT = s("system_accent1_700"); ON_ACCENT_CONT = s("system_accent1_100"); TERTIARY = s("system_accent3_200")
        } else {
            BG = s("system_neutral1_10"); CARD = s("system_neutral2_50"); CARD_HI = s("system_neutral2_100")
            STROKE = s("system_neutral2_100"); TEXT = s("system_neutral1_900"); SUB = s("system_neutral2_600")
            ACCENT = s("system_accent1_600"); ACCENT_2 = s("system_accent1_500"); ON_ACCENT = s("system_neutral1_10")
            ACCENT_CONT = s("system_accent1_100"); ON_ACCENT_CONT = s("system_accent1_900"); TERTIARY = s("system_accent3_600")
        }
        GLOW = (ACCENT and 0x00FFFFFF) or (if (dark) 0x55000000 else 0x40000000)
    }

    val sans: Typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    val medium: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    val bold: Typeface = Typeface.create("sans-serif", Typeface.BOLD)
}

fun Context.dp(v: Float) = v * resources.displayMetrics.density
fun Context.dpi(v: Int) = (v * resources.displayMetrics.density).toInt()

fun rounded(color: Int, radius: Float, stroke: Int? = null, strokeW: Int = 0) = GradientDrawable().apply {
    cornerRadius = radius; setColor(color)
    if (stroke != null) setStroke(strokeW, stroke)
}

fun Switch.styled(): Switch {
    val states = arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf())
    thumbTintList = ColorStateList(states, intArrayOf(Pal.ON_ACCENT, Pal.SUB))
    trackTintList = ColorStateList(states, intArrayOf(Pal.ACCENT, Pal.CARD_HI))
    return this
}

fun SeekBar.styled(): SeekBar {
    progressTintList = ColorStateList.valueOf(Pal.ACCENT)
    progressBackgroundTintList = ColorStateList.valueOf(Pal.CARD_HI)
    thumbTintList = ColorStateList.valueOf(Pal.ACCENT)
    return this
}

fun TextView.style(size: Float, color: Int = Pal.TEXT, face: Typeface = Pal.sans): TextView {
    textSize = size; setTextColor(color); typeface = face
    return this
}

/** Circular battery gauge with the level in the middle. */
class BatteryRing(ctx: Context, private val label: String, private val emptyText: String = "Not in use") : View(ctx) {
    var level: Int? = null; set(v) { field = v; animateTo(v ?: 0) }
    var charging = false; set(v) { field = v; invalidate() }
    private var shown = 0f
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = Pal.CARD_HI; strokeCap = Paint.Cap.ROUND }
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val big = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Pal.TEXT; textAlign = Paint.Align.CENTER; typeface = Pal.bold }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Pal.SUB; textAlign = Paint.Align.CENTER; typeface = Pal.medium }
    private val box = RectF()

    private fun animateTo(target: Int) {
        ValueAnimator.ofFloat(shown, target.toFloat()).apply {
            duration = 700; interpolator = DecelerateInterpolator()
            addUpdateListener { shown = it.animatedValue as Float; invalidate() }
        }.start()
    }

    override fun onMeasure(w: Int, h: Int) {
        val s = context.dpi(84)
        setMeasuredDimension(resolveSize(s, w), resolveSize(s + context.dpi(22), h))
    }

    override fun onDraw(c: Canvas) {
        val sw = context.dp(7f)
        val size = minOf(width.toFloat(), height - context.dp(22f))
        val left = (width - size) / 2
        box.set(left + sw, sw, left + size - sw, size - sw)
        track.strokeWidth = sw; arc.strokeWidth = sw
        c.drawArc(box, 135f, 270f, false, track)
        val lv = level
        val col = when {
            lv == null -> Pal.CARD_HI
            charging -> Pal.GOOD
            lv <= 15 -> Pal.LOW
            lv <= 30 -> Pal.WARN
            else -> Pal.ACCENT
        }
        arc.shader = LinearGradient(box.left, box.bottom, box.right, box.top, col, if (col == Pal.ACCENT) Pal.ACCENT_2 else col, Shader.TileMode.CLAMP)
        if (lv != null) c.drawArc(box, 135f, 270f * shown / 100f, false, arc)
        big.textSize = context.dp(20f)
        big.color = if (lv == null) Pal.SUB else Pal.TEXT
        val cy = box.centerY() + big.textSize / 3
        if (lv == null && emptyText.length > 2) big.textSize = context.dp(13f)
        c.drawText(if (lv == null) emptyText else "${shown.toInt()}", box.centerX(), cy - (if (lv == null) context.dp(2f) else 0f), big)
        small.textSize = context.dp(10f)
        c.drawText(if (lv == null) "" else if (charging) "⚡ %" else "%", box.centerX(), cy + context.dp(14f), small)
        small.textSize = context.dp(12f)
        small.color = Pal.TEXT
        c.drawText(label, width / 2f, height - context.dp(4f), small)
        small.color = Pal.SUB
    }
}

/** Three-way segmented control with a sliding highlight and drawn icons. */
class NoiseSelector(ctx: Context, private val onPick: (Protocol.Anc) -> Unit) : View(ctx) {
    private val modes = Protocol.Anc.entries
    var selected: Protocol.Anc? = null
        set(v) { if (field != v) { field = v; slideTo(v?.let { modes.indexOf(it) } ?: -1) } }
    private var pos = -1f
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Pal.CARD_HI }
    private val pill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val icon = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val iconFill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Pal.medium }
    private val r = RectF()

    private fun slideTo(i: Int) {
        if (i < 0) { pos = -1f; invalidate(); return }
        if (pos < 0) { pos = i.toFloat(); invalidate(); return }
        ValueAnimator.ofFloat(pos, i.toFloat()).apply {
            duration = 260; interpolator = DecelerateInterpolator()
            addUpdateListener { pos = it.animatedValue as Float; invalidate() }
        }.start()
    }

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(resolveSize(context.dpi(320), w), context.dpi(104))

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.action == MotionEvent.ACTION_UP) {
            val i = (e.x / (width / 3f)).toInt().coerceIn(0, 2)
            performClick()
            onPick(modes[i])
        }
        return true
    }

    override fun performClick(): Boolean { super.performClick(); return true }

    override fun onDraw(c: Canvas) {
        val rad = context.dp(22f)
        r.set(0f, 0f, width.toFloat(), height.toFloat())
        c.drawRoundRect(r, rad, rad, bg)
        val seg = width / 3f
        val pad = context.dp(5f)
        if (pos >= 0) {
            r.set(pos * seg + pad, pad, (pos + 1) * seg - pad, height - pad)
            pill.shader = LinearGradient(r.left, r.top, r.right, r.bottom, Pal.ACCENT_2, Pal.ACCENT, Shader.TileMode.CLAMP)
            c.drawRoundRect(r, rad - pad, rad - pad, pill)
        }
        modes.forEachIndexed { i, m ->
            val cx = seg * i + seg / 2
            val near = 1f - minOf(1f, kotlin.math.abs(pos - i))
            val col = blend(Pal.SUB, Pal.ON_ACCENT, if (pos < 0) 0f else near)
            drawIcon(c, m, cx, height * 0.40f, col)
            txt.color = col
            txt.textSize = context.dp(12f)
            c.drawText(when (m) { Protocol.Anc.ANC -> "Noise cancel"; Protocol.Anc.OFF -> "Off"; else -> "Transparency" },
                cx, height * 0.80f, txt)
        }
    }

    private fun drawIcon(c: Canvas, m: Protocol.Anc, cx: Float, cy: Float, col: Int) {
        val s = context.dp(1f)
        icon.color = col; icon.strokeWidth = 2.2f * s; iconFill.color = col
        // head + shoulders
        c.drawCircle(cx, cy - 4 * s, 4.5f * s, iconFill)
        val p = Path().apply {
            moveTo(cx - 8 * s, cy + 9 * s)
            quadTo(cx - 8 * s, cy + 2 * s, cx, cy + 2 * s)
            quadTo(cx + 8 * s, cy + 2 * s, cx + 8 * s, cy + 9 * s)
            close()
        }
        c.drawPath(p, iconFill)
        when (m) {
            Protocol.Anc.ANC -> { // closed shield ring around the person
                c.drawCircle(cx, cy + 1 * s, 15 * s, icon)
            }
            Protocol.Anc.TRANSPARENCY -> { // sound arcs coming in from both sides
                val o = RectF()
                for (k in 0..1) {
                    val rr = (13 + k * 5) * s
                    o.set(cx - rr, cy + s - rr, cx + rr, cy + s + rr)
                    c.drawArc(o, 150f, 60f, false, icon)
                    c.drawArc(o, -30f, 60f, false, icon)
                }
            }
            Protocol.Anc.OFF -> { // dashed ring = nothing applied
                icon.pathEffect = android.graphics.DashPathEffect(floatArrayOf(3 * s, 4 * s), 0f)
                c.drawCircle(cx, cy + 1 * s, 15 * s, icon)
                icon.pathEffect = null
            }
        }
    }

    private fun blend(a: Int, b: Int, t: Float): Int {
        fun ch(sh: Int) = (((a shr sh) and 0xFF) * (1 - t) + ((b shr sh) and 0xFF) * t).toInt()
        return Color.argb(255, ch(16), ch(8), ch(0))
    }
}


/**
 * Square tile for the home grid (Nothing X style). Navigation tiles show a subtitle;
 * toggle tiles light up in the accent colour when the feature is on.
 */
class Tile(ctx: Context, icon: Int, title: String, private val toggle: Boolean = false, onClick: () -> Unit) :
    android.widget.LinearLayout(ctx) {
    private val img = android.widget.ImageView(ctx)
    private val sub = TextView(ctx).style(12.5f, Pal.SUB) as TextView
    private val name = TextView(ctx).style(15f, Pal.TEXT, Pal.medium) as TextView
    var subtitle: CharSequence
        get() = sub.text
        set(v) { sub.text = v }

    init {
        orientation = VERTICAL
        setPadding(ctx.dpi(16), ctx.dpi(14), ctx.dpi(14), ctx.dpi(14))
        background = rounded(Pal.CARD, ctx.dp(28f))
        img.setImageDrawable(ctx.duoIcon(icon, Pal.TEXT, Pal.ACCENT))
        addView(img, LayoutParams(ctx.dpi(34), ctx.dpi(34)))
        addView(android.view.View(ctx), LayoutParams(1, 0, 1f))
        name.text = title
        addView(name)
        sub.text = if (toggle) "–" else ""
        addView(sub)
        isClickable = true
        foreground = android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf((Pal.TEXT and 0x00FFFFFF) or 0x22000000), null, rounded(Color.WHITE, ctx.dp(28f)))
        setOnClickListener { onClick() }
        contentDescription = title
    }

    /** For toggle tiles: null = unknown / not connected. */
    fun setOn(on: Boolean?, enabled: Boolean) {
        isEnabled = on != null && enabled
        alpha = if (isEnabled) 1f else 0.5f
        background = rounded(if (on == true) Pal.ACCENT_CONT else Pal.CARD, context.dp(28f))
        sub.text = when (on) { true -> "On"; false -> "Off"; null -> "–" }
        sub.setTextColor(if (on == true) Pal.ON_ACCENT_CONT else Pal.SUB)
        name.setTextColor(if (on == true) Pal.ON_ACCENT_CONT else Pal.TEXT)
        (img.drawable as? android.graphics.drawable.LayerDrawable)?.let {
            it.getDrawable(0).setTint(if (on == true) Pal.ON_ACCENT_CONT else Pal.TEXT)
            it.getDrawable(1).setTint(Pal.ACCENT)
        }
    }
}

/** Material 3 style segmented button row, used for the ANC strength. */
class Segmented(ctx: Context, private val labels: List<String>, private val onPick: (Int) -> Unit) : View(ctx) {
    var selected = -1; set(v) { field = v; invalidate() }
    private val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Pal.CARD_HI }
    private val on = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Pal.ACCENT }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Pal.medium }
    private val r = RectF()

    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.action == MotionEvent.ACTION_UP && labels.isNotEmpty()) {
            val i = (e.x / (width / labels.size.toFloat())).toInt().coerceIn(0, labels.size - 1)
            performClick(); if (i != selected) { selected = i; onPick(i) }
        }
        return true
    }

    override fun performClick(): Boolean { super.performClick(); return true }

    override fun onDraw(c: Canvas) {
        if (labels.isEmpty()) return
        val rad = height / 2f
        r.set(0f, 0f, width.toFloat(), height.toFloat())
        c.drawRoundRect(r, rad, rad, bg)
        val seg = width / labels.size.toFloat()
        val pad = context.dp(3f)
        if (selected >= 0) {
            r.set(selected * seg + pad, pad, (selected + 1) * seg - pad, height - pad)
            c.drawRoundRect(r, rad - pad, rad - pad, on)
        }
        txt.textSize = context.dp(13f)
        labels.forEachIndexed { i, l ->
            txt.color = if (i == selected) Pal.ON_ACCENT else Pal.SUB
            c.drawText(l, seg * i + seg / 2, height / 2f + txt.textSize / 3, txt)
        }
    }
}


/**
 * Icons are stored as two white alpha masks: <name> (main glyph) and <name>_a (accent part).
 * Stack them and tint each from the Material You palette.
 */
fun Context.duoIcon(base: Int, glyph: Int, accent: Int): android.graphics.drawable.LayerDrawable {
    val name = resources.getResourceEntryName(base)
    val accId = resources.getIdentifier(name + "_a", "drawable", packageName)
    val a = getDrawable(base)!!.mutate().apply { setTint(glyph) }
    val b = (if (accId != 0) getDrawable(accId)!! else getDrawable(base)!!).mutate().apply { setTint(accent) }
    return android.graphics.drawable.LayerDrawable(arrayOf(a, b))
}
