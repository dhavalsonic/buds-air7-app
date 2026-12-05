package local.budsair7

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.companion.AssociationRequest
import android.companion.BluetoothDeviceFilter
import android.companion.CompanionDeviceManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.IntentSender
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.regex.Pattern

/**
 * First-run setup: Bluetooth permission → Bluetooth on → pair / pick the buds → tips.
 * Pairing uses Android's Companion Device pop-up, so no location permission and no
 * trip to Settings. Every step re-checks itself in onResume, so leaving to Settings
 * and coming back just works.
 */
class SetupActivity : Activity() {
    private lateinit var body: LinearLayout
    private var chosen: String? = null
    private var pairing: String? = null      // address we're bonding with right now
    private var searching = false
    private var note: String? = null          // one-line message under the pairing step

    private val bondReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val d = i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java) ?: return
            if (d.address != pairing) return
            when (i.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, -1)) {
                BluetoothDevice.BOND_BONDED -> { pairing = null; chosen = d.address; note = null; refresh() }
                BluetoothDevice.BOND_NONE -> { pairing = null; note = "Pairing didn't finish. Put the buds back in pairing mode and try again."; refresh() }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Buds.init(this)
        Pal.init(this)
        window.decorView.setBackgroundColor(Pal.BG)
        if (!Pal.dark) window.insetsController?.setSystemBarsAppearance(
            android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
            android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or android.view.WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS)
        chosen = Store.deviceAddress(this)
        body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dpi(16), dpi(8), dpi(16), dpi(28))
        }
        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            setBackgroundColor(Pal.BG)
            addView(body, ViewGroup.LayoutParams(-1, -2))
            setOnApplyWindowInsetsListener { v, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars())
                v.setPadding(0, bars.top, 0, bars.bottom); insets
            }
        }
        setContentView(scroll)
        registerReceiver(bondReceiver, IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED))
    }

    override fun onDestroy() {
        super.onDestroy()
        unregisterReceiver(bondReceiver)
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    // ------------------------------------------------------------------ checks
    private fun hasBt() = checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED
    private fun adapter(): BluetoothAdapter? = getSystemService(BluetoothManager::class.java)?.adapter
    private fun btOn() = adapter()?.isEnabled == true

    @SuppressLint("MissingPermission")
    private fun pairedBuds(): List<BluetoothDevice> {
        if (!hasBt() || !btOn()) return emptyList()
        return adapter()?.bondedDevices.orEmpty().filter { NAME.matcher(it.name ?: "").find() }
            .sortedBy { it.name ?: "" }
    }

    private fun realmeLinkInstalled() = try {
        packageManager.getPackageInfo("com.realme.link", 0); true
    } catch (_: PackageManager.NameNotFoundException) { false }

    // ------------------------------------------------------------------ UI
    @SuppressLint("MissingPermission")
    private fun refresh() {
        body.removeAllViews()
        val perm = hasBt(); val on = btOn()
        val buds = pairedBuds()
        if (chosen != null && buds.none { it.address == chosen }) chosen = null
        if (chosen == null && buds.size == 1) chosen = buds[0].address
        val paired = perm && on && chosen != null

        body.addView(text("Welcome", 13f, Pal.ACCENT, Pal.medium).apply { letterSpacing = 0.15f; setPadding(dpi(6), dpi(18), 0, 0) })
        body.addView(text("Let's set up your\nBuds Air7", 30f, Pal.TEXT, Pal.bold).apply { setPadding(dpi(6), dpi(4), 0, dpi(4)) })
        body.addView(ImageView(this).apply {
            setImageBitmap(android.graphics.BitmapFactory.decodeResource(resources, R.drawable.hero,
                android.graphics.BitmapFactory.Options().apply { inSampleSize = 2 }))
            scaleType = ImageView.ScaleType.FIT_CENTER
            layoutParams = LinearLayout.LayoutParams(-1, dpi(170))
        })

        // 1. permission
        body.addView(step(1, "Allow Bluetooth access", perm, true,
            if (perm) "Done" else "Lets the app talk to the buds. It has no internet access, so nothing leaves your phone.",
            if (perm) null else "Allow" to { requestPermissions(arrayOf(Manifest.permission.BLUETOOTH_CONNECT), REQ_PERM) }))

        // 2. bluetooth on
        body.addView(step(2, "Turn on Bluetooth", perm && on, perm,
            if (on) "Done" else "Bluetooth is off.",
            if (!perm || on) null else "Turn on" to {
                @Suppress("DEPRECATION")
                startActivityForResult(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE), REQ_BT)
            }))

        // 3. pair / pick
        val s3 = step(3, "Pair your buds", paired, perm && on, when {
            pairing != null -> "Pairing… accept the request if Android asks."
            searching -> "Looking for your buds…"
            buds.isEmpty() -> "Put both buds in the case and keep the lid open. Hold the case button for 3 seconds until the light blinks, then tap Find my buds."
            buds.size == 1 -> "Found ${buds[0].name}."
            else -> "More than one pair found. Pick the one to control."
        }, if (perm && on && pairing == null && !searching) (if (buds.isEmpty()) "Find my buds" else "Pair another") to { findBuds() } else null)
        if (perm && on && buds.size > 1) buds.forEach { d -> s3.addView(pickRow(d)) }
        if (perm && on && buds.isEmpty()) s3.addView(text("Or pair in Bluetooth settings ›", 13.5f, Pal.ACCENT, Pal.medium).apply {
            setPadding(0, dpi(10), 0, dpi(2))
            setOnClickListener { startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
        })
        note?.let { s3.addView(text(it, 12.5f, Pal.LOW).apply { setPadding(0, dpi(8), 0, 0) }) }
        body.addView(s3)

        // 4. tips
        val tips = mutableListOf(
            "Home-screen widget: touch and hold your home screen › Widgets › Buds Air7.",
            "Wearing just one bud works too. The app shows which one is in use.",
        )
        if (realmeLinkInstalled()) tips.add(0,
            "Realme Link is installed. Only one app can control the buds at a time, so close or uninstall Realme Link.")
        val s4 = step(4, "Handy extras", false, paired, null, null)
        if (paired) tips.forEach { t ->
            s4.addView(LinearLayout(this).apply {
                setPadding(0, dpi(6), 0, dpi(6))
                addView(text("•", 14f, Pal.ACCENT, Pal.bold).apply { setPadding(0, 0, dpi(10), 0) })
                addView(text(t, 13.5f, Pal.SUB).apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f) })
            })
        }
        if (paired) s4.addView(pill("Add Quick Settings tile", true) {
            AncTileService.requestAdd(this) { msg -> android.widget.Toast.makeText(this, msg, android.widget.Toast.LENGTH_SHORT).show() }
        }.apply { layoutParams = LinearLayout.LayoutParams(-2, dpi(44)).apply { topMargin = dpi(10) } })
        body.addView(s4)

        body.addView(pill(if (paired) "Start using the app" else "Finish the steps above", paired) { finishSetup() }.apply {
            layoutParams = LinearLayout.LayoutParams(-1, dpi(56)).apply { topMargin = dpi(20) }
        })
    }

    private fun text(s: String, size: Float, color: Int = Pal.TEXT, face: Typeface = Pal.sans) =
        TextView(this).apply { text = s }.style(size, color, face) as TextView

    /** A step card: number badge (✓ when done), title, hint, optional action button. Greyed out until reachable. */
    private fun step(n: Int, title: String, done: Boolean, enabled: Boolean, hint: String?,
                     action: Pair<String, () -> Unit>?) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dpi(18), dpi(16), dpi(18), dpi(16))
        background = rounded(if (done) Pal.ACCENT_CONT else Pal.CARD, dp(28f))
        layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dpi(12) }
        alpha = if (enabled) 1f else 0.45f
        val fg = if (done) Pal.ON_ACCENT_CONT else Pal.TEXT
        addView(LinearLayout(this@SetupActivity).apply {
            gravity = Gravity.CENTER_VERTICAL
            addView(text(if (done) "✓" else "$n", 14f, if (done) Pal.ON_ACCENT else Pal.TEXT, Pal.bold).apply {
                gravity = Gravity.CENTER
                background = rounded(if (done) Pal.ACCENT else Pal.CARD_HI, dp(16f))
                layoutParams = LinearLayout.LayoutParams(dpi(32), dpi(32)).apply { marginEnd = dpi(14) }
            })
            addView(text(title, 17f, fg, Pal.medium).apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f) })
        })
        if (hint != null) addView(text(hint, 13.5f, if (done) fg else Pal.SUB).apply {
            setPadding(dpi(46), dpi(4), 0, 0); setLineSpacing(0f, 1.2f)
        })
        if (action != null && enabled) addView(pill(action.first, true) { action.second() }.apply {
            layoutParams = LinearLayout.LayoutParams(-2, dpi(44)).apply { topMargin = dpi(12); marginStart = dpi(46) }
        })
    }

    private fun pill(label: String, enabled: Boolean, onClick: () -> Unit) =
        text(label, 15f, if (enabled) Pal.ON_ACCENT else Pal.SUB, Pal.medium).apply {
            gravity = Gravity.CENTER
            setPadding(dpi(22), 0, dpi(22), 0)
            background = rounded(if (enabled) Pal.ACCENT else Pal.CARD_HI, dp(28f))
            isEnabled = enabled
            setOnClickListener { onClick() }
        }

    @SuppressLint("MissingPermission")
    private fun pickRow(d: BluetoothDevice) = LinearLayout(this).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dpi(46), dpi(12), 0, dpi(4))
        val on = d.address == chosen
        addView(View(this@SetupActivity).apply {
            background = if (on) rounded(Pal.ACCENT, dp(11f)) else rounded(0, dp(11f), Pal.SUB, dpi(2))
            layoutParams = LinearLayout.LayoutParams(dpi(22), dpi(22)).apply { marginEnd = dpi(12) }
        })
        addView(LinearLayout(this@SetupActivity).apply {
            orientation = LinearLayout.VERTICAL
            addView(text(d.name ?: "Buds", 15f, Pal.TEXT, Pal.medium))
            addView(text(d.address, 11.5f, Pal.SUB))
        })
        setOnClickListener { chosen = d.address; refresh() }
    }

    // ------------------------------------------------------------------ pairing
    private fun findBuds() {
        val cdm = getSystemService(CompanionDeviceManager::class.java)
        if (cdm == null) { startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)); return }
        val req = AssociationRequest.Builder()
            .addDeviceFilter(BluetoothDeviceFilter.Builder().setNamePattern(NAME).build())
            .setSingleDevice(false)
            .build()
        searching = true; note = null; refresh()
        @Suppress("DEPRECATION")
        cdm.associate(req, object : CompanionDeviceManager.Callback() {
            @Deprecated("API 33 adds onAssociationPending, which calls this by default")
            override fun onDeviceFound(sender: IntentSender) {
                try {
                    startIntentSenderForResult(sender, REQ_CDM, null, 0, 0, 0)
                } catch (e: Exception) {
                    searching = false; note = "Couldn't open the pairing window."; refresh()
                }
            }
            override fun onFailure(error: CharSequence?) {
                searching = false
                note = "Couldn't find the buds. Make sure the case light is blinking, then try again."
                refresh()
            }
        }, Handler(Looper.getMainLooper()))
    }

    @SuppressLint("MissingPermission")
    @Deprecated("Framework Activity API")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION") super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_CDM) {
            searching = false
            val d = data?.getParcelableExtra(CompanionDeviceManager.EXTRA_DEVICE, BluetoothDevice::class.java)
            if (resultCode == RESULT_OK && d != null) {
                if (d.bondState == BluetoothDevice.BOND_BONDED) chosen = d.address
                else { pairing = d.address; d.createBond() }
            }
        }
        refresh()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        if (requestCode == REQ_PERM && grantResults.firstOrNull() != PackageManager.PERMISSION_GRANTED &&
            !shouldShowRequestPermissionRationale(Manifest.permission.BLUETOOTH_CONNECT)) {
            // "Don't ask again" was chosen: the only way left is the app's settings page.
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", packageName, null)))
        }
        refresh()
    }

    private fun finishSetup() {
        val addr = chosen ?: return
        if (addr != Store.deviceAddress(this)) {
            Store.setDeviceAddress(this, addr)
            Buds.switchDevice()   // drop any link to a previously chosen pair
        }
        Store.setSetupDone(this)
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }

    companion object {
        private const val REQ_PERM = 1
        private const val REQ_BT = 2
        private const val REQ_CDM = 3
        val NAME: Pattern = Pattern.compile("(?i)buds\\s*air\\s*7")
    }
}
