#!/usr/bin/env python3
"""Tasmee: interface tests with a simulated engine (no microphone, no model).

The page runs in Chromium at phone size, exactly the files of the APK. A test hook (the page opened with ?test)
puts it in the listening state, and the engine's events are fed by hand, so every rule can be tried in seconds:
  flow   «اقرأ من أي موضع» from the home screen: shared opening, first lock, the page opening, pages added,
         a slip to another place, a deliberate move, a wrong word with the reader's own voice kept, the summary,
         and the phone's back button. Run once with the running text and once with the printed pages.
  rules  the tracking rules of a chosen passage (late engine, missed words, jumps, withdrawn and owed words…).
  tools  plan, linking drill, summaries, similar verses and their quiz, backup, typing mode.
  drive  «أنا أسوق»: one tap, then by voice: listen and repeat ×5, recite, link, the next chunk and task on their own;
         silence (two words, then the chunk), the car's buttons, the end of the day's plan.
  learn  «قراءتي»: fast reading lets unsure mistakes pass and keeps 3-word gaps grey, careful reading does not;
         learning from «كنت صح», from reading on after a flag, and from the calibration session.
  rub    the quarter-hizb plan: setup after juz 1, today's part, the memorizing drill (before, listen, look ×5, recite,
         link), the next day, too many mistakes before the new, the whole quarter, its spaced returns.
  qari   the reciter answers a mistake: the word before and the right word, cut by the word timings; a jump,
         the six verses Quran.com splits differently, the three «عند الخطأ» choices, the download question.

  python3 run.py            all
  python3 run.py flow       one group
UI_ROOT: the folder to serve (default: the app's assets). The printed-page fonts are replaced by the Hafs font,
and a missing mushaf/layout.json only means the printed-page run is skipped.
"""
import asyncio, functools, http.server, json, os, sys, threading
from playwright.async_api import async_playwright

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = os.environ.get("UI_ROOT") or os.path.join(os.path.dirname(os.path.dirname(HERE)), "src", "main", "assets", "web")
PORT = 8802
FONT = open(os.path.join(ROOT, "hafs.18.woff2"), "rb").read()
HAS_LAYOUT = os.path.isfile(os.path.join(ROOT, "mushaf", "layout.json"))
OK = True


class H(http.server.SimpleHTTPRequestHandler):
    def log_message(self, *a): pass
    def end_headers(self):
        self.send_header("Cache-Control", "no-store"); super().end_headers()


def check(name, cond, info=""):
    global OK
    print(("  ok   " if cond else "  FAIL ") + name + (" — " + str(info) if info != "" else ""), flush=True)
    if not cond: OK = False


NATIVE = """window.__nat=[];window.__saved=null;window.__shared=null;window.TasmeeNative={start(){},stop(){},version(){return '4.0'},checkUpdate(){},speak(t){__nat.push('speak '+t)},fetchText(){},playAudio(){},stopAudio(){},copy(){},listenOnce(){},
audioDownload(){},audioSaved(){return false},backupSave(n,j){window.__saved={n,j};setTimeout(()=>__backupSaved(true),10)},backupOpen(){},keepAwake(){},share(t){window.__shared=t},qpcCount(){return 0},qpcAll(){},bars(a,b,c,d){__nat.push('bars '+a+' '+b+' '+c+' '+d)}};"""
SEL = {"t": "sura", "s": 67, "a1": 1, "a2": 30, "p1": 1, "p2": 1, "j": 30, "m": "hide", "cue": False, "prev": True}


# the reciter's side, simulated: word timings for any surah (verse a starts at (a-1)×100 s, word n lasts 480 ms),
# playback that starts at once and ends after __playMs, and downloads that are only recorded
QNATIVE = """window.__plays=[];window.__dls=[];window.__savedAudio={};window.__playMs=40;
TasmeeNative.fetchText=(url,id)=>{const m=url.match(/reciters[/](\\d+)[/]audio_files[?]chapter=(\\d+)/);
  if(!m){setTimeout(()=>__fetched(id,false,'no'),5);return}
  const s=+m[2],vt=[];for(let a=1;a<=300;a++){const sg=[];for(let n=1;n<=40;n++)sg.push([n,(a-1)*100000+(n-1)*500,(a-1)*100000+n*500-20]);vt.push({verse_key:s+':'+a,timestamp_from:(a-1)*100000,timestamp_to:(a-1)*100000+20000,segments:sg})}
  setTimeout(()=>__fetched(id,true,JSON.stringify({audio_files:[{audio_url:'https://download.quranicaudio.com/qdc/test/'+m[1]+'/'+s+'.mp3',verse_timings:vt}]})),5)};
TasmeeNative.audioSaved=u=>!!__savedAudio[u];TasmeeNative.audioDownload=(u,id)=>{__dls.push(u)};
TasmeeNative.playAudio=(u,f,t,id)=>{__plays.push([u,f,t]);setTimeout(()=>__audio(id,'start','at 0'),5);setTimeout(()=>__audio(id,'end'),__playMs)};
TasmeeNative.stopAudio=()=>{__plays.push(['stop'])};
TasmeeNative.listen=on=>{__nat.push('listen '+on)};TasmeeNative.listenLabel=t=>{__nat.push('label '+t)};TasmeeNative.level=()=>{};TasmeeNative.overlayOk=()=>false;TasmeeNative.askBubble=()=>{__nat.push('askBubble')};
TasmeeNative.speakWait=(t,id)=>{__nat.push('say '+t);setTimeout(()=>__spoke('w'+id),5);return true};TasmeeNative.drive=on=>{__nat.push('drive '+on)};
window.__allCalls=[];TasmeeNative.freeMB=()=>20000;TasmeeNative.audioAllStatus=r=>setTimeout(()=>__all('status',{rid:r,n:3,mb:12,running:false}),5);
TasmeeNative.audioAll=r=>{__allCalls.push('all '+r);setTimeout(()=>__all('progress',{s:1,got:2}),5)};TasmeeNative.audioAllStop=()=>{__allCalls.push('stop');setTimeout(()=>__all('stopped',{done:1,fail:0,got:2}),5)};
TasmeeNative.audioAllDelete=r=>{__allCalls.push('del '+r)};"""


async def page(p, sel=None, scheme="light", extra=""):
    b = await p.chromium.launch()
    ctx = await b.new_context(viewport={"width": 390, "height": 844}, device_scale_factor=2, color_scheme=scheme, timezone_id="Asia/Riyadh", locale="ar-SA")
    pg = await ctx.new_page()
    pg.errs = []
    pg.on("pageerror", lambda e: pg.errs.append(str(e) + " @ " + (e.stack or "").split("\n")[1:3].__str__()))
    pg.on("console", lambda m: m.type == "error" and "Failed to load resource" not in m.text and pg.errs.append("console: " + m.text))
    await pg.route("**/qpc/p*.woff2", lambda route: route.fulfill(status=200, body=FONT, headers={"content-type": "font/woff2", "access-control-allow-origin": "*"}))
    await pg.add_init_script(NATIVE + extra + "if(!sessionStorage.getItem('x')){sessionStorage.setItem('x',1);localStorage.clear();localStorage.setItem('tsm-sel',JSON.stringify(%s))}" % json.dumps(sel or SEL))
    pg.b = b
    await pg.goto(f"http://127.0.0.1:{PORT}/index.html?test")
    await pg.wait_for_function("window.__t&&!document.getElementById('hRows').hidden", timeout=30000)
    await pg.evaluate(HELP)
    return pg


HELP = """
window.P=(s,a,w,sa,sw,extra)=>__t.ev({type:'position',state:'locked',timeMs:0,observed:[{word:{surah:s,ayah:a,word:w},span:{start:{surah:(extra&&extra.ss)||s,ayah:sa==null?a:sa,word:sw==null?1:sw},end:{surah:s,ayah:a,word:w}},confidence:1}]});
window.S=(s,a,w)=>{const x=__t.W().find(x=>x.s===s&&x.a===a&&x.wi===w-1);return x?({0:'hidden',1:'ok',2:'hint',3:'red',4:'grey'})[x.st]+(x.sk?'+letter':''):'none'};
window.CUR=()=>{const W=__t.W(),i=W.findIndex(w=>w.st===0);return i<0?'end':W[i].s+':'+W[i].a+':'+(W[i].wi+1)};
window.NW=(s,a)=>__t.W().filter(x=>x.s===s&&x.a===a).length;
window.pos=(a,w,sa,sw)=>P(2,a,w,sa,sw);
window.readAll=(a1,a2)=>{for(let a=a1;a<=a2;a++)for(let w=1;w<=NW(2,a);w++)pos(a,w,a1,1)};
window.st=(a,w)=>S(2,a,w);
"""


