// Salla dashboard helpers, injected into the in-app browser (SallaWebActivity).
// Salla's buttons are custom elements (s-button…) whose insides may live in a shadow root, so every
// search walks the whole tree, shadow roots included. Only what is on screen is clicked; anything
// else is scrolled into view first.
(function () {
  if (window.SP) return;
  var T0 = 0;
  function L(s) { Pilot.log(((Date.now() - T0) / 1000).toFixed(1) + 's ' + s); }
  function sleep(ms) { return new Promise(function (r) { setTimeout(r, ms); }); }
  function clean(s) { return String(s == null ? '' : s).replace(/\s+/g, ' ').trim(); }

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
  function onScreen(e) { var r = rect(e); return r.width > 0 && r.height > 0 && r.top >= 0 && r.bottom <= innerHeight; }
  function label(e) { return clean(e.innerText || e.getAttribute && e.getAttribute('aria-label') || ''); }
  function clickable(e) {
    var t = String(e.tagName || '').toLowerCase();
    return t == 'button' || t == 's-button' || t == 'a' || (e.getAttribute && e.getAttribute('role') == 'button');
  }
  // clickable elements whose text or aria-label is exactly w (visible ones)
  function buttons(w) {
    return all().filter(function (e) {
      if (!clickable(e) || !vis(e)) return false;
      return label(e) == w || clean(e.getAttribute && e.getAttribute('aria-label')) == w;
    });
  }
  function hasText(w) { return document.body.innerText.indexOf(w) >= 0; }
  async function until(f, ms, what) {
    var t = Date.now();
    while (Date.now() - t < ms) { var x = f(); if (x) return x; await sleep(150); }
    if (what) L('⛔ ما طلع: ' + what);
    return null;
  }
  // bring it on screen if needed, then click
  async function press(e, why) {
    if (!onScreen(e)) { e.scrollIntoView({ block: 'center' }); await sleep(450); }
    e.click();
    L(why);
  }
  function setVal(el, v) {
    var proto = el.tagName == 'TEXTAREA' ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype;
    var d = Object.getOwnPropertyDescriptor(proto, 'value');
    el.focus(); d.set.call(el, v);
    el.dispatchEvent(new Event('input', { bubbles: true }));
    el.dispatchEvent(new Event('change', { bubbles: true }));
  }

  function draftOpen() { return hasText('تفاصيل الطلب') && buttons('مسح المسودة').length > 0; }
  function productList() { return location.href.indexOf('/orders/new') >= 0 && document.querySelector('button h2') ? 1 : null; }
  function productHead(name) {
    var h = null;
    document.querySelectorAll('h2,h3').forEach(function (e) { if (clean(e.innerText) == name) h = e; });
    return h;
  }

  // «مسح المسودة» → its confirmation → wait till the draft is gone
  async function clearDraft() {
    var b = buttons('مسح المسودة');
    if (!b.length) return false;
    await press(b[0], 'مسح المسودة القديمة');
    var ok = await until(function () {
      if (!hasText('مسح هذه المسودة')) return null;
      var c = buttons('مسح المسودة');
      return c.length > 1 ? c[c.length - 1] : null; // the confirmation's button comes last
    }, 6000, 'تأكيد المسح');
    if (!ok) return false;
    await press(ok, 'أكّد المسح');
    return !!(await until(function () { return !draftOpen() && !hasText('مسح هذه المسودة') ? 1 : null; }, 8000, 'اختفاء المسودة'));
  }

  // light test: «طلب جديد» → (an old draft: clear it, again) → the product → the draft
  async function test(name) {
    T0 = Date.now();
    name = clean(name);
    try {
      if (location.href.indexOf('/orders') < 0) { L('افتح صفحة الطلبات أول (🔄)'); return; }
      for (var round = 0; round < 2; round++) {
        var add = await until(function () { var a = document.querySelector('#add-new'); return a && vis(a) ? a : null; }, 8000, 'زر طلب جديد');
        if (!add) return;
        add.click(); L('ضغط طلب جديد');
        var what = await until(function () { return productList() ? 'list' : (draftOpen() ? 'draft' : null); }, 12000, 'قائمة المنتجات');
        if (!what) return;
        if (what == 'list') break;
        L('طلعت مسودة قديمة بدل القائمة');
        if (!(await clearDraft())) { L('⛔ ما قدرت أمسح المسودة'); return; }
        if (round == 1) { L('⛔ رجعت المسودة مرة ثانية'); return; }
      }
      L('قائمة المنتجات ظهرت');
      var h = productHead(name);
      for (var k = 0; k < 12 && !h; k++) { window.scrollBy(0, innerHeight * 0.7); await sleep(400); h = productHead(name); }
      if (!h) { L('⛔ ما لقيت «' + name + '» في القائمة'); return; }
      await press(h.closest('button') || h, 'اختار «' + name + '»');
      var d = await until(function () { return hasText('تفاصيل الطلب') && hasText('مسح المسودة') ? 1 : null; }, 15000, 'المسودة');
      if (d) L('✅ المسودة مفتوحة — المجموع ' + ((Date.now() - T0) / 1000).toFixed(1) + ' ثانية (ما انحفظ شي، امسحها لو تبي)');
    } catch (e) { L('⛔ ' + e); }
  }

  // the page's buttons, fields and ids (shadow roots and Salla's s-* elements included)
  function dump() {
    try {
      var o = ['URL ' + location.href], seen = 0, bad = 0;
      all().forEach(function (e) {
        if (seen > 1500) return;
        try {
          var tg = String(e.tagName || '').toLowerCase();
          var role = e.getAttribute && e.getAttribute('role');
          var want = /^(button|a|input|textarea|select|label|h1|h2|h3)$/.test(tg) || tg.indexOf('s-') == 0 || role || e.id;
          if (!want || tg == 'script' || tg == 'style') return;
          var t = clean(e.innerText || e.value || (e.getAttribute && e.getAttribute('aria-label')) || e.placeholder || '').slice(0, 70);
          var id = e.id ? '#' + e.id : '';
          if (!t && !id && tg != 'input') return;
          var r = rect(e);
          var v = (r.width > 0 && r.height > 0) ? (r.top < innerHeight && r.bottom > 0 ? '👁' : '↕') : '∅';
          var ty = (typeof e.type == 'string' && e.type) ? '[' + e.type + ']' : '';
          var al = e.getAttribute && e.getAttribute('aria-label') ? ' aria=«' + clean(e.getAttribute('aria-label')).slice(0, 40) + '»' : '';
          var sr = e.getRootNode && e.getRootNode() !== document ? ' ⊂shadow' : '';
          o.push(v + ' ' + tg + id + ty + (role ? '{' + role + '}' : '') + (e.checked === true ? ' ✔' : '') + (e.disabled === true ? ' ⛔' : '') + ' @' + Math.round(r.top) + ' «' + t + '»' + al + sr);
          seen++;
        } catch (x) { bad++; }
      });
      Pilot.page(o.join('\n'));
      Pilot.log('✅ نسخت الصفحة (' + seen + ' سطر' + (bad ? '، ' + bad + ' تخطيتها' : '') + ') — الصقها في المحادثة');
    } catch (e) { Pilot.log('⛔ ما قدرت أقرأ الصفحة: ' + e); }
  }

  window.SP = { test: test, dump: dump, clearDraft: clearDraft };
})();
