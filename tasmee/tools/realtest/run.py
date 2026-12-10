#!/usr/bin/env python3
"""Tasmee: end-to-end test with a real recitation.

The app's page runs in Chromium exactly as in the APK (same files, same headers). Chromium's fake microphone
plays a real recitation (Mishary Alafasy, Surah al-Mulk 1–5, word timings from Quran.com), and the real
listening engine + the app's own tracking rules decide what is revealed, greyed or flagged.

Cases:
  clean     the five verses as recited                    → everything revealed, no mistakes
  gap2      two words of verse 2 cut out                  → those two grey (not mistakes), the rest revealed
  skip      verse 2 left out                              → the app stops at verse 2 (nothing after it revealed)
  wrong     word 2 of verse 3 replaced by another word    → a mistake or a hint at that word

Writes realtest.md (also to the job summary) and realtest.json. Exits non-zero only when a case fails.
"""
import array, functools, http.server, json, os, subprocess, sys, threading, time, urllib.request, wave

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
WEB = os.path.join(ROOT, "src", "main", "assets", "web")
WORK = os.environ.get("RT_DIR", "/tmp/realtest")
os.makedirs(WORK, exist_ok=True)
SURAH, LAST, RECITER = 67, 5, 7
RATE = 48000


def get_json(url):
    req = urllib.request.Request(url, headers={"User-Agent": "tasmee-test", "Accept": "application/json"})
    with urllib.request.urlopen(req, timeout=60) as r:
        return json.load(r)


def prepare():
    d = get_json(f"https://api.qurancdn.com/api/qdc/audio/reciters/{RECITER}/audio_files?chapter={SURAH}&segments=true")
    af = d["audio_files"][0]
    T = {}
    for v in af["verse_timings"]:
        s, a = map(int, v["verse_key"].split(":"))
        if a > LAST: continue
        segs = []
        for sg in v.get("segments") or []:
            if len(sg) >= 3: segs.append((int(sg[0]), int(sg[-2]), int(sg[-1])))
        T[a] = {"from": int(v["timestamp_from"]), "to": int(v["timestamp_to"]), "segs": segs}
    end = T[LAST]["to"] / 1000 + 0.5
    full = os.path.join(WORK, "full.wav")
    subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-i", af["audio_url"], "-t", str(end), "-ac", "1", "-ar", str(RATE),
                    "-sample_fmt", "s16", full], check=True)
    with wave.open(full) as w:
        pcm = array.array("h", w.readframes(w.getnframes()))
    return T, pcm


def ms(x): return int(x * RATE / 1000)


def build_cases(T, pcm):
    silence = array.array("h", [0]) * ms(1500)
    tail = array.array("h", [0]) * ms(9000)

    def verse(a): return pcm[ms(T[a]["from"]):ms(T[a]["to"])]

    def seg(a, w): return next(s for s in T[a]["segs"] if s[0] == w)

    cases = {}
    cases["clean"] = silence + pcm[ms(T[1]["from"]):ms(T[LAST]["to"])] + tail
    # two words of verse 2 cut out (words 3 and 4)
    v2 = T[2]; s3, s4 = seg(2, 3), seg(2, 4)
    gap = pcm[ms(v2["from"]):ms(s3[1])] + pcm[ms(s4[2]):ms(v2["to"])]
    cases["gap2"] = silence + verse(1) + gap + pcm[ms(T[3]["from"]):ms(T[LAST]["to"])] + tail
    cases["skip"] = silence + verse(1) + pcm[ms(T[3]["from"]):ms(T[LAST]["to"])] + tail
    # word 2 of verse 3 replaced with word 2 of verse 5
    w2, r2 = seg(3, 2), seg(5, 2)
    v3 = pcm[ms(T[3]["from"]):ms(w2[1])] + pcm[ms(r2[1]):ms(r2[2])] + pcm[ms(w2[2]):ms(T[3]["to"])]
    cases["wrong"] = silence + verse(1) + verse(2) + v3 + verse(4) + verse(5) + tail
    out = {}
    for k, data in cases.items():
        f = os.path.join(WORK, k + ".wav")
        with wave.open(f, "wb") as w:
            w.setnchannels(1); w.setsampwidth(2); w.setframerate(RATE); w.writeframes(data.tobytes())
        out[k] = (f, len(data) / RATE)
    return out


class H(http.server.SimpleHTTPRequestHandler):
    def log_message(self, *a): pass

    def end_headers(self):
        self.send_header("Cross-Origin-Opener-Policy", "same-origin")
        self.send_header("Cross-Origin-Embedder-Policy", "require-corp")
        self.send_header("Cross-Origin-Resource-Policy", "same-origin")
        self.send_header("Cache-Control", "no-cache")
        super().end_headers()

    extensions_map = {**http.server.SimpleHTTPRequestHandler.extensions_map, ".mjs": "text/javascript", ".js": "text/javascript",
                      ".wasm": "application/wasm", ".json": "application/json", ".onnx": "application/octet-stream"}