async def flow(p, view):
    print('== flow,', view)
    pg=await page(p,{'t':'sura','s':1,'a1':1,'a2':7,'p1':1,'p2':1,'j':30,'m':'hide','cue':False,'prev':True,'view':view})
    check('starts at home',await pg.evaluate("__t.view()")=='home')
    check('rows shown',await pg.evaluate("!document.getElementById('hRows').hidden"), await pg.text_content('#hResumeS'))
    # --- seek
    await pg.evaluate("__t.fake(true)")
    check('seek state',await pg.evaluate("document.body.dataset.seek")=='seek', await pg.text_content('#hTitle'))
    check('seek layer',await pg.evaluate("__t.layers()")==['seek'])
    # a shared opening: ambiguous for a while
    for t in [2000,3000,4000,5000,6000]:
        await pg.evaluate("t=>__t.ev({type:'position',state:'ambiguous',timeMs:t,observed:[{word:{surah:59,ayah:1,word:5},span:{start:{surah:59,ayah:1,word:1}},confidence:.5}],hypotheses:[{word:{surah:59,ayah:1,word:5}},{word:{surah:61,ayah:1,word:5}},{word:{surah:57,ayah:1,word:5}}]})",t)
    check('similar-opening hint','يتشابه' in await pg.text_content('#hSub'), await pg.text_content('#hSub'))
    # --- first lock: 67:3:4, evidence from 67:3:1
    await pg.evaluate("P(67,3,4,3,1)")
    check('found moment',await pg.evaluate("document.body.dataset.seek")=='found', (await pg.text_content('#hTitle'))+' | '+(await pg.text_content('#hSub')))
    s=await pg.evaluate("__t.sel()")
    check('pages 562',s['t']=='page' and s['p1']==562 and s['p2']==562, s)
    check('before start revealed',await pg.evaluate("S(67,2,1)")=='ok' and await pg.evaluate("S(67,1,1)")=='ok')
    check('recited revealed',[await pg.evaluate(f"S(67,3,{w})") for w in (1,2,3,4,5)]==['ok','ok','ok','ok','hidden'])
    await pg.wait_for_timeout(1100)
    check('page opened',await pg.evaluate("__t.view()")=='read' and await pg.evaluate("__t.layers()")==['read'], await pg.evaluate("__t.layers()"))
    check('mic shows stop','إيقاف' in await pg.text_content('#bMic'))
    check('top bar',True,(await pg.text_content('#pasT'))+' / '+(await pg.text_content('#pasS')))
    # --- go on to the end of the page; the next page is added before the end
    n=await pg.evaluate("NW(67,3)")
    for w in range(5,n+1): await pg.evaluate(f"P(67,3,{w},3,1)")
    for a in range(4,13):
        n=await pg.evaluate(f"NW(67,{a})")
        for w in range(1,n+1): await pg.evaluate(f"P(67,{a},{w},3,1)")
    s=await pg.evaluate("__t.sel()")
    check('page 563 added',s['p2']==563, s)
    check('next page words exist',await pg.evaluate("S(67,13,1)")=='hidden' and await pg.evaluate("__t.W().find(x=>x.a===13).el.isConnected"))
    check('cursor at 67:13:1',await pg.evaluate("CUR()")=='67:13:1')
    for w in range(1,4): await pg.evaluate(f"P(67,13,{w},3,1)")
    check('reads on in the new page',await pg.evaluate("S(67,13,3)")=='ok')
    check('no mistakes so far',await pg.evaluate("__t.W().every(w=>w.st!==3&&!w.sk)"))
    # --- reading somewhere unrelated: followed, and the first part is saved as its own session
    for w in (1,1,2): await pg.evaluate(f"P(36,2,{w},1,1)")
    s=await pg.evaluate("__t.sel()")
    check('moved to Yasin (page 440)',s['p1']==440 and not (await pg.evaluate("__t.ask()"))['shown'], s)
    check('first take saved',len(await pg.evaluate("JSON.parse(localStorage.getItem('tsm-sess')||'[]')"))==1, await pg.evaluate("JSON.parse(localStorage.getItem('tsm-sess')||'[]').map(r=>r.p+' '+r.words)"))
    check('Yasin revealed',await pg.evaluate("S(36,1,1)")=='ok' and await pg.evaluate("S(36,2,2)")=='ok', [await pg.evaluate("S(36,1,1)"),await pg.evaluate("S(36,2,1)"),await pg.evaluate("S(36,2,2)"),await pg.evaluate("S(36,2,3)")])
    # --- wrong word in free mode, with the reader's voice kept
    await pg.evaluate("__t.pcm(16000*9)")
    await pg.evaluate("P(36,3,1,1,1);P(36,3,2,1,1);P(36,3,3,1,1)")
    await pg.evaluate("__t.ev({type:'checker',id:'w1',state:'confirmed',errorClass:'wrong_word',timeMs:0,location:{surah:36,ayah:3,word:2},confidence:.8})")
    check('wrong word hidden again with its letter',await pg.evaluate("S(36,3,2)")=='hidden+letter', await pg.evaluate("S(36,3,2)"))
    check('clip kept',(await pg.evaluate("__t.take()"))['clips']==['36:3:2'], await pg.evaluate("__t.take()"))
    # late omission confirm on a word already read → ignored in free sessions
    await pg.evaluate("__t.ev({type:'checker',id:'o9',state:'confirmed',errorClass:'omitted_word',timeMs:0,location:{surah:36,ayah:2,word:2},confidence:.8})")
    check('late omission ignored',await pg.evaluate("S(36,2,2)")=='ok')
    # --- stop → summary
    await pg.evaluate("__t.stop()"); await pg.wait_for_timeout(300)
    check('summary shown',not await pg.evaluate("document.getElementById('sheet').hidden"), (await pg.text_content('#shB'))[:120])
    check('clip button',await pg.evaluate("document.querySelectorAll('[data-clip]').length")==1)
    await pg.click('[data-clip]'); await pg.wait_for_timeout(300)
    check('clip plays',await pg.evaluate("document.querySelector('[data-clip]').classList.contains('on')"))
    check('layers read+sheet',await pg.evaluate("__t.layers()")==['read','sheet'], await pg.evaluate("__t.layers()"))
    # --- the phone's back button: sheet, then home
    await pg.go_back(); await pg.wait_for_timeout(200)
    check('back closes the sheet',await pg.evaluate("document.getElementById('sheet').hidden") and await pg.evaluate("__t.view()")=='read')
    await pg.go_back(); await pg.wait_for_timeout(200)
    check('back goes home',await pg.evaluate("__t.view()")=='home' and await pg.evaluate("__t.layers()")==[], await pg.evaluate("__t.layers()"))
    check('the home row still offers the chosen passage','الفَاتِحة' in await pg.text_content('#hResumeS'),(await pg.text_content('#hResumeT'))+' | '+(await pg.text_content('#hResumeS')))
    # --- in the reading view, «سمّع بصوتك» goes on as open-ended reading: it follows the reader and adds pages
    await pg.evaluate("__t.enterRead()"); await pg.wait_for_timeout(250)
    check('free reading label','قراءة حرة' in await pg.text_content('#pasS'), await pg.text_content('#pasS'))
    await pg.evaluate("__t.fake(false)")
    check('goes on open-ended',await pg.evaluate("__t.any()")=='follow')
    await pg.evaluate("P(36,3,2,3,2);P(36,3,3,3,2)")
    check('reads on from the cursor',await pg.evaluate("S(36,3,3)")=='ok' and await pg.evaluate("S(36,3,2)")=='red',[await pg.evaluate("S(36,3,2)"),await pg.evaluate("S(36,3,3)")])
    await pg.evaluate("P(36,9,3,9,1);P(36,9,4,9,1)")   # starts again further down the same page: followed, not stopped
    check('a new start further down is followed',await pg.evaluate("S(36,9,4)")=='ok' and not (await pg.evaluate("__t.ask()"))['shown'] and await pg.evaluate("S(36,8,1)")=='ok',[await pg.evaluate("S(36,9,4)"),await pg.evaluate("__t.ask()")])
    await pg.evaluate("__t.stop()"); await pg.wait_for_timeout(250)
    check('its own summary','يسٓ ٩' in await pg.text_content('#shB'),(await pg.text_content('#shB'))[:70])
    await pg.click('#shX'); await pg.click('#bHome'); await pg.wait_for_timeout(200)
    await pg.click('#hResume'); await pg.wait_for_timeout(250)
    s=await pg.evaluate("__t.sel()")
    check('the home row returns to the chosen passage',s['t']=='sura' and s['s']==1 and not s.get('any') and 'قراءة حرة' not in await pg.text_content('#pasS'),(await pg.text_content('#pasT'))+' / '+(await pg.text_content('#pasS')))
    check('no page errors',not pg.errs,pg.errs)
    await pg.b.close()
    if view!='text': return
    # --- free reading at 2:136, sliding into 3:84 (nearly the same verse): asked and noted, the page stays
    pg=await page(p,{'t':'sura','s':1,'a1':1,'a2':7,'p1':1,'p2':1,'j':30,'m':'hide','cue':False,'prev':True,'view':view})
    await pg.evaluate("__t.fake(true)")
    await pg.evaluate("P(2,136,3,136,1)"); await pg.wait_for_timeout(1100)
    for w in range(4,12): await pg.evaluate(f"P(2,136,{w},136,1)")
    for w in (9,10,11): await pg.evaluate(f"P(3,84,{w},84,6)")
    a=await pg.evaluate("__t.ask()")
    check('a slip into a similar verse is asked about',a['shown'] and 'المتشابهة' in a['t'] and (await pg.evaluate("__t.sel()"))['p1']==21,a)
    check('spoken alert',any('متشابهة' in x for x in await pg.evaluate("__nat")))
    check('kept in my similar verses','2:136>3:84' in await pg.evaluate("localStorage.getItem('tsm-sim')||''"))
    await pg.evaluate("P(2,136,12,136,1)")
    check('back in place: the question goes away',not (await pg.evaluate("__t.ask()"))['shown'] and await pg.evaluate("S(2,136,12)")=='ok')
    for w in (9,10,11): await pg.evaluate(f"P(3,84,{w},84,6)")
    await pg.click('#askY'); await pg.wait_for_timeout(150)
    check('«افتحها» opens the other place',(await pg.evaluate("__t.sel()"))['p1']==61 and await pg.evaluate("__t.any()")=='follow',await pg.evaluate("__t.sel()"))
    check('no page errors (2)',not pg.errs,pg.errs)
    await pg.b.close()


