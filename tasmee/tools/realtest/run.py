#!/usr/bin/env python3
"""Tasmee: end-to-end test with real recitations.

The app's page runs in Chromium exactly as in the APK (same files, same headers). Chromium's fake microphone
plays a real recitation (Mishary Alafasy, word timings from Quran.com), and the real listening engine with the
app's own tracking rules decides what is revealed, greyed or flagged.

A chosen passage (the reading view's microphone):
  clean        the five verses as recited                  → everything revealed, no mistakes
  gap2         two words of verse 2 cut out                → those two grey (not mistakes), the rest revealed
  skip         verse 2 left out                            → the app stops at verse 2 (nothing after it revealed)
  wrong        word 2 of verse 3 replaced by another word  → a mistake or a hint at that word

«اقرأ من أي موضع» (the home screen's button; the app is on another passage when it starts):
  any-mid      67:3–5, starting in the middle of the surah → page 562 opens, the take starts at 67:3, all revealed
  any-wrong    67:1–5 with a wrong word                    → the mistake is flagged, and the reader's own voice is kept for it
  any-next     67:28–30 then surah 68 with its basmala     → reading goes on into the next surah
  any-turn     67:11–14, the engine warmed up beforehand   → listening starts at once; the next page (563) is added before the reader reaches it
  any-move     67:1–3, a pause, then 36:1–6                → the app follows to Yasin; the first part is saved as its own session
  any-similar  surah 61 from its start (61:1 = 59:1)       → the app says the opening is shared, then opens surah 61

The reciter answers a mistake (the reciter's surah file «on the phone», played as the APK would, timed here):
  qari-wrong   67:3 with word 2 wrong, a pause while the reciter reads «the word before and the word», then the
               reader repeats from that word and goes on     → that word red, the reciter heard once with the right
               range, no first-letter alert, 67:3–5 revealed after it

Screenshots (printed pages with their real fonts, and the screens during a take) are printed in the log as base64
JPEG lines «IMG name i/n data», because that is the only output this project's development setup can read back.
Writes realtest.md (also to the job summary) and realtest.json. Exits non-zero when a case fails.
"""
import array, tempfile, wave, base64, functools, http.server, json, os, subprocess, sys, threading, time, urllib.request, wave

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))
WEB = os.path.join(ROOT, "src", "main", "assets", "web")
WORK = os.environ.get("RT_DIR", "/tmp/realtest")
os.makedirs(WORK, exist_ok=True)
ONLY = [x for x in os.environ.get("RT_ONLY", "").split(",") if x]
SHOTS = os.environ.get("RT_SHOTS", "1") != "0"
RECITER, RATE, PORT = 7, 48000, 8791
Q = json.load(open(os.path.join(WEB, "quran.json"), encoding="utf-8"))
PAGE = {(r[0], r[1]): r[2] for r in Q["a"]}
HAS_LAYOUT = os.path.isfile(os.path.join(WEB, "mushaf", "layout.json"))


def get_json(url):
    req = urllib.request.Request(url, headers={"User-Agent": "tasmee-test", "Accept": "application/json"})
    with urllib.request.urlopen(req, timeout=60) as r:
        return json.load(r)


class Chapter:
    """One surah as recited: its samples and the timing of every verse and word."""

    def __init__(self, s):
        d = get_json(f"https://api.qurancdn.com/api/qdc/audio/reciters/{RECITER}/audio_files?chapter={s}&segments=true")
        self.raw = d
        af = d["audio_files"][0]
        self.t = {}
        for v in af["verse_timings"]:
            a = int(v["verse_key"].split(":")[1])
            segs = [(int(g[0]), int(g[-2]), int(g[-1])) for g in v.get("segments") or [] if len(g) >= 3]
            self.t[a] = {"from": int(v["timestamp_from"]), "to": int(v["timestamp_to"]), "segs": segs}
        wav = os.path.join(WORK, f"ch{s}.wav")
        subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-i", af["audio_url"], "-ac", "1", "-ar", str(RATE), "-sample_fmt", "s16", wav], check=True)
        with wave.open(wav) as w:
            self.pcm = array.array("h", w.readframes(w.getnframes()))
        os.remove(wav)

    def cut(self, a, b): return self.pcm[ms(a):ms(b)]
    def verses(self, a, b): return self.cut(self.t[a]["from"], self.t[b]["to"])
    def seg(self, a, w): return next(s for s in self.t[a]["segs"] if s[0] == w)


def ms(x): return int(x * RATE / 1000)
def sil(m): return array.array("h", [0]) * ms(m)


