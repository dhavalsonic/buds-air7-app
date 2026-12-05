package local.budsair7

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothSocket
import android.content.ComponentName
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.service.quicksettings.TileService
import android.util.Log
import java.io.IOException
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Everything we know about the buds right now. */
data class BudsState(
    val connected: Boolean = false,
    val status: String = "Not connected",
    val deviceName: String? = null,
    val left: Int? = null, val leftCharging: Boolean = false,
    val right: Int? = null, val rightCharging: Boolean = false,
    val case: Int? = null, val caseCharging: Boolean = false,
    val anc: Protocol.Anc? = null,
    val misc: Map<Protocol.Misc, Boolean> = emptyMap(),
    /** key = side(1 left / 2 right) to gesture code, value = action code */
    val touch: Map<Pair<Int, Int>, Int> = emptyMap(),
    val eqPreset: Int? = null,
    /** tone type (1 bass, 2 mid, 3 treble) -> value -5..5 */
    val tones: Map<Int, Int> = emptyMap(),
    val volumeBoost: Boolean? = null,
    /** ANC strength code (from ANC_LEVELS) while noise cancellation is on. */
    val ancLevel: Int? = null,
    /** While Smart is on: the strength it picked by itself (0x0204 03 04 01 XX). */
    val smartLevel: Int? = null,
    val customEqs: List<Protocol.CustomEq> = emptyList(),
    /** Bit mask of modes the hold gesture cycles through (Anc.cycleBit). */
    val noiseCycle: Int? = null,
    val firmware: String? = null,
    val address: String? = null,
)

/**
 * Process-wide session. Opens the RFCOMM control socket on demand and closes it
 * again after [IDLE_MS] when nothing (activity / tile) is holding it open.
 */
@SuppressLint("MissingPermission")
object Buds {
    private const val TAG = "BudsAir7"
    private val SPP: UUID = UUID.fromString("00001101-0000-1000-8000-00805f9b34fb")
    private const val IDLE_MS = 20_000L
    private const val REPLY_TIMEOUT_MS = 2_000L

    private val io = Executors.newSingleThreadExecutor { Thread(it, "buds-io").apply { isDaemon = true } }
    private val main = Handler(Looper.getMainLooper())

    @Volatile var state = BudsState(); private set
    private val listeners = mutableSetOf<(BudsState) -> Unit>()
    private val logListeners = mutableSetOf<(String) -> Unit>()
    val log = ArrayDeque<String>()

    private var socket: BluetoothSocket? = null
    private var seq = 0
    private val pending = ConcurrentHashMap<Int, CompletableFuture<Protocol.Frame>>()
    private var holders = 0
    private lateinit var appContext: Context

    fun init(ctx: Context) {
        if (::appContext.isInitialized) return
        appContext = ctx.applicationContext
        state = Store.load(appContext)
    }

    // ---------- listeners ----------
    fun addListener(l: (BudsState) -> Unit) { listeners += l; l(state) }
    fun removeListener(l: (BudsState) -> Unit) { listeners -= l }
    fun addLogListener(l: (String) -> Unit) { logListeners += l }
    fun removeLogListener(l: (String) -> Unit) { logListeners -= l }

    private fun update(f: (BudsState) -> BudsState) {
        state = f(state)
        val s = state
        main.post {
            listeners.toList().forEach { it(s) }
            if (::appContext.isInitialized) {
                Store.save(appContext, s)
                TileService.requestListeningState(appContext, ComponentName(appContext, AncTileService::class.java))
                ModeWidget.refreshAll(appContext, s)
            }
        }
    }

    private fun logLine(line: String) {
        Log.d(TAG, line)
        val t = java.text.SimpleDateFormat("HH:mm:ss.SSS", java.util.Locale.US).format(java.util.Date())
        val l = "$t $line"
        main.post {
            log.addLast(l); while (log.size > 300) log.removeFirst()
            logListeners.toList().forEach { it(l) }
        }
    }

    // ---------- holding the connection open ----------
    /** Call from onStart of the activity; the socket stays open until [release]. */
    fun hold() { main.removeCallbacks(idleClose); holders++; io.execute { ensureConnected(); refreshAll() } }

