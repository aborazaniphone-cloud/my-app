#!/usr/bin/env python3
"""Tasmee: how the reciters' surah files (Quran.com qdc) are encoded.

A constant bit rate MP3 seeks exactly (a time is a byte offset); a variable one without an
index seeks only roughly, so «لقّني» could start on the wrong word. Information only: prints,
for each reciter, the tag in the first frame (Info = CBR, Xing/VBRI = VBR) and the bit rates
seen at the start and in the middle of the file.
"""
import json, sys, urllib.request

RECITERS = {6: "Husary murattal", 12: "Husary muallim", 9: "Minshawi", 7: "Afasy", 2: "AbdulBaset", 3: "Sudais", 10: "Shuraim", 97: "Dossary", 4: "Shatri"}
RATES = {1: [0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320]}  # MPEG-1 layer III, kbps

def get(url, rng=None):
    req = urllib.request.Request(url, headers={"User-Agent": "tasmee-probe"})
    if rng: req.add_header("Range", "bytes=%d-%d" % rng)
    with urllib.request.urlopen(req, timeout=30) as r:
        return r.read(), r.headers

def frames(buf):
    i, seen, tag = 0, [], None
    if buf[:3] == b"ID3":
        i = 10 + ((buf[6] & 0x7f) << 21 | (buf[7] & 0x7f) << 14 | (buf[8] & 0x7f) << 7 | (buf[9] & 0x7f))
    while i + 4 < len(buf) and len(seen) < 400:
        if buf[i] == 0xFF and (buf[i + 1] & 0xE0) == 0xE0:
            ver, layer, bri, sri, pad = (buf[i + 1] >> 3) & 3, (buf[i + 1] >> 1) & 3, buf[i + 2] >> 4, (buf[i + 2] >> 2) & 3, (buf[i + 2] >> 1) & 1
            if ver == 3 and layer == 1 and 0 < bri < 15 and sri < 3:
                kbps, sr = RATES[1][bri], [44100, 48000, 32000][sri]
                size = 144000 * kbps // sr + pad
                if not seen and tag is None:
                    head = buf[i:i + size]
                    tag = "Xing (VBR)" if b"Xing" in head else "Info (CBR)" if b"Info" in head else "VBRI (VBR)" if b"VBRI" in head else "no tag"
                seen.append(kbps)
                i += size
                continue
        i += 1
    return tag, sorted(set(seen))

for rid, name in RECITERS.items():
    try:
        data, _ = get("https://api.qurancdn.com/api/qdc/audio/reciters/%d/audio_files?chapter=2&segments=true" % rid)
        f = json.loads(data)["audio_files"][0]
        url = f["audio_url"]
        head, h = get(url, (0, 262143))
        total = int((h.get("Content-Range") or "/0").split("/")[-1] or 0)
        tag, start = frames(head)
        mid = []
        if total > 2_000_000:
            body, _ = get(url, (total // 2, total // 2 + 262143))
            mid = frames(body)[1]
        segs = sum(1 for v in f.get("verse_timings", []) for _ in (v.get("segments") or []))
        print("%-3d %-16s %s | first frame: %s | kbps start %s middle %s | %.1f MB | word timings %d" % (rid, name, url, tag, start, mid, total / 1048576, segs))
    except Exception as e:
        print("%-3d %-16s error: %s" % (rid, name, e))
sys.exit(0)