def faster(pcm, f):
    """the same recitation f times faster, its pitch kept (ffmpeg atempo): as a reader reviewing quickly"""
    d = tempfile.mkdtemp()
    a, b = os.path.join(d, "a.wav"), os.path.join(d, "b.raw")
    with wave.open(a, "wb") as w:
        w.setnchannels(1); w.setsampwidth(2); w.setframerate(RATE); w.writeframes(pcm.tobytes())
    subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-i", a, "-filter:a", "atempo=%.2f" % f, "-f", "s16le", "-ac", "1", "-ar", str(RATE), b], check=True)
    out = array.array("h"); out.frombytes(open(b, "rb").read())
    return out


CH = {}
def ch(s):
    if s not in CH: CH[s] = Chapter(s)
    return CH[s]


def build_cases():
    S, TAIL = sil(1500), sil(9000)
    c = {}
    def passage_cases():
        k = ch(67)
        c["clean"] = S + k.verses(1, 5) + TAIL
        s3, s4 = k.seg(2, 3), k.seg(2, 4)
        c["gap2"] = S + k.verses(1, 1) + k.cut(k.t[2]["from"], s3[1]) + k.cut(s4[2], k.t[2]["to"]) + k.verses(3, 5) + TAIL
        c["skip"] = S + k.verses(1, 1) + k.verses(3, 5) + TAIL
        c["wrong"] = S + k.verses(1, 2) + wrong_v3(k) + k.verses(4, 5) + TAIL
    def wrong_v3(k):
        w2, r2 = k.seg(3, 2), k.seg(5, 2)  # word 2 of verse 3 replaced with word 2 of verse 5
        return k.cut(k.t[3]["from"], w2[1]) + k.cut(r2[1], r2[2]) + k.cut(w2[2], k.t[3]["to"])
    want = lambda n: not ONLY or n in ONLY
    if any(want(n) for n in ("clean", "gap2", "skip", "wrong")): passage_cases()
    # fast review: 67:1–5 at 1.4× and 1.7×, the app learning the pace by itself; and 1.7× forced careful, to compare
    for n, f in (("fast-14", 1.4), ("fast-17", 1.7), ("fast-17-strict", 1.7)):
        if want(n): c[n] = S + faster(ch(67).verses(1, 5), f) + TAIL
    if want("any-mid"): c["any-mid"] = S + ch(67).verses(3, 5) + TAIL
    if want("any-wrong"): c["any-wrong"] = S + ch(67).verses(1, 2) + wrong_v3(ch(67)) + ch(67).verses(4, 5) + TAIL
    if want("any-next"): c["any-next"] = S + ch(67).verses(28, 30) + sil(700) + ch(68).cut(0, ch(68).t[4]["to"]) + TAIL
    if want("any-turn"): c["any-turn"] = S + ch(67).verses(11, 14) + TAIL
    if want("any-move"): c["any-move"] = S + ch(67).verses(1, 3) + sil(1800) + ch(36).verses(1, 6) + TAIL
    if want("any-similar"): c["any-similar"] = S + ch(61).cut(0, ch(61).t[4]["to"]) + TAIL
    if want("qari-wrong"):
        k = ch(67); w2, w3, r2 = k.seg(3, 2), k.seg(3, 3), k.seg(5, 2)
        c["qari-wrong"] = (S + k.verses(1, 2) + k.cut(k.t[3]["from"], w2[1]) + k.cut(r2[1], r2[2]) + k.cut(w2[2], w3[2])
                           + sil(4500) + k.cut(w2[1], k.t[3]["to"]) + k.verses(4, 5) + TAIL)
    out = {}
    for k, data in c.items():
        if not want(k): continue
        f = os.path.join(WORK, k + ".wav")
        with wave.open(f, "wb") as w:
            w.setnchannels(1); w.setsampwidth(2); w.setframerate(RATE); w.writeframes(data.tobytes())
        out[k] = (f, len(data) / RATE)
    return out