    fun release() { holders = maxOf(0, holders - 1); scheduleIdle() }
    /** Drop the current link, e.g. after setup picks a different pair; the next action reconnects. */
    fun switchDevice() = io.execute { disconnect("Switched buds") }

    private fun scheduleIdle() {
        main.removeCallbacks(idleClose)
        if (holders == 0) main.postDelayed(idleClose, IDLE_MS)
    }

    private val idleClose = Runnable { if (holders == 0) io.execute { disconnect("Idle") } }

    /** Run [block] on the IO thread with a live connection, then start the idle timer. */
    fun run(done: (() -> Unit)? = null, block: () -> Unit) {
        main.removeCallbacks(idleClose)
        io.execute {
            try {
                if (ensureConnected()) block()
            } catch (e: Exception) {
                logLine("error: ${e.message}")
            } finally {
                main.post { scheduleIdle(); done?.invoke() }
            }
        }
    }

    // ---------- device ----------
    fun findDevice(ctx: Context): BluetoothDevice? {
        val adapter = ctx.getSystemService(BluetoothManager::class.java)?.adapter ?: return null
        if (!adapter.isEnabled) return null
        val bonded = adapter.bondedDevices ?: return null
        Store.deviceAddress(ctx)?.let { addr -> bonded.firstOrNull { it.address == addr }?.let { return it } }
        return bonded.firstOrNull { (it.name ?: "").contains(Regex("(?i)buds\\s*air\\s*7")) }
    }

    fun isOurDevice(ctx: Context, d: BluetoothDevice): Boolean {
        Store.deviceAddress(ctx)?.let { return it == d.address }
        return (d.name ?: "").contains(Regex("(?i)buds\\s*air\\s*7"))
    }

    // ---------- connection ----------
    private fun ensureConnected(): Boolean {
        if (socket?.isConnected == true) return true
        val dev = findDevice(appContext)
        if (dev == null) {
            update { it.copy(connected = false, status = "Buds Air7 not paired, or Bluetooth is off") }
            return false
        }
        update { it.copy(status = "Connecting to ${dev.name}…", deviceName = dev.name) }
        return try {
            val s = dev.createRfcommSocketToServiceRecord(SPP)
            s.connect()
            socket = s
            seq = 0
            Store.setDeviceAddress(appContext, dev.address)
            logLine("connected to ${dev.name}")
            update { it.copy(connected = true, status = "Connected", address = dev.address, deviceName = dev.name) }
            startReader(s)
            true
        } catch (e: IOException) {
            logLine("connect failed: ${e.message}")
            update {
                it.copy(connected = false,
                    status = "Couldn't connect. Are the buds out of the case? Is Realme Link closed?")
            }
            false
        }
    }

