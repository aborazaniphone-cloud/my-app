#!/usr/bin/env python3
"""Where a piece of text is on the emulator's screen: prints «x y» (its middle) from a uiautomator dump, for `adb shell input tap`.
  tap.py <ui.xml> <text it starts with or holds | =the whole text | class:android.widget.EditText> [which one, from 0]"""
import re, sys
import xml.etree.ElementTree as ET

want, k = sys.argv[2], int(sys.argv[3]) if len(sys.argv) > 3 else 0
hits = []
for n in ET.parse(sys.argv[1]).iter('node'):
    t = n.get('text') or ''
    if (n.get('class') == want[6:]) if want.startswith('class:') else (t.strip() == want[1:]) if want.startswith('=') else (t.startswith(want) or want in t):
        m = re.match(r'\[(\d+),(\d+)\]\[(\d+),(\d+)\]', n.get('bounds') or '')
        if m:
            x1, y1, x2, y2 = map(int, m.groups())
            hits.append(((x1 + x2) // 2, (y1 + y2) // 2))
if k < len(hits):
    print(hits[k][0], hits[k][1])
