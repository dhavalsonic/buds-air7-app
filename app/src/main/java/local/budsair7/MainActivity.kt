package local.budsair7

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.pm.PackageManager
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.ShapeDrawable
import android.graphics.drawable.shapes.OvalShape
import android.os.Build
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher

/**
 * One activity, a home page plus sub-pages (Nothing X style: big noise control,
 * then a grid of tiles that open detail pages). Framework views only, no AndroidX,
 * so the APK stays small and nothing runs in the background.
 */
class MainActivity : Activity() {
    private enum class Page(val title: String) {
        HOME("Buds Air7"), EQ("Equaliser"), CONTROLS("Controls"),
        CONNECTION("Connection"), MORE("More settings"), DEVICE("Device")
    }

    private lateinit var container: FrameLayout
    private val pages = mutableMapOf<Page, View>()
    private var page = Page.HOME

    // views updated by render()
    private lateinit var status: TextView
    private lateinit var statusDot: View
    private lateinit var ringL: BatteryRing
    private lateinit var ringR: BatteryRing
    private lateinit var ringC: BatteryRing
    private val modeButtons = mutableMapOf<Protocol.Anc, Pair<FrameLayout, TextView>>()
    private lateinit var modeLabel: TextView
    private lateinit var levelBar: Segmented
    private val miscSwitches = mutableMapOf<Protocol.Misc, Switch>()
    private val miscTiles = mutableMapOf<Protocol.Misc, Tile>()
    private lateinit var boostTile: Tile
    private lateinit var eqTile: Tile
    private lateinit var controlsTile: Tile
    private lateinit var connTile: Tile
    private val eqRows = mutableMapOf<Int, Pair<View, ImageView>>()
    private lateinit var customList: LinearLayout
    private lateinit var customEditor: LinearLayout
    private var shownCustoms: List<Protocol.CustomEq>? = null
    private var editorFor: Int? = null
    private val toneBars = mutableMapOf<Int, Pair<SeekBar, TextView>>()
    private val touchValues = mutableMapOf<Pair<Int, Int>, TextView>()
    private val cycleChecks = mutableMapOf<Protocol.Anc, Switch>()
    private lateinit var deviceInfo: TextView
    private lateinit var logView: TextView
    private var updatingUi = false