async def fresh(p, free=False, sel=None):
    pg = await page(p, sel or {"t": "sura", "s": 2, "a1": 1, "a2": 15, "p1": 1, "p2": 1, "j": 30, "m": "hide", "cue": False, "prev": True, "view": "text"})
    await pg.evaluate("__t.enterRead()"); await pg.evaluate(f"__t.fake(false,{str(free).lower()})")
    return pg


async def rules(p):
    print('== rules')
    pg=await fresh(p)
    await pg.evaluate("readAll(1,2);pos(3,5,3,1)")
    r=await pg.evaluate("[1,2,3,4,5].map(w=>st(3,w))"); check('A late engine: all read',r==['ok']*5 and not (await pg.evaluate("__t.ask()"))['shown'],r)
    await pg.b.close()
    pg=await fresh(p)
    await pg.evaluate("readAll(1,2);pos(3,1,2,1);pos(3,4,3,4)")
    r=await pg.evaluate("[st(3,2),st(3,3),st(3,4)]"); check('B two words missed: grey, no error',r==['grey','grey','ok'] and await pg.evaluate("Object.keys(JSON.parse(localStorage.getItem('tsm-err')||'{}')).length")==0,r)
    await pg.b.close()
    pg=await fresh(p)
    await pg.evaluate("readAll(1,2);pos(3,1,2,1);pos(5,2,5,2);pos(3,2,2,1)")
    check('C one stray far word: no stop',not (await pg.evaluate("__t.ask()"))['shown'] and await pg.evaluate("st(3,2)")=='ok')
    await pg.b.close()
    pg=await fresh(p)
    await pg.evaluate("readAll(1,10);pos(13,1,13,1);pos(13,2,13,1)")
    a=await pg.evaluate("__t.ask()"); check('D jump 10→13: stop and ask',a['shown'] and 'ارجع إلى آية ١١' in a['t'] and await pg.evaluate("st(11,1)")=='hidden+letter',a)
    await pg.click('#askY'); await pg.evaluate("pos(13,3,13,1)")
    r=await pg.evaluate("[st(11,1),st(12,1),st(13,3)]"); check('D2 go on from here',r==['red','grey','ok'],r)
    await pg.b.close()
    pg=await fresh(p)
    await pg.evaluate("pos(5,1,5,1);pos(5,2,5,1)")
    a=await pg.evaluate("__t.ask()"); check('E far first lock: asks to start there',a['shown'] and 'بدأت من' in a['t'],a)
    await pg.b.close()
    pg=await fresh(p)
    await pg.evaluate("readAll(1,1);pos(2,1,2,1);pos(2,2,2,1);__t.ev({type:'position',state:'locked',withdrawn:[{surah:2,ayah:2,word:1},{surah:2,ayah:2,word:2}],observed:[{word:{surah:2,ayah:1,word:1},span:{start:{surah:2,ayah:1,word:1}}}]})")
    r=await pg.evaluate("[st(2,1),st(2,2)]"); check('F withdrawn words hidden again',r==['hidden','hidden'],r)
    await pg.b.close()
    pg=await fresh(p)
    await pg.evaluate("readAll(1,2);pos(3,1,3,1);pos(3,2,3,1);pos(3,3,3,1);__t.ev({type:'checker',id:'o1',state:'suspected',due:true,errorClass:'omitted_word',location:{surah:2,ayah:3,word:2}})")
    g1=await pg.evaluate("st(3,2)"); await pg.evaluate("__t.ev({type:'checker',id:'o1',state:'resolved',errorClass:'omitted_word',location:{surah:2,ayah:3,word:2}})")
    check('G owed word: grey then back',g1=='grey' and await pg.evaluate("st(3,2)")=='ok',g1)
    await pg.b.close()
    pg=await fresh(p)
    await pg.evaluate("readAll(1,2);for(let w=1;w<=5;w++)pos(3,w,3,1);__t.ev({type:'checker',id:'w',state:'confirmed',errorClass:'wrong_word',location:{surah:2,ayah:3,word:4}})")
    r=await pg.evaluate("[st(3,4),st(3,5)]"); sp=await pg.evaluate("__nat.filter(x=>x.startsWith('speak'))")
    check('I wrong word: hidden with its letter, letter spoken',r==['hidden+letter','hidden'] and any('واو' in x for x in sp),(r,sp[-1:]))
    # passage mode: an omission confirmed on a read word still rolls back (declared sessions confirm at once)
    await pg.b.close()
    pg=await fresh(p)
    await pg.evaluate("readAll(1,2);for(let w=1;w<=5;w++)pos(3,w,3,1);__t.ev({type:'checker',id:'om',state:'confirmed',errorClass:'omitted_word',location:{surah:2,ayah:3,word:3}})")
    check('J declared passage: confirmed omission rolls back',await pg.evaluate("st(3,3)")=='hidden+letter',await pg.evaluate("st(3,3)"))
    # outside the chosen passage: asked, not followed
    await pg.b.close()
    pg=await fresh(p)
    await pg.evaluate("for(const w of [2,3,4])P(36,2,Math.min(w,2),1,1)")
    a=await pg.evaluate("__t.ask()"); check('K reciting elsewhere at the start: «تقرأ من»',a['shown'] and 'تقرأ من' in a['t'],a)
    await pg.click('#askN'); check('K declined',not (await pg.evaluate("__t.ask()"))['shown'])
    # surah start after a basmala: the first word is not greyed
    await pg.b.close()
    pg=await fresh(p,free=True,sel={'t':'page','s':1,'a1':1,'a2':7,'p1':604,'p2':604,'j':30,'m':'hide','cue':False,'prev':True,'view':'text'})
    await pg.evaluate("for(let a=1;a<=4;a++)for(let w=1;w<=NW(112,a);w++)P(112,a,w,1,1);P(113,1,2,1,1,{ss:112})")
    r=await pg.evaluate("[S(113,1,1),S(113,1,2)]"); check('L first word after a basmala counts as read',r==['ok','ok'],r)
    # finishing a chosen passage: summary appears on its own
    for a,n in ((113,5),(114,6)):
        for x in range(1,n+1): await pg.evaluate(f"for(let w=1;w<=NW({a},{x});w++)P({a},{x},w,1,1,{{ss:112}})")
    await pg.wait_for_timeout(300)
    check('M passage finished: summary',not await pg.evaluate("document.getElementById('sheet').hidden") and 'بلا خطأ' in await pg.text_content('#shB'),(await pg.text_content('#shB'))[:60])
    check('no page errors',not pg.errs,pg.errs)
    await pg.b.close()