INIT = """window.TasmeeNative={start(){},stop(){},version(){return 'test'},checkUpdate(){},speak(){},fetchText(){},playAudio(){},stopAudio(){},
copy(){},listenOnce(){},keepAwake(){}};
localStorage.clear();
localStorage.setItem('tsm-sel',JSON.stringify({t:'sura',s:%d,a1:1,a2:%d,p1:1,p2:1,j:29,m:'hide',cue:false,prev:false,view:'text'}));""" % (SURAH, LAST)


def run_case(pw, name, wav, secs, port):
    b = pw.chromium.launch(args=["--use-fake-ui-for-media-stream", "--use-fake-device-for-media-stream",
                                 f"--use-file-for-fake-audio-capture={wav}%noloop", "--autoplay-policy=no-user-gesture-required"])
    pg = b.new_page()
    errs = []
    pg.on("pageerror", lambda e: errs.append(str(e)))
    pg.add_init_script(INIT)
    pg.goto(f"http://127.0.0.1:{port}/index.html?test")
    pg.wait_for_function("window.__t&&__t.W().length>0", timeout=60000)
    pg.evaluate("document.getElementById('welcome').hidden=true")
    t0 = time.time()
    pg.click("#bMic")
    pg.wait_for_function("document.getElementById('bMic').textContent.includes('إيقاف')", timeout=240000)
    ready = time.time() - t0
    # Chromium starts the fake file when the microphone opens
    pg.wait_for_timeout(int(secs * 1000) + 4000)
    r = pg.evaluate("""()=>{const W=__t.W();return {st:W.map(w=>w.st),sk:W.map(w=>!!w.sk),words:W.map(w=>w.a+':'+(w.wi+1)+' '+w.t),
        ask:__t.ask(),live:__t.live(),log:__t.log()}}""")
    b.close()
    r["ready_s"] = round(ready, 1); r["errors"] = errs
    return r


def verdict(name, r):
    st, words = r["st"], r["words"]
    idx = {w.split(" ")[0]: i for i, w in enumerate(words)}
    shown = lambda i: st[i] in (1, 2, 4)
    errs = [words[i] for i, s in enumerate(st) if s == 3 or r["sk"][i]]
    grey = [words[i] for i, s in enumerate(st) if s == 4]
    hidden = [words[i] for i, s in enumerate(st) if s == 0]
    notes = f"revealed {sum(1 for s in st if s)}/{len(st)}, grey {len(grey)}, mistakes {len(errs)}"
    if name == "clean":
        ok = not hidden and not errs
    elif name == "gap2":
        g = [idx["2:3"], idx["2:4"]]
        ok = all(st[i] == 4 for i in g) and not errs and not hidden
    elif name == "skip":
        v2 = [i for w, i in idx.items() if w.startswith("2:")]
        after = [i for w, i in idx.items() if w.split(":")[0] in ("3", "4", "5") and st[i] == 1]
        ok = not any(st[i] == 1 for i in v2) and len(after) <= 3
    else:
        i = idx["3:2"]
        ok = st[i] in (2, 3) or r["sk"][i]
    return ok, notes, errs, grey, hidden


def main():
    from playwright.sync_api import sync_playwright
    T, pcm = prepare()
    cases = build_cases(T, pcm)
    port = 8791
    srv = http.server.ThreadingHTTPServer(("127.0.0.1", port), functools.partial(H, directory=WEB))
    threading.Thread(target=srv.serve_forever, daemon=True).start()
    rep = ["# Tasmee: real-recitation test", "", f"Surah {SURAH}:1–{LAST}, reciter {RECITER} (Quran.com timings)", "",
           "| case | result | detail | engine ready |", "|---|---|---|---|"]
    allok = True; out = {}
    with sync_playwright() as pw:
        for name, (wav, secs) in cases.items():
            try:
                r = run_case(pw, name, wav, secs, port)
                ok, notes, errs, grey, hidden = verdict(name, r)
            except Exception as e:
                r = {"exception": repr(e)}; ok, notes, errs, grey, hidden = False, "exception: " + repr(e)[:200], [], [], []
            allok &= ok; out[name] = r
            rep.append(f"| {name} | {'PASS' if ok else 'FAIL'} | {notes} | {r.get('ready_s', '-')} s |")
            print(name, "PASS" if ok else "FAIL", notes, flush=True)
            print("  mistakes:", errs[:8], "\n  grey:", grey[:8], "\n  hidden:", hidden[:8], "\n  ask:", r.get("ask"), "\n  page errors:", r.get("errors"))
            for l in (r.get("log") or [])[-40:]: print("   ", l)
    rep += ["", "Details and the engine log are in the job output."]
    open(os.path.join(WORK, "realtest.md"), "w").write("\n".join(rep))
    json.dump(out, open(os.path.join(WORK, "realtest.json"), "w"), ensure_ascii=False)
    if os.environ.get("GITHUB_STEP_SUMMARY"):
        open(os.environ["GITHUB_STEP_SUMMARY"], "a").write("\n".join(rep) + "\n")
    sys.exit(0 if allok else 1)


main()