    private val stateListener: (BudsState) -> Unit = { render(it) }
    private val logListener: (String) -> Unit = { appendLog(it) }
    private val backCallback = OnBackInvokedCallback { show(Page.HOME) }
    private var backRegistered = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Store.setupDone(this)) {
            startActivity(android.content.Intent(this, SetupActivity::class.java))
            finish(); return
        }
        Buds.init(this)
        Pal.init(this)
        window.decorView.setBackgroundColor(Pal.BG)
        if (!Pal.dark) window.insetsController?.setSystemBarsAppearance(
            android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
            android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS)
        container = FrameLayout(this).apply {
            setBackgroundColor(Pal.BG)
            setOnApplyWindowInsetsListener { v, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars())
                v.setPadding(0, bars.top, 0, 0)
                pages.values.forEach { (it as? ScrollView)?.getChildAt(0)?.let { c -> c.setPadding(c.paddingLeft, c.paddingTop, c.paddingRight, bars.bottom + dpi(28)) } }
                insets
            }
        }
        setContentView(container)
        show(Page.HOME)
    }

    override fun onStart() {
        super.onStart()
        if (isFinishing) return
        Buds.addListener(stateListener)
        Buds.addLogListener(logListener)
        if (hasBt()) Buds.hold() else requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), 1)
    }

    override fun onStop() {
        super.onStop()
        if (!::container.isInitialized) return
        Buds.removeListener(stateListener)
        Buds.removeLogListener(logListener)
        if (hasBt()) Buds.release()
    }

    private fun hasBt() = checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) Buds.hold()
        else status.text = "Bluetooth permission is needed to talk to the buds"
    }

    @Deprecated("Pre-33 back handling")
    override fun onBackPressed() {
        if (page != Page.HOME) show(Page.HOME) else super.onBackPressed()
    }

    // ------------------------------------------------------------------ navigation
    private fun show(p: Page) {
        val v = pages.getOrPut(p) { build(p) }
        val old = container.getChildAt(0)
        if (old !== v) {
            container.removeAllViews()
            container.addView(v, FrameLayout.LayoutParams(-1, -1))
            v.alpha = 0f; v.translationX = if (p == Page.HOME) -dp(24f) else dp(24f)
            v.animate().alpha(1f).translationX(0f).setDuration(180).start()
            (v as? ScrollView)?.scrollTo(0, 0)
        }
        page = p
        if (Build.VERSION.SDK_INT >= 33) {
            val d = onBackInvokedDispatcher
            if (p != Page.HOME && !backRegistered) {
                d.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, backCallback); backRegistered = true
            } else if (p == Page.HOME && backRegistered) {
                d.unregisterOnBackInvokedCallback(backCallback); backRegistered = false
            }
        }
        container.requestApplyInsets()
        render(Buds.state)
    }

    private fun build(p: Page): View = when (p) {
        Page.HOME -> buildHome()
        Page.EQ -> buildEq()
        Page.CONTROLS -> buildControls()
        Page.CONNECTION -> buildConnection()
        Page.MORE -> buildMore()
        Page.DEVICE -> buildDevice()
    }

    // ------------------------------------------------------------------ building blocks
    private fun text(s: String, size: Float, color: Int = Pal.TEXT, face: Typeface = Pal.sans) =
        TextView(this).apply { text = s }.style(size, color, face) as TextView

    private fun scrollPage(vararg children: View) = ScrollView(this).apply {
        isVerticalScrollBarEnabled = false
        overScrollMode = View.OVER_SCROLL_NEVER
        addView(LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dpi(16), dpi(4), dpi(16), dpi(28))
            children.forEach { addView(it) }
        }, ViewGroup.LayoutParams(-1, -2))
    }

    /** Top bar for sub-pages: back arrow + big title (Material 3 large top app bar feel). */
    private fun subHeader(title: String, sub: String? = null) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dpi(4), dpi(8), dpi(4), dpi(8))
        addView(text("←", 26f, Pal.TEXT).apply {
            setPadding(dpi(8), dpi(4), dpi(16), dpi(4))
            setOnClickListener { show(Page.HOME) }
            contentDescription = "Back"
        })
        addView(text(title, 30f, Pal.TEXT, Pal.bold).apply { setPadding(dpi(8), dpi(18), 0, 0) })
        if (sub != null) addView(text(sub, 13.5f, Pal.SUB).apply { setPadding(dpi(8), dpi(4), 0, 0) })
    }

    private fun card(title: String?, vararg children: View) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dpi(18), dpi(16), dpi(18), dpi(14))
        background = rounded(Pal.CARD, dp(28f))
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dpi(12) }
        if (title != null) addView(text(title, 13f, Pal.ACCENT_2, Pal.medium).apply { setPadding(0, 0, 0, dpi(8)) })
        children.forEach { addView(it) }
    }

    private fun divider() = View(this).apply {
        setBackgroundColor(Pal.STROKE)
        layoutParams = LinearLayout.LayoutParams(-1, dpi(1)).apply { topMargin = dpi(2); bottomMargin = dpi(2) }
    }

    private fun toggleRow(title: String, hint: String?, onChange: (Boolean) -> Unit): Pair<View, Switch> {
        val sw = Switch(this).styled()
        sw.setOnCheckedChangeListener { _, on -> if (!updatingUi) onChange(on) }
        val texts = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            addView(text(title, 16f, Pal.TEXT, Pal.medium))
            if (hint != null) addView(text(hint, 12.5f, Pal.SUB).apply { setPadding(0, dpi(2), dpi(12), 0) })
        }
        val row = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dpi(12), 0, dpi(12))
            addView(texts); addView(sw)
            setOnClickListener { if (sw.isEnabled) sw.toggle() }
        }
        return row to sw
    }

    private fun miscRow(m: Protocol.Misc): View {
        val (row, sw) = toggleRow(m.label, m.hint) { Buds.setMisc(m, it) }
        miscSwitches[m] = sw
        return row
    }

    private fun navRow(title: String, sub: String?, onClick: () -> Unit) = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(0, dpi(14), 0, dpi(14))
        addView(LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            addView(text(title, 16f, Pal.TEXT, Pal.medium))
            if (sub != null) addView(text(sub, 12.5f, Pal.SUB))
        })
        addView(text("›", 22f, Pal.SUB))
        setOnClickListener { onClick() }
    }

    private fun loadArt(res: Int, sample: Int = 2): android.graphics.Bitmap? = try {
        BitmapFactory.decodeResource(resources, res, BitmapFactory.Options().apply { inSampleSize = sample })
    } catch (_: Exception) { null }

    // ------------------------------------------------------------------ HOME
    private fun buildHome(): View {
        // header
        val header = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dpi(6), dpi(14), dpi(2), 0)
        }
        header.addView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
            addView(text("realme", 13f, Pal.SUB, Pal.medium).apply { letterSpacing = 0.25f })
            addView(text("Buds Air7", 30f, Pal.TEXT, Pal.bold))
        })
        val chip = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dpi(12), dpi(7), dpi(14), dpi(7))
            background = rounded(Pal.CARD, dp(18f))
            statusDot = View(this@MainActivity).apply { layoutParams = LinearLayout.LayoutParams(dpi(8), dpi(8)).apply { marginEnd = dpi(8) } }
            status = text("Connecting…", 12.5f, Pal.TEXT, Pal.medium).apply { maxLines = 1; maxWidth = dpi(150); ellipsize = android.text.TextUtils.TruncateAt.END }
            addView(statusDot); addView(status)
            setOnClickListener { if (hasBt()) Buds.refresh() }
        }
        header.addView(chip)

        // hero with glow
        val hero = FrameLayout(this).apply { layoutParams = LinearLayout.LayoutParams(-1, dpi(230)) }
        hero.addView(View(this).apply {
            background = ShapeDrawable(OvalShape())
            addOnLayoutChangeListener { v, l, t, r, b, _, _, _, _ ->
                (v.background as ShapeDrawable).paint.shader = RadialGradient((r - l) / 2f, (b - t) / 2f, (r - l) / 2f,
                    intArrayOf(Pal.GLOW, 0x00000000), null, Shader.TileMode.CLAMP)
            }
        }, FrameLayout.LayoutParams(dpi(300), dpi(210), Gravity.CENTER))
        hero.addView(ImageView(this).apply {
            loadArt(R.drawable.hero)?.let { setImageBitmap(it) }
            scaleType = ImageView.ScaleType.FIT_CENTER
        }, FrameLayout.LayoutParams(-1, -1))

        ringL = BatteryRing(this, "Left"); ringR = BatteryRing(this, "Right"); ringC = BatteryRing(this, "Case", emptyText = "–")
        val rings = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dpi(4))
            listOf(ringL, ringR, ringC).forEach { addView(it, LinearLayout.LayoutParams(0, -2, 1f)) }
        }

        // noise control: three big round buttons + level bar
        val modes = LinearLayout(this).apply { gravity = Gravity.CENTER; setPadding(0, dpi(4), 0, dpi(4)) }
        for (m in listOf(Protocol.Anc.ANC, Protocol.Anc.TRANSPARENCY, Protocol.Anc.OFF)) {
            val circle = FrameLayout(this).apply {
                addView(ImageView(this@MainActivity).apply {
                    setImageDrawable(duoIcon(m.icon, Pal.TEXT, Pal.ACCENT))
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    setPadding(dpi(12), dpi(12), dpi(12), dpi(12))
                }, FrameLayout.LayoutParams(-1, -1))
            }
            val label = text(m.short, 13f, Pal.SUB, Pal.medium).apply { gravity = Gravity.CENTER; setPadding(0, dpi(8), 0, 0) }
            modeButtons[m] = circle to label
            modes.addView(LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                addView(circle, LinearLayout.LayoutParams(dpi(78), dpi(78)))
                addView(label)
                setOnClickListener { if (Buds.state.anc != m) { Buds.setAnc(m); selectMode(m) } }
                contentDescription = m.label
            }, LinearLayout.LayoutParams(0, -2, 1f))
        }
        modeLabel = text("", 12.5f, Pal.SUB).apply { gravity = Gravity.CENTER; setPadding(0, dpi(10), 0, 0) }
        levelBar = Segmented(this, Protocol.ANC_LEVELS.map { it.second }) { i -> Buds.setAncLevel(Protocol.ANC_LEVELS[i].first) }
        levelBar.layoutParams = LinearLayout.LayoutParams(-1, dpi(44)).apply { topMargin = dpi(12) }

        val noiseCard = card("Noise control", modes, levelBar, modeLabel, divider(),
            miscRow(Protocol.Misc.ENHANCE_VOICES), miscRow(Protocol.Misc.WIND))

        // tile grid
        eqTile = Tile(this, R.drawable.t_eq, "Equaliser") { show(Page.EQ) }
        controlsTile = Tile(this, R.drawable.t_controls, "Controls") { show(Page.CONTROLS) }
        fun miscTile(m: Protocol.Misc, icon: Int, name: String) = Tile(this, icon, name, toggle = true) {
            Buds.state.misc[m]?.let { Buds.setMisc(m, !it) }
        }.also { miscTiles[m] = it }
        boostTile = Tile(this, R.drawable.t_volume, "Volume boost", toggle = true) {
            Buds.state.volumeBoost?.let { Buds.setVolumeBoost(!it) }
        }
        connTile = Tile(this, R.drawable.t_connection, "Connection") { show(Page.CONNECTION) }
        val tiles = listOf(
            eqTile, controlsTile,
            miscTile(Protocol.Misc.SPATIAL, R.drawable.t_spatial, "Spatial audio"),
            miscTile(Protocol.Misc.GAME_MODE, R.drawable.t_game, "Game mode"),
            miscTile(Protocol.Misc.LHDC, R.drawable.t_hd, "HD sound"),
            boostTile,
            miscTile(Protocol.Misc.DYNAMIC_AUDIO, R.drawable.t_dynamic, "Dynamic audio"),
            connTile,
            Tile(this, R.drawable.t_more, "More") { show(Page.MORE) },
            Tile(this, R.drawable.t_device, "Device") { show(Page.DEVICE) },
        )
        val grid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        tiles.chunked(2).forEach { pair ->
            grid.addView(LinearLayout(this).apply {
                layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dpi(12) }
                pair.forEachIndexed { i, t ->
                    addView(t, LinearLayout.LayoutParams(0, dpi(124), 1f).apply { if (i == 1) marginStart = dpi(12) })
                }
            })
        }

        val foot = text("No ads · no tracking · no internet", 11.5f, Pal.SUB).apply {
            gravity = Gravity.CENTER; setPadding(0, dpi(22), 0, 0)
        }
        return scrollPage(header, hero, rings, noiseCard, grid, foot)
    }

    private fun selectMode(m: Protocol.Anc?) {
        modeButtons.forEach { (mode, pair) ->
            val on = mode == m
            // Selection = tinted fill + ring drawn inside the circle's bounds (no scaling, so nothing clips).
            pair.first.background = if (on)
                rounded(Pal.ACCENT_CONT, dp(39f), Pal.ACCENT, dpi(3)) else rounded(Pal.CARD_HI, dp(39f))
            ((pair.first.getChildAt(0) as ImageView).drawable as? android.graphics.drawable.LayerDrawable)?.let {
                it.getDrawable(0).setTint(if (on) Pal.ON_ACCENT_CONT else Pal.TEXT)
                it.getDrawable(1).setTint(Pal.ACCENT)
            }
            pair.second.setTextColor(if (on) Pal.TEXT else Pal.SUB)
        }
    }

    // ------------------------------------------------------------------ EQ
    private fun buildEq(): View {
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        Protocol.EQ_PRESETS.forEach { (id, name, hint) ->
            val dot = ImageView(this)
            val row = LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dpi(4), dpi(14), dpi(4), dpi(14))
                addView(LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                    addView(text(name, 16f, Pal.TEXT, Pal.medium))
                    addView(text(hint, 12.5f, Pal.SUB))
                })
                addView(dot, LinearLayout.LayoutParams(dpi(22), dpi(22)))
                setOnClickListener { Buds.setEq(id) }
            }
            eqRows[id] = row to dot
            list.addView(row)
        }

        val tones = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        Protocol.TONES.forEach { (type, name) ->
            val value = text("0", 13f, Pal.SUB, Pal.medium).apply { gravity = Gravity.END; minWidth = dpi(32) }
            val bar = SeekBar(this).apply {
                max = 10; progress = 5
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, user: Boolean) {
                        value.text = (p - 5).let { if (it > 0) "+$it" else "$it" }
                    }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar) { Buds.setTone(type, s.progress - 5) }
                })
            }.styled()
            toneBars[type] = bar to value
            tones.addView(LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dpi(8), 0, dpi(8))
                addView(text(name, 15f, Pal.TEXT).apply { minWidth = dpi(64) })
                addView(bar); addView(value)
            })
        }
        customList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        customEditor = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        return scrollPage(subHeader("Equaliser", "Presets are stored on the buds"),
            card("Sound effects", list),
            card("Custom", customList, customEditor),
            card("Fine tune", tones))
    }

    // ------------------------------------------------------------------ CONTROLS
    private fun buildControls(): View {
        val cards = mutableListOf<View>(subHeader("Controls", "What each touch gesture does"))
        for ((side, sideName) in listOf(1 to "Left earbud", 2 to "Right earbud")) {
            val rows = Protocol.Gesture.entries.map { g ->
                val value = text("–", 13.5f, Pal.ACCENT_2, Pal.medium)
                touchValues[side to g.code] = value
                LinearLayout(this).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(0, dpi(14), 0, dpi(14))
                    addView(LinearLayout(this@MainActivity).apply {
                        orientation = LinearLayout.VERTICAL
                        layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                        addView(text(g.label, 16f, Pal.TEXT, Pal.medium))
                        addView(value)
                    })
                    addView(text("›", 22f, Pal.SUB))
                    setOnClickListener { pickAction(side, sideName, g) }
                }
            }
            cards += card(sideName, *rows.toTypedArray())
        }
        val cycle = Protocol.Anc.entries.map { m ->
            val (row, sw) = toggleRow(m.label, null) { Buds.setNoiseCycle(cycleMask(m, it)) }
            cycleChecks[m] = sw
            row
        }
        cards += card("Hold to switch between", *cycle.toTypedArray(),
            text("Pick at least two. Used by the “Switch noise control modes” gesture.", 12f, Pal.SUB).apply { setPadding(0, dpi(4), 0, 0) })
        return scrollPage(*cards.toTypedArray())
    }

    private fun cycleMask(changed: Protocol.Anc, on: Boolean): Int {
        var mask = Buds.state.noiseCycle ?: 0
        mask = if (on) mask or changed.cycleBit else mask and changed.cycleBit.inv()
        return mask
    }

    private fun pickAction(side: Int, sideName: String, g: Protocol.Gesture) {
        val current = Buds.state.touch[side to g.code]
        if (current == null || !Buds.state.connected) return
        val options = Protocol.actionsFor(g)
        val labels = options.map { it.second }.toTypedArray()
        val sel = options.indexOfFirst { it.first == current }
        AlertDialog.Builder(this)
            .setTitle("$sideName · ${g.label}")
            .setSingleChoiceItems(labels, sel) { d, which ->
                val code = options[which].first
                if (code != current) Buds.setTouch(side, g, code)
                d.dismiss()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ------------------------------------------------------------------ CONNECTION / MORE / DEVICE
    private fun buildConnection(): View = scrollPage(
        subHeader("Connection"),
        card(null, miscRow(Protocol.Misc.DUAL_CONNECTION),
            text("Hold the button on the case for 3 seconds to pair a second device.", 12.5f, Pal.SUB)
                .apply { setPadding(0, 0, 0, dpi(8)) }),
    )

    private fun buildMore(): View = scrollPage(
        subHeader("More settings"),
        card(null, miscRow(Protocol.Misc.AUTO_PAUSE), divider(), miscRow(Protocol.Misc.AUTO_ANSWER),
            divider(), miscRow(Protocol.Misc.FIND_PHONE)),
    )

    private fun buildDevice(): View {
        deviceInfo = text("", 14.5f, Pal.TEXT).apply { setLineSpacing(0f, 1.35f) }
        val cmdIn = EditText(this).apply { hint = "cmd (hex) e.g. 0106"; inputType = InputType.TYPE_CLASS_TEXT; setTextColor(Pal.TEXT); setHintTextColor(Pal.SUB) }
        val payIn = EditText(this).apply { hint = "payload (hex)"; inputType = InputType.TYPE_CLASS_TEXT; setTextColor(Pal.TEXT); setHintTextColor(Pal.SUB) }
        val send = Button(this).apply {
            text = "Send"; isAllCaps = false
            setOnClickListener {
                try { Buds.sendRaw(cmdIn.text.toString().trim().toInt(16), payIn.text.toString().unhex()) }
                catch (e: Exception) { appendLog("bad input: ${e.message}") }
            }
        }
        val refresh = Button(this).apply { text = "Refresh all"; isAllCaps = false; setOnClickListener { Buds.refresh() } }
        logView = text("", 10.5f, Pal.SUB).apply { typeface = Typeface.MONOSPACE; setTextIsSelectable(true) }
        Buds.log.forEach { appendLog(it) }
        val debugBody = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; visibility = View.GONE
            addView(cmdIn); addView(payIn)
            addView(LinearLayout(this@MainActivity).apply { addView(send); addView(refresh) })
            addView(logView)
        }
        val debugHead = navRow("Developer log", "Raw commands to and from the buds") {
            debugBody.visibility = if (debugBody.visibility == View.GONE) View.VISIBLE else View.GONE
        }
        val setupAgain = navRow("Set up again", "Pair or switch to a different pair of buds") {
            startActivity(android.content.Intent(this, SetupActivity::class.java)); finish()
        }
        val addTile = navRow("Add Quick Settings tile", "Switch noise modes from the swipe-down panel") {
            AncTileService.requestAdd(this) { msg -> android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_SHORT).show() }
        }
        return scrollPage(subHeader("Device"), card("About these buds", deviceInfo), card(null, addTile, divider(), setupAgain), card(null, debugHead, debugBody))
    }

    // ------------------------------------------------------------------ state → UI
    private fun render(s: BudsState) {
        if (!::status.isInitialized) return
        updatingUi = true
        status.text = when {
            s.connected -> "Connected"
            else -> s.status
        }
        statusDot.background = rounded(if (s.connected) Pal.GOOD else Pal.SUB, dp(4f))

        ringL.level = s.left; ringL.charging = s.leftCharging
        ringR.level = s.right; ringR.charging = s.rightCharging
        ringC.level = s.case; ringC.charging = s.caseCharging
        selectMode(s.anc)
        modeLabel.text = when {
            !s.connected -> ""
            s.anc == Protocol.Anc.ANC && s.ancLevel == 0x20 && s.smartLevel != null ->
                "Smart · currently ${Protocol.ancLevelName(s.smartLevel)}"
            s.anc == Protocol.Anc.ANC -> Protocol.ANC_LEVEL_HINTS[s.ancLevel] ?: ""
            s.left == null || s.right == null -> "Using one earbud"
            else -> ""
        }
        modeLabel.visibility = if (modeLabel.text.isNullOrEmpty()) View.GONE else View.VISIBLE
        val showLevels = s.anc == Protocol.Anc.ANC && Protocol.ANC_LEVELS.isNotEmpty() && s.ancLevel != null
        levelBar.visibility = if (showLevels) View.VISIBLE else View.GONE
        levelBar.selected = Protocol.ANC_LEVELS.indexOfFirst { it.first == s.ancLevel }

        miscSwitches.forEach { (m, sw) ->
            val v = s.misc[m]
            sw.isEnabled = v != null && s.connected
            if (v != null) sw.isChecked = v
        }
        miscTiles.forEach { (m, t) -> t.setOn(s.misc[m], s.connected) }
        boostTile.setOn(s.volumeBoost, s.connected)
        eqTile.subtitle = Protocol.eqName(s.eqPreset, s.customEqs) ?: "–"
        controlsTile.subtitle = "Touch gestures"
        connTile.subtitle = when (s.misc[Protocol.Misc.DUAL_CONNECTION]) { true -> "Dual device on"; false -> "Single device"; null -> "–" }

        eqRows.forEach { (id, pair) ->
            val on = id == s.eqPreset
            pair.second.background = if (on) rounded(Pal.ACCENT, dp(11f)) else rounded(0, dp(11f), Pal.SUB, dpi(2))
        }
        if (::customList.isInitialized) renderCustoms(s)
        toneBars.forEach { (type, pair) ->
            val v = s.tones[type]
            pair.first.isEnabled = v != null && s.connected
            if (v != null && !pair.first.isPressed) pair.first.progress = v + 5
        }
        touchValues.forEach { (key, tv) ->
            val code = s.touch[key]
            tv.text = if (code == null) "–" else Protocol.actionName(code)
        }
        cycleChecks.forEach { (m, sw) ->
            val mask = s.noiseCycle
            sw.isEnabled = mask != null && s.connected
            if (mask != null) sw.isChecked = mask and m.cycleBit != 0
        }
        if (::deviceInfo.isInitialized) {
            deviceInfo.text = buildString {
                appendLine("Name     ${s.deviceName ?: "–"}")
                appendLine("Firmware ${s.firmware ?: "–"}")
                append("Address  ${s.address ?: "–"}")
            }
        }
        updatingUi = false
    }

    private fun renderCustoms(s: BudsState) {
        if (shownCustoms != s.customEqs) {
            shownCustoms = s.customEqs
            customList.removeAllViews()
            if (s.customEqs.isEmpty()) customList.addView(text("Create custom profiles in Realme Link once; they show up here.", 12.5f, Pal.SUB))
            s.customEqs.forEach { c ->
                val dot = ImageView(this)
                customList.addView(LinearLayout(this).apply {
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dpi(4), dpi(12), dpi(4), dpi(12))
                    addView(text(c.name, 16f, Pal.TEXT, Pal.medium).apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f) })
                    addView(dot, LinearLayout.LayoutParams(dpi(22), dpi(22)))
                    tag = c.id
                    setOnClickListener { Buds.setCustomEq(c) }
                })
            }
            editorFor = null
        }
        for (i in 0 until customList.childCount) {
            val row = customList.getChildAt(i) as? LinearLayout ?: continue
            val on = row.tag == s.eqPreset
            (row.getChildAt(1) as? ImageView)?.background =
                if (on) rounded(Pal.ACCENT, dp(11f)) else rounded(0, dp(11f), Pal.SUB, dpi(2))
        }
        val active = s.customEqs.firstOrNull { it.id == s.eqPreset }
        if (active?.id != editorFor) {
            editorFor = active?.id
            customEditor.removeAllViews()
            if (active != null) buildBandEditor(active)
        }
    }

    /** Six band sliders for the active custom profile, -6…+6 dB, saved when you let go. */
    private fun buildBandEditor(c: Protocol.CustomEq) {
        customEditor.addView(divider())
        val gains = c.gains.toMutableList()
        Protocol.EQ_BANDS.forEachIndexed { i, f ->
            val value = text("", 13f, Pal.SUB, Pal.medium).apply { gravity = Gravity.END; minWidth = dpi(40) }
            fun show(g: Int) { value.text = if (g > 0) "+$g dB" else "$g dB" }
            show(gains.getOrElse(i) { 0 })
            val bar = SeekBar(this).apply {
                max = 12; progress = gains.getOrElse(i) { 0 } + 6
                layoutParams = LinearLayout.LayoutParams(0, -2, 1f)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar?, p: Int, user: Boolean) { show(p - 6) }
                    override fun onStartTrackingTouch(s: SeekBar?) {}
                    override fun onStopTrackingTouch(s: SeekBar) {
                        while (gains.size <= i) gains += 0
                        gains[i] = s.progress - 6
                        Buds.setCustomEq(c.copy(gains = gains.toList()))
                    }
                })
            }.styled()
            customEditor.addView(LinearLayout(this).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dpi(6), 0, dpi(6))
                addView(text(if (f >= 1000) "${f / 1000}k" else "$f", 14f, Pal.TEXT).apply { minWidth = dpi(44) })
                addView(bar); addView(value)
            })
        }
    }

    private fun appendLog(line: String) {
        if (!::logView.isInitialized) return
        val lines = (logView.text.toString().lines() + line).takeLast(80)
        logView.text = lines.joinToString("\n").trim()
    }
}
