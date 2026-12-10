#!/usr/bin/env python3
"""Build the printed-mushaf layout (Madinah mushaf, 604 pages, QPC V2 glyphs) from the Quran.com API.

Output: tasmee/src/main/assets/web/mushaf/layout.json
  {"v":1, "pages":[ page1, page2, ... ]}
  page  = [line, ...] (15 lines normally)
  line  = "h<surah>"  surah title line
        | "b"         basmala line
        | ""          empty line
        | [[glyph, surah, ayah, wi], ...]   wi = 0-based word index in OUR text (quran.json), -1 = verse-end
                                            marker, -2 = other mark
Word indexes are mapped onto our KFGQPC text by letter position, so a word that the two sources split
differently still lands on the right word.
"""
import json, os, re, sys, time, urllib.request

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
WEB = os.path.join(ROOT, "src", "main", "assets", "web")
OUT = os.path.join(WEB, "mushaf", "layout.json")
API = "https://api.quran.com/api/v4/verses/by_page/{p}?words=true&word_fields=code_v2,text_uthmani,line_number,location&per_page=50&page={k}"

Q = json.load(open(os.path.join(WEB, "quran.json"), encoding="utf-8"))
OUR = {(r[0], r[1]): [w for w in r[4].split(" ") if w] for r in Q["a"]}  # as the app splits (a no-break space keeps ۞ on its word)

ALEF = dict.fromkeys(map(ord, "أإآٱٲٳ"), "ا")
def norm(t):
    t = t.translate(ALEF)
    return "".join(ch for ch in t if "ء" <= ch <= "ي" and ch != "ـ")

def get(url):
    for i in range(6):
        try:
            req = urllib.request.Request(url, headers={"User-Agent": "tasmee-build", "Accept": "application/json"})
            with urllib.request.urlopen(req, timeout=40) as r:
                return json.load(r)
        except Exception as e:
            print("retry", url, e, file=sys.stderr)
            time.sleep(2 + 3 * i)
    raise SystemExit("failed: " + url)

def verse_map(key, qwords):
    """index of each Quran.com word (char_type word) → our word index"""
    ours = OUR.get(key)
    if ours is None:
        return None
    if len(ours) == len(qwords):
        return list(range(len(ours)))
    q = [norm(w) for w in qwords]; o = [norm(w) for w in ours]
    LQ = sum(map(len, q)) or 1; LO = sum(map(len, o)) or 1
    os_ = []; acc = 0
    for w in o: os_.append(acc); acc += len(w)
    out = []; acc = 0
    for w in q:
        pos = (acc + 0.5) * LO / LQ
        i = max(k for k in range(len(o)) if os_[k] <= pos) if pos >= 0 else 0
        out.append(i); acc += len(w)
    return out

def main():
    PL = {}; mism = []; words = 0; covered = set(); seen = set()
    for p in range(1, 605):
        verses = []; k = 1
        while True:
            d = get(API.format(p=p, k=k))
            verses += d["verses"]
            nxt = (d.get("pagination") or {}).get("next_page")
            if not nxt: break
            k = nxt
        for v in verses:
            s, a = map(int, v["verse_key"].split(":"))
            if (s, a) in seen: continue          # a verse that runs over two pages may come twice
            seen.add((s, a))
            ws = v["words"]
            qw = [w for w in ws if w.get("char_type_name") == "word"]
            m = verse_map((s, a), [w.get("text_uthmani") or w.get("text") or "" for w in qw])
            if m is None:
                raise SystemExit("unknown verse %d:%d" % (s, a))
            if len(qw) != len(OUR[(s, a)]):
                mism.append("%d:%d %d→%d" % (s, a, len(qw), len(OUR[(s, a)])))
            qi = 0
            for w in ws:
                t = w.get("char_type_name"); g = w.get("code_v2") or ""
                pg = int(w.get("page_number") or p); ln = int(w["line_number"])
                if t == "word":
                    wi = m[qi]; qi += 1; covered.add((s, a, wi)); words += 1
                elif t == "end":
                    wi = -1
                else:
                    wi = -2
                PL.setdefault(pg, {}).setdefault(ln, []).append([g, s, a, wi])
    pages = []
    for p in range(1, 605):
        lines = PL.get(p, {})
        n = 15 if p > 2 else max(lines)
        pages.append([lines.get(i) for i in range(1, n + 1)])
    # empty lines: surah title / basmala above a surah's first verse (on this page or the next)
    for pi, page in enumerate(pages):
        for li in range(len(page)):
            if page[li] is not None: continue
            nxt = None; gap = 0
            for lj in range(li + 1, len(page)):
                if page[lj]: nxt = page[lj][0]; gap = lj - li; break
            else:
                if pi + 1 < len(pages):
                    for lj, l in enumerate(pages[pi + 1]):
                        if l and not isinstance(l, str): nxt = l[0]; gap = (len(page) - li) + lj; break
            page[li] = ""
            if nxt and nxt[2] == 1:
                s = nxt[1]
                if s in (1, 9): page[li] = "h%d" % s if gap == 1 else ""
                else: page[li] = "b" if gap == 1 else ("h%d" % s if gap == 2 else "")
    missing = sum(1 for (s, a), ws in OUR.items() for wi in range(len(ws)) if (s, a, wi) not in covered)
    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    with open(OUT, "w", encoding="utf-8") as f:
        json.dump({"v": 1, "pages": pages}, f, ensure_ascii=False, separators=(",", ":"))
    heads = sum(1 for pg in pages for l in pg if isinstance(l, str) and l.startswith("h"))
    print("pages", len(pages), "glyph words", words, "surah titles", heads,
          "our words without a glyph", missing, "verses split differently", len(mism))
    print("examples", mism[:12])
    print("page 1", json.dumps(pages[0][:3], ensure_ascii=True)[:300])
    print("page 2 lines", [l if isinstance(l, str) else len(l) for l in pages[1]])
    if heads != 114 or len(mism) > 60:
        raise SystemExit("layout check failed")

main()