class H(http.server.SimpleHTTPRequestHandler):
    def log_message(self, *a): pass

    def do_GET(self):
        # the printed-mushaf page fonts, as the APK serves them: fetched once from their source and kept
        if self.path.startswith("/qpc/p") and self.path.endswith(".woff2"):
            n = self.path[6:-6]
            f = os.path.join(WORK, f"qpc-p{n}.woff2")
            try:
                if not os.path.isfile(f):
                    req = urllib.request.Request(f"https://verses.quran.foundation/fonts/quran/hafs/v2/woff2/p{int(n)}.woff2", headers={"User-Agent": "tasmee-test"})
                    with urllib.request.urlopen(req, timeout=40) as r: data = r.read()
                    open(f, "wb").write(data)
                data = open(f, "rb").read()
                self.send_response(200); self.send_header("Content-Type", "font/woff2"); self.send_header("Content-Length", str(len(data))); self.end_headers(); self.wfile.write(data)
            except Exception as e:
                self.send_error(404, str(e))
            return
        super().do_GET()

    def end_headers(self):
        self.send_header("Cross-Origin-Opener-Policy", "same-origin")
        self.send_header("Cross-Origin-Embedder-Policy", "require-corp")
        self.send_header("Cross-Origin-Resource-Policy", "same-origin")
        self.send_header("Cache-Control", "no-cache")
        super().end_headers()

    extensions_map = {**http.server.SimpleHTTPRequestHandler.extensions_map, ".mjs": "text/javascript", ".js": "text/javascript",
                      ".wasm": "application/wasm", ".json": "application/json", ".onnx": "application/octet-stream", ".woff2": "font/woff2"}


# the reciter's side as the APK has it once the surah is on the phone: real word timings, playback timed to the range
QARI = """window.__plays=[];TasmeeNative.audioSaved=()=>true;TasmeeNative.audioDownload=()=>{};
TasmeeNative.fetchText=(url,id)=>{const m=url.match(/chapter=(\\d+)/),j=m&&window.__TIM&&__TIM[m[1]];setTimeout(()=>__fetched(id,!!j,j?JSON.stringify(j):'no'),5)};
TasmeeNative.playAudio=(u,f,t,id)=>{__plays.push([u,f,t,Math.round(performance.now())]);setTimeout(()=>__audio(id,'start','at 0'),60);setTimeout(()=>__audio(id,'end'),60+t-f)};"""


def init_script(sel, extra="", after=""):
    return extra + """window.__nat=[];window.TasmeeNative={start(){},stop(){},version(){return 'test'},checkUpdate(){},speak(t){__nat.push('speak '+t)},fetchText(){},playAudio(){},stopAudio(){},
copy(){},listenOnce(){},keepAwake(){},share(){},audioSaved(){return false},audioDownload(){},qpcCount(){return 0},qpcAll(){},bars(){}};
localStorage.clear();localStorage.setItem('tsm-sel',JSON.stringify(%s));""" % json.dumps(sel) + ("localStorage.setItem('tsm-voice','1');" if extra == "" and sel.get("warm") else "") + after


def emit_image(name, data):
    b = base64.b64encode(data).decode(); n = (len(b) + 2999) // 3000
    for i in range(n): print(f"IMG {name} {i + 1}/{n} {b[i * 3000:(i + 1) * 3000]}")
    sys.stdout.flush()


def shot(pg, name, **kw):
    if SHOTS:
        try: emit_image(name, pg.screenshot(type="jpeg", quality=62, **kw))
        except Exception as e: print("shot failed", name, e)


