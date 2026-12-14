#!/usr/bin/env python3
"""The stand-in pages as the app (or a test) gets them: every pages/*.html, and each pages/*.src.html with its library put inside
(the emulator has no server behind the pages: a page must carry all it needs).
  pages.py <folder to write into>"""
import json, os, sys

here = os.path.join(os.path.dirname(os.path.abspath(__file__)), 'pages')
out = sys.argv[1]
os.makedirs(out, exist_ok=True)
lib = lambda n: open(os.path.join(here, 'lib', n), encoding='utf-8').read()
for n in sorted(os.listdir(here)):
    if not n.endswith('.html'):
        continue
    s = open(os.path.join(here, n), encoding='utf-8').read()
    if n.endswith('.src.html'):
        s = s.replace('/*FLATPICKR*/', lib('flatpickr.min.js').replace('</script', '<\\/script') + '\n' + lib('flatpickr.ar.js'))
        s = s.replace("'/*FLATPICKRCSS*/'", json.dumps(lib('flatpickr.min.css')).replace('</', '<\\/'))
        n = n[:-9] + '.html'
    open(os.path.join(out, n), 'w', encoding='utf-8').write(s)
    print(n, len(s))
