# realme Buds Air7 control protocol

These notes come from HCI snoop captures of Realme Link and from this app talking to the buds live. The buds are on firmware 1.1.0.66. Gadgetbridge's OPPO/Realme driver (AGPL) was used only as a cross-reference; the code here does not copy it.

## Transport
- Classic Bluetooth RFCOMM using the SPP UUID `00001101-0000-1000-8000-00805f9b34fb`. This is not BLE.
- Only one client can hold the socket. Realme Link has to be force-stopped while this app is in use.

## Frame
`AA <len LEB128> 00 00 <cmd u16 LE> <seq u8> <plen u16 LE> <payload>`
- `len` counts every byte after the length field.
- A reply has cmd = request | 0x8000. The first payload byte of a reply is a status byte (`00` means OK).

## Commands
✔ = confirmed live from this app, C = seen in a capture, G = taken from Gadgetbridge only

| What | Request | Reply / notes |
|---|---|---|
| Battery ✔ | `0106` | `00 03 01 LL 02 RR 03 CC`: 1 = left, 2 = right, 3 = case. Bit 7 means charging; a case value of 0 means unknown (case closed). |
| ANC read ✔ | `010c 01 01` | `00 01 01 MM`. MM: 01 off, 02 transparency; noise cancellation is its strength: 20 Smart, 08 Max, 10 Moderate, 04 Mild. |
| ANC set ✔ | `0404 01 01 MM` | ack `8404 00`, followed by push `0204 03 01 01 MM` |
| Smart's live level C | push `0204 03 04 01 LL` | While Smart (20) is on: the strength it chose (10 = Moderate, 04 = Mild…). Realme shows "Smart (Moderate)". |
| Hold-cycle modes C | read `010c 02 01` → `00 02 01 XX`; set `0404 02 01 XX` | Bit mask: 01 Off, 02 Transparency, 08 ANC (03 = Off + Transparency, 0b = all three). |
| On/off settings ✔ | `010d [n, types…]` | `00 n [type val]…` |
| On/off set C | `0403 type 0/1` | ack `8403`. Types: 09 enhance voices, 1a wind, 1d dynamic audio, 18 LHDC (buds reconnect), 1b spatial, 06 game, 11 dual connection, 04 auto pause, 08 auto-answer, 26 find phone. Purpose of 05, 0b, 0c unknown. |
| Volume enhancer ✔ | read `0110` → `00 0/1`; set `0407 0/1` (C) | |
| EQ preset ✔ | read `0107` → `00 01 01 id`; set `0406 id` (C) | push `0504 id`. 0 Original sound, 1 Deep Bass, 2 Serenade, 3 Clear Bass; 4+ custom profiles. |
| Tone sliders ✔ | read `012c` → `00 03 [fb 05 val type]×3`; set `041b fb 05 val type` (C) | Values −5…+5 (signed). Types 1–3; the Bass/Mid/Treble names are guesses. push `0508` |
| Custom EQ list C | read `0122` → `00 n [sel fa 06 id len name 06 (freqLE16 gain)×6]×n` | push `0506` has the same list without the status byte. Gain is signed dB, −6…+6. "sel" = last custom used, not necessarily active. |
| Custom EQ write C | `0418 01 <profile with id 00>` creates; `0418 02 <profile>` selects and saves | Bands 62, 250, 1k, 4k, 8k, 16k Hz. |
| In-ear / case status C | `0109` → `00 03 01 a 02 b 03 c` | per part; 03 seen when worn, 01 when not. Not used yet. |
| Touch controls ✔ | `0108 0e 01 03 04 05 06 0b 0c 08 0d 11 1f 1a 1b 00` | `00 n [side gLo gHi action]…`. Gestures: 0201 double, 0301 triple, 0401 hold. |
| Touch set C | `0401 01 side gLo gHi action` | Actions: 00 none, 01 play/pause, 05 prev, 06 next, 0b vol+, 0c vol−, 08 noise mode, 04 assistant, 11 game |
| Subscribe ✔ | `0205 02 01 02` | **No reply.** Pushes arrive anyway. |
| Push C/✔ | `0204` | type 01 battery, 02 in-ear, 03 ANC (`03 01 01 MM`), 05 game mode |
| Firmware C | `0105` | ASCII CSV |

## Not reachable / not implemented
- The earbud fit test (plays test tones and measures the seal).
- The dual-device connection history list: not read over this channel.
- MindFlow: online relaxation sounds streamed by the phone app, not a bud feature.
- Unknown reads Realme Link also sends: 0100, 0101, 010b, 010f, 0115, 0118, 011a, 0120, 0124, 0200, 041e.