def run_case(pw, name, wav, secs):
    anymode = name.startswith("any-")
    mushaf = HAS_LAYOUT and name in ("any-mid", "any-turn", "clean")
    sel = {"t": "sura", "s": 1 if anymode else 67, "a1": 1, "a2": 7 if anymode else 5, "p1": 1, "p2": 1, "j": 29, "m": "hide", "cue": False, "prev": False, "view": "mushaf" if mushaf else "text"}
    warm = name == "any-turn"  # as on a phone that has used the voice before: the engine is made ready in the background
    if warm: sel["warm"] = 1
    after = ""
    if name.startswith("fast"):
        after += "localStorage.setItem('tsm-learn',JSON.stringify({mode:'%s'}));" % ("tartil" if name.endswith("strict") else "auto")
    if name.startswith("qari"):
        sel["rec"] = RECITER; sel["err"] = "qari"
        after = "window.__TIM={67:%s};" % json.dumps(ch(67).raw) + QARI
    b = pw.chromium.launch(args=["--use-fake-ui-for-media-stream", "--use-fake-device-for-media-stream",
                                 f"--use-file-for-fake-audio-capture={wav}%noloop", "--autoplay-policy=no-user-gesture-required"])
    ctx = b.new_context(viewport={"width": 390, "height": 844}, device_scale_factor=2, timezone_id="Asia/Riyadh", locale="ar-SA")
    pg = ctx.new_page()
    errs = []
    pg.on("pageerror", lambda e: errs.append(str(e)))
    pg.add_init_script(init_script(sel, after=after))
    pg.goto(f"http://127.0.0.1:{PORT}/index.html?test")
    pg.wait_for_function("window.__t&&!document.getElementById('hRows').hidden", timeout=60000)
    if warm: pg.wait_for_function("__t.log().some(l=>l.includes('engine prewarmed'))", timeout=180000)
    t0 = time.time()
    if anymode:
        pg.click("#hMic")
        pg.wait_for_function("__t.any()==='seek'||__t.any()==='follow'", timeout=240000)
    else:
        pg.click("#hResume")
        pg.click("#bMic")
        pg.wait_for_function("document.getElementById('bMic').textContent.includes('إيقاف')", timeout=240000)
    ready = time.time() - t0
    # Chromium starts the fake file when the microphone opens
    if anymode and name == "any-mid":
        pg.wait_for_timeout(2600); shot(pg, "listening")           # the home screen while it listens
        try: pg.wait_for_function("document.body.dataset.seek==='found'", timeout=15000, polling=50); shot(pg, "found")
        except Exception: pass
        pg.wait_for_timeout(max(0, int(secs * 1000) + 4000 - int((time.time() - t0 - ready) * 1000)))
    else:
        pg.wait_for_timeout(int(secs * 1000) + 4000)
    if name in ("any-mid", "any-turn", "clean", "wrong"): shot(pg, name + "-end")
    r = pg.evaluate("""()=>{const W=__t.W();return {st:W.map(w=>w.st),sk:W.map(w=>!!w.sk),keys:W.map(w=>w.s+':'+w.a+':'+(w.wi+1)),words:W.map(w=>w.s+':'+w.a+':'+(w.wi+1)+' '+w.t),
        ask:__t.ask(),live:__t.live(),log:__t.log(),plays:window.__plays||[],nat:window.__nat||[],sel:__t.sel(),view:__t.view(),any:__t.any(),take:__t.take(),sub:document.getElementById('hSub').textContent,
        qpg:[...document.querySelectorAll('.qpg')].map(e=>e.dataset.p+(e.classList.contains('ok')?'':'?'))}}""")
    # stop: the summary of the take
    try:
        if r["view"] == "read" and pg.evaluate("document.getElementById('bMic').textContent.includes('إيقاف')"):
            pg.click("#bMic"); pg.wait_for_timeout(1500)
        r["summary"] = pg.evaluate("document.getElementById('sheet').hidden?'':document.getElementById('shB').textContent.replace(/\\s+/g,' ').slice(0,260)")
        r["clips"] = pg.evaluate("document.querySelectorAll('[data-clip]').length")
        if r["clips"]:
            # the kept voice must be real sound, not silence
            r["clip_ok"] = pg.evaluate("""()=>{const b=document.querySelector('[data-clip]');b.click();const on=b.classList.contains('on');b.click();return on}""")
        if name == "any-wrong": shot(pg, "summary")
    except Exception as e:
        r["summary"] = "error " + repr(e)[:120]; r["clips"] = 0
    r["sessions"] = pg.evaluate("JSON.parse(localStorage.getItem('tsm-sess')||'[]').map(x=>x.p+' | '+x.words+' words, '+x.err+' mistakes')")
    b.close()
    r["ready_s"] = round(ready, 1); r["errors"] = errs
    return r