    private fun startReader(s: BluetoothSocket) {
        Thread({
            val parser = Protocol.Parser()
            val buf = ByteArray(4096)
            try {
                val input = s.inputStream
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    for (f in parser.feed(buf, n)) onFrame(f)
                }
            } catch (_: IOException) {
            }
            if (socket === s) {
                socket = null
                logLine("disconnected")
                update { it.copy(connected = false, status = "Disconnected") }
            }
        }, "buds-reader").apply { isDaemon = true }.start()
    }

    private fun disconnect(reason: String) {
        val s = socket ?: return
        socket = null
        try { s.close() } catch (_: IOException) {}
        logLine("closed ($reason)")
        update { it.copy(connected = false, status = "Idle – reconnects when needed") }
    }

    /** Send one command and wait for its reply (cmd | 0x8000). IO thread only. */
    fun request(cmd: Int, payload: ByteArray = ByteArray(0), wait: Boolean = true): Protocol.Frame? {
        val s = socket ?: return null
        if (!wait) {
            logLine("TX ${"%04x".format(cmd)} ${payload.hex()}")
            runCatching { s.outputStream.write(Protocol.encode(cmd, seq++, payload)); s.outputStream.flush() }
            return null
        }
        val fut = CompletableFuture<Protocol.Frame>()
        val replyCmd = cmd or Protocol.Cmd.RESPONSE
        pending[replyCmd] = fut
        val frame = Protocol.encode(cmd, seq++, payload)
        logLine("TX ${"%04x".format(cmd)} ${payload.hex()}")
        return try {
            s.outputStream.write(frame); s.outputStream.flush()
            fut.get(REPLY_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        } catch (e: Exception) {
            logLine("no reply to ${"%04x".format(cmd)} (${e.javaClass.simpleName})")
            null
        } finally {
            pending.remove(replyCmd)
        }
    }

    private fun onFrame(f: Protocol.Frame) {
        logLine("RX ${"%04x".format(f.cmd)} ${f.payload.hex()}")
        pending[f.cmd]?.complete(f)
        try {
            when (f.cmd) {
                Protocol.Cmd.BATTERY_REQ or Protocol.Cmd.RESPONSE -> parseBattery(f.payload)
                Protocol.Cmd.FIRMWARE_REQ or Protocol.Cmd.RESPONSE -> parseFirmware(f.payload)
                Protocol.Cmd.ANC_REQ or Protocol.Cmd.RESPONSE -> parseAnc(f.payload)
                Protocol.Cmd.MISC_REQ or Protocol.Cmd.RESPONSE -> parseMisc(f.payload)
                Protocol.Cmd.TOUCH_REQ or Protocol.Cmd.RESPONSE -> parseTouch(f.payload)
                Protocol.Cmd.EQ_REQ or Protocol.Cmd.RESPONSE ->
                    if (f.payload.size >= 2) update { it.copy(eqPreset = f.payload.last().toInt() and 0xFF) }
                Protocol.Cmd.EQ_PUSH ->
                    if (f.payload.isNotEmpty()) update { it.copy(eqPreset = f.payload[0].toInt() and 0xFF) }
                Protocol.Cmd.VOLUME_BOOST_REQ or Protocol.Cmd.RESPONSE ->
                    if (f.payload.size >= 2) update { it.copy(volumeBoost = f.payload[1].toInt() != 0) }
                Protocol.Cmd.TONE_REQ or Protocol.Cmd.RESPONSE -> parseTones(f.payload, 2)
                Protocol.Cmd.CUSTOM_EQ_REQ or Protocol.Cmd.RESPONSE -> parseCustomEqs(f.payload, 1)
                Protocol.Cmd.CUSTOM_EQ_PUSH -> parseCustomEqs(f.payload, 0)
                Protocol.Cmd.TONE_PUSH -> parseTones(f.payload, 0)
                Protocol.Cmd.NOTIFY -> when (f.payload.firstOrNull()?.toInt()) {
                    0x01 -> parseBattery(f.payload)
                    0x03 -> parseAnc(f.payload)
                    0x05 -> if (f.payload.size >= 2)
                        update { it.copy(misc = it.misc + (Protocol.Misc.GAME_MODE to (f.payload[1].toInt() != 0))) }
                }
            }
        } catch (e: Exception) {
            logLine("parse error ${"%04x".format(f.cmd)}: ${e.message}")
        }
    }

    // ---------- parsers (payload[0] is a status byte / notification type) ----------
    private fun parseBattery(p: ByteArray) {
        var l: Pair<Int, Boolean>? = null; var r: Pair<Int, Boolean>? = null; var c: Pair<Int, Boolean>? = null
        var i = 2
        while (i + 1 < p.size) {
            val idx = p[i].toInt() and 0xFF
            val v = p[i + 1].toInt() and 0xFF
            val entry = (v and 0x7F) to (v and 0x80 != 0)
            when (idx) { 1 -> l = entry; 2 -> r = entry; 3 -> c = entry }
            i += 2
        }
        // A full reply (0x8106) lists every part it knows; a missing part or level 0 means that
        // bud isn't connected (single-bud use) or the case is closed. Pushes may be partial.
        val full = p.isNotEmpty() && p[0].toInt() == 0x00
        fun lvl(e: Pair<Int, Boolean>?, old: Int?) = when {
            e != null -> e.first.takeIf { it in 1..100 }
            full -> null
            else -> old
        }
        update {
            it.copy(
                left = lvl(l, it.left), leftCharging = l?.second ?: (if (full) false else it.leftCharging),
                right = lvl(r, it.right), rightCharging = r?.second ?: (if (full) false else it.rightCharging),
                case = lvl(c, it.case), caseCharging = c?.second ?: (if (full) false else it.caseCharging),
            )
        }
    }

    /** ASCII after the status byte, e.g. "…,1.1.0.66,…": keep the first version-looking field. */
    private fun parseFirmware(p: ByteArray) {
        val txt = String(p.copyOfRange(minOf(1, p.size), p.size), Charsets.US_ASCII)
        val ver = Regex("""\d+\.\d+\.\d+\.\d+""").find(txt)?.value ?: txt.filter { it.isLetterOrDigit() || it in ".,_-" }.take(40)
        if (ver.isNotEmpty()) update { it.copy(firmware = ver) }
    }

    private fun parseAnc(p: ByteArray) {
        // reply 00 01 01 MM (mode) / 00 02 01 XX (hold-cycle mask); push 03 01 01 MM
        if (p.size < 3) return
        val type = p[1].toInt() and 0xFF
        val value = p[p.size - 1].toInt() and 0xFF
        when (type) {
            0x01 -> Protocol.Anc.fromCode(value)?.let { a ->
                update { it.copy(anc = a, ancLevel = if (a == Protocol.Anc.ANC) value else it.ancLevel) }
            }
            0x02 -> update { it.copy(noiseCycle = value) }
            0x04 -> update { it.copy(smartLevel = value) }
        }
    }

    private fun parseCustomEqs(p: ByteArray, start: Int) {
        // The "selected" flag only says which custom profile was used last; the active
        // preset itself comes from 0x0107 / 0x0504.
        val list = Protocol.parseCustoms(p, start)
        update { it.copy(customEqs = list) }
    }

    private fun parseMisc(p: ByteArray) {
        if (p.size < 2) return
        val n = p[1].toInt() and 0xFF
        val m = state.misc.toMutableMap()
        for (k in 0 until n) {
            val i = 2 + k * 2
            if (i + 1 >= p.size) break
            val type = p[i].toInt() and 0xFF
            Protocol.Misc.entries.firstOrNull { it.code == type }?.let { m[it] = p[i + 1].toInt() != 0 }
        }
        update { it.copy(misc = m) }
    }

    private fun parseTouch(p: ByteArray) {
        val t = state.touch.toMutableMap()
        var i = 2
        while (i + 3 < p.size) {
            val side = p[i].toInt() and 0xFF
            val gesture = (p[i + 1].toInt() and 0xFF) or ((p[i + 2].toInt() and 0xFF) shl 8)
            t[side to gesture] = p[i + 3].toInt() and 0xFF
            i += 4
        }
        update { it.copy(touch = t) }
    }

    /** Groups of [min max value type], e.g. fb 05 00 01. */
    private fun parseTones(p: ByteArray, start: Int) {
        val t = state.tones.toMutableMap()
        var i = start
        while (i + 3 < p.size) {
            t[p[i + 3].toInt() and 0xFF] = p[i + 2].toInt() // signed byte = -5..5
            i += 4
        }
        update { it.copy(tones = t) }
    }

    // ---------- high-level operations (IO thread) ----------
    private fun refreshAll() {
        if (socket == null) return
        request(Protocol.Cmd.BATTERY_REQ)
        request(Protocol.Cmd.ANC_REQ, byteArrayOf(0x01, 0x01))
        request(Protocol.Cmd.ANC_REQ, byteArrayOf(0x02, 0x01))
        if (state.firmware == null) request(Protocol.Cmd.FIRMWARE_REQ)
        request(Protocol.Cmd.MISC_REQ, byteArrayOf(Protocol.Misc.entries.size.toByte()) +
            Protocol.Misc.entries.map { it.code.toByte() }.toByteArray())
        request(Protocol.Cmd.TOUCH_REQ, Protocol.TOUCH_REQ_PAYLOAD)
        request(Protocol.Cmd.EQ_REQ)
        request(Protocol.Cmd.CUSTOM_EQ_REQ)
        request(Protocol.Cmd.TONE_REQ)
        request(Protocol.Cmd.VOLUME_BOOST_REQ)
        // Same subscription Realme Link sends: push battery + in-ear status changes.
        request(Protocol.Cmd.SUBSCRIBE, byteArrayOf(0x02, 0x01, 0x02), wait = false) // buds never ack this
    }

    fun refresh() = run { refreshAll() }

    fun setAnc(a: Protocol.Anc, done: (() -> Unit)? = null) = run(done) {
        // Noise cancellation goes back to the last strength used (Smart if unknown), like Realme Link.
        val code = if (a == Protocol.Anc.ANC) state.ancLevel ?: a.code else a.code
        request(Protocol.Cmd.ANC_SET, byteArrayOf(0x01, 0x01, code.toByte()))
        request(Protocol.Cmd.ANC_REQ, byteArrayOf(0x01, 0x01))
    }

    /** Pick ANC strength (mode code from ANC_LEVELS); the buds stay in noise cancellation. */
    fun setAncLevel(code: Int) = run {
        request(Protocol.Cmd.ANC_SET, byteArrayOf(0x01, 0x01, code.toByte()))
        request(Protocol.Cmd.ANC_REQ, byteArrayOf(0x01, 0x01))
    }

    /** Which modes "Switch noise control modes" cycles through. Needs at least two. */
    fun setNoiseCycle(mask: Int) = run {
        if (Integer.bitCount(mask) < 2) { update { it }; return@run }
        request(Protocol.Cmd.ANC_SET, byteArrayOf(0x02, 0x01, mask.toByte()))
        request(Protocol.Cmd.ANC_REQ, byteArrayOf(0x02, 0x01))
    }

    fun setMisc(m: Protocol.Misc, on: Boolean) = run {
        request(Protocol.Cmd.MISC_SET, byteArrayOf(m.code.toByte(), if (on) 1 else 0))
        request(Protocol.Cmd.MISC_REQ, byteArrayOf(1, m.code.toByte()))
    }

    fun setTouch(side: Int, g: Protocol.Gesture, action: Int) = run {
        request(Protocol.Cmd.TOUCH_SET, byteArrayOf(0x01, side.toByte(),
            (g.code and 0xFF).toByte(), (g.code shr 8).toByte(), action.toByte()))
        request(Protocol.Cmd.TOUCH_REQ, Protocol.TOUCH_REQ_PAYLOAD)
    }

    /** Select a custom profile, saving new gains at the same time (Realme Link does the same). */
    fun setCustomEq(c: Protocol.CustomEq) = run {
        request(Protocol.Cmd.CUSTOM_EQ_SET, byteArrayOf(0x02) + Protocol.encodeCustom(c))
        request(Protocol.Cmd.EQ_REQ)
    }

    fun setEq(id: Int) = run {
        request(Protocol.Cmd.EQ_SET, byteArrayOf(id.toByte()))
        request(Protocol.Cmd.EQ_REQ)
    }

    fun setTone(type: Int, value: Int) = run {
        request(Protocol.Cmd.TONE_SET, byteArrayOf(0xFB.toByte(), 0x05, value.toByte(), type.toByte()))
    }

    fun setVolumeBoost(on: Boolean) = run {
        request(Protocol.Cmd.VOLUME_BOOST_SET, byteArrayOf(if (on) 1 else 0))
        request(Protocol.Cmd.VOLUME_BOOST_REQ)
    }

    /** The buds left Bluetooth (case closed / out of range): forget live levels. */
    fun budsGone() = update {
        it.copy(connected = false, status = "Buds not connected", left = null, right = null, case = null,
            leftCharging = false, rightCharging = false, caseCharging = false)
    }

    /** Debug: send an arbitrary command id + payload. */
    fun sendRaw(cmd: Int, payload: ByteArray) = run { request(cmd, payload) }

    /** Used by the connect receiver and the tile: connect, read state, let the idle timer close. */
    fun quickRefresh() = run { refreshAll() }
}