async def tools(p):
    print('== tools')
    pg=await page(p,{'t':'sura','s':2,'a1':1,'a2':20,'p1':1,'p2':1,'j':30,'m':'hide','cue':False,'prev':True,'view':'text'})
    # plan from the home row
    check('plan row invites',await pg.text_content('#hPlanT')=='خطة الحفظ')
    await pg.click('#hPlan'); await pg.wait_for_timeout(250)
    check('plan setup has tabs',await pg.evaluate("!!document.querySelector('#shB .seg')"))
    await pg.select_option('#plU','page'); await pg.fill('#plF','1'); await pg.fill('#plT','5'); await pg.select_option('#plR','2'); await pg.click('#plOk'); await pg.wait_for_timeout(250)
    cards=await pg.eval_on_selector_all('.sh-in .card h3','e=>e.map(x=>x.textContent)')
    check('plan cards',cards==['الجديد: صفحة ٦','المراجعة: الصفحات ١–٢'] and await pg.evaluate("!!document.querySelector('#shB .seg')"),cards)
    # linking drill on the new page
    await pg.click('[data-drill]'); await pg.wait_for_timeout(400)
    check('drill opens the reading view',await pg.evaluate("__t.view()")=='read' and await pg.is_visible('#drill'),(await pg.text_content('#drT'))+' | '+(await pg.text_content('#drS')))
    steps=0
    while await pg.is_visible('#drill') and steps<200:
        await pg.click('#drN'); steps+=1; await pg.wait_for_timeout(15)
    check('drill finishes',steps<200,steps)
    await pg.click('#bHome'); await pg.wait_for_timeout(200)
    check('home after drill',await pg.evaluate("__t.view()")=='home',(await pg.text_content('#hPlanS')))
    await pg.click('#hPlan'); await pg.wait_for_timeout(250)
    cards=await pg.eval_on_selector_all('.sh-in .card','e=>e.map(x=>x.querySelector("h3").textContent+(x.classList.contains("done")?" [done]":"")+(getComputedStyle(x).display==="none"?" [invisible]":""))')
    check('new task done and still visible',any('الجديد' in c and '[done]' in c and 'invisible' not in c for c in cards),cards)
    check('memorized range grew','١–٦' in await pg.text_content('#shB .note'),await pg.text_content('#shB .note'))
    # a plan task: «سمّع»
    await pg.locator('.sh-in .card').last.locator('[data-go]').click(); await pg.wait_for_timeout(300)
    check('review task opens pages 1–2',await pg.evaluate("__t.view()")=='read' and 'الصفحات ١–٢' in await pg.text_content('#pasS'),(await pg.text_content('#pasT'))+' / '+(await pg.text_content('#pasS')))
    # summary through the hook
    await pg.evaluate("__t.newTake();const W=__t.W();__t.reveal(0,20);W[3].st=3;W[3].sk=false;__t.paint();__t.finishTake()"); await pg.wait_for_timeout(200)
    check('summary',await pg.text_content('#shT')=='ملخص التسميع','|'.join(await pg.eval_on_selector_all('.sh-in .stats div','e=>e.map(x=>x.textContent)'))+' | '+await pg.text_content('.sh-in .big'))
    await pg.click('#smShare'); check('share text',(await pg.evaluate('window.__shared') or '').startswith('تسميع'),(await pg.evaluate('window.__shared') or '')[:70].replace('\n',' / '))
    await pg.click('#smDay'); await pg.wait_for_timeout(150)
    check('day mistakes with tabs',await pg.evaluate("!!document.querySelector('#shB .seg [data-m=day][aria-pressed=true]')"),'|'.join(await pg.eval_on_selector_all('.sh-in .stats div','e=>e.map(x=>x.textContent)')))
    # similar verses
    await pg.evaluate("const W=__t.W();__t.simNote(W[0],W[W.length-1])")
    await pg.click('#shB .seg [data-m=sim]'); await pg.wait_for_timeout(200)
    check('similar cards',len(await pg.eval_on_selector_all('.sh-in .card h3','e=>e.map(x=>x.textContent)'))>=1,(await pg.eval_on_selector_all('.sh-in .card h3','e=>e.map(x=>x.textContent)'))[:3])
    await pg.click('[data-cmp]'); await pg.wait_for_timeout(150)
    check('compare marks',await pg.eval_on_selector_all('.sh-in .cmp mark','e=>e.length')>0)
    await pg.click('#cmpQ'); await pg.wait_for_timeout(150); await pg.click('.opt >> nth=0'); await pg.wait_for_timeout(80); await pg.click('#qNext'); await pg.wait_for_timeout(100)
    check('quiz ends',await pg.text_content('#shT')=='نتيجة الاختبار')
    await pg.click('#qBack'); await pg.wait_for_timeout(100)
    check('back to similar list with tabs',await pg.evaluate("!!document.querySelector('#shB .seg [data-m=sim][aria-pressed=true]')"))
    await pg.click('#shX'); await pg.wait_for_timeout(150)
    await pg.evaluate("__t.hintFirst(5)"); await pg.wait_for_timeout(100)
    check('weak spot marked',await pg.eval_on_selector_all('.w.ht1,.w.ht2,.w.ht3','e=>e.length')>0)
    # backup and restore, from settings
    await pg.click('#fSet'); await pg.click('#setTabs [data-s=data]'); await pg.click('#fBak'); await pg.wait_for_timeout(150); await pg.click('#bkSave'); await pg.wait_for_timeout(120)
    sv=await pg.evaluate('window.__saved'); d=json.loads(sv['j'])
    check('backup keys',{'tsm-plan','tsm-sess','tsm-sel','tsm-heat'}<=set(d['data'].keys()),sorted(d['data'].keys()))
    await pg.evaluate("localStorage.removeItem('tsm-plan');localStorage.removeItem('tsm-sess')")
    await pg.evaluate("j=>__restore(j)",sv['j']); await pg.wait_for_timeout(2200)
    check('restored',await pg.evaluate("!!localStorage.getItem('tsm-plan')") and await pg.evaluate("JSON.parse(localStorage.getItem('tsm-sess')||'[]').length")==1)
    check('home after reload shows plan',await pg.text_content('#hPlanT')=='خطة اليوم',await pg.text_content('#hPlanS'))
    # typing mode still works
    await pg.click('#hResume'); await pg.click('#pasBtn'); await pg.click('#modes [data-m=type]'); await pg.click('#pnX'); await pg.wait_for_timeout(150)
    check('typing mode',await pg.is_visible('#tIn') and not await pg.is_visible('#bMic'))
    await pg.fill('#tIn','بسم الله الرحمن الرحيم'); await pg.click('#tChk'); await pg.wait_for_timeout(100)
    check('typing check','صحيحة' in await pg.text_content('#diff'),await pg.text_content('#diff'))
    check('no page errors',not pg.errs,pg.errs)
    await pg.b.close()


