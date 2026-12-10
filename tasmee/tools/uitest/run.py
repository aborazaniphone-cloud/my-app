#!/usr/bin/env python3
"""Tasmee: interface tests with a simulated engine (no microphone, no model).

The page runs in Chromium at phone size, exactly the files of the APK. A test hook (the page opened with ?test)
puts it in the listening state, and the engine's events are fed by hand, so every rule can be tried in seconds:
  flow   «اقرأ من أي موضع» from the home screen: shared opening, first lock, the page opening, pages added,
         a slip to another place, a deliberate move, a wrong word with the reader's own voice kept, the summary,
         and the phone's back button. Run once with the running text and once with the printed pages.
  rules  the tracking rules of a chosen passage (late engine, missed words, jumps, withdrawn and owed words…).
  tools  plan, linking drill, summaries, similar verses and their quiz, backup, typing mode.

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


async def page(p, sel=None, scheme="light"):
    b = await p.chromium.launch()
    ctx = await b.new_context(viewport={"width": 390, "height": 844}, device_scale_factor=2, color_scheme=scheme, timezone_id="Asia/Riyadh", locale="ar-SA")
    pg = await ctx.new_page()
    pg.errs = []
    pg.on("pageerror", lambda e: pg.errs.append(str(e)))
    pg.on("console", lambda m: m.type == "error" and "Failed to load resource" not in m.text and pg.errs.append("console: " + m.text))
    await pg.route("**/qpc/p*.woff2", lambda route: route.fulfill(status=200, body=FONT, headers={"content-type": "font/woff2", "access-control-allow-origin": "*"}))
    await pg.add_init_script(NATIVE + "if(!sessionStorage.getItem('x')){sessionStorage.setItem('x',1);localStorage.clear();localStorage.setItem('tsm-sel',JSON.stringify(%s))}" % json.dumps(sel or SEL))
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
    await pg.fill('#plF','1'); await pg.fill('#plT','5'); await pg.select_option('#plR','2'); await pg.click('#plOk'); await pg.wait_for_timeout(250)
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
    await pg.click('[data-go$="-rev"]'); await pg.wait_for_timeout(300)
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


async def main():
    srv = http.server.ThreadingHTTPServer(("127.0.0.1", PORT), functools.partial(H, directory=ROOT))
    threading.Thread(target=srv.serve_forever, daemon=True).start()
    want = sys.argv[1:] or ["flow", "rules", "tools"]
    async with async_playwright() as p:
        if "flow" in want:
            await flow(p, "text")
            if HAS_LAYOUT: await flow(p, "mushaf")
            else: print("== flow, mushaf: skipped (no mushaf/layout.json here)")
        if "rules" in want: await rules(p)
        if "tools" in want: await tools(p)
    print("ALL OK" if OK else "SOME FAILED")
    sys.exit(0 if OK else 1)


asyncio.run(main())
