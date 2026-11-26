// Salla dashboard helpers, injected into the in-app browser (SallaWebActivity).
// Salla's buttons are custom elements (s-button…) whose insides may live in a shadow root, so every
// search walks the whole tree, shadow roots included. Only what is on screen is clicked; anything
// else is scrolled into view first.
(function () {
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

  // ---- products tab ----
  function digits(s) {
    var o = '';
    for (var ch of String(s)) {
      var c = ch.codePointAt(0);
      if (c >= 0x1D7CE && c <= 0x1D7FF) o += String((c - 0x1D7CE) % 10);
      else if (c >= 0x660 && c <= 0x669) o += String(c - 0x660);
      else if (c >= 0x6F0 && c <= 0x6F9) o += String(c - 0x6F0);
      else o += ch;
    }
    return o;
  }
  function panel() { var p = document.querySelector('#mobile-edit-panel-products'); return p && vis(p) ? p : null; }
  function inner(sInput) { if (!sInput) return null; return (sInput.shadowRoot && sInput.shadowRoot.querySelector('input')) || sInput.querySelector('input'); }
  function val(sInput) { var i = inner(sInput); return i ? digits(i.value) : null; }
  // the row with its fields rendered (Salla fills them a moment after the tab opens)
  async function readyRow(name) {
    return await until(function () { var r = row(name); return r && inner(inRow(r, 'الكمية')) && inner(inRow(r, 'editable-input')) && inRow(r, 'زيادة الكمية') ? r : null; }, 6000, 'خانات «' + name + '»');
  }
  // the product's row in the products tab (its own s-panel, found by the name in its h2)
  function row(name) {
    var p = panel(); if (!p) return null;
    var hit = null;
    p.querySelectorAll('h2').forEach(function (h) { if (clean(h.innerText) == name) hit = h.closest('s-panel-body') || h.parentElement; });
    return hit;
  }
  function inRow(r, ariaOrId) {
    return [].slice.call(r.querySelectorAll('s-input,s-button')).filter(function (e) {
      var a = clean(e.getAttribute('aria-label')); return a == ariaOrId || (e.id || '').indexOf(ariaOrId) == 0;
    })[0];
  }
  function cartTotal() {
    var m = digits(document.body.innerText).match(/إجمالي السلة\s*([0-9.,]+)/);
    return m ? m[1] : null;
  }
  async function openProducts() {
    if (panel()) return true;
    var b = buttons('تعديل المنتجات');
    if (!b.length) { L('⛔ ما لقيت «تعديل المنتجات» — افتح المسودة أول'); return false; }
    await press(b[0], 'فتح تعديل المنتجات');
    return !!(await until(panel, 8000, 'نافذة المنتجات'));
  }
  async function setQty(name, q) {
    var r = await readyRow(name); if (!r) return false;
    for (var k = 0; k < 20; k++) {
      var v = parseInt(val(inRow(r, 'الكمية')));
      if (v == q) { L('الكمية ' + q + ' لـ«' + name + '»'); return true; }
      if (!(v < q)) { L('⛔ الكمية ' + v + ' ما أقدر أنزلها'); return false; }
      var plus = inRow(r, 'زيادة الكمية'); if (!plus) { L('⛔ ما لقيت زر +'); return false; }
      await press(plus, '+'); await sleep(350);
      r = (await readyRow(name)) || r;
    }
    return false;
  }
  async function setPrice(name, price) {
    var r = await readyRow(name); if (!r) return false;
    var inp = inner(inRow(r, 'editable-input'));
    if (!onScreen(inp)) { inp.scrollIntoView({ block: 'center' }); await sleep(400); }
    setVal(inp, String(price)); inp.blur();
    await sleep(300);
    var r2 = row(name) || r;
    L('السعر ' + val(inRow(r2, 'editable-input')) + ' لـ«' + name + '»');
    return true;
  }
  async function addProduct(name) {
    var b = buttons('اضافة منتج للطلب');
    if (!b.length) { L('⛔ ما لقيت «اضافة منتج للطلب»'); return false; }
    await press(b[0], 'اضافة منتج للطلب');
    // the picker: product buttons with the name in an h2 (not the rows of the tab)
    function pick() {
      var hit = null;
      document.querySelectorAll('button h2').forEach(function (h) { if (clean(h.innerText) == name && vis(h)) hit = h; });
      return hit;
    }
    var h = await until(pick, 8000, null);
    if (!h) {
      var box = all().filter(function (e) { return e.tagName == 'INPUT' && vis(e) && e.id != 'resource-search' && (e.type == 'text' || e.type == 'search'); }).pop();
      if (box) { setVal(box, name); L('كتب «' + name + '» في البحث'); h = await until(pick, 8000, 'المنتج في قائمة الإضافة'); }
      else L('⛔ ما طلعت قائمة الإضافة');
    }
    if (!h) return false;
    await press(h.closest('button'), 'اختار «' + name + '»');
    return !!(await readyRow(name));
  }
  function saveBtn() { var b = buttons('حفظ تعديلات المنتجات')[0]; return b && !b.disabled && !b.hasAttribute('disabled') ? b : null; }
  function pending() { var p = panel(); return p && clean(p.innerText).indexOf('تم تعديل هذا المنتج') >= 0; }
  // Salla may keep part of the edits for a second save (a new product first, a changed one after): save till nothing is left
  async function saveProducts() {
    for (var round = 1; round <= 3; round++) {
      var s = await until(saveBtn, round == 1 ? 6000 : 2500, round == 1 ? 'زر الحفظ مفعّل' : null);
      if (!s) { if (round == 1) return false; break; }
      await press(s, 'حفظ تعديلات المنتجات' + (round > 1 ? ' (مرة ' + round + ')' : ''));
      var ok = await until(function () { var c = buttons('حفظ التعديلات'); return c.length ? c[c.length - 1] : null; }, 6000, 'تأكيد الحفظ');
      if (!ok) return false;
      await press(ok, 'حفظ التعديلات');
      await until(function () { return !panel() || hasText('تم الحفظ بنجاح') || !buttons('حفظ التعديلات').length ? 1 : null; }, 8000, null);
      await sleep(1500);
      if (!panel() || (!pending() && !saveBtn())) return true;
      if (pending()) L('باقي تعديل ما انحفظ — يحفظ مرة ثانية');
    }
    if (panel() && pending()) { L('⛔ باقي تعديل ما انحفظ بعد 3 مرات'); return false; }
    return true;
  }
  // test 2: first product ×2, add a second one at a price, save, read the cart total
  async function products(name2, price2) {
    T0 = Date.now();
    try {
      if (!(await openProducts())) return;
      var first = null;
      panel().querySelectorAll('h2').forEach(function (h) { if (!first) first = clean(h.innerText); });
      if (!first) { L('⛔ ما فيه منتج في المسودة'); return; }
      if (!(await setQty(first, 2))) return;
      if (!row(clean(name2))) { if (!(await addProduct(clean(name2)))) return; }
      if (!(await setPrice(clean(name2), price2))) return;
      if (!(await saveProducts())) return;
      await sleep(1200); // the summary refreshes after the save
      var t = await until(cartTotal, 6000, 'إجمالي السلة');
      L('✅ انحفظ — إجمالي السلة ' + t + ' — المجموع ' + ((Date.now() - T0) / 1000).toFixed(1) + ' ثانية (ما انعمل الطلب)');
    } catch (e) { L('⛔ ' + e); }
  }

  window.SP = { test: test, dump: dump, clearDraft: clearDraft, products: products };
})();
