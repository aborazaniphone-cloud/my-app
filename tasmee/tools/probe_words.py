#!/usr/bin/env python3
"""Tasmee: do Quran.com's word timings line up with the app's words, and how large is each surah file?

At a mistake the chosen reciter answers with «the word before, then the right word», cut out of his surah
file by Quran.com's word timings (qdc). Those timings number the words as Quran.com splits them; the app
splits a few verses differently (the printed-page layout knows where). Information only. Prints
  WMAP   the verses split differently: {"s:a":[our word index of each Quran.com word]}
  R      per reciter: words with no timing, timings past the verse's last word or outside the verse
  SIZES  the size of every surah file, in KB
"""
import json, os, sys, time, urllib.request
from concurrent.futures import ThreadPoolExecutor

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
WEB = os.path.join(ROOT, "src", "main", "assets", "web")
Q = json.load(open(os.path.join(WEB, "quran.json"), encoding="utf-8"))
OUR = {(r[0], r[1]): [w for w in r[4].split(" ") if w] for r in Q["a"]}
VERSES = {}
for (s, a) in OUR: VERSES[s] = max(VERSES.get(s, 0), a)
RECITERS = {12: "Husary muallim", 9: "Minshawi", 7: "Afasy", 3: "Sudais", 10: "Shuraim", 97: "Dossary",
            4: "Shatri", 6: "Husary murattal", 2: "AbdulBaset"}
ONLY_R = [int(x) for x in os.environ.get("PROBE_RECITERS", "").split(",") if x.strip()]
ONLY_C = [int(x) for x in os.environ.get("PROBE_CHAPTERS", "").split(",") if x.strip()]
MODE = os.environ.get("PROBE_MODE", "all")  # "sizes": only the real size of every surah file
API = "https://api.qurancdn.com/api/qdc/audio/reciters/%d/audio_files"

def get(url, method="GET"):
    err = None
    for i in range(5):
        try:
            req = urllib.request.Request(url, method=method, headers={"User-Agent": "tasmee-probe", "Accept": "*/*"})
            with urllib.request.urlopen(req, timeout=90) as r:
                return (r.read() if method == "GET" else b""), r.headers
        except Exception as e:
            err = e
            time.sleep(1 + 2 * i)
    raise err

def http_size(url):
    """the file's real size (the API's file_size is wrong for some reciters)"""
    try:
        _, h = get(url, "HEAD")
        n = int(h.get("Content-Length") or 0)
        if n: return n
    except Exception:
        pass
    try:
        req = urllib.request.Request(url, headers={"User-Agent": "tasmee-probe", "Range": "bytes=0-0"})
        with urllib.request.urlopen(req, timeout=60) as r:
            cr = r.headers.get("Content-Range") or ""
            return int(cr.split("/")[-1]) if "/" in cr else 0
    except Exception:
        return 0

if MODE == "sizes":
    for rid, name in RECITERS.items():
        if ONLY_R and rid not in ONLY_R: continue
        files = {}
        try:
            fs = json.loads(get(API % rid)[0])["audio_files"]
            files = {int(f["chapter_id"]): (f["audio_url"], int(f.get("file_size") or 0), f.get("duration")) for f in fs}
        except Exception as e:
            print("list failed", rid, str(e)[:100])
        if len(files) < 114:
            for c in range(1, 115):
                if c in files: continue
                f = json.loads(get((API + "?chapter=%d") % (rid, c))[0])["audio_files"][0]
                files[c] = (f["audio_url"], int(f.get("file_size") or 0), f.get("duration"))
        with ThreadPoolExecutor(8) as ex:
            real = dict(zip(files, ex.map(lambda c: http_size(files[c][0]), files)))
        off = [c for c in files if real[c] and abs(real[c] - files[c][1]) > 0.01 * real[c]]
        tot = sum(real.values())
        print("S %-3d %-16s files %d | %.1f MB in all | no size %d | API size differs in %d surahs (API says %.1f MB) | duration fields %s"
              % (rid, name, len(files), tot / 1048576, sum(1 for c in real if not real[c]), len(off),
                 sum(f[1] for f in files.values()) / 1048576, str([files[c][2] for c in (1, 2, 114)])))
        print("SIZES %d %s" % (rid, json.dumps([round(real.get(c, 0) / 1024) for c in range(1, 115)], separators=(",", ":"))))
    sys.exit(0)

# Quran.com's words of each verse, as indexes into our words (from the printed-page layout)
SEQ = {}
lay = os.path.join(WEB, "mushaf", "layout.json")
if os.path.isfile(lay):
    for page in json.load(open(lay, encoding="utf-8"))["pages"]:
        for line in page:
            if isinstance(line, list):
                for g, s, a, wi in line:
                    if wi >= 0: SEQ.setdefault((s, a), []).append(wi)
    wmap = {"%d:%d" % k: v for k, v in sorted(SEQ.items()) if v != list(range(len(OUR[k])))}
    lost = [k for k in OUR if k not in SEQ]
    print("WMAP verses split differently: %d, verses the layout lacks: %d" % (len(wmap), len(lost)))
    print("WMAP " + json.dumps(wmap, separators=(",", ":")))
