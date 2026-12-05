package local.budsair7

import java.io.ByteArrayOutputStream

/**
 * Realme / OPPO earbud control protocol over RFCOMM SPP.
 *
 * Frame: AA <len LEB128> 00 00 <cmd u16 LE> <seq u8> <payloadLen u16 LE> <payload>
 * where len counts everything after the length field. Replies use cmd | 0x8000.
 * Facts taken from our own capture of Realme Link plus Gadgetbridge's public notes.
 */
object Protocol {
    const val PREAMBLE = 0xAA

    object Cmd {
        const val FIRMWARE_REQ = 0x0105
        const val BATTERY_REQ = 0x0106
        const val TOUCH_REQ = 0x0108
        const val STATUS_REQ = 0x0109
        const val ANC_REQ = 0x010C
        const val MISC_REQ = 0x010D
        const val EQ_REQ = 0x0107
        const val VOLUME_BOOST_REQ = 0x0110
        const val TONE_REQ = 0x012C
        const val CUSTOM_EQ_REQ = 0x0122
        const val CUSTOM_EQ_SET = 0x0418   // 01 = create (id 00), 02 = select + save
        const val CUSTOM_EQ_PUSH = 0x0506
        const val NOTIFY = 0x0204
        const val SUBSCRIBE = 0x0205
        const val TOUCH_SET = 0x0401
        const val MISC_SET = 0x0403
        const val ANC_SET = 0x0404
        const val EQ_SET = 0x0406
        const val VOLUME_BOOST_SET = 0x0407
        const val TONE_SET = 0x041B
        const val EQ_PUSH = 0x0504
        const val TONE_PUSH = 0x0508
        const val RESPONSE = 0x8000
    }

    /** cycleBit = bit in the "hold to switch" mask read with 0x010c 02 01 (03 = Off + Transparency). */
    enum class Anc(val code: Int, val label: String, val short: String, val icon: Int, val cycleBit: Int) {
        ANC(0x20, "Noise cancellation", "Noise cancel", R.drawable.mode_anc, 0x08),
        OFF(0x01, "Off", "Off", R.drawable.mode_off, 0x01),
        TRANSPARENCY(0x02, "Transparency", "Transparency", R.drawable.mode_trans, 0x02);

        companion object {
            /** ANC levels (04 low, 10 normal, 20 dynamic) also mean "noise cancellation on". */
            fun fromCode(code: Int): Anc? = when (code) {
                0x01 -> OFF
                0x02 -> TRANSPARENCY
                0x04, 0x08, 0x10, 0x20 -> ANC
                else -> null
            }
        }
    }

    /** On/off settings: set with 0x0403 [type, 0/1], read with 0x010d [count, types…]. Codes from capture. */
    enum class Misc(val code: Int, val label: String, val hint: String) {
        ENHANCE_VOICES(0x09, "Enhance voices", "Diminish ambient sounds and enhance voices"),
        WIND(0x1A, "Wind noise reduction", "Cuts wind noise; transparency is affected"),
        DYNAMIC_AUDIO(0x1D, "Dynamic audio", "Adapts the sound to what you're playing"),
        LHDC(0x18, "High-definition sound", "LHDC 5.0 – buds reconnect when changed"),
        SPATIAL(0x1B, "Spatial audio", "360° immersive surround sound"),
        GAME_MODE(0x06, "Game mode", "Lower latency for games"),
        DUAL_CONNECTION(0x11, "Dual-device connection", "Connect two devices at once"),
        AUTO_PAUSE(0x04, "Auto play/pause", "Pause when an earbud is removed"),
        AUTO_ANSWER(0x08, "Auto-answer", "Answer calls by putting a bud in"),
        FIND_PHONE(0x26, "Find my phone", "Tap a bud four times to ring the phone"),
    }

    /** ANC strength, sent with ANC_SET as the mode code. Filled in from the capture. */
    val ANC_LEVELS: List<Pair<Int, String>> = listOf(0x20 to "Smart", 0x08 to "Max", 0x10 to "Moderate", 0x04 to "Mild")
    val ANC_LEVEL_HINTS = mapOf(
        0x20 to "Adapts to your surroundings", 0x08 to "Planes, trains, very noisy places",
        0x10 to "Streets and malls", 0x04 to "Home and office")
    fun ancLevelName(code: Int?) = ANC_LEVELS.firstOrNull { it.first == code }?.second

    /** EQ presets: get 0x0107, set 0x0406 [id], pushed as 0x0504 [id]. Names as in Realme Link. */
    val EQ_PRESETS: List<Triple<Int, String, String>> = listOf(
        Triple(2, "Serenade", "Warm, vocal-forward"),
        Triple(0, "Original sound", "As tuned by realme"),
        Triple(3, "Clear Bass", "Punchy bass that stays clean"),
        Triple(1, "Deep Bass", "Maximum low end"),
    )

    /** Custom EQ profile stored on the buds: id 4+, six bands 62 Hz…16 kHz, gain -6…+6 dB. */
    data class CustomEq(val id: Int, val name: String, val gains: List<Int>, val selected: Boolean)
    val EQ_BANDS = listOf(62, 250, 1000, 4000, 8000, 16000)