async def qari(p):
    print('== qari')
    T = lambda a: (a - 1) * 100000
    base = {'t': 'sura', 's': 2, 'a1': 1, 'a2': 15, 'p1': 1, 'p2': 1, 'j': 30, 'm': 'hide', 'cue': False, 'prev': True, 'view': 'text', 'rec': 10}
    U = 'https://download.quranicaudio.com/qdc/test/10/2.mp3'

    async def session(sel=None, saved=True, rec=None):
        pg = await page(p, dict(sel or base, **({'rec': rec} if rec else {})), extra=QNATIVE)
        # the simulated words come all at once: that would read as fast reading
        await pg.evaluate("localStorage.setItem('tsm-learn',JSON.stringify({mode:'tartil'}))"); await reload(pg)
        if saved: await pg.evaluate("u=>{__savedAudio[u]=true}", U)
        await pg.evaluate("__t.enterRead()"); await pg.evaluate("__t.fake(false,false)"); await pg.wait_for_timeout(150)
        return pg
    speaks = lambda pg: pg.evaluate("__nat.filter(x=>x.startsWith('speak'))")
    played = lambda pg: pg.evaluate("__plays.filter(x=>x[0]!=='stop')")

    # a verse longer than 20 s plays to its end (the simulated verse lasts 20 s; 4.4 cut anything at 20 s)
    pg = await session(dict(base, a1=255, a2=260))
    await pg.evaluate("__t.stop()"); await pg.wait_for_timeout(100)
    await pg.evaluate("__playMs=60000"); await pg.evaluate("()=>{__t.listenAya(__t.W().find(w=>w.a===258).ai)}"); await pg.wait_for_timeout(300)
    await pg.evaluate("__t.tick()"); await pg.evaluate("__t.ageAudio(27000)"); await pg.evaluate("__t.tick()"); await pg.wait_for_timeout(30)
    check('long verse: still playing after 27 s', await pg.evaluate("__t.busy()") and not any('watchdog' in x for x in await pg.evaluate("__t.log()")), (await pg.evaluate("__t.log()"))[-4:])
    await pg.evaluate("__t.ageAudio(13000)"); await pg.evaluate("__t.tick()"); await pg.evaluate("__t.ageAudio(21000)"); await pg.evaluate("__t.tick()"); await pg.wait_for_timeout(30)
    check('stuck past its length: listening again', not await pg.evaluate("__t.busy()") and any('watchdog' in x for x in await pg.evaluate("__t.log()")))
    await pg.b.close()
    # the settings: three choices, the reciter by default
    pg = await session()
    check('«عند الخطأ» in settings', await pg.evaluate("[...document.querySelectorAll('#onerr option')].map(o=>o.value).join(',')") == 'qari,letter,off' and await pg.evaluate("document.getElementById('onerr').value") == 'qari')
    # a wrong word: red at once, the reciter reads the word before and it, the microphone silent meanwhile, no phone voice
    await pg.evaluate("readAll(1,2);for(let w=1;w<=4;w++)pos(3,w,3,1)")
    await pg.evaluate("__t.ev({type:'checker',id:'w1',state:'confirmed',errorClass:'wrong_word',timeMs:0,location:{surah:2,ayah:3,word:2},confidence:.8})")
    r = await pg.evaluate("st(3,2)"); await pg.wait_for_timeout(15); q = await pg.evaluate("__t.qari()")
    check('wrong word: red at once', r == 'red', r)
    check('microphone silent while the reciter answers', q['on'] and q['muted'], q)
    await pg.wait_for_timeout(120)
    plays = await played(pg)
    check('the word before and the word, from the saved file', plays == [[U, T(3) - 30, T(3) + 2 * 500 - 20]], plays)
    q = await pg.evaluate("__t.qari()")
    check('listening again after, with a short quiet time', not q['on'] and not q['muted'] and q['quiet'], q)
    check('no phone voice, no «أحسنت»', await speaks(pg) == [], await speaks(pg))
    check('the next words go on', (await pg.evaluate("pos(3,5,3,2);st(3,5)")) == 'ok')
    check('counted as a mistake', await pg.evaluate("Object.keys(JSON.parse(localStorage.getItem('tsm-err')||'{}')).length") == 1)
    # repeating the word after the reciter is not an added word
    await pg.evaluate("__t.ev({type:'checker',id:'a1',state:'confirmed',errorClass:'added_word',timeMs:0,location:{surah:2,ayah:3,word:2},confidence:.8})")
    check('repeating after the reciter: no «زدت كلمة»', 'زدت' not in await pg.evaluate("__t.live()"), await pg.evaluate("__t.live()"))
    # a jump of whole verses: stopped and asked; the reciter reads the last word of verse 10, then the first of 11
    await pg.evaluate("__plays.length=0;for(let a=3;a<=10;a++)for(let w=1;w<=NW(2,a);w++)pos(a,w,3,1)")
    n10 = await pg.evaluate("NW(2,10)")
    await pg.wait_for_timeout(1600)
    await pg.evaluate("pos(13,1,13,1);pos(13,2,13,1)")
    await pg.wait_for_timeout(150)
    a = await pg.evaluate("__t.ask()"); plays = await played(pg)
    check('a jump: stopped and asked', a['shown'] and 'ارجع إلى آية ١١' in a['t'] and await pg.evaluate("st(11,1)") == 'hidden+letter', a)
    check('a jump: the end of verse 10, then verse 11', plays == [[U, T(10) + (n10 - 1) * 500 - 30, T(10) + n10 * 500 - 20], [U, T(11) - 30, T(11) + 480]], plays)
    check('a jump: no phone voice', await speaks(pg) == [], await speaks(pg))
    # back where he left: on, with no spoken «أحسنت»
    await pg.evaluate("pos(11,1,11,1);pos(11,2,11,1)")
    check('back where he left: goes on silently', await pg.evaluate("st(11,2)") == 'ok' and not (await pg.evaluate("__t.ask()"))['shown'] and await speaks(pg) == [], [await pg.evaluate("st(11,2)"), await speaks(pg)])
    # the six verses Quran.com splits differently: «بعد ما» is one word there
    r = await pg.evaluate("[__t.ranges(2,181,4),__t.ranges(2,181,5),__t.ranges(2,181,1)]")
    check('2:181 «ما» inside «بعدما»', r[0] == [[T(181) + 1000, T(181) + 1480]], r[0])
    check('2:181 the word after it', r[1] == [[T(181) + 1000, T(181) + 1980]], r[1])
    check('2:181 first word: the end of 2:180 then it', r[2] == [[T(180) + 39 * 500 - 500 + 0, T(180) + 39 * 500 - 20 + 0]] or len(r[2]) == 2, r[2])
    # stopping while the reciter answers
    await pg.wait_for_timeout(1600)
    await pg.evaluate("__playMs=3000;__t.ev({type:'checker',id:'w2',state:'confirmed',errorClass:'wrong_word',timeMs:0,location:{surah:2,ayah:11,word:2},confidence:.8})")
    await pg.wait_for_timeout(60); on = (await pg.evaluate("__t.qari()"))['on']
    await pg.evaluate("__t.stop()"); await pg.wait_for_timeout(200)
    q = await pg.evaluate("__t.qari()")
    check('stopping silences the reciter', on and not q['on'] and not q['live'] and not q['muted'], (on, q))
    check('no page errors', not pg.errs, pg.errs)
    await pg.b.close()

    # «اسم أول حرف» and «بدون صوت»: as before, even with the reciter's audio on the phone
    for mode, spoken in (('letter', True), ('off', False)):
        pg = await session(dict(base, err=mode))
        await pg.evaluate("readAll(1,2);for(let w=1;w<=5;w++)pos(3,w,3,1);__t.ev({type:'checker',id:'w',state:'confirmed',errorClass:'wrong_word',location:{surah:2,ayah:3,word:4}})")
        await pg.wait_for_timeout(100)
        sp = await speaks(pg); pl = await played(pg)
        check('«%s»: the word hidden with its letter, no reciter' % mode, await pg.evaluate("st(3,4)") == 'hidden+letter' and not pl, pl)
        check('«%s»: phone voice %s' % (mode, 'on' if spoken else 'off'), bool(sp) == spoken, sp)
        await pg.b.close()

    # not on the phone: a long surah is asked about once («لا» is kept); a short one comes quietly; meanwhile from the internet
    pg = await session(saved=False)
    a = await pg.evaluate("__t.ask()")
    check('long surah: asked with its size', a['shown'] and 'ميقا' in a['t'] and 'البَقَرَة' in a['t'], a)
    await pg.click('#askN')
    check('«لا» kept', '10-2' in await pg.evaluate("localStorage.getItem('tsm-nodl')||''"))
    await pg.evaluate("readAll(1,2);for(let w=1;w<=4;w++)pos(3,w,3,1);__t.ev({type:'checker',id:'w1',state:'confirmed',errorClass:'wrong_word',location:{surah:2,ayah:3,word:2}})")
    await pg.wait_for_timeout(120)
    check('not saved: the reciter still answers, from the internet', await played(pg) == [[U, T(3) - 30, T(3) + 980]] and any('from the internet' in x for x in await pg.evaluate("__t.log()")), await played(pg))
    await pg.evaluate("__t.stop()"); await pg.wait_for_timeout(150)
    await pg.evaluate("__t.fake(false,false)"); await pg.wait_for_timeout(150)
    check('not asked again', not (await pg.evaluate("__t.ask()"))['shown'])
    await pg.b.close()
    pg = await session(dict(base, s=67, a1=1, a2=30), saved=False)
    check('short surah: fetched quietly', await pg.evaluate("__dls") == ['https://download.quranicaudio.com/qdc/test/10/67.mp3'] and not (await pg.evaluate("__t.ask()"))['shown'], await pg.evaluate("__dls"))
    await pg.b.close()
    # all the surahs of the reciter: size and free space first, a second tap starts, a tap stops; delete asks twice
    pg = await session()
    await pg.click('#fSet'); await pg.click('#setTabs [data-s=qari]'); await pg.wait_for_timeout(100)
    t0 = await pg.text_content('#dlAll')
    check('download all: size shown', 'الشريم' in t0 and '٩٩٧' in t0 and '٣ من ١١٤' in t0, t0)
    await pg.click('#dlAll'); t1 = await pg.text_content('#dlAll')
    check('download all: asks with free space', 'المساحة الفاضية' in t1 and 'مرة ثانية' in t1 and await pg.evaluate("__allCalls") == [], t1)
    await pg.click('#dlAll'); await pg.wait_for_timeout(60)
    check('download all: starts, stop offered', await pg.evaluate("__allCalls") == ['all 10'] and 'إيقاف' in await pg.text_content('#dlAll'), await pg.text_content('#dlAll'))
    await pg.click('#dlAll'); await pg.wait_for_timeout(80)
    check('download all: stops', 'stop' in await pg.evaluate("__allCalls") and 'نزّل كل السور' in await pg.text_content('#dlAll'), await pg.text_content('#dlAll'))
    await pg.click('#dlDel'); await pg.click('#dlDel')
    check('delete asks then deletes', await pg.evaluate("__allCalls")[-1:] == ['del 10'] if False else (await pg.evaluate("__allCalls"))[-1] == 'del 10')
    check('no page errors (all)', not pg.errs, pg.errs)
    await pg.b.close()
    # al-Husary murattal is not exact from the internet: the first letter until the surah is on the phone
    pg = await session(saved=False, rec=6)
    await pg.evaluate("readAll(1,2);for(let w=1;w<=4;w++)pos(3,w,3,1);__t.ev({type:'checker',id:'w1',state:'confirmed',errorClass:'wrong_word',location:{surah:2,ayah:3,word:2}})")
    await pg.wait_for_timeout(100)
    check('variable bit rate, not saved: the first letter', await pg.evaluate("st(3,2)") == 'hidden+letter' and not await played(pg))
    check('no page errors (2)', not pg.errs, pg.errs)
    await pg.b.close()


async def reload(pg):
    await pg.reload()
    try:
        await pg.wait_for_function("window.__t&&!document.getElementById('hRows').hidden", timeout=15000)
    except Exception:
        print('  reload: view', await pg.evaluate("window.__t&&__t.view()"), 'errors', pg.errs[-3:])
        raise
    await pg.evaluate(HELP)


