#!/usr/bin/env python3
"""Tasmee: the app's 240 quarter-hizb starts (RUB in index.html) against the ۞ signs in the app's King Fahd Complex
text and against Quran.com's rub_el_hizb numbers.
Exits 1 on any difference."""
import json, os, re, sys, time, urllib.request

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
s = open(os.path.join(ROOT, "src", "main", "assets", "web", "index.html"), encoding="utf-8").read()
RUB = json.loads(re.search(r"const RUB=(\[\[.*?\]\]);", s).group(1))
bad = []
# the King Fahd Complex text in the app marks every quarter that does not open a surah with ۞
Q = json.load(open(os.path.join(ROOT, "src", "main", "assets", "web", "quran.json"), encoding="utf-8"))
marks = {(r[0], r[1]) for r in Q["a"] if "\u06de" in r[4]}
rs = {tuple(x) for x in RUB}
for k in sorted(marks - rs): bad.append("%d:%d has ۞ but starts no quarter" % k)
for k in sorted(rs - marks):
    if k[1] != 1: bad.append("quarter at %d:%d has no ۞" % k)
for n in range(1, 241):
    for i in range(4):
        try:
            with urllib.request.urlopen(urllib.request.Request(
                    "https://api.quran.com/api/v4/verses/by_rub_el_hizb/%d?per_page=1&words=false" % n,
                    headers={"User-Agent": "tasmee-check"}), timeout=30) as r:
                k = json.load(r)["verses"][0]["verse_key"]
            break
        except Exception:
            time.sleep(2 + 3 * i)
    else:
        sys.exit("Quran.com unreachable at quarter %d" % n)
    want = "%d:%d" % tuple(RUB[n - 1])
    if k != want: bad.append("quarter %d: app %s, Quran.com %s" % (n, want, k))
print("quarters checked: 240, different: %d" % len(bad))
for b in bad: print("  " + b)
sys.exit(1 if bad else 0)