else:
    print("WMAP no layout here: taking Quran.com's split to be the app's in every verse")
NQ = lambda k: len(SEQ[k]) if k in SEQ else len(OUR[k])

def chapter(job):
    rid, c = job
    try:
        data, _ = get("https://api.qurancdn.com/api/qdc/audio/reciters/%d/audio_files?chapter=%d&segments=true" % (rid, c))
        f = json.loads(data)["audio_files"][0]
        return rid, c, f, http_size(f["audio_url"]), None
    except Exception as e:
        return rid, c, None, 0, str(e)[:120]

jobs = [(r, c) for r in RECITERS if not ONLY_R or r in ONLY_R for c in range(1, 115) if not ONLY_C or c in ONLY_C]
with ThreadPoolExecutor(6) as ex:
    results = list(ex.map(chapter, jobs))

keys = None
for rid, name in RECITERS.items():
    rs = [x for x in results if x[0] == rid]
    if not rs: continue
    st = dict(verses=0, words=0, missing=0, short=0, odd=0, back=0)
    beyond, outside, missx, noverse, errors, lead, gap, tail, sizes, urls, dur = [], [], [], [], [], [], [], [], {}, {}, {}
    for _, c, f, size, err in rs:
        if err: errors.append("%d: %s" % (c, err)); continue
        if keys is None: keys = sorted(k for k in f if k != "verse_timings")
        sizes[c] = size; urls[c] = f.get("audio_url")
        vt = f.get("verse_timings") or []
        have = set()
        for v in vt:
            s, a = map(int, v["verse_key"].split(":")); k = (s, a)
            if k not in OUR: noverse.append(v["verse_key"]); continue
            have.add(a); nq = NQ(k); t0, t1 = v["timestamp_from"], v["timestamp_to"]
            dur[c] = max(dur.get(c, 0), t1)
            seen = {}; last = None; prev_end = None
            for sg in v.get("segments") or []:
                if len(sg) < 3: st["short"] += 1; continue
                n, x, y = int(sg[0]), sg[1], sg[2]
                if n < 1 or n > nq:
                    if len(beyond) < 12: beyond.append("%d:%d word %d of %d" % (s, a, n, nq))
                    st["beyondn"] = st.get("beyondn", 0) + 1; continue
                if x < t0 - 80 or y > t1 + 80 or y <= x:
                    if len(outside) < 12: outside.append("%d:%d word %d %s-%s verse %s-%s" % (s, a, n, x, y, t0, t1))
                    st["outsiden"] = st.get("outsiden", 0) + 1
                if y - x < 60 or y - x > 9000: st["odd"] += 1
                if last is not None and n < last: st["back"] += 1
                if prev_end is not None and last is not None and n == last + 1: gap.append(x - prev_end)
                last = n; prev_end = y
                if n not in seen: seen[n] = (x, y)
            st["verses"] += 1; st["words"] += nq; st["missing"] += nq - len(seen)
            if nq - len(seen) and len(missx) < 10: missx.append("%d:%d %s" % (s, a, sorted(set(range(1, nq + 1)) - set(seen))[:8]))
            if 1 in seen: lead.append(seen[1][0] - t0)
            if nq in seen: tail.append(t1 - seen[nq][1])
        if len(have) != VERSES[c]: noverse.append("surah %d has %d of %d verses" % (c, len(have), VERSES[c]))
    total = sum(sizes.values())
    q = lambda xs, p: (sorted(xs)[min(len(xs) - 1, int(len(xs) * p))] if xs else None)
    print("R %-3d %-16s surahs %d | verses %d | words %d | no timing %d (%.2f%%) | past the last word %d | outside the verse %d | odd length %d | repeats %d | %.1f MB in all, %.1f hours | errors %d"
          % (rid, name, len(sizes), st["verses"], st["words"], st["missing"], 100.0 * st["missing"] / max(1, st["words"]),
             st.get("beyondn", 0), st.get("outsiden", 0), st["odd"], st["back"], total / 1048576, sum(dur.values()) / 3.6e6, len(errors)))
    print("  first word after the verse's start: median %s ms, 90%% %s | between words: median %s, 90%% %s, max %s | verse end after the last word: median %s, 90%% %s"
          % (q(lead, .5), q(lead, .9), q(gap, .5), q(gap, .9), max(gap) if gap else None, q(tail, .5), q(tail, .9)))
    for label, xs in (("past the last word", beyond), ("outside the verse", outside), ("no timing", missx), ("verses", noverse[:10]), ("errors", errors[:6])):
        if xs: print("  %s: %s" % (label, "; ".join(map(str, xs))))
    print("  urls: %s | %s | %s" % (urls.get(1), urls.get(2), urls.get(114)))
    print("SIZES %d %s" % (rid, json.dumps([round(sizes.get(c, 0) / 1024) for c in range(1, 115)], separators=(",", ":"))))
print("file fields:", keys)
sys.exit(0)