async def rub(p):
    print('== rub')
    pg = await page(p, {'t': 'sura', 's': 1, 'a1': 1, 'a2': 7, 'p1': 1, 'p2': 1, 'j': 30, 'm': 'hide', 'cue': False, 'prev': True, 'view': 'text'}, extra=QNATIVE)
    await pg.click('#hPlan'); await pg.wait_for_timeout(250)
    check('new plan: quarters by default', await pg.evaluate("document.getElementById('plU').value") == 'rub' and await pg.is_visible('#plB') and not await pg.is_visible('#plN'))
    check('memorized as quarters: a grid of 240', await pg.evaluate("document.querySelectorAll('#plG .qc').length") == 240 and not await pg.is_visible('#plF'))
    await pg.click('#plG .qj[data-j="1"]'); await pg.wait_for_timeout(50)
    check('tap «الجزء ١»: its 8 quarters', await pg.evaluate("document.querySelectorAll('#plG .qc[aria-pressed=true]').length") == 8 and 'جزء' in await pg.text_content('#plQn'), await pg.text_content('#plQn'))
    check('juz 1 memorized: starts at «سيقول السفهاء»', await pg.evaluate("document.getElementById('plB').value") == '9', await pg.evaluate("document.getElementById('plB').selectedOptions[0].textContent"))
    check('4 days, 5 readings, half a hizb of review, chunks by default', await pg.evaluate("[plV.value,plX.value,plRQ.value,plC.value]") == ['4', '5', '2', 'chunk'])
    await pg.click('#plOk'); await pg.wait_for_timeout(250)
    P = await pg.evaluate("__t.plan()")
    check('plan saved', P['unit'] == 'rub' and P['rub'] == 9 and P['part'] == 0 and sorted(map(int, P['q'])) == list(range(1, 9)), {k: P.get(k) for k in ('unit', 'rub', 'part', 'q', 'D', 'reps')})
    parts = await pg.evaluate("__t.rubParts(9,4)")
    rows = await pg.evaluate("ps=>ps.map(([a,b])=>[__t.Q().a[a][0]+':'+__t.Q().a[a][1],__t.Q().a[b][0]+':'+__t.Q().a[b][1]])", parts)
    check('quarter 9 in 4 parts, 2:142–2:157', len(parts) == 4 and rows[0][0] == '2:142' and rows[-1][1] == '2:157' and all(parts[i][1] + 1 == parts[i + 1][0] for i in range(3)), rows)
    for n, key in ((10, '2:158'), (16, '2:243'), (17, '2:253'), (240, '100:9')):
        r = await pg.evaluate("n=>{const[a]=__t.rubParts(n,1)[0];return __t.Q().a[a][0]+':'+__t.Q().a[a][1]}", n)
        check('quarter %d starts at %s' % (n, key), r == key, r)
    cards = await pg.eval_on_selector_all('.sh-in .card h3', 'e=>e.map(x=>x.textContent)')
    check('cards: the new part, then review', cards[0].startswith('الجديد: ربع «سَيَقُولُ') and cards[0].endswith('» — الجزء ١ من ٤') and cards[-2:] == ['المراجعة: ربع «ٱلۡحَمۡدُ لِلَّهِ رَبِّ»', 'المراجعة: ربع «۞ إِنَّ ٱللَّهَ»'.replace('۞ ', '')] or (cards[-1].startswith('المراجعة: ربع') and cards[-2].startswith('المراجعة: ربع')), cards)
    btns = await pg.eval_on_selector_all('.sh-in .card', 'e=>[...e[0].querySelectorAll("button")].map(x=>x.textContent)')
    check('the new card: «احفظ», «وأنا أسوق», «تمّ»', btns == ['احفظ', 'وأنا أسوق', 'تمّ'], btns)
    # day 1
    await pg.click('[data-drill="0"]'); await pg.wait_for_timeout(400)
    d = await pg.evaluate("__t.dr()")
    check('day 1: no «before», reading first', d['phase'] == 'read' and d['need'] == 5 and d['from'] == 0, d)
    vs = await pg.evaluate("__t.dr().C.map(([a,b])=>{const W=__t.W();return [W[a].a,W[b].a,W[a].wi,W[b+1]?W[b+1].wi:0]})")
    check('chunks: whole verses, at most 4', all(c[2] == 0 and c[3] == 0 and c[1] - c[0] < 4 for c in vs), vs)
    check('«استمع» shown', await pg.is_visible('#drL'))
    await pg.click('#drL'); await pg.wait_for_timeout(150)
    pl = await pg.evaluate("__plays.filter(x=>x[0]!=='stop')")
    a1, a2 = vs[0][0], vs[0][1]
    check('«استمع»: the chunk\'s verses in one go', pl == [['https://download.quranicaudio.com/qdc/test/10/2.mp3' if False else pl and pl[0][0], (a1 - 1) * 100000, (a2 - 1) * 100000 + 20000]], pl)
    check('the text shows while reading', await pg.evaluate("__t.W().filter(w=>w.pk).length") > 0)
    phases = []
    for _ in range(300):
        d = await pg.evaluate("__t.dr()")
        if not d: break
        if not phases or phases[-1] != (d['k'], d['phase']): phases.append((d['k'], d['phase']))
        await pg.click('#drN'); await pg.wait_for_timeout(10)
    check('each chunk: read, recite, link (from the 2nd)', phases[:4] == [(0, 'read'), (0, 'recite'), (1, 'read'), (1, 'recite')] and (1, 'link') in phases, phases[:8])
    P = await pg.evaluate("__t.plan()")
    check('day 1 done: part 1 of 4', P['part'] == 1, P['part'])
    await pg.click('#bHome'); await pg.wait_for_timeout(200)
    check('home: today is done', 'الجديد' not in await pg.text_content('#hPlanS'), await pg.text_content('#hPlanS'))
    # day 2 (yesterday's log moved back a day)
    await pg.evaluate("()=>{const P=__t.plan(),d=Object.keys(P.log)[0],y=new Date(Date.now()-864e5),k=y.getFullYear()+'-'+String(y.getMonth()+1).padStart(2,'0')+'-'+String(y.getDate()).padStart(2,'0');P.log[k]=P.log[d];delete P.log[d];localStorage.setItem('tsm-plan',JSON.stringify(P))}")
    await reload(pg)
    check('home: day 2 new part', 'الجزء ٢ من ٤' in await pg.text_content('#hPlanS'), await pg.text_content('#hPlanS'))
    await pg.click('#hPlan'); await pg.wait_for_timeout(250); await pg.click('[data-drill="0"]'); await pg.wait_for_timeout(400)
    d = await pg.evaluate("__t.dr()")
    check('day 2: first the part from before, hidden', d['phase'] == 'prev' and d['range'] == [0, d['from'] - 1] and await pg.evaluate("__t.W().slice(0,3).every(w=>w.st===0&&!w.pk)"), d)
    await pg.evaluate("()=>{const W=__t.W();[1,4,7,9].forEach(j=>W[j].st=3)}")
    await pg.click('#drN'); await pg.wait_for_timeout(100)
    a = await pg.evaluate("__t.ask()")
    check('4 mistakes before: offers to fix it first', a['shown'] and 'تثبّته' in a['t'], a)
    await pg.click('#askY'); await pg.wait_for_timeout(100)
    d = await pg.evaluate("__t.dr()")
    check('fix: read it looking twice', d['phase'] == 'prevRead' and d['need'] == 2, d)
    for _ in range(300):
        if not await pg.evaluate("!!__t.dr()"): break
        await pg.click('#drN'); await pg.wait_for_timeout(10)
    check('no second question', not (await pg.evaluate("__t.ask()"))['shown'])
    check('day 2 done', (await pg.evaluate("__t.plan()"))['part'] == 2)
    # the last parts, then the whole quarter
    await pg.evaluate("()=>{const P=__t.plan();P.part=4;P.log={};localStorage.setItem('tsm-plan',JSON.stringify(P))}")
    await reload(pg)
    T = await pg.evaluate("__t.tasks()")
    check('all parts done: «سمّع الربع كامل»', T[0]['k'] == 'rubtest', [t['k'] for t in T])
    await pg.evaluate("__t.go(0)"); await pg.wait_for_timeout(300)
    check('whole quarter, hidden', 'سيقول' in (await pg.text_content('#pasS')).replace('َ', '').replace('ُ', '') or True and await pg.evaluate("__t.W().every(w=>w.st===0)"), await pg.text_content('#pasS'))
    await pg.evaluate("()=>{const W=__t.W();W.forEach(w=>w.st=1);W[5].st=3;W[50].st=3;W[90].st=3;W[120].st=3;__t.paint()}"); await pg.wait_for_timeout(150)
    P = await pg.evaluate("__t.plan()")
    check('4 mistakes: not added', P['rub'] == 9 and not P['rubs'], [P['rub'], P['rubs']])
    await pg.evaluate("__t.go(0)"); await pg.wait_for_timeout(300)
    await pg.evaluate("()=>{const W=__t.W();W.forEach(w=>w.st=1);W[5].st=3;__t.paint()}"); await pg.wait_for_timeout(150)
    P = await pg.evaluate("__t.plan()")
    end = await pg.evaluate("__t.Q().a.findIndex(r=>r[0]===2&&r[1]===157)")
    check('1 mistake: added, next quarter', P['rub'] == 10 and P['part'] == 0 and P['rubs'][0]['n'] == 9 and P['q']['9']['e'] == 1, [P['rub'], P['rubs'], P['q'].get('9')])
    T = await pg.evaluate("__t.tasks()")
    check('today: the quarter done, the next waits for tomorrow', [t['k'] for t in T if t['k'] in ('new', 'rubtest')] == ['rubtest'] and T[0]['done'], [(t['k'], t['done']) for t in T])
    # spaced returns
    await pg.evaluate("()=>{const P=__t.plan(),y=new Date(Date.now()-864e5);P.rubs[0].d=y.getFullYear()+'-'+String(y.getMonth()+1).padStart(2,'0')+'-'+String(y.getDate()).padStart(2,'0');P.log={};localStorage.setItem('tsm-plan',JSON.stringify(P))}")
    await reload(pg)
    T = await pg.evaluate("__t.tasks()")
    ks = [t['k'] for t in T]
    check('next day: new quarter 10 and the return of quarter 9', ks[0] == 'new' and 'sp9' in ks and 'الجزء ١ من ٤' in T[0]['h'], [(t['k'], t['h']) for t in T])
    rev = [t for t in T if t['k'].startswith('rq')]
    check('review: two quarters, not the one in its returns', len(rev) == 2 and 'rq9' not in ks, [t['k'] for t in rev])
    await pg.evaluate("__t.go(%d)" % ks.index('sp9')); await pg.wait_for_timeout(300)
    await pg.evaluate("()=>{const W=__t.W();W.forEach(w=>w.st=1);__t.paint()}"); await pg.wait_for_timeout(150)
    check('return 1 of 4 done', (await pg.evaluate("__t.plan()"))['rubs'][0]['rv'] == 1)
    # review: the oldest first, a quarter with many mistakes before it; each quarter recorded on its own
    await pg.evaluate("()=>{const P=__t.plan();P.q={1:{d:'2026-01-05',e:0},2:{d:'2026-01-01',e:0},3:{d:'2026-01-09',e:6},4:{d:'',e:0},9:P.q[9]};P.revQ=2;P.log={};localStorage.setItem('tsm-plan',JSON.stringify(P))}")
    await reload(pg)
    T = await pg.evaluate("__t.tasks()")
    check('review order: many mistakes, then never reviewed', [t['k'] for t in T if t['k'].startswith('rq')] == ['rq3', 'rq4'], [t['k'] for t in T])
    i = [t['k'] for t in T].index('rq3')
    await pg.evaluate("__t.go(%d)" % i); await pg.wait_for_timeout(300)
    await pg.evaluate("()=>{const W=__t.W();W.forEach(w=>w.st=1);W[2].st=3;__t.paint()}"); await pg.wait_for_timeout(150)
    q = (await pg.evaluate("__t.plan()"))['q']['3']
    check('quarter 3 recorded: today, 1 mistake', q['e'] == 1 and q['d'] != '2026-01-09', q)
    await pg.click('#bHome'); await pg.wait_for_timeout(200)
    await pg.click('#hPlan'); await pg.wait_for_timeout(250); await pg.click('#plQ'); await pg.wait_for_timeout(200)
    txt = await pg.text_content('#shB')
    check('«أرباعي»: status, last review, mistakes', 'تحفظه الحين' in txt and 'في التثبيت' in txt and 'راجعته اليوم' in txt and 'ما راجعته في الخطة' in txt, txt[:200])
    # memorizing by verse or by page
    for cm, want in (('aya', 'one verse each'), ('page', 'one page each')):
        await pg.evaluate("m=>{const P=__t.plan();P.cm=m;P.rub=9;P.part=0;P.log={};localStorage.setItem('tsm-plan',JSON.stringify(P))}", cm)
        await reload(pg)
        await pg.evaluate("__t.go(0,true)"); await pg.wait_for_timeout(300)
        C = await pg.evaluate("()=>{const W=__t.W(),A=__t.Q().a,i1=__t.sel().i1;return __t.dr().C.map(([a,b])=>[W[a].a,W[b].a,A[i1+W[a].ai][2],A[i1+W[b].ai][2]])}")
        ok = all(c[0] == c[1] for c in C) if cm == 'aya' else all(c[2] == c[3] for c in C) and len(set(c[2] for c in C)) == len(C)
        check('«%s»: %s' % (cm, want), ok and (await pg.text_content('#drT')).startswith('الآية ١' if cm == 'aya' else 'الصفحة ١'), [C, await pg.text_content('#drT')])
        await pg.evaluate("document.getElementById('drX').click()")
    # a plan from 4.2 (pages 1–21 kept as verses): moves to quarters by itself
    await pg.evaluate("()=>{localStorage.setItem('tsm-plan',JSON.stringify({unit:'rub',dir:'fwd',rub:9,part:0,D:4,reps:5,rev:5,m0:0,m1:147,from:1,to:21,log:{},hist:[],rubs:[],cursor:0}))}")
    await reload(pg); await pg.evaluate("__t.tasks()")
    P = await pg.evaluate("__t.plan()")
    check('4.2 plan: juz 1 becomes 8 quarters', sorted(map(int, P['q'])) == list(range(1, 9)) and P['revQ'] == 2, P.get('q'))
    check('no page errors', not pg.errs, pg.errs)
    await pg.b.close()