def verdict(name, r):
    st, keys = r["st"], r["keys"]
    idx = {k: i for i, k in enumerate(keys)}
    errs = [r["words"][i] for i, s in enumerate(st) if s == 3 or r["sk"][i]]
    grey = [r["words"][i] for i, s in enumerate(st) if s == 4]
    hidden = [r["words"][i] for i, s in enumerate(st) if s == 0]
    notes = f"revealed {sum(1 for s in st if s)}/{len(st)}, grey {len(grey)}, mistakes {len(errs)}"
    of = lambda s, a: [i for k, i in idx.items() if k.startswith(f"{s}:{a}:")]
    read = lambda s, a: all(st[i] in (1, 4) for i in of(s, a)) and of(s, a) != []
    ok, why = True, []
    def need(cond, text):
        nonlocal ok
        if not cond: ok = False; why.append(text)
    if name == "clean":
        need(not hidden and not errs, "not all revealed cleanly")
    elif name.startswith("fast"):
        notes += ", " + ", ".join(x for x in r["log"] if "reading fast" in x or "let pass" in x)[:300]
        if not name.endswith("strict"):
            need(len(errs) <= 1 and len(hidden) <= 3, f"fast review: {len(errs)} mistakes, {len(hidden)} hidden")
    elif name == "gap2":
        need(all(st[idx[k]] == 4 for k in ("67:2:3", "67:2:4")) and not errs and not hidden, "the two cut words are not the only grey ones")
    elif name == "skip":
        after = [i for k, i in idx.items() if k.split(":")[1] in ("3", "4", "5") and st[i] == 1]
        need(len(after) <= 3 and r["ask"]["shown"], "did not stop at the skipped verse")
    elif name == "wrong":
        i = idx["67:3:2"]; need(st[i] in (2, 3) or r["sk"][i], "the wrong word was not flagged")
    elif name == "qari-wrong":
        k = ch(67); want = [k.seg(3, 1)[1] - 30, k.seg(3, 2)[2]]
        plays = [p[1:3] for p in r["plays"]]
        notes += f", reciter {plays} (want {want})"
        need(st[idx["67:3:2"]] == 3, "the wrong word is not red")
        need(len(plays) == 1 and abs(plays[0][0] - want[0]) <= 40 and abs(plays[0][1] - want[1]) <= 40, "the reciter did not read the word before and the word once")
        need(not [x for x in r["nat"] if x.startswith("speak")], f"the phone spoke {r['nat']}")
        need(all(read(67, a) for a in (4, 5)) and all(st[i] in (1, 3, 4) for i in of(67, 3)), "the reading did not go on after the reciter")
        need(len(errs) == 1, f"expected one mistake {errs}")
    else:
        sel = r["sel"]
        need(r["view"] == "read", "the page did not open")
        need(not r["errors"], "page errors")
        if name == "any-mid":
            need(sel["t"] == "page" and sel["p1"] == PAGE[(67, 3)], f"wrong page {sel}")
            need(all(st[i] == 1 for i in of(67, 3) + of(67, 4) + of(67, 5)) and not errs, "67:3–5 not all revealed cleanly")
            need(all(st[i] == 1 for i in of(67, 1) + of(67, 2)), "what precedes the start is not shown")
            need("المُلك ٣–٥" in " ".join(r["sessions"]) or "٣–٥" in " ".join(r["sessions"]), "the session label is not 67:3–5")
        elif name == "any-wrong":
            i = idx.get("67:3:2", -1)
            need(i >= 0 and (st[i] in (2, 3) or r["sk"][i]), "the wrong word was not flagged")
            need(r.get("clips", 0) >= 1 and r.get("clip_ok"), "the reader's voice was not kept for the mistake")
        elif name == "any-next":
            need(read(67, 30) and all(read(68, a) for a in (1, 2, 3, 4)), "did not read on into surah 68")
            need(len(errs) <= 1, "mistakes on a clean recitation")
        elif name == "any-turn":
            need(any("engine prewarmed" in l for l in r["log"]) and r["ready_s"] < 4, f"the engine was not ready beforehand (start took {r['ready_s']} s)")
            need(sel["p2"] >= PAGE[(67, 13)], f"the next page was not added {sel}")
            need(all(read(67, a) for a in (11, 12, 13, 14)) and len(errs) <= 1, "67:11–14 not all revealed")
        elif name == "any-move":
            need(sel["p1"] == PAGE[(36, 1)], f"did not move to Yasin {sel}")
            need(all(read(36, a) for a in (2, 3, 4, 5)), "Yasin not revealed")
            need(len(r["sessions"]) == 2, f"expected two saved sessions {r['sessions']}")
        elif name == "any-similar":
            need(any("seek: shared opening" in l for l in r["log"]), "the shared opening was not announced")
            need(sel["p1"] == PAGE[(61, 1)] and all(read(61, a) for a in (1, 2, 3, 4)), f"surah 61 not opened and revealed {sel}")
    if why: notes += " — " + "; ".join(why)
    return ok, notes, errs, grey, hidden