    /** One profile in the 0x0418 / 0x8122 / 0x0506 layout: fa 06 id len name 06 [freq LE16, gain]×6 */
    fun encodeCustom(c: CustomEq): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        out.write(0xFA); out.write(0x06); out.write(c.id)
        val n = c.name.toByteArray(Charsets.UTF_8); out.write(n.size); out.write(n)
        out.write(EQ_BANDS.size)
        EQ_BANDS.forEachIndexed { i, f -> out.write(f and 0xFF); out.write(f shr 8); out.write(c.gains.getOrElse(i) { 0 } and 0xFF) }
        return out.toByteArray()
    }

    /** [count] then per profile [selected] + encodeCustom layout. */
    fun parseCustoms(p: ByteArray, start: Int): List<CustomEq> {
        val res = mutableListOf<CustomEq>()
        if (p.size <= start) return res
        val count = p[start].toInt() and 0xFF
        var i = start + 1
        repeat(count) {
            if (i + 5 > p.size) return res
            val sel = p[i].toInt() != 0
            val id = p[i + 3].toInt() and 0xFF
            val nl = p[i + 4].toInt() and 0xFF
            val name = String(p, i + 5, nl, Charsets.UTF_8)
            var j = i + 5 + nl
            val bands = p[j].toInt() and 0xFF; j++
            val gains = (0 until bands).map { k -> p[j + k * 3 + 2].toInt() }
            res += CustomEq(id, name, gains, sel)
            i = j + bands * 3
        }
        return res
    }

    fun eqName(id: Int?, customs: List<CustomEq> = emptyList()): String? = when (id) {
        null -> null
        else -> EQ_PRESETS.firstOrNull { it.first == id }?.second
            ?: customs.firstOrNull { it.id == id }?.name ?: "Custom"
    }

    /** Tone sliders −5…+5: get 0x012c, set 0x041b [fb 05 value type], pushed as 0x0508. */
    val TONES: List<Pair<Int, String>> = listOf(1 to "Bass", 2 to "Mid", 3 to "Treble")

    enum class Gesture(val code: Int, val label: String) {
        DOUBLE(0x0201, "Double-tap"),
        TRIPLE(0x0301, "Triple-tap"),
        HOLD(0x0401, "Touch and hold"),
    }

    /** Payload Realme Link sends with TOUCH_REQ: count + the action codes it understands. */
    val TOUCH_REQ_PAYLOAD = "0e 01 03 04 05 06 0b 0c 08 0d 11 1f 1a 1b 00".unhex()

    /** Realme Link offers taps the media actions and holds the mode/assistant actions. */
    fun actionsFor(g: Gesture): List<Pair<Int, String>> = when (g) {
        Gesture.HOLD -> ACTIONS.filter { it.first in setOf(0x08, 0x04, 0x11, 0x00) }
        else -> ACTIONS.filter { it.first != 0x08 }
    }

    fun actionName(code: Int) = ACTIONS.firstOrNull { it.first == code }?.second ?: "Other (0x%02x)".format(code)

    val ACTIONS: List<Pair<Int, String>> = listOf(
        0x00 to "None",
        0x01 to "Play/Pause",
        0x05 to "Previous track",
        0x06 to "Next track",
        0x0B to "Volume up",
        0x0C to "Volume down",
        0x08 to "Switch noise control modes",
        0x04 to "Voice assistant",
        0x11 to "Game mode",
    )

    data class Frame(val cmd: Int, val seq: Int, val payload: ByteArray, val raw: ByteArray)

    fun encode(cmd: Int, seq: Int, payload: ByteArray): ByteArray {
        val body = ByteArrayOutputStream()
        body.write(0); body.write(0)
        body.write(cmd and 0xFF); body.write((cmd shr 8) and 0xFF)
        body.write(seq and 0xFF)
        body.write(payload.size and 0xFF); body.write((payload.size shr 8) and 0xFF)
        body.write(payload)
        val b = body.toByteArray()
        val out = ByteArrayOutputStream()
        out.write(PREAMBLE)
        var len = b.size
        do {
            var byte = len and 0x7F
            len = len ushr 7
            if (len != 0) byte = byte or 0x80
            out.write(byte)
        } while (len != 0)
        out.write(b)
        return out.toByteArray()
    }

    /** Incremental parser for the RFCOMM byte stream. */
    class Parser {
        private var buf = ByteArray(0)

        fun feed(data: ByteArray, n: Int): List<Frame> {
            buf += data.copyOf(n)
            val frames = mutableListOf<Frame>()
            var i = 0
            while (i < buf.size) {
                if ((buf[i].toInt() and 0xFF) != PREAMBLE) { i++; continue }
                var j = i + 1
                var len = 0
                var shift = 0
                var complete = false
                while (j < buf.size) {
                    val b = buf[j++].toInt() and 0xFF
                    len = len or ((b and 0x7F) shl shift)
                    shift += 7
                    if (b and 0x80 == 0) { complete = true; break }
                }
                if (!complete || buf.size - j < len) break
                val body = buf.copyOfRange(j, j + len)
                if (body.size >= 7) {
                    val cmd = (body[2].toInt() and 0xFF) or ((body[3].toInt() and 0xFF) shl 8)
                    val seq = body[4].toInt() and 0xFF
                    val plen = (body[5].toInt() and 0xFF) or ((body[6].toInt() and 0xFF) shl 8)
                    val payload = body.copyOfRange(7, minOf(body.size, 7 + plen))
                    frames += Frame(cmd, seq, payload, buf.copyOfRange(i, j + len))
                }
                i = j + len
            }
            buf = buf.copyOfRange(i, buf.size)
            return frames
        }
    }
}

fun ByteArray.hex(): String = joinToString(" ") { "%02x".format(it.toInt() and 0xFF) }

fun String.unhex(): ByteArray {
    val clean = replace(Regex("[^0-9a-fA-F]"), "")
    require(clean.length % 2 == 0) { "odd number of hex digits" }
    return ByteArray(clean.length / 2) { clean.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
}