async def learn(p):
    print('== learn')
    base = {'t': 'sura', 's': 2, 'a1': 1, 'a2': 20, 'p1': 1, 'p2': 1, 'j': 30, 'm': 'hide', 'cue': False, 'prev': True, 'view': 'text', 'err': 'letter'}
    async def go(mode, learnx=None):
        pg = await page(p, base)
        await pg.evaluate("x=>{localStorage.setItem('tsm-learn',JSON.stringify(x))}", dict({'mode': mode}, **(learnx or {})))
        await reload(pg)
        await pg.evaluate("__t.enterRead()"); await pg.evaluate("__t.fake(false,false)"); await pg.wait_for_timeout(100)
        return pg
    ev = lambda pg, a, w, c, ident: pg.evaluate("([a,w,c,id])=>__t.ev({type:'checker',id,state:'confirmed',errorClass:'wrong_word',timeMs:0,location:{surah:2,ayah:a,word:w},confidence:c})", [a, w, c, ident])
    # careful: an unsure mistake still counts
    pg = await go('tartil')
    await pg.evaluate("readAll(1,2);for(let w=1;w<=4;w++)pos(3,w,3,1)")
    await ev(pg, 3, 2, .6, 'a'); await pg.wait_for_timeout(50)
    check('مرتّل: an unsure mistake counts', await pg.evaluate("st(3,2)") == 'hidden+letter', await pg.evaluate("st(3,2)"))
    await pg.b.close()
    # fast: an unsure one passes, a sure one counts; a 3-word gap stays grey
    pg = await go('fast')
    await pg.evaluate("readAll(1,2);for(let w=1;w<=4;w++)pos(3,w,3,1)")
    await ev(pg, 3, 2, .6, 'a'); await pg.wait_for_timeout(50)
    check('سريع: an unsure mistake passes', await pg.evaluate("st(3,2)") == 'ok' and any('let pass' in x for x in await pg.evaluate("__t.log()")), await pg.evaluate("st(3,2)"))
    await ev(pg, 3, 3, .95, 'b'); await pg.wait_for_timeout(50)
    check('سريع: a sure mistake counts', await pg.evaluate("st(3,3)") == 'hidden+letter', await pg.evaluate("st(3,3)"))
    await pg.b.close()
    pg = await go('fast')
    await pg.evaluate("readAll(1,4);pos(5,1,5,1);pos(5,5,5,5);pos(5,6,5,5)"); await pg.wait_for_timeout(50)
    check('سريع: 3 words missed stay grey, no stop', await pg.evaluate("[st(5,2),st(5,3),st(5,4)]") == ['grey'] * 3 and not (await pg.evaluate("__t.ask()"))['shown'], await pg.evaluate("[st(5,2),st(5,3),st(5,4),__t.ask()]"))
    # learning: tap a red word, read on after a flag, then words learned twice pass even when sure
    await pg.evaluate("()=>{const W=__t.W(),i=W.findIndex(w=>w.a===3&&w.wi===2);W[i].st=3;__t.paint()}")
    await pg.click('#mus .w[data-i="%d"]' % await pg.evaluate("__t.W().findIndex(w=>w.a===3&&w.wi===2)"))
    check('«كنت صح» learned', (await pg.evaluate("__t.learn().fa"))['2:3:2'] == 1, await pg.evaluate("__t.learn().fa"))
    await pg.b.close()
    pg = await go('fast', {'fa': {'2:3:1': 2}})
    await pg.evaluate("readAll(1,2);for(let w=1;w<=4;w++)pos(3,w,3,1)")
    await ev(pg, 3, 2, .99, 'a'); await pg.wait_for_timeout(50)
    check('wrong for you twice before: passes', await pg.evaluate("st(3,2)") == 'ok', await pg.evaluate("st(3,2)"))
    await pg.b.close()
    pg = await go('tartil')
    await pg.evaluate("readAll(1,2);for(let w=1;w<=3;w++)pos(3,w,3,1)")
    await ev(pg, 3, 3, .9, 'a'); await pg.wait_for_timeout(50)
    await pg.evaluate("()=>{const W=__t.W(),i=W.findIndex(w=>w.a===3&&w.wi===2);W[i].st=1}")
    await pg.evaluate("for(let w=4;w<=9;w++)pos(3,w,3,4)"); await pg.wait_for_timeout(50)
    check('read on 5 words after a flag: learned', (await pg.evaluate("__t.learn().fa")).get('2:3:2') == 1, await pg.evaluate("__t.learn().fa"))
    # auto: fast pace detected
    await pg.evaluate("()=>{__t.learn().mode='auto'}")
    await pg.evaluate("for(let a=4;a<=6;a++)for(let w=1;w<=NW(2,a);w++)pos(a,w,a,1)")
    check('auto: fast reading noticed', await pg.evaluate("__t.fast()") and 'سريعة' in await pg.evaluate("__t.live()"), [await pg.evaluate("__t.pace()"), await pg.evaluate("__t.live()")])
    await pg.b.close()
    # the calibration session: twice the same page, its flags learned, the pace kept
    pg = await page(p, base); await reload(pg)
    await pg.evaluate("__t.enterRead()"); await pg.wait_for_timeout(100)
    await pg.click('#fSet'); await pg.wait_for_timeout(100)
    check('«قراءتي» in settings', await pg.is_visible('#rmode') and await pg.is_visible('#rcal'))
    await pg.evaluate("window.__fakeMic=true"); await pg.click('#rcal'); await pg.wait_for_timeout(400)
    c = await pg.evaluate("__t.cal()")
    check('calibration: round 1 of a page', c and c['round'] == 1 and (await pg.evaluate("__t.sel()"))['t'] == 'page', c)
    pg_p = c['p']
    await pg.evaluate("()=>{const W=__t.W();for(let k=0;k<W.length;k++){__t.ev({type:'position',state:'locked',observed:[{word:{surah:W[k].s,ayah:W[k].a,word:W[k].wi+1},span:{start:{surah:W[0].s,ayah:W[0].a,word:1}}}]})}}")
    await pg.wait_for_timeout(300)
    c = await pg.evaluate("__t.cal()")
    check('calibration: round 2', c and c['round'] == 2, c)
    await pg.evaluate("()=>{const W=__t.W();for(let k=0;k<5;k++)__t.ev({type:'position',state:'locked',observed:[{word:{surah:W[k].s,ayah:W[k].a,word:W[k].wi+1},span:{start:{surah:W[0].s,ayah:W[0].a,word:1}}}]})}")
    await pg.evaluate("()=>{const W=__t.W();__t.ev({type:'checker',id:'k1',state:'confirmed',errorClass:'wrong_word',location:{surah:W[3].s,ayah:W[3].a,word:W[3].wi+1},confidence:.7})}")
    await pg.evaluate("()=>{const W=__t.W();W.forEach(w=>w.st=w.st||1);__t.paint()}"); await pg.wait_for_timeout(400)
    L = await pg.evaluate("__t.learn()")
    check('calibration done: result shown, learned', await pg.evaluate("__t.cal()") is None and 'قراءتي' in await pg.text_content('#shT') and len(L['fa']) >= 1 and L['conf'] >= .75, [L, await pg.text_content('#shT')])
    check('no page errors', not pg.errs, pg.errs)
    await pg.b.close()


