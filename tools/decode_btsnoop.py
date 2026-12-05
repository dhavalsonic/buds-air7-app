"""Extract RFCOMM payloads from an Android btsnoop_hci.log and decode
OPPO/Realme earbud frames:  AA <len LEB128> <2 bytes> <cmd LE16> <seq> <plen LE16> <payload>.

Usage: python -I decode_btsnoop.py btsnoop_hci.log
"""
import struct, sys, datetime

EPOCH_DELTA = 0x00dcddb30f2f8000  # btsnoop epoch (0 AD) -> unix, in microseconds

NAMES = {
    0x0106: "BATTERY_REQ", 0x8106: "BATTERY_RET", 0x0205: "SUBSCRIBE", 0x8205: "SUBSCRIBE_ACK",
    0x0204: "NOTIFY", 0x0105: "FW_REQ", 0x8105: "FW_RET", 0x0108: "TOUCH_REQ", 0x8108: "TOUCH_RET",
    0x0401: "TOUCH_SET", 0x8401: "TOUCH_ACK", 0x0400: "FIND_REQ", 0x0403: "MISC_SET", 0x8403: "MISC_ACK",
    0x010d: "MISC_REQ", 0x810d: "MISC_RET", 0x0404: "ANC_SET", 0x8404: "ANC_ACK", 0x010c: "ANC_REQ",
    0x810c: "ANC_RET", 0x0109: "STATUS_REQ", 0x8109: "STATUS_RET", 0x0112: "MP_REQ", 0x8112: "MP_RET",
}


def records(path):
    with open(path, "rb") as f:
        hdr = f.read(16)
        assert hdr[:8] == b"btsnoop\0", "not a btsnoop file"
        while True:
            h = f.read(24)
            if len(h) < 24:
                return
            olen, ilen, flags, drops, ts = struct.unpack(">IIIIq", h)
            data = f.read(ilen)
            yield flags, ts, data


def leb128(buf, i):
    val = shift = 0
    while True:
        b = buf[i]; i += 1
        val |= (b & 0x7F) << shift
        shift += 7
        if not b & 0x80:
            return val, i


def main(path):
    l2cap_bufs = {}
    out = []
    for flags, ts, data in records(path):
        if not data or data[0] != 0x02:  # H4 ACL only
            continue
        sent = (flags & 1) == 0
        handle, alen = struct.unpack("<HH", data[1:5])
        pb = (handle >> 12) & 3
        h = handle & 0xFFF
        body = data[5:5 + alen]
        key = (h, sent)
        if pb in (0, 2):
            l2cap_bufs[key] = bytearray(body)
        elif key in l2cap_bufs:
            l2cap_bufs[key] += body
        else:
            continue
        buf = l2cap_bufs[key]
        if len(buf) < 4:
            continue
        llen, cid = struct.unpack("<HH", buf[:4])
        if len(buf) < 4 + llen:
            continue
        pdu = bytes(buf[4:4 + llen]); del l2cap_bufs[key]
        if cid < 0x40 or len(pdu) < 4:
            continue
        # RFCOMM UIH frame: addr, control(0xEF/0xFF), length (1 or 2 bytes), [credit], info, fcs
        addr, ctrl = pdu[0], pdu[1]
        if ctrl & 0xEF != 0xEF:
            continue
        dlci = addr >> 2
        if dlci == 0:
            continue
        i = 2
        ln = pdu[i] >> 1
        if pdu[i] & 1:
            i += 1
        else:
            ln |= pdu[i + 1] << 7; i += 2
        if ctrl == 0xFF:
            i += 1  # credit byte
        info = pdu[i:i + ln]
        if not info:
            continue
        t = datetime.datetime.fromtimestamp((ts - EPOCH_DELTA) / 1e6).strftime("%H:%M:%S.%f")[:-3]
        out.append((t, "TX" if sent else "RX", h, dlci, info))

    for t, d, h, dlci, info in out:
        if info[0] == 0xAA:
            try:
                total, j = leb128(info, 1)
                pre = info[j:j + 2]
                cmd, seq, plen = struct.unpack("<HBH", info[j + 2:j + 7])
                payload = info[j + 7:j + 7 + plen]
                print(f"{t} {d} dlci={dlci:2d} {NAMES.get(cmd, '?'):14s} cmd={cmd:04x} pre={pre.hex()} seq={seq:3d} {payload.hex(' ')}")
                continue
            except Exception:
                pass
        print(f"{t} {d} dlci={dlci:2d} raw {info[:64].hex(' ')}")


if __name__ == "__main__":
    main(sys.argv[1])