def page_shots(pw):
    """The printed pages with their real fonts, all revealed: what only a screenshot can check."""
    b = pw.chromium.launch()
    for name, p1, p2, hide in (("page-1", 1, 1, False), ("page-2", 2, 2, False), ("page-50", 50, 50, False), ("page-255", 255, 255, False), ("page-604", 604, 604, False), ("page-562-hidden", 562, 562, True)):
        ctx = b.new_context(viewport={"width": 390, "height": 844}, device_scale_factor=2, timezone_id="Asia/Riyadh", locale="ar-SA")
        pg = ctx.new_page()
        pg.add_init_script(init_script({"t": "page", "s": 1, "a1": 1, "a2": 7, "p1": p1, "p2": p2, "j": 30, "m": "hide", "cue": False, "prev": False, "view": "mushaf"}))
        pg.goto(f"http://127.0.0.1:{PORT}/index.html?test")
        pg.wait_for_function("window.__t&&!document.getElementById('hRows').hidden", timeout=60000)
        if name == "page-1": shot(pg, "home")
        pg.click("#hResume")
        try: pg.wait_for_function("document.querySelectorAll('.qpg').length>0&&[...document.querySelectorAll('.qpg')].every(e=>e.classList.contains('ok'))", timeout=40000)
        except Exception as e: print("fonts not loaded for", name, repr(e)[:100])
        if not hide: pg.evaluate("__t.all()")
        else: pg.evaluate("__t.reveal(0,30)")
        pg.wait_for_timeout(700)
        info = pg.evaluate("""()=>[...document.querySelectorAll('.qpg')].map(pg=>{const q=pg.querySelector('.qin'),L=[...q.querySelectorAll('.ql')];return {p:pg.dataset.p,ok:pg.classList.contains('ok'),font:q.style.fontSize,lines:L.length,
            w:q.clientWidth,over:L.filter(l=>[...l.children].reduce((a,c)=>a+c.getBoundingClientRect().width,0)>q.clientWidth+1).length,sums:L.map(l=>Math.round([...l.children].reduce((a,c)=>a+c.getBoundingClientRect().width,0))),words:q.querySelectorAll('.w').length,plain:q.querySelectorAll('.ql>span:not(.w):not(.n):not(.qo)').length}})""")
        print("PAGE", name, json.dumps(info))
        if SHOTS:
            try: emit_image(name, pg.locator(".frame").screenshot(type="jpeg", quality=62))
            except Exception as e: print("shot failed", name, e)
        ctx.close()
    b.close()


def main():
    from playwright.sync_api import sync_playwright
    cases = build_cases()
    srv = http.server.ThreadingHTTPServer(("127.0.0.1", PORT), functools.partial(H, directory=WEB))
    threading.Thread(target=srv.serve_forever, daemon=True).start()
    rep = ["# Tasmee: real-recitation test", "", f"Reciter {RECITER} (Quran.com timings); printed-page layout {'present' if HAS_LAYOUT else 'absent'}", "",
           "| case | result | detail | engine ready |", "|---|---|---|---|"]
    allok = True; out = {}
    with sync_playwright() as pw:
        for name, (wav, secs) in cases.items():
            try:
                r = run_case(pw, name, wav, secs)
                ok, notes, errs, grey, hidden = verdict(name, r)
            except Exception as e:
                r = {"exception": repr(e)}; ok, notes, errs, grey, hidden = False, "exception: " + repr(e)[:300], [], [], []
            allok &= ok; out[name] = {k: v for k, v in r.items() if k not in ("st", "sk", "keys", "words")}
            rep.append(f"| {name} | {'PASS' if ok else 'FAIL'} | {notes} | {r.get('ready_s', '-')} s |")
            print(f"\n== {name}: {'PASS' if ok else 'FAIL'} — {notes}", flush=True)
            print("  mistakes:", errs[:8], "\n  grey:", grey[:8], "\n  hidden:", hidden[:6], "\n  ask:", r.get("ask"), "\n  sel:", r.get("sel"), "view:", r.get("view"), "any:", r.get("any"),
                  "\n  pages:", r.get("qpg"), "\n  sessions:", r.get("sessions"), "\n  summary:", r.get("summary"), "| clips:", r.get("clips"), r.get("clip_ok"), "\n  page errors:", r.get("errors"))
            log = r.get("log") or []
            keep = [l for l in log if " pos locked" not in l]
            for l in (keep[-45:] if ok else log[-90:]): print("   ", l)
        if SHOTS and HAS_LAYOUT and not ONLY:
            try: page_shots(pw)
            except Exception as e: print("page shots failed", repr(e)[:300])
    rep += ["", "Details, the engine log and the screenshots are in the job output."]
    open(os.path.join(WORK, "realtest.md"), "w").write("\n".join(rep))
    json.dump(out, open(os.path.join(WORK, "realtest.json"), "w"), ensure_ascii=False)
    if os.environ.get("GITHUB_STEP_SUMMARY"):
        open(os.environ["GITHUB_STEP_SUMMARY"], "a").write("\n".join(rep) + "\n")
    sys.exit(0 if allok else 1)


main()