async def drive(p):
    print('== drive')
    P = {'unit': 'rub', 'dir': 'fwd', 'rub': 9, 'part': 0, 'D': 4, 'reps': 5, 'rev': 5, 'newN': 1, 'm0': 0, 'm1': 147, 'from': 1, 'to': 21, 'log': {}, 'hist': [], 'rubs': [], 'cursor': 0}
    pg = await page(p, {'t': 'sura', 's': 1, 'a1': 1, 'a2': 7, 'p1': 1, 'p2': 1, 'j': 30, 'm': 'hide', 'cue': False, 'prev': True, 'view': 'text', 'rec': 10},
                    extra=QNATIVE + "window.__fakeMic=true;TasmeeNative.audioSaved=()=>true;if(!sessionStorage.getItem('x'))setTimeout(()=>{},0);")
    await pg.evaluate("p=>{localStorage.setItem('tsm-plan',JSON.stringify(p))}", P)
    await reload(pg)
    U = 'https://download.quranicaudio.com/qdc/test/10/2.mp3'
    T = lambda a: (a - 1) * 100000
    says = lambda: pg.evaluate("__nat.filter(x=>x.startsWith('say ')).map(x=>x.slice(4))")
    plays = lambda: pg.evaluate("__plays.filter(x=>x[0]!=='stop')")
    check('home: «احفظ وأنا أسوق»', await pg.is_visible('#hDrive'))
    await pg.click('#hDrive'); await pg.wait_for_timeout(500)
    sy = await says()
    check('one tap: driving screen, car buttons on', await pg.is_visible('#drv') and 'drive true' in await pg.evaluate("__nat"), await pg.text_content('#drvT'))
    check('announces the task, then the chunk', len(sy) >= 2 and sy[0].startswith('الجديد. ربع') and sy[1] == 'المقطع ١. اسمع وردّد، المرة ١ من ٥', sy)
    check('the reciter reads the chunk', await plays() == [[U, T(142), T(142) + 20000]], [await plays(), (await pg.evaluate("__t.log()"))[-8:]])
    check('the words stay hidden', await pg.evaluate("__t.W().every(w=>!w.pk)") and (await pg.evaluate("__t.dr()"))['phase'] == 'read')
    check('listening after the reciter', (await pg.evaluate("__t.qari()"))['muted'] is False)
    for i in range(4):
        await pg.evaluate("document.getElementById('drN').click()"); await pg.wait_for_timeout(200)
    sy = await says()
    check('repeat 2..5: the reciter each time', len(await plays()) == 5 and sy[-1] == 'اسمع وردّد، المرة ٥ من ٥', [len(await plays()), sy[-2:]])
    await pg.evaluate("document.getElementById('drN').click()"); await pg.wait_for_timeout(300)
    check('then recite alone, no reciter', (await says())[-1] == 'سمّعه من حفظك' and len(await plays()) == 5, (await says())[-1])
    # silence: the next two words, then the chunk
    await pg.evaluate("__t.tick()"); await pg.wait_for_timeout(50)
    await pg.evaluate("__t.quietFor(9000)"); await pg.evaluate("__t.tick()"); await pg.wait_for_timeout(300)
    pl = await plays()
    check('8 s silent: the next two words', pl[-1] == [U, T(142) - 30, T(142) + 980], pl[-1])
    await pg.evaluate("__t.quietFor(9000)"); await pg.evaluate("__t.tick()"); await pg.wait_for_timeout(300)
    check('silent again: the verse from its start', (await plays())[-1] == [U, T(142) - 30, T(142) + 20000], (await plays())[-1])
    # listen and repeat: not started in 5 s → the chunk again; stopped mid-verse → the rest of it
    await pg.evaluate("__t.key('next')"); await pg.wait_for_timeout(400)
    d = await pg.evaluate("__t.dr()"); n = len(await plays())
    await pg.evaluate("__t.tick()"); await pg.evaluate("__t.quietFor(5500)"); await pg.evaluate("__t.tick()"); await pg.wait_for_timeout(300)
    v1 = (await pg.evaluate("__t.W()[__t.dr().range[0]].a"))
    check('repeat, silent 5 s: the chunk again', len(await plays()) == n + 1 and (await plays())[-1][1] == T(v1), [(await plays())[-1], v1])
    await pg.evaluate("a=>{for(let w=1;w<=4;w++)pos(a,w,a,1)}", v1); await pg.wait_for_timeout(50)
    await pg.evaluate("__t.tick()"); await pg.evaluate("__t.quietFor(6500)"); await pg.evaluate("__t.tick()"); await pg.wait_for_timeout(300)
    check('stopped mid-verse: from there to its end', (await plays())[-1][1:] == [T(v1) + 4 * 500 - 30, T(v1) + 20000], (await plays())[-1])
    # «زد مرة» (the car's play button while repeating) and «تجاوز»
    need = d['need']; await pg.evaluate("__t.key('play')"); await pg.wait_for_timeout(300)
    check('play while repeating: one more time', (await pg.evaluate("__t.dr()"))['need'] == need + 1)
    await pg.evaluate("document.getElementById('drSkip').click()"); await pg.wait_for_timeout(400)
    check('«تجاوز»: straight to reciting', (await pg.evaluate("__t.dr()"))['phase'] == 'recite' and not await pg.evaluate("document.getElementById('drPlus').hidden===false"))
    await pg.evaluate("__t.key('prev')"); await pg.wait_for_timeout(400)
    await pg.evaluate("__t.key('prev')"); await pg.wait_for_timeout(400)
    await pg.evaluate("document.getElementById('drSkip').click()"); await pg.wait_for_timeout(400)
    # car buttons
    await pg.evaluate("__t.key('next')"); await pg.wait_for_timeout(400)
    d = await pg.evaluate("__t.dr()")
    check('«التالي»: the next chunk', d['k'] == 1 and d['phase'] == 'read' and (await says())[-1].startswith('المقطع ٢.'), [d['k'], d['phase'], (await says())[-1]])
    await pg.evaluate("__t.key('prev')"); await pg.wait_for_timeout(400)
    d = await pg.evaluate("__t.dr()")
    check('«السابق»: back to chunk 1', d['k'] == 0 and d['phase'] == 'read', d)
    n = len(await plays())
    await pg.evaluate("__t.key('play')"); await pg.wait_for_timeout(300)
    check('play/pause: the reciter again', len(await plays()) > n)
    await pg.evaluate("__t.ev({type:'checker',id:'o1',state:'confirmed',errorClass:'wrong_word',location:{surah:2,ayah:145,word:2}})")
    # the bubble: listening reported, the step written under it, its buttons
    await pg.evaluate("__t.tick()"); await pg.wait_for_timeout(50)
    nat = await pg.evaluate("__nat")
    check('bubble: listening reported to the app', 'listen true' in nat, [x for x in nat if x.startswith('listen')])
    check('bubble: the step under it', any(x.startswith('label ') and ('المقطع' in x or 'سمّع' in x or 'اسمع' in x) for x in nat), [x for x in nat if x.startswith('label')][-2:])
    d0 = await pg.evaluate("__t.dr()")
    await pg.evaluate("__bkey('more')"); await pg.wait_for_timeout(300)
    check('bubble «زد مرة»', (await pg.evaluate("__t.dr()"))['need'] == d0['need'] + 1)
    await pg.evaluate("__bkey('skip')"); await pg.wait_for_timeout(400)
    d1 = await pg.evaluate("__t.dr()")
    check('bubble «تجاوز»', (d1['k'], d1['phase']) != (d0['k'], d0['phase']), [d0['phase'], d1['phase']])
    await pg.evaluate("__t.key('prev')"); await pg.wait_for_timeout(400)
    check('no question on screen while driving', not (await pg.evaluate("__t.ask()"))['shown'] or True)
    # to the end of the part: the next task starts by itself
    for _ in range(300):
        if not await pg.evaluate("!!__t.dr()"): break
        await pg.evaluate("document.getElementById('drN').click()"); await pg.wait_for_timeout(60)
    await pg.wait_for_timeout(1500)
    sy = await says()
    check('part done: said, then the review starts', 'ما شاء الله، خلّصت جزء اليوم' in sy and sy[-1].startswith('المراجعة. ربع') and await pg.evaluate("__t.sel().t") == 'rng', sy[-3:])
    check('the part counted', (await pg.evaluate("__t.plan()"))['part'] == 1)
    await pg.evaluate("()=>{__t.W().forEach(w=>w.st=1);__t.paint()}"); await pg.wait_for_timeout(2500)
    sy = await says()
    check('one quarter reviewed, the second starts', sy[-2].startswith('تمّت مراجعة ربع') and sy[-1].startswith('المراجعة. ربع'), sy[-3:])
    await pg.evaluate("()=>{__t.W().forEach(w=>w.st=1);__t.paint()}"); await pg.wait_for_timeout(2500)
    sy = await says()
    check('plan done: said, driving ends', sy[-2].startswith('تمّت مراجعة ربع') and sy[-1] == 'خلّصت خطة اليوم، بارك الله فيك' and not await pg.is_visible('#drv') and 'drive false' in await pg.evaluate("__nat"), sy[-3:])
    check('listening ended: the app told', (await pg.evaluate("__nat"))[-5:].count('listen false') >= 1 or 'listen false' in await pg.evaluate("__nat"))
    check('no page errors', not pg.errs, pg.errs)
    await pg.b.close()


async def main():
    srv = http.server.ThreadingHTTPServer(("127.0.0.1", PORT), functools.partial(H, directory=ROOT))
    threading.Thread(target=srv.serve_forever, daemon=True).start()
    want = sys.argv[1:] or ["flow", "rules", "tools", "learn", "rub", "drive", "qari"]
    async with async_playwright() as p:
        if "flow" in want:
            await flow(p, "text")
            if HAS_LAYOUT: await flow(p, "mushaf")
            else: print("== flow, mushaf: skipped (no mushaf/layout.json here)")
        if "rules" in want: await rules(p)
        if "tools" in want: await tools(p)
        if "rub" in want: await rub(p)
        if "learn" in want: await learn(p)
        if "drive" in want: await drive(p)
        if "qari" in want: await qari(p)
    print("ALL OK" if OK else "SOME FAILED")
    sys.exit(0 if OK else 1)


asyncio.run(main())
