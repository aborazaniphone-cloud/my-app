// ناشر — helpers that run inside the Haraj website (in the app's own browser).
// Java calls: NS.fill(ad), NS.startAdd(), NS.put(text), NS.refresh(), NS.remove(), NS.market(), NS.myAds(), NS.dump()
// Answers go back through the «Nasher» bridge. Haraj's final publish button is pressed only by NS.play(…, true)
// and NS.smartSubmit(), both after his «انشر» (or the queue he set up).
(function () {
  var T0 = Date.now();
  function L(s) { try { Nasher.log(((Date.now() - T0) / 1000).toFixed(1) + 's ' + s); } catch (e) {} }
  function sleep(ms) { return new Promise(function (r) { setTimeout(r, ms); }); }
  function clean(s) { return String(s == null ? '' : s).replace(/\s+/g, ' ').trim(); }
  function digits(s) {
    var o = '';
    for (var ch of String(s)) {
      var c = ch.codePointAt(0);
      if (c >= 0x660 && c <= 0x669) o += String(c - 0x660);
      else if (c >= 0x6F0 && c <= 0x6F9) o += String(c - 0x6F0);
      else o += ch;
    }
    return o;
  }

  // every element, shadow roots included
  function all(root, out) {
    out = out || [];
    (root || document).querySelectorAll('*').forEach(function (e) {
      out.push(e);
      if (e.shadowRoot) all(e.shadowRoot, out);
    });
    return out;
  }
  function rect(e) { try { return e.getBoundingClientRect(); } catch (x) { return { width: 0, height: 0, top: 0, bottom: 0 }; } }
  function vis(e) { var r = rect(e); return r.width > 0 && r.height > 0; }
  function label(e) { return clean(e.innerText || (e.getAttribute && (e.getAttribute('aria-label') || e.getAttribute('title'))) || ''); }
  function clickable(e) {
    var t = String(e.tagName || '').toLowerCase();
    if (t == 'button' || t == 'a') return true;
    if (!e.getAttribute) return false;
    var r = e.getAttribute('role');
    return r == 'button' || r == 'menuitem' || r == 'link' || e.hasAttribute('onclick');
  }
  // visible clickable things whose short text matches re (the innermost one wins)
  function clicks(re, maxLen) {
    maxLen = maxLen || 30;
    var hits = all().filter(function (e) {
      if (!clickable(e) || !vis(e)) return false;
      var t = label(e);
      return t.length > 0 && t.length <= maxLen && re.test(t);
    });
    return hits.filter(function (e) { return !hits.some(function (o) { return o !== e && e.contains(o); }); });
  }
  async function press(e, why) {
    var r = rect(e);
    if (r.top < 0 || r.bottom > innerHeight) { e.scrollIntoView({ block: 'center' }); await sleep(450); }
    e.click();
    L(why);
  }
  async function until(f, ms) {
    var t = Date.now();
    while (Date.now() - t < ms) { var x = f(); if (x) return x; await sleep(200); }
    return null;
  }
  function pageText() { return document.body ? document.body.innerText : ''; }

  // ---------------------------------------------------------------- writing into fields
  function setVal(el, v) {
    if (el.isContentEditable) {
      el.focus();
      document.execCommand('selectAll', false, null);
      document.execCommand('insertText', false, v);
      el.dispatchEvent(new Event('input', { bubbles: true }));
      return;
    }
    var proto = el.tagName == 'TEXTAREA' ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype;
    var d = Object.getOwnPropertyDescriptor(proto, 'value');
    el.focus(); d.set.call(el, v);
    el.dispatchEvent(new Event('input', { bubbles: true }));
    el.dispatchEvent(new Event('change', { bubbles: true }));
    el.dispatchEvent(new Event('blur', { bubbles: true }));
  }
  function typable(e) {
    var t = String(e.tagName || '').toLowerCase();
    if (t == 'textarea') return true;
    if (e.isContentEditable && t != 'body') return true;
    if (t != 'input') return false;
    var ty = String(e.type || 'text').toLowerCase();
    return /^(text|search|number|tel|)$/.test(ty);
  }
  // what a field is called: placeholder, aria-label, name/id, its <label>, the text just before it
  function nameOf(e) {
    var bits = [e.placeholder, e.getAttribute && e.getAttribute('aria-label'), e.name, e.id,
      e.getAttribute && e.getAttribute('data-placeholder')];
    try {
      if (e.id) { var lb = document.querySelector('label[for="' + e.id + '"]'); if (lb) bits.push(lb.innerText); }
      var p = e.closest && e.closest('label'); if (p) bits.push(p.innerText);
      var box = e.parentElement;
      for (var i = 0; i < 3 && box; i++, box = box.parentElement) {
        var t = clean(box.innerText);
        if (t && t.length < 60) { bits.push(t); break; }
      }
    } catch (x) {}
    return clean(bits.filter(Boolean).join(' | '));
  }
  var KIND = {
    title: /عنوان|title|اسم السلعة|اسم المنتج/i,
    body: /وصف|تفاصيل|نص الإعلان|نص الاعلان|محتوى|description|body|details/i,
    price: /سعر|السعر|price|المبلغ/i
  };
  function fields() { return all().filter(function (e) { return typable(e) && vis(e) && !e.disabled && !e.readOnly; }); }
  function field(kind) {
    var fs = fields(), re = KIND[kind];
    var named = fs.filter(function (e) { return re.test(nameOf(e)); });
    if (kind == 'body') {
      var ta = named.filter(function (e) { return e.tagName == 'TEXTAREA' || e.isContentEditable; });
      if (ta.length) return ta[0];
      var any = fs.filter(function (e) { return e.tagName == 'TEXTAREA' || e.isContentEditable; });
      return named[0] || (any.length == 1 ? any[0] : null);
    }
    if (kind == 'price') {
      if (named.length) return named[0];
      var num = fs.filter(function (e) { return e.tagName == 'INPUT' && e.type == 'number'; });
      return num.length == 1 ? num[0] : null;
    }
    // title: a one-line field, not the price/search box
    var one = named.filter(function (e) { return e.tagName == 'INPUT' && !KIND.price.test(nameOf(e)) && !/بحث|search/i.test(nameOf(e)); });
    return one[0] || null;
  }
  function filled(e) { return clean(e.isContentEditable ? e.innerText : e.value).length > 0; }

  // the photos: one at a time from the app (as base64), handed to the page's file box
  function fileBoxes() {
    return all().filter(function (e) {
      if (e.tagName != 'INPUT' || e.type != 'file' || e.disabled) return false;
      var acc = String(e.accept || '');
      if (/video|mp4|mov/i.test(acc) && !/image/i.test(acc)) return false; // the video box is not for photos
      return !acc || /image|jpg|jpeg|png|\*/i.test(acc);
    });
  }
  function isVideoBox(e) { return /video|mp4|mov/i.test(String(e.accept || '')) && !/image/i.test(String(e.accept || '')); }

  // a real finger on the screen (Android taps the spot): file pickers open only for a real tap
  async function realTap(e, why) {
    e.scrollIntoView({ block: 'center' });
    await sleep(500);
    var r = rect(e);
    Nasher.tap(r.left + r.width / 2, r.top + r.height / 2, innerWidth);
    L('👆 ' + why);
    await sleep(400);
  }

  // ✅ the «أتعهد بدفع العمولة» box (and any terms box next to it)
  var PLEDGE = /عمولة|العمولة|أتعهد|اتعهد|أقر|اقر|أوافق على|اوافق على|الشروط|شروط الاستخدام/;
  function checkLabel(e) {
    var t = nameOf(e);
    if (!t && e.parentElement) t = clean(e.parentElement.innerText);
    return t;
  }
  function pledgeBoxes() {
    return all().filter(function (e) {
      var box = (e.tagName == 'INPUT' && e.type == 'checkbox') || (e.getAttribute && e.getAttribute('role') == 'checkbox');
      return box && PLEDGE.test(checkLabel(e));
    });
  }
  function isChecked(e) { return e.tagName == 'INPUT' ? e.checked : e.getAttribute('aria-checked') == 'true'; }
  async function tickPledge() {
    try { if (!Nasher.pledgeOk()) { L('✋ التعهد ما علّمته — علّمه بنفسك، أو شغّل «أوافق على التعهد تلقائياً» في الإعدادات'); return false; } } catch (x) {}
    var n = 0, bs = pledgeBoxes();
    for (var i = 0; i < bs.length; i++) {
      var b = bs[i];
      if (isChecked(b)) continue;
      var lb = b.id ? document.querySelector('label[for="' + b.id + '"]') : null;
      (vis(b) ? b : (lb || b.closest('label') || b.parentElement || b)).click();
      await sleep(300);
      if (!isChecked(b) && b.tagName == 'INPUT') { b.checked = true; b.dispatchEvent(new Event('change', { bubbles: true })); }
      n++;
    }
    if (n) L('✅ علّمت على التعهد');
    return n;
  }
  function photoFile(i) {
    var b64 = Nasher.photo(i);
    if (!b64) return null;
    var bin = atob(b64), bytes = new Uint8Array(bin.length);
    for (var k = 0; k < bin.length; k++) bytes[k] = bin.charCodeAt(k);
    return new File([bytes], 'nasher_' + (i + 1) + '.jpg', { type: 'image/jpeg' });
  }
  async function uploadPhotos() {
    var n = Nasher.photoCount();
    if (!n) return 0;
    var box = fileBoxes()[0];
    if (!box) return -1;
    if (box.getAttribute('data-nasher') == 'done') return -2;
    var dt = new DataTransfer(), got = 0;
    var many = box.multiple;
    for (var i = 0; i < n; i++) {
      var f = photoFile(i);
      if (!f) continue;
      dt.items.add(f); got++;
      if (!many) break; // a single-file box: the rest go through the phone's picker («🖼 الصور»)
    }
    if (!got) return 0;
    box.files = dt.files;
    box.dispatchEvent(new Event('input', { bubbles: true }));
    box.dispatchEvent(new Event('change', { bubbles: true }));
    box.setAttribute('data-nasher', 'done');
    return got;
  }

  // ---------------------------------------------------------------- publish (stops before the last button)
  async function fill(ad) {
    try {
      var done = [], left = [];
      var plan = [['title', ad.title, 'العنوان'], ['body', ad.body, 'الوصف'], ['price', ad.price, 'السعر']];
      for (var i = 0; i < plan.length; i++) {
        var k = plan[i];
        if (!k[1]) continue;
        var f = field(k[0]);
        if (!f) { left.push(k[2]); continue; }
        if (filled(f) && clean(f.value || f.innerText) == clean(k[1])) { done.push(k[2] + ' (موجود)'); continue; }
        setVal(f, k[1]);
        done.push(k[2]);
        await sleep(250);
      }
      var up = await uploadPhotos();
      if (up > 0) done.push(up + ' صورة');
      else if (up == -1 && Nasher.photoCount() > 0) left.push('الصور (ما لقيت خانة الصور في هذي الصفحة)');
      var msg = (done.length ? '✅ عبّيت: ' + done.join('، ') : 'ما لقيت خانات أعبّيها في هذي الصفحة')
        + (left.length ? '\n⚠️ باقي: ' + left.join('، ') : '')
        + '\n👆 اختر القسم والمدينة بنفسك، وراجع الإعلان، واضغط زر النشر في حراج.';
      L(msg);
      Nasher.filled(done.length, msg);
    } catch (e) { L('⛔ ' + e); Nasher.filled(0, '⛔ ' + e); }
  }

  // ---------------------------------------------------------------- 🧠 publish with no learnt steps (3.4)
  // «أضف عرض» → its type → the pledge (only with his ✅ in ⚙️) → photos → the one form every type shares:
  // title, section ▸ subsection ▸ sub-subsection (Haraj's own lists), phone, price, details. Stops before «إنشاء الإعلان».
  function sSay(m) { L('🧠 ' + m); }
  function secButtons() {
    var t = document.querySelector('input[placeholder*="هوندا"]');
    return Array.prototype.filter.call(document.querySelectorAll('button[id^="headlessui-listbox-button"]'), function (b) { return t && (t.compareDocumentPosition(b) & 4); });
  }
  async function sChoose(i, want) {
    var b = secButtons()[i];
    if (!b) return 'no-list';
    if (clean(label(b)) == clean(want)) return 'ok';
    b.click(); await sleep(800);
    var o = Array.prototype.filter.call(document.querySelectorAll('[role=option]'), function (x) { return clean(x.innerText) == clean(want); })[0];
    if (!o) { try { document.activeElement.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true })); } catch (x) {} return 'no-option'; }
    o.click(); await sleep(1000);
    return 'ok';
  }
  // Arabic one way, for matching an option's name to the ad's words
  function sNorm(t) {
    return digits(String(t || '')).replace(/[\u064B-\u0652\u0640]/g, '').replace(/[أإآ]/g, 'ا').replace(/ة/g, 'ه').replace(/ى/g, 'ي').toLowerCase();
  }
  // how much the ad says this option: a year must be in it as is; words of 2+ letters (with or without «ال»)
  function sScore(name, said) {
    var n = sNorm(name), sc = 0;
    if (/^(19|20)\d\d$/.test(n)) return new RegExp('(^|\\D)' + n + '(\\D|$)').test(said) ? 3 : 0;
    n.split(/[^\u0600-\u06FFa-z0-9]+/).forEach(function (w) {
      w = w.replace(/^ال/, '');
      if (w.length < 2 || /^(و|في|من|مع|الكل|اخرى|أخرى)$/.test(w)) return;
      if (new RegExp('(^|[^\u0600-\u06FFa-z0-9])(ال|و|بال)?' + w + '([^\u0600-\u06FFa-z0-9]|$)').test(said)) sc++;
    });
    return sc;
  }
  // he picks list k himself (it was «الكل» or the name wasn't there): wait for him, up to 3 minutes
  async function sWaitHim(k, msg) {
    try { Nasher.smartWait(msg); } catch (x) {}
    var t0 = Date.now();
    while (Date.now() - t0 < 180000) {
      await sleep(1000);
      var b = secButtons()[k];
      if (b && !/^(الكل|كل الموديلات|اختر)$/.test(clean(label(b))) && !document.querySelector('[role=listbox]')) { sSay('تمام، أكمل'); await sleep(800); return true; }
    }
    Nasher.smartReady(false, 'ما اخترت القسم خلال ٣ دقايق');
    return false;
  }

  async function smartPost(ad, type, path) {
    try {
      var t0 = Date.now(), photosTried = false;
      while (Date.now() - t0 < 60000) {
        var txt = pageText();
        if (/عرض غير مكتمل/.test(txt)) { var no = clicks(/^لا$/, 6)[0]; if (no) { await press(no, 'أبدأ إعلان جديد'); await sleep(1500); continue; } }
        var pick = document.querySelector('[data-testid="post-type-' + type + '"]');
        if (pick) { await press(pick, 'النوع'); await sleep(1500); continue; }
        var boxes = Array.prototype.filter.call(document.querySelectorAll('input[type=checkbox][name^=agree]'), function (x) { return !x.checked; });
        if (/إتفاقية الرسوم|اتفاقية الرسوم/.test(txt) && boxes.length) {
          var ok = false; try { ok = Nasher.pledgeOk(); } catch (x) {}
          if (!ok) { Nasher.smartReady(false, 'التعهد: علّمه بنفسك واضغط «إستمرار»، أو شغّل «أوافق على التعهد» في الإعدادات'); return; }
          for (var k = 0; k < boxes.length; k++) { await press(boxes[k], 'التعهد'); await sleep(300); }
        }
        if (/تحميل الصور/.test(txt) && !document.querySelector('input[placeholder*="هوندا"]') && !photosTried) {
          photosTried = true;
          var n = 0; try { n = Nasher.photoCount(); } catch (x) {}
          var up = await uploadPhotos();
          if (up > 0) { sSay('رفعت ' + up + ' صورة'); await sleep(2500 + 1500 * up); }
          else if (n > 0) {
            // Haraj's box only appears on a real tap of «اختر الصور»: the app then hands over this ad's photos
            var pb = clicks(/^(اختر الصور|اختر صور|إضافة صور|اضافة صور|أضف صور|اضف صور|رفع الصور|إضافة الصور)$/, 20)[0];
            if (pb) {
              var before = document.querySelectorAll('img').length;
              await realTap(pb, '«' + label(pb) + '»');
              var shown = await until(function () { return document.querySelectorAll('img').length > before ? 1 : null; }, 20000);
              sSay(shown ? 'الصور ظهرت' : '⚠️ الصور ما ظهرت في الصفحة — شيك عليها');
              await sleep(2000 + 800 * n);
            } else sSay('⚠️ ما لقيت زر «اختر الصور» — أضف الصور بنفسك');
          }
          continue;
        }
        var go = clicks(/^إستمرار\s*»?$|^استمرار\s*»?$/, 20)[0];
        if (go && !document.querySelector('input[placeholder*="هوندا"]')) { await press(go, 'إستمرار'); await sleep(1800); continue; }
        if (document.querySelector('input[placeholder*="هوندا"]')) break;
        await sleep(1000);
      }
      var title = document.querySelector('input[placeholder*="هوندا"]');
      if (!title) { Nasher.smartReady(false, 'ما وصلت لنموذج الإعلان'); return; }
      setVal(title, ad.title); await sleep(300);
      // the sections: Haraj's own names, one list after the other
      for (var i = 0; i < path.length; i++) {
        var r = await sChoose(i, path[i]);
        if (r != 'ok' && !(await sWaitHim(i, 'اختر «' + path[i] + '» بنفسك، وأكمل أنا'))) return;
      }
      // the lists after it (a 4th section, a car's model, its year): the option the ad's words say, else he picks
      for (var k = path.length; k < 6; k++) {
        await sleep(600);
        var bs = secButtons();
        if (k >= bs.length) break;
        if (!/^(الكل|كل الموديلات|اختر)$/.test(clean(label(bs[k])))) continue;
        bs[k].click(); await sleep(800);
        var opts = Array.prototype.filter.call(document.querySelectorAll('[role=option]'), function (x) { return !/^(الكل|كل الموديلات)$/.test(clean(x.innerText)); });
        var best = null, bestS = 0, said = sNorm(ad.title + ' ' + ad.title + ' ' + ad.body);
        opts.forEach(function (o) { var sc = sScore(clean(o.innerText), said); if (sc > bestS) { bestS = sc; best = o; } });
        if (best) { sSay('اخترت «' + clean(best.innerText) + '»'); best.click(); await sleep(1000); continue; }
        try { document.activeElement.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true })); } catch (x) {}
        await sleep(400);
        if (!(await sWaitHim(k, 'اختر «' + clean(label(bs[k])) + '» في القائمة رقم ' + (k + 1) + ' بنفسك، وأكمل أنا'))) return;
      }
      // price: its switch opens the box
      if (ad.price) {
        var priceBox = field('price');
        if (!priceBox) {
          var lab = Array.prototype.filter.call(document.querySelectorAll('label'), function (l) { return /تحديد السعر/.test(l.innerText || ''); })[0];
          var sw = lab && Array.prototype.filter.call(document.querySelectorAll('[role=switch]'), function (x) { return lab.compareDocumentPosition(x) & 4; })[0];
          if (sw && sw.getAttribute('aria-checked') != 'true') { sw.click(); await sleep(700); }
          priceBox = field('price');
        }
        if (priceBox) setVal(priceBox, ad.price);
        else sSay('ما لقيت خانة السعر — السعر في الوصف');
      }
      var det = document.querySelector('textarea');
      if (det) setVal(det, ad.body);
      await sleep(800);
      var make = clicks(/^إنشاء\s*(اﻹعلان|الإعلان|الاعلان)$/, 30)[0] || Array.prototype.filter.call(document.querySelectorAll('button[type=submit]'), function (b) { return /إنشاء/.test(b.innerText || ''); })[0];
      if (!make) { Nasher.smartReady(false, 'ما لقيت زر «إنشاء الإعلان»'); return; }
      if (make.disabled) { Nasher.smartReady(false, 'زر «إنشاء الإعلان» مقفل — باقي خانة ناقصة، شيك عليها'); return; }
      Nasher.smartReady(true, 'عبّيت كل شي: ' + path.join(' ← '));
    } catch (e) { Nasher.smartReady(false, String(e)); }
  }
  async function smartSubmit() {
    var make = clicks(/^إنشاء\s*(اﻹعلان|الإعلان|الاعلان)$/, 30)[0] || Array.prototype.filter.call(document.querySelectorAll('button[type=submit]'), function (b) { return /إنشاء/.test(b.innerText || ''); })[0];
    if (!make) { Nasher.smartReady(false, 'ما لقيت زر «إنشاء الإعلان»'); return; }
    await press(make, 'إنشاء الإعلان');
  }

  // from any Haraj page to the «add an ad» page
  async function startAdd() {
    var b = clicks(/^(\+\s*)?(أضف|اضف|إضافة|اضافة)\s*(إعلان|اعلان|عرض)|^(أعلن|اعلن)( الآن)?$|^(إعلان|عرض) جديد$/)[0];
    if (!b) { L('ما لقيت زر «أضف إعلان» — اضغطه بنفسك، وبعدها «🤖 عبّي»'); Nasher.addOpened(false); return; }
    await press(b, 'ضغط «' + label(b) + '»');
    Nasher.addOpened(true);
  }

  // a chip in the app: write this into the field he is standing on
  function put(text) {
    var a = document.activeElement;
    while (a && a.shadowRoot && a.shadowRoot.activeElement) a = a.shadowRoot.activeElement;
    if (!a || !typable(a)) { L('👆 اضغط على الخانة في الصفحة أول، بعدين الزر'); Nasher.toast('اضغط على الخانة في الصفحة أول'); return; }
    setVal(a, text);
    L('✍️ انكتب في «' + (nameOf(a).slice(0, 30) || 'الخانة') + '»');
  }

  // ---------------------------------------------------------------- refresh / delete one ad (its own page)
  var OK_WORDS = /^(تحديث|حدث|حدّث|نعم|تأكيد|تاكيد|موافق|أوافق|اوافق|متابعة|تم)$/;
  async function confirmIfAsked(re) {
    var b = await until(function () {
      var d = all().filter(function (e) {
        var t = String(e.tagName || '').toLowerCase(), r = e.getAttribute && e.getAttribute('role');
        return (t == 'dialog' || r == 'dialog' || r == 'alertdialog' || /modal|dialog|popup|sheet/i.test(String(e.className || ''))) && vis(e);
      });
      for (var i = d.length - 1; i >= 0; i--) {
        var bs = clicks(re, 20).filter(function (x) { return d[i].contains(x); });
        if (bs.length) return bs[bs.length - 1];
      }
      return null;
    }, 3500);
    if (b) { await press(b, 'أكّد «' + label(b) + '»'); return true; }
    return false;
  }
  function verdict(words) {
    var t = pageText();
    if (words.test(t)) return 'ok';
    var m = t.match(/[^\n]{0,60}(لا يمكن|لايمكن|يمكنك التحديث|بعد مرور|متبقي|انتظر|غير مسموح|تجاوزت)[^\n]{0,60}/);
    return m ? 'wait:' + clean(m[0]) : '';
  }
  // what an ad's page shows: «التعليقات (N)», the section path, the «N الإشعارات» link
  function facts() {
    try {
      var t = digits(pageText());
      var m = t.match(/التعليقات\s*\(\s*(\d+)\s*\)/);
      var notes = -1, notesUrl = '';
      Array.prototype.forEach.call(document.querySelectorAll('a'), function (a) {
        var l = digits(label(a));
        if (notes < 0 && l.length <= 25 && /الإشعارات|الاشعارات|التنبيهات/.test(l)) {
          var n = l.match(/\d+/);
          notes = n ? +n[0] : 0;
          notesUrl = a.href || '';
        }
      });
      // the path before the title: «كل الحراج › مستلزمات شخصية › عطورات › عود وبخور»
      var crumbs = [], as = Array.prototype.slice.call(document.querySelectorAll('a')), h1 = document.querySelector('h1');
      var i0 = -1;
      for (var i = 0; i < as.length; i++) if (label(as[i]) == 'كل الحراج') { i0 = i; break; }
      if (i0 >= 0 && h1) {
        for (var j = i0 + 1; j < as.length && crumbs.length < 6; j++) {
          if (!(as[j].compareDocumentPosition(h1) & Node.DOCUMENT_POSITION_FOLLOWING)) break; // past the title
          var x = label(as[j]);
          if (x && x.length <= 40) crumbs.push(x);
        }
      }
      var city = '', fee = '';
      Array.prototype.forEach.call(document.querySelectorAll('a[href]'), function (a) {
        var h = a.getAttribute('href') || '';
        if (!city && /^\/city\//.test(h)) city = label(a);
        if (!fee && /commission\.php\?postid=/.test(h)) fee = a.href;
      });
      Nasher.facts(JSON.stringify({ comments: m ? +m[1] : -1, notes: notes, notesUrl: notesUrl, crumbs: crumbs, city: city, feeUrl: fee }));
    } catch (e) { L('facts: ' + e); }
  }

  // 💸 a new price he approved: the ad's «تعديل», then its fields filled in (he presses save himself)
  async function edit(ad) {
    try {
      facts();
      var b = await until(function () { return clicks(/^(تعديل|تعديل الإعلان|تعديل الاعلان|تعديل العرض)$/, 20)[0]; }, 8000);
      if (!b) {
        var more = clicks(/^(⋮|⋯|…|\.\.\.|خيارات|المزيد|خيارات إضافية|إدارة الإعلان|ادارة الاعلان)$/, 20)[0];
        if (more) { await press(more, 'فتح الخيارات'); await sleep(800); b = clicks(/^(تعديل|تعديل الإعلان|تعديل الاعلان)$/, 20)[0]; }
      }
      if (!b) { Nasher.editOpened(false, 'ما لقيت زر «تعديل» في صفحة الإعلان (تأكد إنك داخل بحسابك)'); return; }
      await press(b, 'ضغط «' + label(b) + '»');
      Nasher.editOpened(true, 'فتحت صفحة التعديل');
      // a page that changes in place: fill it here (a full new page is filled from the app)
      var f = await until(function () { return field('price'); }, 9000);
      if (f) { await sleep(800); await fill(ad); }
    } catch (e) { Nasher.editOpened(false, String(e)); }
  }

  // 📊 «عرض إحصائيات الإعلان»: views, impressions, contact taps, calls, chats, comments, likes
  async function stats() {
    try {
      var b = clicks(/^عرض إحصائيات الإعلان$|^عرض احصائيات الاعلان$/, 30)[0];
      if (!b) return;
      await press(b, 'الإحصائيات');
      var ok = await until(function () { return /ملخص الإحصائيات/.test(pageText()) ? 1 : null; }, 5000);
      if (!ok) return;
      await sleep(600);
      var t = digits(pageText());
      t = t.slice(t.indexOf('ملخص الإحصائيات'));
      var names = { views: 'المشاهدات', shows: 'الظهور', taps: 'نقرات التواصل', calls: 'المكالمات', chats: 'المحادثات', comments: 'التعليقات', likes: 'الإعجابات' };
      var out = {}, any = false;
      Object.keys(names).forEach(function (k) {
        var m = t.match(new RegExp('([\\d,]+)\\s*' + names[k]));
        if (m) { out[k] = +m[1].replace(/,/g, ''); any = true; }
      });
      if (any) Nasher.stats(JSON.stringify(out));
    } catch (e) { L('stats: ' + e); }
  }

  // 💬 /chat: the conversations under «غير مقروء»
  async function unread() {
    try {
      var b = await until(function () { return clicks(/^غير مقروء$/, 12)[0]; }, 6000);
      if (!b) { Nasher.unread('[]', 'ما لقيت «غير مقروء»'); return; }
      await press(b, 'غير مقروء');
      await sleep(2500);
      var who = [];
      Array.prototype.forEach.call(document.querySelectorAll('h2'), function (h) { if (vis(h) && label(h)) who.push(label(h).slice(0, 40)); });
      Nasher.unread(JSON.stringify(who), '');
    } catch (e) { Nasher.unread('[]', String(e)); }
  }

  async function refresh() {
    try {
      facts();
      var before = verdict(/تم التحديث|تم تحديث|تم رفع/);
      var b = await until(function () { return clicks(/تحديث|حدّث الإعلان|حدث الإعلان|رفع الإعلان/, 25)[0]; }, 8000);
      if (!b) {
        // some pages keep it behind «⋯ / خيارات»
        var more = clicks(/^(⋮|⋯|…|\.\.\.|خيارات|المزيد|إدارة الإعلان|ادارة الاعلان)$/, 20)[0];
        if (more) { await press(more, 'فتح الخيارات'); await sleep(800); b = clicks(/تحديث|رفع الإعلان/, 25)[0]; }
      }
      if (!b) { Nasher.refreshed('none', 'ما لقيت زر «تحديث» في صفحة الإعلان (تأكد إنك داخل بحسابك)'); return; }
      if (b.disabled || (b.getAttribute && b.getAttribute('aria-disabled') == 'true')) { await stats(); Nasher.refreshed('wait', 'زر التحديث مقفل الحين: «' + label(b) + '»'); return; }
      await press(b, 'ضغط «' + label(b) + '»');
      await sleep(900);
      await confirmIfAsked(OK_WORDS);
      var v = await until(function () { var x = verdict(/تم التحديث|تم تحديث|تم رفع/); return x && x != before ? x : null; }, 6000);
      await stats();
      if (v == 'ok') Nasher.refreshed('ok', 'تم التحديث');
      else if (v && v.indexOf('wait:') == 0) Nasher.refreshed('wait', v.slice(5));
      else Nasher.refreshed('pressed', 'ضغطت «تحديث» (حراج ما كتب رسالة تأكيد)');
    } catch (e) { Nasher.refreshed('error', String(e)); }
  }
  async function remove() {
    try {
      var b = await until(function () { return clicks(/^(حذف|احذف|حذف الإعلان|حذف الاعلان|🗑)$/, 20)[0]; }, 8000);
      if (!b) {
        var more = clicks(/^(⋮|⋯|…|\.\.\.|خيارات|المزيد|إدارة الإعلان|ادارة الاعلان)$/, 20)[0];
        if (more) { await press(more, 'فتح الخيارات'); await sleep(800); b = clicks(/^(حذف|احذف|حذف الإعلان|حذف الاعلان)$/, 20)[0]; }
      }
      if (!b) { Nasher.removed(false, 'ما لقيت زر «حذف» في صفحة الإعلان (تأكد إنك داخل بحسابك)'); return; }
      await press(b, 'ضغط «' + label(b) + '»');
      await sleep(900);
      await confirmIfAsked(/^(حذف|احذف|نعم|تأكيد|تاكيد|موافق|تم البيع|تم بيعه|بيعت)$/);
      var ok = await until(function () { return /تم الحذف|تم حذف|حذف الإعلان بنجاح|غير موجود|محذوف/.test(pageText()) ? 1 : null; }, 6000);
      Nasher.removed(true, ok ? 'انحذف من حراج' : 'ضغطت «حذف» وأكدت — تأكد بعينك إنه انحذف');
    } catch (e) { Nasher.removed(false, String(e)); }
  }

  // ---------------------------------------------------------------- read this page
  // prices on a search page: «… ريال», «السعر: …»
  function market() {
    var t = digits(pageText()), out = [], m;
    var re = /(\d{1,3}(?:[,٬]\d{3})+|\d{2,8})(?:\.\d+)?\s*(?:ريال|ر\.س|رس|﷼|sar)/gi;
    while ((m = re.exec(t))) out.push(+m[1].replace(/[,٬]/g, ''));
    var re2 = /(?:السعر|سعر|السوم)\s*[:：]?\s*(\d{1,3}(?:[,٬]\d{3})+|\d{2,8})/g;
    while ((m = re2.exec(t))) out.push(+m[1].replace(/[,٬]/g, ''));
    out = out.filter(function (x) { return x >= 5 && x <= 10000000; });
    var ads = 0, seen = {};
    document.querySelectorAll('a[href]').forEach(function (a) {
      var k = String(a.getAttribute('href')).match(/^(?:https?:\/\/[^/]*haraj[^/]*)?\/(?:[a-z]{2}\/)?(\d{6,})/);
      if (k && !seen[k[1]]) { seen[k[1]] = 1; ads++; }
    });
    Nasher.market(JSON.stringify({ prices: out, ads: ads, url: location.href }));
  }
  // the ad links on this page (his own page in Haraj): number + title
  function myAds() {
    var out = [], seen = {};
    document.querySelectorAll('a[href]').forEach(function (a) {
      var href = a.href || '';
      var k = href.match(/haraj\.com(?:\.sa)?\/(?:[a-z]{2}\/)?(\d{6,})/);
      if (!k || seen[k[1]]) return;
      var t = clean(a.innerText || a.getAttribute('title') || '');
      if (!t) { var h = a.querySelector('h1,h2,h3,h4,img[alt]'); t = h ? clean(h.innerText || h.alt) : ''; }
      seen[k[1]] = 1;
      out.push({ url: href.split('?')[0].split('#')[0], title: t.slice(0, 80) });
    });
    Nasher.myAds(JSON.stringify(out));
  }
  // the page as lines: [n] 👁 tag#id name=…[type]{role} «text» ph=«…» — n is what 🛰️ «click/fill n» means
  // kept on the page itself: the script is put in again with each call, the numbers must survive that
  function rcList() { return window.__rcEls || (window.__rcEls = []); }
  function outline() {
    var o = ['URL ' + location.href, 'TITLE ' + clean(document.title).slice(0, 80)], seen = 0;
    var rcEls = window.__rcEls = [];
    all().forEach(function (e) {
      if (seen > 600) return;
      try {
        var tg = String(e.tagName || '').toLowerCase();
        var role = e.getAttribute && e.getAttribute('role');
        var want = /^(button|a|input|textarea|select|label|h1|h2|h3|img)$/.test(tg) || role || e.isContentEditable;
        if (!want) return;
        var t = clean(e.innerText || e.value || (e.getAttribute && (e.getAttribute('aria-label') || e.getAttribute('alt'))) || e.placeholder || '').slice(0, 60);
        var id = e.id ? '#' + e.id : '';
        var nm = e.name ? ' name=' + e.name : '';
        if (!t && !id && tg != 'input' && tg != 'textarea' && tg != 'select') return;
        var r = rect(e);
        var v = (r.width > 0 && r.height > 0) ? (r.top < innerHeight && r.bottom > 0 ? '👁' : '↕') : '∅';
        var ty = (typeof e.type == 'string' && e.type) ? '[' + e.type + ']' : '';
        var ph = e.placeholder ? ' ph=«' + clean(e.placeholder).slice(0, 30) + '»' : '';
        var hr = tg == 'a' && e.getAttribute('href') ? ' →' + String(e.getAttribute('href')).slice(0, 80) : '';
        var val = (tg == 'input' || tg == 'textarea' || tg == 'select') && e.value ? ' =«' + clean(e.value).slice(0, 40) + '»' : '';
        var dis = e.disabled ? ' (disabled)' : '';
        rcEls.push(e);
        o.push('[' + (rcEls.length - 1) + '] ' + v + ' ' + tg + id + nm + ty + (role ? '{' + role + '}' : '') + ' «' + t + '»' + ph + val + hr + dis);
        seen++;
      } catch (x) {}
    });
    return o.join('\n');
  }

  function dump() {
    try { Nasher.page(outline()); } catch (e) { L('⛔ ' + e); }
  }

  // ---------------------------------------------------------------- 🛰️ Claude's remote control (only while he turned it on)
  function rcFind(c) {
    if (c.n != null && rcList()[c.n]) return rcList()[c.n];
    if (c.sel) { try { var q = document.querySelector(c.sel); if (q) return q; } catch (x) {} }
    if (c.text) {
      var want = clean(c.text), best = null;
      all().forEach(function (e) {
        if (best || !vis(e)) return;
        var l = label(e);
        if (l == want && (clickable(e) || /^(a|button|input|label|select|textarea)$/i.test(e.tagName))) best = e;
      });
      if (!best) all().forEach(function (e) { if (!best && vis(e) && clickable(e) && label(e).indexOf(want) >= 0 && label(e).length <= want.length + 20) best = e; });
      return best;
    }
    return null;
  }
  // what a click would press: its words (Java asks him first when they change something)
  function rcPeek(c) {
    var e = rcFind(c);
    if (!e) return JSON.stringify({ ok: false, why: 'ما لقيت العنصر' });
    return JSON.stringify({ ok: true, label: (label(e) || e.value || e.getAttribute('aria-label') || e.tagName).slice(0, 80), tag: e.tagName });
  }
  async function rcClick(c) {
    var e = rcFind(c);
    if (!e) return 'ما لقيت العنصر';
    try { e.scrollIntoView({ block: 'center' }); } catch (x) {}
    await sleep(300);
    await press(e, '🛰️ ' + label(e));
    return 'ضغطت «' + label(e).slice(0, 60) + '»';
  }
  async function rcFill(c) {
    var e = rcFind(c);
    if (!e) return 'ما لقيت الخانة';
    try { e.scrollIntoView({ block: 'center' }); e.focus(); } catch (x) {}
    if (e.tagName == 'SELECT') {
      var ok = false;
      Array.prototype.forEach.call(e.options, function (o) { if (!ok && (o.value == c.value || clean(o.text) == clean(c.value))) { e.value = o.value; ok = true; } });
      e.dispatchEvent(new Event('change', { bubbles: true }));
      return ok ? 'اخترت «' + c.value + '»' : 'ما فيه خيار «' + c.value + '»';
    }
    setVal(e, c.value);
    return 'كتبت في الخانة';
  }

  // ---------------------------------------------------------------- 🎓 learn the steps once (he publishes by hand, this watches)
  // the thing he really pressed: the nearest clickable parent, else the element itself if it has short text
  function target(e) {
    var x = e, i = 0;
    while (x && i < 6) {
      if (x.nodeType == 1 && clickable(x)) return x;
      x = x.parentElement || (x.getRootNode && x.getRootNode().host); i++;
    }
    return e && e.nodeType == 1 ? e : null;
  }
  function stepText(e) {
    var t = label(e);
    if (t.length > 40) {
      // a big card: its first line is how it is named
      t = clean(String(e.innerText || '').split('\n').filter(function (s) { return clean(s); })[0] || '');
    }
    return t.slice(0, 40);
  }
  // learning: whenever the writing page shows, its title/description/price/photos/pledge fill themselves
  async function autoFill(ad) {
    if (window.__nsFilling) return;
    window.__nsFilling = true;
    try {
      var did = [];
      var plan = [['title', ad.title, 'العنوان'], ['body', ad.body, 'الوصف'], ['price', ad.price, 'السعر']];
      for (var i = 0; i < plan.length; i++) {
        var k = plan[i];
        if (!k[1]) continue;
        var f = field(k[0]);
        if (!f || filled(f)) continue;
        setVal(f, k[1]); did.push(k[2]);
        await sleep(250);
      }
      var box = fileBoxes()[0];
      if (box && box.getAttribute('data-nasher') != 'done' && Nasher.photoCount() > 0 && !Nasher.photosGiven()) {
        var up = await uploadPhotos();
        if (up > 0) did.push(up + ' صورة');
      }
      if (await tickPledge()) did.push('التعهد');
      if (did.length) L('✍️ عبّيت لحالي: ' + did.join('، '));
    } catch (e) {}
    finally { window.__nsFilling = false; }
  }

  function rec(ad) {
    if (ad) {
      clearInterval(window.__nsFillT);
      window.__nsFillT = setInterval(function () { autoFill(ad); }, 1500);
    }
    if (window.__nsRec) return;
    window.__nsRec = true;
    document.addEventListener('click', function (ev) {
      try {
        var e = target(ev.composedPath ? ev.composedPath()[0] : ev.target);
        if (!e) return;
        if (e.tagName == 'INPUT' && /^(file)$/i.test(e.type)) return;
        if (typable(e)) return; // tapping into a field: the typing is what counts
        var t = stepText(e);
        if (!t) return;
        Nasher.recStep(JSON.stringify({ kind: 'click', text: t }));
      } catch (x) {}
    }, true);
    document.addEventListener('change', function (ev) {
      try {
        var e = ev.composedPath ? ev.composedPath()[0] : ev.target;
        if (!e || !e.tagName) return;
        if (e.tagName == 'SELECT') {
          var o = e.options[e.selectedIndex];
          Nasher.recStep(JSON.stringify({ kind: 'select', name: nameOf(e).slice(0, 60), text: clean(o ? o.text : '') }));
          return;
        }
        if (e.tagName == 'INPUT' && e.type == 'file') {
          var vid = isVideoBox(e) || [].some.call(e.files || [], function (f) { return /^video/.test(f.type); });
          Nasher.recStep(JSON.stringify({ kind: vid ? 'video' : 'photos' }));
          return;
        }
        if (e.tagName == 'INPUT' && (e.type == 'checkbox' || e.type == 'radio')) {
          if (e.checked) Nasher.recStep(JSON.stringify({ kind: 'check', name: checkLabel(e).slice(0, 60) }));
          return;
        }
        if (typable(e)) Nasher.recStep(JSON.stringify({ kind: 'field', name: nameOf(e).slice(0, 60), value: e.isContentEditable ? e.innerText : e.value }));
      } catch (x) {}
    }, true);
    L('🎓 أسجّل خطواتك…');
  }

  // ---------------------------------------------------------------- ▶ replay the steps
  // visible elements whose own text is exactly t (or starts with it); the deepest one wins
  function byText(t) {
    var exact = [], near = [];
    all().forEach(function (e) {
      if (!vis(e) || !e.innerText) return;
      var s = clean(e.innerText);
      if (s.length > 80) return;
      if (s == t || clean(e.getAttribute && e.getAttribute('aria-label')) == t) exact.push(e);
      else if (t.length >= 3 && s.indexOf(t) == 0 && s.length <= t.length + 25) near.push(e);
    });
    function deepest(a) { return a.filter(function (e) { return !a.some(function (o) { return o !== e && e.contains(o); }); }); }
    var x = deepest(exact);
    if (x.length) return x;
    return deepest(near);
  }
  function fieldNamed(name) {
    var fs = fields();
    var same = fs.filter(function (e) { return nameOf(e).slice(0, 60) == name; });
    if (same.length) return same[0];
    var head = name.split('|')[0].trim();
    if (head) { var part = fs.filter(function (e) { return nameOf(e).indexOf(head) >= 0; }); if (part.length) return part[0]; }
    return null;
  }
  async function doStep(s, ad) {
    if (s.kind == 'click' || s.kind == 'publish') {
      if (s.before == 'video' && !ad.hasVideo) return ''; // no video in this ad: its picker button is skipped
      var e = await until(function () { return byText(s.text)[0]; }, 15000);
      if (!e) return 'ما لقيت «' + s.text + '»';
      if (s.kind == 'publish') await tickPledge();
      if (s.before) await realTap(e, '«' + s.text + '»'); // it opens the photos/video picker
      else await press(e, '▶ «' + s.text + '»');
      return '';
    }
    if (s.kind == 'check') {
      // a pledge box: only with his «أوافق على التعهد» (⚙️) — else he ticks it himself and the steps wait
      if (PLEDGE.test(s.name)) { try { if (!Nasher.pledgeOk()) return 'التعهد: علّمه بنفسك، أو شغّل «أوافق على التعهد» في الإعدادات'; } catch (x) {} }
      var c = await until(function () {
        return all().filter(function (x) {
          var box = (x.tagName == 'INPUT' && (x.type == 'checkbox' || x.type == 'radio')) || (x.getAttribute && x.getAttribute('role') == 'checkbox');
          return box && checkLabel(x).slice(0, 60) == s.name;
        })[0];
      }, 10000);
      if (!c) { if (PLEDGE.test(s.name)) { await tickPledge(); return ''; } return 'ما لقيت المربع «' + s.name.slice(0, 30) + '»'; }
      if (!isChecked(c)) {
        var lb = c.id ? document.querySelector('label[for="' + c.id + '"]') : null;
        (vis(c) ? c : (lb || c.closest('label') || c.parentElement || c)).click();
        await sleep(300);
        if (!isChecked(c) && c.tagName == 'INPUT') { c.checked = true; c.dispatchEvent(new Event('change', { bubbles: true })); }
        L('✅ «' + s.name.slice(0, 30) + '»');
      }
      return '';
    }
    if (s.kind == 'video') { await sleep(1500); return ''; } // the picker got it from the app
    if (s.kind == 'field') {
      var v = s.what == 'title' ? ad.title : s.what == 'body' ? ad.body : s.what == 'price' ? ad.price : s.what == 'city' ? ad.city : s.value;
      if (v == null || v === '') return '';
      var f = await until(function () { return fieldNamed(s.name) || (['title', 'body', 'price'].indexOf(s.what) >= 0 ? field(s.what) : null); }, 12000);
      if (!f) return 'ما لقيت خانة «' + (s.name.split('|')[0] || s.what) + '»';
      setVal(f, v);
      L('✍️ ' + (s.what || 'خانة') + ' ← ' + String(v).slice(0, 25));
      await sleep(300);
      return '';
    }
    if (s.kind == 'select') {
      var sel = await until(function () {
        return all().filter(function (e) { return e.tagName == 'SELECT' && vis(e) && (nameOf(e).slice(0, 60) == s.name || [].some.call(e.options, function (o) { return clean(o.text) == s.text; })); })[0];
      }, 12000);
      if (!sel) return 'ما لقيت قائمة «' + s.text + '»';
      var opt = [].filter.call(sel.options, function (o) { return clean(o.text) == s.text; })[0];
      if (!opt) return 'ما لقيت «' + s.text + '» في القائمة';
      sel.value = opt.value;
      sel.dispatchEvent(new Event('input', { bubbles: true }));
      sel.dispatchEvent(new Event('change', { bubbles: true }));
      L('▶ اختار «' + s.text + '»');
      return '';
    }
    if (s.kind == 'photos') {
      if (Nasher.photosGiven()) return '';
      var up = await uploadPhotos();
      if (up > 0) { L('🖼 ' + up + ' صورة'); await sleep(1500); }
      return '';
    }
    return '';
  }
  // runs from step «from»; a page reload ends this script, and the app starts it again at the next step
  async function play(steps, ad, from, publishNow) {
    if (window.__nsPlay) return;
    window.__nsPlay = true;
    try {
      await sleep(800);
      for (var i = from; i < steps.length; i++) {
        var s = steps[i];
        if (s.kind == 'publish' && !publishNow) { await tickPledge(); Nasher.askPublish(i); return; }
        publishNow = false;
        Nasher.stepStart(i); // the app moves on first: if this tap changes the page, the next page starts at i+1
        var bad = await doStep(s, ad);
        if (bad) { Nasher.playStopped(i, bad); return; }
        await sleep(700 + Math.random() * 600);
      }
      Nasher.playEnded();
    } catch (e) { Nasher.playStopped(from, String(e)); }
    finally { window.__nsPlay = false; }
  }

  async function addVideo() {
    try {
      var b = await until(function () {
        return clicks(/فيديو|فديو|video/i, 30)[0] || all().filter(function (e) { return e.tagName == 'INPUT' && e.type == 'file' && isVideoBox(e); })[0];
      }, 10000);
      if (!b) { Nasher.videoDone(false, 'ما لقيت زر الفيديو في صفحة الإعلان'); return; }
      Nasher.videoArm();
      await realTap(b, 'زر الفيديو «' + (label(b) || 'ملف') + '»');
      // the app's picker hands over the video; then a «رفع/حفظ» if Haraj asks
      var ok = await until(function () { return Nasher.videoGiven() ? 1 : null; }, 15000);
      if (!ok) { Nasher.videoDone(false, 'ضغطت زر الفيديو بس حراج ما طلب الملف'); return; }
      await sleep(2500);
      var save = clicks(/^(رفع|ارفع|حفظ|احفظ|تم|إضافة|اضافة|أضف|اضف|تأكيد|تاكيد|موافق|نشر)$/, 15)[0];
      if (save) await press(save, 'ضغط «' + label(save) + '»');
      var done = await until(function () { return /تم رفع|تم إضافة|تم اضافة|تم حفظ|تمت إضافة|تمت اضافة/.test(pageText()) ? 1 : null; }, 60000);
      Nasher.videoDone(true, done ? 'انرفع الفيديو' : 'عطيت حراج الفيديو — تأكد بعينك إنه انرفع');
    } catch (e) { Nasher.videoDone(false, String(e)); }
  }

  // ---------------------------------------------------------------- 🛒 find sellers (to buy): read the search, then each ad
  var AD_RE = /haraj\.com(?:\.sa)?\/(?:[a-z]{2}\/)?(\d{6,})/;
  // the ad links on this page: number, link, title
  function collectAds() {
    var out = [], seen = {};
    document.querySelectorAll('a[href]').forEach(function (a) {
      var k = (a.href || '').match(AD_RE);
      if (!k || seen[k[1]]) return;
      seen[k[1]] = 1;
      var t = clean(a.innerText || a.getAttribute('title') || '');
      if (!t) { var h = a.querySelector('h1,h2,h3,h4,img[alt]'); t = h ? clean(h.innerText || h.alt) : ''; }
      out.push({ id: k[1], url: a.href.split('?')[0].split('#')[0], title: t.split('\n')[0].slice(0, 90) });
    });
    Nasher.adsFound(JSON.stringify(out));
  }
  // more results: a «more / next» button, else scroll to the bottom (the page loads more by itself)
  async function moreAds() {
    var b = clicks(/^(المزيد|عرض المزيد|اعرض المزيد|تحميل المزيد|حمل المزيد|التالي|الصفحة التالية|›|»|التالي ›)$/, 20)[0];
    if (b) { await press(b, 'ضغط «' + label(b) + '»'); }
    else { window.scrollTo(0, document.body.scrollHeight); L('↓ نزلت لتحت'); }
    await sleep(2500);
    collectAds();
  }
  // the search link didn't work: type into the site's own search box
  async function searchBox(q) {
    var f = fields().filter(function (e) { return e.type == 'search' || /بحث|ابحث|search/i.test(nameOf(e)); })[0];
    if (!f) {
      var open = clicks(/^(بحث|ابحث|🔍)$/, 10)[0];
      if (open) { await press(open, 'فتح البحث'); await sleep(800); f = fields().filter(function (e) { return e.type == 'search' || /بحث|ابحث|search/i.test(nameOf(e)); })[0]; }
    }
    if (!f) { Nasher.searchFailed('ما لقيت خانة البحث في حراج'); return; }
    setVal(f, q);
    await sleep(300);
    var form = f.closest && f.closest('form');
    if (form && form.requestSubmit) form.requestSubmit();
    else {
      f.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', code: 'Enter', keyCode: 13, which: 13, bubbles: true }));
      f.dispatchEvent(new KeyboardEvent('keyup', { key: 'Enter', code: 'Enter', keyCode: 13, which: 13, bubbles: true }));
      var go = clicks(/^(بحث|ابحث)$/, 10)[0];
      if (go) await press(go, 'بحث');
    }
    L('🔍 بحثت عن «' + q + '»');
    await sleep(3000);
    collectAds();
  }
  var CITIES = ['الرياض', 'جدة', 'مكة', 'المدينة', 'الدمام', 'الخبر', 'الظهران', 'الأحساء', 'الاحساء', 'الطائف', 'تبوك', 'بريدة', 'عنيزة', 'الرس', 'حائل', 'أبها', 'ابها', 'خميس مشيط', 'جازان', 'جيزان', 'نجران', 'الباحة', 'الجوف', 'سكاكا', 'عرعر', 'القطيف', 'الجبيل', 'ينبع', 'حفر الباطن', 'القريات', 'بيشة', 'الخرج', 'المجمعة', 'الزلفي', 'شقراء', 'الدوادمي', 'القصيم', 'رابغ', 'الليث', 'القنفذة', 'صبيا', 'أبو عريش', 'محايل', 'النماص', 'رفحاء', 'طريف', 'العلا', 'الوجه', 'ضباء', 'املج', 'الكويت', 'دبي', 'البحرين', 'قطر', 'عمان'];
  // one ad's page: price (from the seller's own words), city, seller, time, and the number behind «تواصل»
  var PROMO = /ريدبوكس|RBHaraj|redbox|وفرنا|كود|الكود|خصم|عروض مشابهة|متابعة العروض|مستلزمات/i;
  function phonesIn(text, seen, out) {
    var flat = digits(text).replace(/[\s\-–.]/g, ''), pr = /(?:\+?966|00966|0)?(5\d{8})/g, p;
    while ((p = pr.exec(flat))) { if (!seen[p[1]]) { seen[p[1]] = 1; out.push('0' + p[1]); } }
  }
  function telLinks(root, seen, out) {
    (root || document).querySelectorAll('a[href^="tel:"],a[href*="wa.me"],a[href*="whatsapp"]').forEach(function (a) {
      var d = digits(a.getAttribute('href')).replace(/\D/g, '').match(/(5\d{8})$/);
      if (d && !seen[d[1]]) { seen[d[1]] = 1; out.push('0' + d[1]); }
    });
  }
  function sellerName() {
    // the name sits next to the «متابعة» (follow) button
    var f = clicks(/^(متابعة|تابع|متابَعة)$/, 10)[0];
    for (var box = f && f.parentElement, i = 0; box && i < 4; box = box.parentElement, i++) {
      var lines = String(box.innerText || '').split('\n').map(clean).filter(function (x) {
        return x && !/^(متابعة|تابع)$/.test(x) && !/تقييم|^[\d.\s()★⭐]+$/.test(x);
      });
      if (lines.length) return lines[0].slice(0, 40);
    }
    var u = [].filter.call(document.querySelectorAll('a[href]'), function (a) {
      return /\/users?\/|\/user\/|\/profile/.test(a.getAttribute('href')) && clean(a.innerText) && !/تقييم/.test(a.innerText);
    })[0];
    return u ? clean(u.innerText).split('\n')[0].slice(0, 40) : '';
  }
  async function readAd() {
    var url = location.href.split('?')[0];
    try {
      Nasher.readStarted(url);
      var raw = pageText();
      var h1 = document.querySelector('h1');
      var title = clean(h1 ? h1.innerText : document.title).replace(/\s*\|\s*موقع حراج\s*$/, '').slice(0, 100);
      // the seller's own words: from the title to «تواصل»/«التعليقات», without Haraj's own offers
      var from = title ? raw.indexOf(title) : -1;
      var to = -1;
      ['تواصل', 'التعليقات', 'مراسلة'].forEach(function (w) { var k = raw.indexOf(w, Math.max(0, from)); if (k > from && (to < 0 || k < to)) to = k; });
      var desc = from >= 0 && to > from ? raw.slice(from, to) : raw;
      var lines = desc.split('\n').map(clean).filter(function (x) { return x && !PROMO.test(x); });
      var t = digits(lines.join('\n'));
      var priceLines = lines.filter(function (x) {
        return /\d{2,}/.test(digits(x)) && /(السعر|سعر|السوم|ريال|ر\.س|﷼|(^|\s)بـ?\s*\d)/.test(digits(x));
      });
      var price = '', m;
      m = t.match(/(?:السعر|سعر|السوم)\s*[:：]?\s*(\d{1,3}(?:[,٬]\d{3})+|\d{2,8})/)
        || t.match(/(\d{1,3}(?:[,٬]\d{3})+|\d{2,8})(?:\.\d+)?\s*(?:ريال|ر\.س|﷼|sar)/i)
        || t.match(/(?:^|\s)بـ?\s*(\d{1,3}(?:[,٬]\d{3})+|\d{2,8})/);
      if (m) price = m[1].replace(/[,٬]/g, '');
      var city = '';
      for (var i = 0; i < CITIES.length; i++) {
        var at = raw.indexOf(CITIES[i]);
        if (at >= 0 && (city === '' || at < city.at)) city = { name: CITIES[i], at: at };
      }
      city = city ? city.name : '';
      var tm = raw.match(/قبل\s+[^\n]{1,18}/);
      var body = lines.filter(function (x) { return x != title && x.length >= 3 && !/^(قبل|منذ)\s/.test(x) && CITIES.indexOf(x) < 0; });
      var res = { title: title, price: price, priceText: priceLines.slice(0, 2).join(' · ').slice(0, 90), phones: [], city: city,
        seller: '', time: tm ? clean(tm[0]) : '', url: url,
        details: body.filter(function (x) { return x.length <= 140; }).slice(0, 6), desc: body.join('\n').slice(0, 900) };
      try { res.seller = sellerName(); } catch (e) {}
      var phones = [], seen = {};
      phonesIn(lines.join('\n'), seen, phones);
      telLinks(document, seen, phones);
      res.phones = phones;
      // everything but the number is safe now, whatever happens with «تواصل»
      Nasher.adBasics(JSON.stringify(res));
      var how = phones.length ? 'number' : '';
      // the number behind «تواصل»: open it, wait for the number itself, close it
      if (!phones.length) {
        var b = clicks(/^تواصل$|^التواصل$|^اتصال$|^تواصل مع المعلن$/, 20)[0];
        if (b) {
          var findBox = function () {
            var d = all().filter(function (e) { return vis(e) && /التواصل مع العارض|التواصل مع المعلن/.test(e.innerText || '') && String(e.innerText).length < 400; });
            if (!d.length) return null;
            d.sort(function (a, b) { return String(b.innerText).length - String(a.innerText).length; });
            return d[0];
          };
          var PRIVATE_ONLY = /الرسائل الخاصة|رسائل خاصة|عبر الخاص|التواصل عبر الرسائل|المراسلة فقط|عبر المراسلة/;
          var box = null;
          for (var tries = 0; tries < 2 && !box; tries++) {
            await realTap(b, tries ? 'ضغط «تواصل» مرة ثانية' : 'ضغط «تواصل»');
            box = await until(findBox, 6000);
          }
          if (!box) { L('⚠️ نافذة «تواصل» ما طلعت'); how = 'nowindow'; }
          var where = box || document.body, privateOnly = false;
          if (box) await until(function () {
            var w = findBox() || where, tmp = [], sn = {};
            telLinks(w, sn, tmp);
            phonesIn(w.innerText || '', sn, tmp);
            if (tmp.length) { where = w; return 1; }
            if (PRIVATE_ONLY.test(w.innerText || '')) { privateOnly = true; return 1; }
            return null;
          }, 10000);
          if (box) { telLinks(where, seen, phones); phonesIn(where.innerText || '', seen, phones); }
          how = phones.length ? 'number' : privateOnly ? 'private' : box ? 'nonumber' : how;
          if (box) {
            await sleep(400);
            var x = clicks(/^(×|✕|✖|x|X|إغلاق|اغلاق)$/, 5).filter(function (e) { return box.contains(e) || e.closest('[role=dialog]'); })[0];
            if (x) x.click();
            else document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', keyCode: 27, bubbles: true }));
          }
        } else how = 'nobutton';
      }
      res.phones = phones;
      res.how = how;
      Nasher.adRead(JSON.stringify(res));
    } catch (e) { Nasher.adRead(JSON.stringify({ error: String(e), url: url })); }
  }

  window.NS = { collectAds: collectAds, moreAds: moreAds, searchBox: searchBox, readAd: readAd, addVideo: addVideo, tickPledge: tickPledge, fill: fill, startAdd: startAdd, put: put, refresh: refresh, edit: edit, facts: facts, remove: remove, stats: stats, unread: unread, smartPost: smartPost, smartSubmit: smartSubmit, outline: outline, rcPeek: rcPeek, rcClick: rcClick, rcFill: rcFill, market: market, myAds: myAds, dump: dump, rec: rec, play: play };
})();
