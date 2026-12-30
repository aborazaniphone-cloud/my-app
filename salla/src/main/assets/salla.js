// Salla dashboard helpers, injected into the in-app browser (SallaWebActivity).
// Salla's buttons are custom elements (s-button…) whose insides may live in a shadow root, so every
// search walks the whole tree, shadow roots included. Only what is on screen is clicked; anything
// else is scrolled into view first.
(function () {
  var T0 = 0, keepT0 = false;
  // the shipping label opens in a new window or as a download: catch it and hand it to the app
  (function hookOpen() {
    if (window.__openHooked) return;
    window.__openHooked = true;
    function give(u) {
      u = String(u || '');
      if (!u || u == 'about:blank') return;
      if (/^(blob:|data:)/.test(u)) {
        fetch(u).then(function (r) { return r.blob(); }).then(function (b) {
          var fr = new FileReader();
          fr.onload = function () { Pilot.fileData(String(fr.result).split(',')[1] || '', b.type || ''); };
          fr.readAsDataURL(b);
        }).catch(function (e) { Pilot.log('⛔ ما قدرت أقرأ الملف: ' + e); });
      } else Pilot.fileUrl(new URL(u, location.href).href);
    }
    window.__copied = '';
    function copied(t) { t = String(t || ''); if (t) { window.__copied = t; Pilot.log('📋 سلة نسخت: ' + (t.length > 80 ? t.slice(0, 80) + '…' : t)); } }
    try {
      if (navigator.clipboard) {
        var wt = navigator.clipboard.writeText ? navigator.clipboard.writeText.bind(navigator.clipboard) : null;
        var wr = navigator.clipboard.write ? navigator.clipboard.write.bind(navigator.clipboard) : null;
        navigator.clipboard.write = function (items) {
          try { (items || []).forEach(function (it) { if (it && it.getType) it.getType('text/plain').then(function (bl) { return bl.text(); }).then(copied).catch(function () {}); }); } catch (e) {}
          try { return wr ? wr(items).catch(function () {}) : Promise.resolve(); } catch (e) { return Promise.resolve(); }
        };
        navigator.clipboard.writeText = function (t) { copied(t); try { return wt ? wt(t).catch(function () {}) : Promise.resolve(); } catch (e) { return Promise.resolve(); } };
      }
    } catch (e) {}
    var ex = document.execCommand.bind(document);
    document.execCommand = function (cmd) {
      if (String(cmd).toLowerCase() == 'copy') {
        var a = document.activeElement, t = a && (a.value != null) ? a.value.slice(a.selectionStart || 0, a.selectionEnd || a.value.length) : '';
        copied(t || String(window.getSelection ? window.getSelection() : ''));
      }
      return ex.apply(document, arguments);
    };
    document.addEventListener('copy', function (e) { try { var t = e.clipboardData && e.clipboardData.getData('text/plain'); if (t) copied(t); } catch (x) {} }, true);
    var real = window.open;
    window.open = function (u) {
      if (u) { give(u); }
      var fake = { closed: false, close: function () {}, focus: function () {}, blur: function () {}, document: { write: function () {}, close: function () {}, open: function () {} } };
      var loc = { replace: give, assign: give };
      Object.defineProperty(loc, 'href', { set: give, get: function () { return ''; } });
      Object.defineProperty(fake, 'location', { set: give, get: function () { return loc; } });
      return fake;
    };
    var click = HTMLAnchorElement.prototype.click;
    HTMLAnchorElement.prototype.click = function () {
      var h = this.getAttribute('href') || '';
      if (/^(blob:|data:)/.test(h) || this.hasAttribute('download') || (this.target == '_blank' && /\.pdf|label|waybill|shipment|print/i.test(h))) { give(this.href); return; }
      return click.apply(this, arguments);
    };
  })();
  function L(s) { Pilot.log(((Date.now() - T0) / 1000).toFixed(1) + 's ' + s); }
  // ⏹ on the chip sets window.__abort: every wait then throws, so the order stops where it is
  function sleep(ms) { return new Promise(function (r, j) { setTimeout(function () { if (window.__abort) j('⏹ أوقفته'); else r(); }, ms); }); }
  function clean(s) { return String(s == null ? '' : s).replace(/\s+/g, ' ').trim(); }
  // a product name as written vs as in Salla: spaces, brackets, marks (ّ َ ـ) and letter forms don't count
  function norm(s) {
    return String(s == null ? '' : s).replace(/[\u064B-\u065F\u0670\u0640]/g, '').replace(/[أإآٱ]/g, 'ا').replace(/ى/g, 'ي').replace(/ة/g, 'ه')
      .replace(/[^\p{L}\p{N}]/gu, '').toLowerCase();
  }
  function sameName(a, b) { return norm(a) == norm(b); }
  // a name's consonants in Latin letters, Arabic or English alike («الأنصب» = «Al Ansab» = «nsb»)
  function skel(s) {
    var A = { 'ب': 'b', 'ت': 't', 'ث': 't', 'ج': 'j', 'ح': 'h', 'خ': 'k', 'د': 'd', 'ذ': 'd', 'ر': 'r', 'ز': 'z', 'س': 's', 'ش': 's', 'ص': 's', 'ض': 'd', 'ط': 't', 'ظ': 'z', 'ع': '', 'غ': 'g', 'ف': 'f', 'ق': 'q', 'ك': 'k', 'ل': 'l', 'م': 'm', 'ن': 'n', 'ه': 'h', 'ة': '', 'و': '', 'ي': '', 'ى': '', 'ا': '', 'أ': '', 'إ': '', 'آ': '', 'ء': '', 'ئ': '', 'ؤ': '' };
    var t = String(s || '').trim().toLowerCase().replace(/^(ال|al[\s-]+|el[\s-]+)/, '').replace(/\s+(ال|al[\s-]+|el[\s-]+)/g, ' ');
    var o = '';
    for (var i = 0; i < t.length; i++) { var c = t[i]; if (A[c] != null) o += A[c]; else if (/[bcdfghjklmnpqrstvxz]/.test(c)) o += c == 'c' ? 'k' : c == 'x' ? 'ks' : c == 'v' ? 'f' : c == 'p' ? 'b' : c; }
    return o.replace(/sh/g, 's').replace(/kh/g, 'k').replace(/th/g, 't').replace(/dh/g, 'd').replace(/gh/g, 'g').replace(/(.)\1+/g, '$1');
  }
  function lev(a, b) {
    var m = a.length, n = b.length, d = []; for (var i = 0; i <= m; i++) { d[i] = [i]; } for (var j = 1; j <= n; j++) d[0][j] = j;
    for (i = 1; i <= m; i++) for (j = 1; j <= n; j++) d[i][j] = Math.min(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + (a[i - 1] == b[j - 1] ? 0 : 1));
    return d[m][n];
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
      var root = e.getRootNode && e.getRootNode();
      if (root && root.host && String(root.host.tagName).toLowerCase() == 's-button') return false; // the inner button of an s-button: its host counts
      return label(e) == w || clean(e.getAttribute && e.getAttribute('aria-label')) == w;
    });
  }
  // the open dialog/modal whose text has w
  function dialogWith(w) {
    return all().filter(function (e) {
      var t = String(e.tagName || '').toLowerCase();
      var isDlg = t == 's-modal' || (e.getAttribute && e.getAttribute('role') == 'dialog') || t == 'dialog';
      return isDlg && vis(e) && clean(e.innerText).indexOf(w) >= 0;
    }).pop();
  }
  function hasText(w) { return document.body.innerText.indexOf(w) >= 0; }
  // how slow the connection is: every wait is stretched by it (1 = normal)
  var SLOW = 1;
  async function until(f, ms, what) {
    var t = Date.now();
    ms = ms * SLOW;
    while (Date.now() - t < ms) { if (window.__abort) throw '⏹ أوقفته'; var x = f(); if (x) return x; await sleep(150); }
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
  // the product's button says «نفدت الكمية» (or is shut): pressing it does nothing
  function soldOut(h) {
    var b = h.closest('button');
    return !!b && (b.disabled || b.hasAttribute('disabled') || clean(b.innerText).indexOf('نفدت الكمية') >= 0);
  }
  // «اسم المنتج (أوقية)»: the bracketed part is the option, when the whole text isn't a product of its own
  function splitOpt(name) { var m = clean(name).match(/^(.*\S)\s*[(（]([^()（）]+)[)）]\s*$/); return m ? { base: clean(m[1]), opt: clean(m[2]) } : null; }
  window.__ren = window.__ren || {}; window.__opt = window.__opt || {};
  // a product with options: Salla's «خيارات المنتج» window — each group gets the value the message names, then «إضافة»
  async function chooseOptions(name) {
    var dlg = await until(function () { return dialogWith('خيارات المنتج'); }, 2500, null);
    if (!dlg) return true; // no options
    var want = window.__opt[name] || '';
    var toks = want.split(/[،,\/+]|\s+و\s+/).map(clean).filter(Boolean);
    function prevLabel(c) {
      for (var e = c.previousElementSibling; e; e = e.previousElementSibling) if (e.tagName == 'LABEL' && clean(e.textContent)) return clean(e.textContent);
      var p = c.parentElement; var l = p && p.querySelector('label'); return l ? clean(l.textContent) : '';
    }
    function items(c) {
      var sr = c.shadowRoot || c, out = [];
      if (c.tagName == 'S-SELECT') {
        var sel = sr.querySelector('select');
        if (sel) [].slice.call(sel.options).forEach(function (o) { if (!clean(o.textContent) || (!o.value && !o.id)) return; out.push({ text: clean(o.textContent), pick: function () { sel.value = o.value || o.id; sel.dispatchEvent(new Event('change', { bubbles: true, composed: true })); } }); });
        return out;
      }
      (c.shadowRoot ? all(c.shadowRoot) : []).concat(all(c)).filter(function (e) { return e.tagName == 'INPUT' && (e.type == 'radio' || e.type == 'checkbox'); }).forEach(function (inp) {
        var rr = inp.getRootNode ? inp.getRootNode() : sr;
        var lab = (inp.id && rr.querySelector && rr.querySelector('label[for="' + inp.id + '"]')) || inp.closest('label') || (inp.parentElement && inp.parentElement.querySelector('label')) || inp.nextElementSibling;
        var t = lab ? clean(lab.textContent) : '';
        if (!t) return;
        out.push({ text: t, pick: function () {
          // a real tap: the label, then the circle itself if it didn't take
          if (lab && lab.tagName == 'LABEL') { tapEvents(lab); try { lab.click(); } catch (e) {} }
          if (!inp.checked) { try { inp.click(); } catch (e) {} }
          if (!inp.checked) inp.checked = true;
          inp.dispatchEvent(new Event('input', { bubbles: true, composed: true })); inp.dispatchEvent(new Event('change', { bubbles: true, composed: true }));
        } });
      });
      return out;
    }
    // the window's content loads a moment after it opens: wait for its choices
    var tw = Date.now();
    var ready = await until(function () {
      var d = dialogWith('خيارات المنتج') || dlg; dlg = d;
      var gs = [].slice.call(d.querySelectorAll('s-radio, s-select, s-checkbox'));
      if (gs.length && gs.every(function (g) { return items(g).length; })) return 1;
      return !gs.length && all(d).filter(function (e) { return (e.tagName == 'INPUT' && (e.type == 'radio' || e.type == 'checkbox')) || e.tagName == 'SELECT' || /^(radio|option)$/.test((e.getAttribute && e.getAttribute('role')) || ''); }).length ? 1 : null;
    }, 10000 / SLOW, null);
    L('خيارات «' + name + '»: ' + (ready ? 'ظهرت بعد ' : 'ما ظهرت كاملة بعد ') + ((Date.now() - tw) / 1000).toFixed(1) + ' ث');
    var groups = [].slice.call(dlg.querySelectorAll('s-radio, s-select, s-checkbox')), seen = [], bad = null, chose = 0;
    function dataItems(c) {
      var arr = null;
      ['options', 'items', 'values', 'data', 'choices'].forEach(function (k) { try { if (!arr && Array.isArray(c[k]) && c[k].length) arr = c[k]; } catch (e) {} });
      if (!arr) return [];
      return arr.map(function (o) {
        var t = typeof o == 'object' ? clean(o.label || o.name || o.title || o.text || o.value) : clean(o);
        var v = typeof o == 'object' ? (o.value != null ? o.value : o.id != null ? o.id : t) : o;
        return { text: t, pick: function () { try { c.value = v; } catch (e) {} ['change', 'input', 'sChange', 'radioChange', 'valueChange'].forEach(function (ev) { c.dispatchEvent(new CustomEvent(ev, { bubbles: true, composed: true, detail: { value: v } })); }); } };
      }).filter(function (x) { return x.text; });
    }
    for (var g = 0; g < groups.length; g++) {
      var c = groups[g], its = items(c);
      if (!its.length) { its = dataItems(c); if (its.length) L('«' + (clean(c.getAttribute('label') || '') || prevLabel(c)) + '»: الخيارات من بيانات المجموعة (' + its.length + ')'); }
      if (!its.length) {
        var props = []; try { for (var k in c) { if (props.length > 40) break; var v0; try { v0 = c[k]; } catch (e) { continue; } if (typeof v0 == 'function' || k.indexOf('on') == 0 || /^[A-Z_]/.test(k)) continue; if (Object.prototype.hasOwnProperty.call(HTMLElement.prototype, k) || k in HTMLElement.prototype) continue; props.push(k + '=' + String(Array.isArray(v0) ? '[' + v0.length + ']' : v0).slice(0, 30)); } } catch (e) {}
        var html = ((c.shadowRoot && c.shadowRoot.innerHTML) || c.innerHTML || '').replace(/\s+/g, ' ').slice(0, 300);
        L('⛔ مجموعة «' + (clean(c.getAttribute('label') || '') || prevLabel(c)) + '» فاضية — ' + c.tagName.toLowerCase() + ' attrs: ' + [].slice.call(c.attributes).map(function (a) { return a.name + '=' + String(a.value).slice(0, 40); }).join(' ') + ' | props: ' + props.join(' ') + ' | html: ' + html);
        continue;
      }
      var gname = clean(c.getAttribute('label') || '') || prevLabel(c) || 'الخيار';
      seen.push(gname + ': ' + its.map(function (x) { return x.text; }).join(' / '));
      var hit = null;
      toks.forEach(function (tk) { if (!hit) its.forEach(function (it) { if (!hit && norm(it.text).indexOf(norm(tk)) >= 0) hit = it; }); });
      if (!hit && its.length == 1) hit = its[0];
      // the message named no option: the first one (the product's default)
      if (!hit && !toks.length) { hit = its[0]; L('«' + name + '» — ' + gname + ': الرسالة ما حددت خيار، أخذت الأول'); }
      if (!hit) { bad = bad || gname; continue; }
      hit.pick(); chose++; L('«' + name + '» — ' + gname + ': ' + hit.text);
      await sleep(500);
    }
    // nothing found the usual way: any choice inside the window (radio, chip, list), deep in its shadow roots
    if (!chose && !bad) {
      var SKIP = /^(إضافة|اضافة|إلغاء|الغاء|close|إغلاق)$/;
      function textOf(e) {
        var r = e.getRootNode ? e.getRootNode() : document;
        var lab = (e.id && r.querySelector && r.querySelector('label[for="' + e.id + '"]')) || (e.closest && e.closest('label'));
        var t = lab ? clean(lab.textContent) : clean(e.getAttribute && (e.getAttribute('aria-label') || e.getAttribute('value')) || '');
        if (!t || /^(on|\d+)$/.test(t)) { var pe = e.parentElement || (r && r.host); t = pe ? clean(pe.textContent) : t; }
        return t;
      }
      function cands() {
        var d = dialogWith('خيارات المنتج') || dlg, out = [];
        all(d).forEach(function (e) {
          var tg = e.tagName, role = (e.getAttribute && e.getAttribute('role')) || '';
          if (tg == 'INPUT' && (e.type == 'radio' || e.type == 'checkbox')) out.push({ el: e, text: textOf(e), pick: function () { e.click(); if (!e.checked) e.checked = true; e.dispatchEvent(new Event('input', { bubbles: true, composed: true })); e.dispatchEvent(new Event('change', { bubbles: true, composed: true })); } });
          else if (tg == 'SELECT') [].slice.call(e.options).forEach(function (o) { if (clean(o.textContent) && (o.value || o.id)) out.push({ el: o, text: clean(o.textContent), pick: function () { e.value = o.value; e.dispatchEvent(new Event('change', { bubbles: true, composed: true })); } }); });
          else if (/^(radio|option|menuitemradio)$/.test(role) && vis(e)) out.push({ el: e, text: clean(e.textContent), pick: function () { tapEvents(e); try { e.click(); } catch (x) {} } });
        });
        return out.filter(function (c) { return c.text && !SKIP.test(c.text) && c.text.length < 80; });
      }
      var cs2 = cands();
      if (!cs2.length) {
        // a closed list: opened, its lines read
        var d2 = dialogWith('خيارات المنتج') || dlg;
        var opener = all(d2).filter(function (e) { var r = (e.getAttribute && e.getAttribute('role')) || ''; return vis(e) && (r == 'combobox' || (e.getAttribute && e.getAttribute('aria-haspopup')) || ((e.tagName == 'BUTTON' || r == 'button') && /اختر|select/i.test(clean(e.textContent)))); })[0];
        if (opener) { L('خيارات «' + name + '»: أفتح القائمة'); tapEvents(opener); await sleep(400); try { opener.click(); } catch (x) {} await sleep(1200);
          cs2 = all().filter(function (e) { return e.getAttribute && /^(option|menuitem|menuitemradio)$/.test(e.getAttribute('role') || '') && vis(e) && clean(e.textContent); }).map(function (e) { return { el: e, text: clean(e.textContent), pick: function () { tapEvents(e); try { e.click(); } catch (x) {} } }; }); }
      }
      if (cs2.length) {
        L('خيارات «' + name + '» (' + cs2.length + '): ' + cs2.slice(0, 8).map(function (c) { return c.text; }).join(' / '));
        var h2 = null;
        toks.forEach(function (tk) { if (!h2) cs2.forEach(function (c) { if (!h2 && norm(c.text).indexOf(norm(tk)) >= 0) h2 = c; }); });
        if (!h2 && cs2.length == 1) h2 = cs2[0];
        if (!h2 && !toks.length) { h2 = cs2[0]; L('«' + name + '» — الرسالة ما حددت خيار، أخذت الأول'); }
        if (h2) { h2.pick(); chose++; L('«' + name + '» — اخترت: ' + h2.text); await sleep(800); }
        else { seen.push(cs2.map(function (c) { return c.text; }).slice(0, 8).join(' / ')); bad = 'الخيار'; }
      } else {
        // what the window holds, so it can be read from the log
        var d3 = dialogWith('خيارات المنتج') || dlg;
        var tags = {}; all(d3).forEach(function (e) { var t = String(e.tagName || '').toLowerCase(); if (t.indexOf('s-') == 0 || /^(input|select|button|label)$/.test(t)) tags[t + (e.type ? '[' + e.type + ']' : '') + ((e.getAttribute && e.getAttribute('role')) ? '{' + e.getAttribute('role') + '}' : '')] = (tags[t + (e.type ? '[' + e.type + ']' : '') + ((e.getAttribute && e.getAttribute('role')) ? '{' + e.getAttribute('role') + '}' : '')] || 0) + 1; });
        var lv = all(d3).filter(function (e) { return e.children && e.children.length == 0 && clean(e.textContent); }).map(function (e) { return clean(e.textContent).slice(0, 30); });
        L('⛔ نافذة الخيارات — العناصر: ' + Object.keys(tags).map(function (k) { return k + '×' + tags[k]; }).join(' ') + ' — النصوص: ' + lv.slice(0, 25).join(' | '));
      }
    }
    if (bad) {
      window.__why = '«' + name + '» له خيارات (' + seen.join(' • ') + ')' + (want ? ' — «' + want + '» ما طابق' : ' — اكتب الخيار بين قوسين بعد اسم المنتج');
      L('⛔ ' + window.__why);
      document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
      return false;
    }
    var add = await until(function () { var b = buttons('إضافة').filter(function (x) { return dlg.contains(x) && !x.disabled && !x.hasAttribute('disabled'); }); return b.length ? b[b.length - 1] : null; }, 5000, 'زر «إضافة» في الخيارات');
    if (!add) { window.__why = 'زر «إضافة» في خيارات «' + name + '» ما اشتغل'; document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true })); return false; }
    await press(add, 'إضافة «' + name + '» بالخيار');
    await until(function () { return dialogWith('خيارات المنتج') ? null : 1; }, 6000, null);
    return true;
  }
  // no exact name: the products whose name holds every word written («دقة العود الهندي» → «دقة العود الهندي للتبخير الشخصي»)
  function closeHeads(q) {
    var nq = norm(q), ws = clean(q).split(' ').map(norm).filter(function (w) { return w.length > 1; }), out = [], seen = {};
    if (!nq) return out;
    document.querySelectorAll('button h2').forEach(function (h) {
      var n = norm(h.innerText); if (!n || seen[n]) return;
      if (n.indexOf(nq) >= 0 || (ws.length && ws.every(function (w) { return n.indexOf(w) >= 0; }))) { seen[n] = 1; out.push(h); }
    });
    return out;
  }
  function pickClose(q) {
    var c = closeHeads(q), ok = c.filter(function (h) { return !soldOut(h); });
    if (ok.length == 1) return { h: ok[0] };
    if (!ok.length && c.length == 1) return { h: c[0] };
    return { many: c.map(function (h) { return clean(h.innerText); }) };
  }
  // the close match found: Salla's name is used from here on (and the option, if the message gave one)
  function useClose(orig, q, h, opt) {
    var real = clean(h.innerText);
    window.__ren[orig] = real; if (opt) window.__opt[real] = opt;
    L('«' + q + '» ← أقرب منتج في سلة «' + real + '»' + (opt ? ' بالخيار «' + opt + '»' : ''));
    return real;
  }
  function manyWhy(q, many) {
    L('⛔ «' + q + '» يطابق أكثر من منتج: ' + many.join(' / '));
    window.__why = '«' + q + '» يطابق أكثر من منتج في سلة (' + many.slice(0, 4).join(' / ') + ') — اكتب الاسم أدق';
  }

  function productHead(name) {
    var h = null;
    document.querySelectorAll('h2,h3').forEach(function (e) { if (sameName(e.innerText, name)) h = e; });
    return h;
  }

  // Salla's newer way: «طلب جديد» leaves the list and puts up a small window «لديك مسودة طلب بالفعل» (متابعة التعديل / مسح المسودة)
  function draftAsk() { return dialogWith('لديك مسودة طلب بالفعل'); }
  async function clearDraftAsk() {
    var d = draftAsk(); if (!d) return false;
    var no = (clean(d.innerText).match(/#\s*(\d{6,})/) || [])[1];
    var btn = all(d).filter(function (e) { return (e.id == 'cancelBtn' || label(e) == 'مسح المسودة') && vis(e) && String(e.tagName).toLowerCase() != 'button'; })[0]
      || all(d).filter(function (e) { return e.id == 'cancelBtn' && vis(e); })[0];
    if (!btn) { L('⛔ نافذة المسودة: ما لقيت «مسح المسودة»'); return false; }
    await sleep(500); // the window still sliding in ignores a tap
    var inner = btn.shadowRoot && btn.shadowRoot.querySelector('button');
    (inner || btn).click(); L('ضغط «مسح المسودة» في نافذة سلة');
    // maybe Salla asks once more
    var cf = await until(function () { var x = dialogWith('مسح هذه المسودة'); var c = x && x.querySelector('#confirmBtn'); return c && vis(c) ? c : null; }, 3000, null);
    if (cf) { await sleep(500); var ci = cf.shadowRoot && cf.shadowRoot.querySelector('button'); (ci || cf).click(); L('أكّد المسح'); }
    var gone = await until(function () { return !draftAsk() && !dialogWith('مسح هذه المسودة') ? 1 : null; }, 10000, 'اختفاء نافذة المسودة');
    if (gone) L('🗑 مسحت مسودة قديمة' + (no ? ' #' + no : ''));
    return !!gone;
  }

  // «مسح المسودة» → its confirmation → wait till the draft is gone
  async function clearDraft() {
    var db = await until(function () { var b = buttons('مسح المسودة'); return b.length ? b[0] : null; }, 8000, null);
    if (!db) return false;
    await press(db, 'مسح المسودة القديمة');
    var cb = await until(function () { var d = dialogWith('مسح هذه المسودة'); var c = d && d.querySelector('#confirmBtn'); return c && vis(c) ? c : null; }, 6000, null);
    if (cb) {
      await sleep(600); // the window still sliding in ignores a tap
      var cin = cb.shadowRoot && cb.shadowRoot.querySelector('button');
      (cin || cb).click(); L('أكّد المسح');
      var gone = await until(function () { return dialogWith('مسح هذه المسودة') ? null : 1; }, 1500, null);
      if (!gone) { var ib = cb.shadowRoot && cb.shadowRoot.querySelector('button'); if (ib) { ib.click(); L('أكّد المسح (الزر الداخلي)'); } }
      return !!(await until(function () { return !draftOpen() && !dialogWith('مسح هذه المسودة') ? 1 : null; }, 8000, 'اختفاء المسودة'));
    }
    var ok = await until(function () {
      var d = dialogWith('مسح هذه المسودة'); if (!d) return null;
      var inside = buttons('مسح المسودة').filter(function (b) { return d.contains(b) || (d.shadowRoot && d.shadowRoot.contains(b)); });
      if (inside.length) return inside[inside.length - 1];
      // the confirm button may have no text of its own: the dialog's first action that isn't «إلغاء»
      var acts = all(d).concat([].slice.call(d.querySelectorAll('*'))).filter(function (e) { return clickable(e) && vis(e) && label(e) != 'إلغاء' && String(e.tagName).toLowerCase() == 's-button'; });
      return acts[0] || null;
    }, 6000, 'نافذة تأكيد المسح');
    if (!ok) return false;
    await press(ok, 'أكّد المسح');
    return !!(await until(function () { return !draftOpen() && !hasText('مسح هذه المسودة') ? 1 : null; }, 8000, 'اختفاء المسودة'));
  }

  // the message's product name → Salla's product (+ option), remembered in this store's own browser storage
  function memAll() { try { return JSON.parse(localStorage.getItem('__prodMem') || '{}') || {}; } catch (e) { return {}; } }
  function memGet(q) { var m = memAll()[norm(q)]; return m && m.real ? m : null; }
  function memPut(q, real, opt) {
    if (!q || !real || norm(q) == norm(real) && !opt) return;
    try { var m = memAll(); m[norm(q)] = { real: real, opt: opt || '' }; localStorage.setItem('__prodMem', JSON.stringify(m)); } catch (e) {}
  }

  // how many pieces the open draft holds: its «المنتجات (N)» (0 = not told yet)
  function draftItems() {
    var hs = all().filter(function (e) { return e.tagName == 'H2' && /^المنتجات\s*\(\s*\d+\s*\)$/.test(clean(e.textContent)); });
    var m = hs.length ? clean(hs[0].textContent).match(/(\d+)/) : null;
    return m ? +m[1] : 0;
  }
  // light test: «طلب جديد» → (an old draft: clear it, again) → the product → the draft
  async function test(name, again) {
    if (!again) window.__oldDrafts = 0;
    if (!keepT0) T0 = Date.now();
    name = clean(name);
    try {
      if (location.href.indexOf('/orders') < 0) { L('افتح صفحة الطلبات أول (🔄)'); return; }
      for (var round = 0; round < 4; round++) {
        var add = await until(function () { var a = document.querySelector('#add-new'); return a && vis(a) ? a : null; }, 8000, 'زر طلب جديد');
        if (!add) return;
        add.click(); L('ضغط طلب جديد' + (round ? ' (مرة ' + (round + 1) + ')' : ''));
        var what = await until(function () { return productList() ? 'list' : draftAsk() ? 'ask' : (draftOpen() ? 'draft' : null); }, 12000, 'قائمة المنتجات');
        if (!what) return;
        if (what == 'list') break;
        if (round == 3) { L('⛔ المسودة القديمة رجعت ٣ مرات'); return; }
        if (what == 'ask') {
          L('طلعت نافذة «لديك مسودة طلب بالفعل»');
          if (!(await clearDraftAsk())) { esc(); await sleep(1200); }
          else if (await until(function () { return productList() ? 1 : null; }, 3000, null)) break;   // (Salla may go straight to the new order)
          continue;
        }
        L('طلعت مسودة قديمة بدل القائمة');
        if (!(await clearDraft())) {
          // the delete may just be slow: give it longer, close what's left, and try «طلب جديد» again
          L('المسح تأخر — أنتظر وأعيد');
          await until(function () { return !draftOpen() && !dialogWith('مسح هذه المسودة') ? 1 : null; }, 10000, null);
          document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
          await sleep(1200);
        }
      }
      L('قائمة المنتجات ظهرت');
      var orig = name, h = productHead(name), sp0 = splitOpt(name), mem = memGet(name);
      if (!h) {
        // the products themselves come a moment after the list: wait for the first ones
        await until(function () { return document.querySelectorAll('button h2').length ? 1 : null; }, 8000, null);
        // then the list loaded (scrolling) till the remembered product, the name or its base shows — else all of it
        function found() {
          if (mem && productHead(mem.real)) return true;
          return !!(productHead(name) || (sp0 && productHead(sp0.base))); // a close name only after the whole list (two may match)
        }
        // Salla's own «ابحث عن منتج» first: the name (no option) or the remembered product typed, its results read
        var sbox = all().filter(function (e) { return e.tagName == 'INPUT' && /ابحث عن منتج/.test(e.placeholder || '') && !inMap(e); })[0];
        function heads() { return [].map.call(document.querySelectorAll('button h2'), function (e) { return clean(e.innerText); }).join('|'); }
        if (sbox && !found()) {
          var sq = mem ? mem.real : sp0 ? sp0.base : name, h0 = heads();
          typeInto(sbox, sq); L('بحث سلة: «' + sq + '»');
          // the results (or Salla's «لا توجد») — an empty list in between is only loading
          var chg = await until(function () { var hs = heads(); return hs && hs != h0 ? 1 : /لا توجد|لا يوجد|لم يتم العثور/.test(clean(document.body.innerText)) ? 1 : null; }, 8000, null);
          if (chg) {
            for (var st = 0, prev = ''; st < 6; st++) { var hh = heads(); if (hh == prev) break; prev = hh; await sleep(500); } // till the results stop changing
            L('بحث سلة: ' + document.querySelectorAll('button h2').length + ' نتيجة');
          }
          if (!found() && !closeHeads(sp0 ? sp0.base : name).length && !closeHeads(name).length) {
            L('البحث ما جاب شي — أرجع للقائمة كاملة');
            var h1 = heads(); typeInto(sbox, '');
            await until(function () { return heads() != h1 ? 1 : null; }, 6000, null); await sleep(600);
            sbox = null;
          }
        }
        // no search box (or it found nothing): the whole list, scrolled till nothing new comes for ~4 s
        if (!sbox) for (var k3 = 0, last = -1, same = 0; k3 < 80 && !found(); k3++) {
          var nh = document.querySelectorAll('button h2').length;
          if (nh == last) { if (++same >= 7) break; } else same = 0;
          last = nh;
          window.scrollBy(0, innerHeight * 2); await sleep(400);
        }
      }
      if (!h && mem) {
        h = productHead(mem.real);
        if (h) {
          window.__ren[name] = mem.real; if (mem.opt) window.__opt[mem.real] = mem.opt;
          L('«' + name + '» ← من الذاكرة «' + mem.real + '»' + (mem.opt ? ' بالخيار «' + mem.opt + '»' : ''));
          name = mem.real;
        }
      }
      if (!h) h = productHead(name);
      if (!h && sp0) {
        h = productHead(sp0.base);
        if (h) { window.__ren[name] = sp0.base; window.__opt[sp0.base] = sp0.opt; L('«' + sp0.base + '» بالخيار «' + sp0.opt + '»'); name = sp0.base; }
      }
      if (!h) {
        var qs = sp0 ? [sp0.base, name] : [name];
        for (var qi = 0; qi < qs.length && !h; qi++) {
          var r = pickClose(qs[qi]);
          if (r.h) { h = r.h; name = useClose(name, qs[qi], h, sp0 && qi == 0 ? sp0.opt : ''); }
          else if (r.many.length > 1) { manyWhy(qs[qi], r.many); return; }
        }
        if (h) h.scrollIntoView({ block: 'center' });
      }
      if (h) try { h.scrollIntoView({ block: 'center' }); } catch (e) {}
      if (!h) { L('⛔ ما لقيت «' + name + '» في قائمة منتجات سلة'); window.__why = '«' + name + '» ما لقيته في سلة'; return; }
      if (soldOut(h)) { L('⛔ «' + name + '» نفدت كميته في سلة'); window.__why = '«' + name + '» نفدت كميته في سلة'; return; }
      await press(h.closest('button') || h, 'اختار «' + name + '»');
      if (!(await chooseOptions(name))) return;
      var d = await until(function () { return hasText('تفاصيل الطلب') && hasText('مسح المسودة') ? 1 : null; }, 15000, 'المسودة');
      if (d) {
        // an old draft can come in its place (Salla keeps more than one): it holds products of its own — cleared, and «طلب جديد» once more
        var nIn = await until(function () { var x = draftItems(); return x > 0 ? x : null; }, 5000, null);
        if (nIn > 1) {
          var oldNo = draftNoNow();
          L('⛔ المسودة' + (oldNo ? ' #' + oldNo : '') + ' فيها ' + nIn + ' منتج — مسودة قديمة مو طلبنا');
          // he said: any old draft may go, whatever it holds — up to fifteen in one order (≈3 minutes), so it can never go round for ever
          if ((window.__oldDrafts = (window.__oldDrafts || 0) + 1) > 15) { window.__why = 'مسحت 15 مسودة قديمة وسلة لسا تفتح غيرها — كمّل بإرسال الطلب مرة ثانية'; L('⛔ ' + window.__why); return; }
          if (!(await clearDraft())) { window.__why = 'ما قدرت أمسح المسودة القديمة' + (oldNo ? ' #' + oldNo : ''); L('⛔ ' + window.__why); return; }
          L('🗑 مسحت المسودة القديمة' + (oldNo ? ' #' + oldNo : '') + ' (' + window.__oldDrafts + ') — أبدأ من جديد');
          await sleep(1200);
          return await test(orig, true);
        }
        window.__oldDrafts = 0;
        window.__draftNo = ''; window.__reopens = 0; await noteDraft(); memPut(orig, name, window.__opt[name] || ''); L('✅ المسودة مفتوحة — المجموع ' + ((Date.now() - T0) / 1000).toFixed(1) + ' ثانية'); return true; }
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
    p.querySelectorAll('h2').forEach(function (h) { if (sameName(h.innerText, name)) hit = h.closest('s-panel-body') || h.parentElement; });
    return hit;
  }
  function inRow(r, ariaOrId) {
    return [].slice.call(r.querySelectorAll('s-input,s-button')).filter(function (e) {
      var a = clean(e.getAttribute('aria-label')); return a == ariaOrId || (e.id || '').indexOf(ariaOrId) == 0;
    })[0];
  }
  // the «ملخص سعر الطلب» panel's text, shadow roots included, digits made plain, direction marks removed
  // all the text under a node, shadow roots included, in reading order
  function deepTxt(n) {
    var out = [];
    (function walk(x) {
      if (!x) return;
      if (x.nodeType == 3) { out.push(x.nodeValue); return; }
      if (x.nodeType != 1 && x.nodeType != 11) return;
      if (x.nodeType == 1 && /^(STYLE|SCRIPT)$/.test(x.tagName)) return;
      if (x.shadowRoot) walk(x.shadowRoot);
      for (var c = x.firstChild; c; c = c.nextSibling) walk(c);
    })(n);
    return out.join(' ');
  }
  function sumText() {
    var box = [].slice.call(document.querySelectorAll('s-panel')).filter(function (p) { var h = p.querySelector('s-panel-head'); return h && clean(h.textContent).indexOf('ملخص سعر الطلب') >= 0; }).pop();
    var t = box ? deepTxt(box) : '';
    if (!/[0-9\u0660-\u0669\u06F0-\u06F9]|\uD835/.test(t)) t = (box ? box.innerText : '') + ' ' + document.body.innerText;
    return clean(digits(t).replace(/[\u200B-\u200F\u202A-\u202E\u2066-\u2069\u00A0\u061C]/g, ' '));
  }
  function cartTotal() {
    var m = sumText().match(/إجمالي السلة[^0-9]{0,20}([0-9][0-9.,]*)/);
    return m ? m[1] : null;
  }
  // a short wait that the slow-net stretch doesn't blow up (for checks we can carry on without)
  async function brief(f, ms) {
    var t = Date.now();
    while (Date.now() - t < ms) { var x = f(); if (x) return x; await sleep(150); }
    return null;
  }
  // an edit pencil the usual look-up can't see (off screen, not laid out yet): found by its aria-label anywhere, its panel brought into view
  var PEN_PANEL = { 'تعديل عنوان التوصيل': 'عنوان التوصيل', 'تعديل العميل': 'العميل', 'تعديل الدفع': 'الدفع', 'تعديل المنتجات': 'المنتجات', 'تعديل شركة التوصيل': 'شركة التوصيل' };
  function penAnywhere(pencil) {
    var b = all().filter(function (e) {
      if (String(e.tagName).toLowerCase() != 's-button') return false;
      return clean(e.getAttribute && e.getAttribute('aria-label')) == pencil || clean(e.innerText) == pencil;
    });
    return b.filter(vis)[0] || b[0] || null;
  }
  async function bringPen(pencil) {
    var b = penAnywhere(pencil);
    var head = PEN_PANEL[pencil], pn = null;
    if (head) pn = [].slice.call(document.querySelectorAll('s-panel')).filter(function (x) { var h = x.querySelector('s-panel-head'); return h && clean(h.textContent).indexOf(head) == 0; })[0];
    var target = (b && vis(b)) ? b : pn || b;
    if (!target) return null;
    try { target.scrollIntoView({ block: 'center' }); } catch (e) {}
    await sleep(600);
    b = penAnywhere(pencil);
    return b && vis(b) ? b : null;
  }
  // what the page had when a pencil wasn't found (for the log)
  function penWhy(pencil) {
    var heads = [].slice.call(document.querySelectorAll('s-panel-head')).map(function (h) { return clean(h.textContent).slice(0, 14); }).slice(0, 10).join('، ');
    var n = all().filter(function (e) { return clean(e.getAttribute && e.getAttribute('aria-label')) == pencil; }).length;
    return 'أزرار بنفس الاسم: ' + n + ' — اللوحات: ' + (heads || 'ولا وحدة') + ' — ' + location.pathname;
  }
  async function openProducts() {
    if (panel() && !dialogClosing()) return true;
    for (var tries = 1; tries <= 3; tries++) {
      await until(function () { return dialogClosing() ? null : 1; }, 4000, null); // the last window must be gone first
      await sleep(300);
      if (panel() && !dialogClosing()) return true;
      var pb = await until(function () { var b = buttons('تعديل المنتجات'); return b.length ? b[0] : null; }, 3000, null);
      if (!pb) pb = await bringPen('تعديل المنتجات');
      if (!pb) pb = await until(function () { var b = buttons('تعديل المنتجات'); return b.length ? b[0] : null; }, 5000, null);
      if (!pb && tries < 3 && await backToDraft()) { if (panel() && !dialogClosing()) return true; continue; }
      if (!pb) { L('⛔ ما لقيت «تعديل المنتجات» — ' + penWhy('تعديل المنتجات')); return false; }
      await press(pb, 'فتح تعديل المنتجات' + (tries > 1 ? ' (مرة ' + tries + ')' : ''));
      if (await until(panel, 6000, null)) {
        await sleep(500); // a window that was only passing through closes again: it must stay
        if (panel() && !dialogClosing()) return true;
      }
    }
    L('⛔ ما طلع: نافذة المنتجات');
    return false;
  }
  // Salla's red «جاري تعديله بالفعل، يرجى الانتظار قليلاً»: it is still on the last change
  function sallaBusy() { return deepText('جاري تعديله') || deepText('يرجى الانتظار') ? 1 : null; }
  async function calm(why) {
    if (sallaBusy()) { L('سلة قالت انتظر' + (why ? ' (' + why + ')' : '') + ' — ينتظر ثانيتين'); await sleep(2000); }
    await until(function () { return sallaBusy() ? null : 1; }, 6000, null);
  }
  // the edit window («تعديل على الطلب») after a save: still on screen while it closes
  // titled «تعديل على الطلب», or «طلب جديد» on a fresh draft: the one holding the edit tabs
  function editDialog() {
    var t = document.querySelector('#mobile-edit-tab-products');
    var d = t && t.closest('[role=dialog]');
    return d && vis(d) ? d : dialogWith('تعديل على الطلب');
  }
  function dialogClosing() { var d = editDialog(); return d && (d.getAttribute('data-state') == 'closed' || getComputedStyle(d).opacity < 0.9) ? 1 : null; }
  // between steps: the last window closed, Salla not busy, a breath
  async function settle() {
    await sleep(300);
    // only a window that is closing is waited for; one left open (nothing to save) is used through its tabs
    await until(function () { return editDialog() && dialogClosing() ? null : 1; }, 4000, null);
    await until(function () { return sallaBusy() ? null : 1; }, 6000, null);
    await sleep(400);
  }
  async function setQty(name, q) {
    var r = await readyRow(name); if (!r) return false;
    for (var k = 0; k < 20; k++) {
      var v = parseInt(val(inRow(r, 'الكمية')));
      if (v == q) { L('الكمية ' + q + ' لـ«' + name + '»'); return true; }
      if (!(v < q)) { L('⛔ الكمية ' + v + ' ما أقدر أنزلها'); return false; }
      var plus = inRow(r, 'زيادة الكمية'); if (!plus) { L('⛔ ما لقيت زر +'); return false; }
      await press(plus, '+');
      // wait for Salla to show the new quantity before any next tap
      await until(function () { var rr = row(name); var nv = rr && parseInt(val(inRow(rr, 'الكمية'))); return nv && nv != v ? 1 : null; }, 3000, null);
      await sleep(300); await calm('الكمية');
      r = (await readyRow(name)) || r;
    }
    return false;
  }
  async function setPrice(name, price) {
    var r = await readyRow(name); if (!r) return false;
    var inp = inner(inRow(r, 'editable-input'));
    if (parseFloat(digits(inp.value)) === parseFloat(price)) { L('السعر ' + price + ' لـ«' + name + '» (نفسه)'); return 'same'; }
    if (!onScreen(inp)) { inp.scrollIntoView({ block: 'center' }); await sleep(400); }
    setVal(inp, String(price)); inp.blur();
    await sleep(600); await calm('السعر');
    var r2 = row(name) || r;
    L('السعر ' + val(inRow(r2, 'editable-input')) + ' لـ«' + name + '»');
    return true;
  }
  async function addProduct(name) {
    var ab = await until(function () { var b = buttons('اضافة منتج للطلب'); return b.length ? b[0] : null; }, 6000, null);
    if (!ab) { L('⛔ ما لقيت «اضافة منتج للطلب»'); return false; }
    await press(ab, 'اضافة منتج للطلب');
    // the picker: product buttons with the name in an h2 (not the rows of the tab)
    function pick() {
      var hit = null;
      document.querySelectorAll('button h2').forEach(function (h) { if (sameName(h.innerText, name) && vis(h)) hit = h; });
      return hit;
    }
    var h = await until(pick, 8000, null);
    if (!h) {
      var box = all().filter(function (e) { return e.tagName == 'INPUT' && vis(e) && e.id != 'resource-search' && (e.type == 'text' || e.type == 'search'); }).pop();
      // the first words only (brackets out): Salla's search is picky, the exact name is checked after
      var q = clean(name.replace(/[()\[\]{}«»"'-]/g, ' ')).split(' ').slice(0, 2).join(' ');
      if (box) { setVal(box, q); L('كتب «' + q + '» في البحث'); h = await until(pick, 8000, null); }
      else L('⛔ ما طلعت قائمة الإضافة');
    }
    var sp1 = splitOpt(name);
    if (!h && sp1) {
      var box2 = all().filter(function (e) { return e.tagName == 'INPUT' && vis(e) && e.id != 'resource-search' && (e.type == 'text' || e.type == 'search'); }).pop();
      var q2 = clean(sp1.base.replace(/[()\[\]{}«»"'-]/g, ' ')).split(' ').slice(0, 2).join(' ');
      if (box2) { setVal(box2, q2); L('كتب «' + q2 + '» في البحث'); }
      h = await until(function () { var hit = null; document.querySelectorAll('button h2').forEach(function (x) { if (sameName(x.innerText, sp1.base) && vis(x)) hit = x; }); return hit; }, 8000, null);
      if (h) { window.__ren[name] = sp1.base; window.__opt[sp1.base] = sp1.opt; L('«' + sp1.base + '» بالخيار «' + sp1.opt + '»'); name = sp1.base; }
    }
    if (!h) {
      var qs2 = sp1 ? [sp1.base, name] : [name];
      for (var qi2 = 0; qi2 < qs2.length && !h; qi2++) {
        var r2 = pickClose(qs2[qi2]);
        if (r2.h) { h = r2.h; name = useClose(name, qs2[qi2], h, sp1 && qi2 == 0 ? sp1.opt : ''); }
        else if (r2.many.length > 1) { manyWhy(qs2[qi2], r2.many); return false; }
      }
    }
    if (!h) { L('⛔ «' + name + '» ما لقيته في سلة'); window.__why = '«' + name + '» ما لقيته في سلة'; return false; }
    if (soldOut(h)) { L('⛔ «' + name + '» نفدت كميته في سلة'); window.__why = '«' + name + '» نفدت كميته في سلة'; return false; }
    await press(h.closest('button'), 'اختار «' + name + '»');
    if (!(await chooseOptions(name))) return false;
    return !!(await readyRow(name));
  }
  function saveBtn() { var b = buttons('حفظ تعديلات المنتجات')[0]; return b && !b.disabled && !b.hasAttribute('disabled') ? b : null; }
  function pending() { var p = panel(); return p && clean(p.innerText).indexOf('تم تعديل هذا المنتج') >= 0; }
  // Salla may keep part of the edits for a second save (a new product first, a changed one after): save till nothing is left
  async function saveProducts() {
    for (var round = 1; round <= 3; round++) {
      if (round > 1) await sleep(1500);
      await calm('قبل الحفظ');
      var s = await until(saveBtn, round == 1 ? 6000 : 2500, round == 1 ? 'زر الحفظ مفعّل' : null);
      if (!s) { if (round == 1) return false; break; }
      await press(s, 'حفظ تعديلات المنتجات' + (round > 1 ? ' (مرة ' + round + ')' : ''));
      var ok = await until(function () { var c = buttons('حفظ التعديلات'); return c.length ? c[c.length - 1] : null; }, 6000, 'تأكيد الحفظ');
      if (!ok) return false;
      await press(ok, 'حفظ التعديلات');
      await until(function () { return !panel() || hasText('تم الحفظ بنجاح') || !buttons('حفظ التعديلات').length ? 1 : null; }, 8000, null);
      await until(function () { return !panel() || (!pending() && !sallaBusy()) ? 1 : null; }, 2500, null); // the «edited» mark clears a moment after saving
      if (sallaBusy()) { await calm('بعد الحفظ'); continue; }
      if (!panel() || (!pending() && !saveBtn())) return true;
      if (pending()) L('باقي تعديل ما انحفظ — يحفظ مرة ثانية');
    }
    if (panel() && pending()) { L('⛔ باقي تعديل ما انحفظ بعد 3 مرات'); return false; }
    return true;
  }
  // test 2: first product ×2, add a second one at a price, save, read the cart total
  async function products(name2, price2) {
    if (!keepT0) T0 = Date.now();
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
      L('✅ انحفظ — إجمالي السلة ' + t + ' — المجموع ' + ((Date.now() - T0) / 1000).toFixed(1) + ' ثانية');
      return true;
    } catch (e) { L('⛔ ' + e); }
  }

  // ---- payment tab ----
  function deepText(w) { return all().some(function (e) { return e.children && e.children.length == 0 && clean(e.textContent).indexOf(w) >= 0 && vis(e); }); }
  function payPanel() { var p = document.querySelector('#mobile-edit-panel-payment'); return p && vis(p) ? p : null; }
  async function openTab(which, pencil) {
    var panelSel = '#mobile-edit-panel-' + which;
    function open() { var p = document.querySelector(panelSel); return p && vis(p) && !dialogClosing() ? p : null; }
    await until(function () { return dialogClosing() ? null : 1; }, 4000, null); // a window still closing: let it go first
    if (open()) return true;
    // a tap while the last window is still sliding away is lost: look again and tap again (up to 3 times)
    for (var tries = 1; tries <= 3; tries++) {
      await until(function () { return dialogClosing() ? null : 1; }, 4000, null);
      await sleep(300);
      function look() {
        var t = document.querySelector('#mobile-edit-tab-' + which);
        if (t && vis(t) && !dialogClosing()) return { tab: t };
        var b = buttons(pencil); return b.length ? { pen: b[0] } : null;
      }
      var got = await until(look, 3000, null);
      if (!got) { var bp = await bringPen(pencil); if (bp) { L('لقيت «' + pencil + '» تحت — نزلت له'); got = { pen: bp }; } }
      if (!got) got = await until(look, 5000, null);
      if (!got && tries < 3 && await backToDraft()) continue;
      if (!got) { L('⛔ ما لقيت «' + pencil + '» — ' + penWhy(pencil)); return false; }
      if (got.tab) await press(got.tab, 'تبويب ' + which + (tries > 1 ? ' (مرة ' + tries + ')' : ''));
      else await press(got.pen, pencil + (tries > 1 ? ' (مرة ' + tries + ')' : ''));
      if (await until(open, 3500, null)) return true;
    }
    L('⛔ ما طلع: تبويب ' + which);
    return false;
  }
  // by id; Salla's newer radios have no «option_x» id, only value «x» — found by that too
  function byIdDeep(id) {
    var a = all(), e = a.filter(function (x) { return x.id == id; })[0];
    if (e || id.indexOf('option_') != 0) return e;
    var v = id.slice(7);
    return a.filter(function (x) { return x.tagName == 'INPUT' && String(x.type).toLowerCase() == 'radio' && x.value == v; })[0];
  }
  async function choosePaid() {
    var r = await until(function () { return byIdDeep('option_paid'); }, 6000, 'خيار مدفوع كاملًا'); if (!r) return false;
    if (!r.checked) {
      var lab = all().filter(function (e) { return e.tagName == 'LABEL' && clean(e.innerText) == 'مدفوع كاملًا' && vis(e); })[0];
      await press(lab || r, 'مدفوع كاملًا');
    }
    return !!(await until(function () { var x = byIdDeep('option_paid'); return x && x.checked ? 1 : null; }, 4000, 'تأشير مدفوع كاملًا'));
  }
  async function chooseMethod(value, name) {
    var r = await until(function () { var p = payPanel(); return p && [].slice.call(p.querySelectorAll('input[type=radio]')).filter(function (e) { return e.value == value; })[0]; }, 6000, 'خيار ' + name);
    if (!r) return false;
    if (!r.checked) await press(r, name);
    return !!(await until(function () { return r.checked ? 1 : null; }, 4000, 'تأشير ' + name));
  }
  // the events a real tap sends, dispatched by script (Salla's s-select only listens to these)
  function tapEvents(el) {
    var r = rect(el), x = r.left + r.width / 2, y = r.top + r.height / 2;
    var o = { bubbles: true, composed: true, cancelable: true, clientX: x, clientY: y, button: 0, view: window };
    try { el.dispatchEvent(new PointerEvent('pointerdown', Object.assign({ pointerId: 1, pointerType: 'touch', isPrimary: true }, o))); } catch (e) {}
    el.dispatchEvent(new MouseEvent('mousedown', o));
    try { el.dispatchEvent(new PointerEvent('pointerup', Object.assign({ pointerId: 1, pointerType: 'touch', isPrimary: true }, o))); } catch (e) {}
    el.dispatchEvent(new MouseEvent('mouseup', o));
    el.dispatchEvent(new MouseEvent('click', o));
  }
  function bankLabel(sel) {
    var root = sel.shadowRoot || sel;
    var lab = all(root).filter(function (e) { return e.getAttribute && e.getAttribute('role') == 'button'; })[0];
    return lab ? clean(lab.innerText) : clean(sel.innerText);
  }
  // the first bank account, picked in Salla's own list (its item by id), then checked it stays
  async function chooseFirstBank() {
    var sel = await until(function () { var p = payPanel(); var x = p && p.querySelector('s-select'); return x && vis(x) ? x : null; }, 6000, 'قائمة اختر البنك');
    if (!sel) return false;
    var root = sel.shadowRoot || sel;
    function accounts() { var x = all(root).filter(function (e) { return e.tagName == 'SELECT'; })[0]; return x && [].slice.call(x.options).some(function (o) { return o.value || o.id; }) ? x : null; }
    function opener0() { return all(root).filter(function (e) { return e.getAttribute && e.getAttribute('role') == 'button' && vis(e); })[0]; }
    // the first account in the opened list (when Salla only loads them once the list is opened)
    function firstItem() {
      var li = all(root).filter(function (e) { return /^o-/.test(e.id || '') && vis(e); })[0];
      return li ? (all(li).filter(function (e) { return e.getAttribute && e.getAttribute('role') == 'menuitem'; })[0] || li) : null;
    }
    var s2 = await until(accounts, 2000, null);
    for (var k = 0; k < 2 && !s2; k++) {
      // Salla loads the accounts late: open the list so it fetches them
      var op = opener0();
      if (!op) break;
      if (!onScreen(op)) { op.scrollIntoView({ block: 'center' }); await sleep(400); }
      tapEvents(op); L('الحسابات ما طلعت — فتحت قائمة البنك' + (k ? ' (مرة 2)' : ''));
      var it0 = await until(firstItem, 5000, null);
      if (it0) {
        var nm = clean(it0.innerText || it0.textContent);
        tapEvents(it0); L('اختار «' + nm + '» (أول حساب)');
        await until(function () { return nm && bankLabel(sel).indexOf(nm) >= 0 ? 1 : null; }, 2000, null);
        if (nm && bankLabel(sel).indexOf(nm) >= 0) { L('البنك ثابت: ' + bankLabel(sel)); return true; }
      }
      s2 = await until(accounts, 2000, null);
    }
    if (!s2) { L('⛔ ما طلع: حسابات البنك'); return false; }
    var first = [].slice.call(s2.options).filter(function (o) { return o.value || o.id; })[0];
    var id = first.id || first.value, name = clean(first.text);
    for (var tries = 1; tries <= 3; tries++) {
      var opener = all(root).filter(function (e) { return e.getAttribute && e.getAttribute('role') == 'button' && vis(e); })[0];
      if (!opener) { L('⛔ ما لقيت زر قائمة البنك'); return false; }
      if (!onScreen(opener)) { opener.scrollIntoView({ block: 'center' }); await sleep(400); }
      tapEvents(opener); L('فتح قائمة البنك' + (tries > 1 ? ' (مرة ' + tries + ')' : ''));
      var item = await until(function () {
        var li = all(root).filter(function (e) { return e.id == 'o-' + id; })[0];
        var it = li && (all(li).filter(function (e) { return e.getAttribute && e.getAttribute('role') == 'menuitem'; })[0] || li);
        return it && vis(it) ? it : null;
      }, 3000, null);
      if (!item) { L('القائمة ما انفتحت'); continue; }
      tapEvents(item); L('اختار «' + name + '» #' + id);
      await until(function () { return bankLabel(sel).indexOf(name) >= 0 ? 1 : null; }, 1500, null);
      await sleep(250);
      if (bankLabel(sel).indexOf(name) >= 0) { L('البنك ثابت: ' + bankLabel(sel)); return true; }
      L('الخانة ما تحدثت (' + bankLabel(sel) + ')');
    }
    L('⛔ البنك ما انختار');
    return false;
  }
  async function uploadReceipt(b64) {
    var inp = await until(function () { return all().filter(function (e) { return e.tagName == 'INPUT' && e.type == 'file'; })[0]; }, 6000, 'خانة الإيصال');
    if (!inp) return false;
    var bin = atob(b64), bytes = new Uint8Array(bin.length);
    for (var i = 0; i < bin.length; i++) bytes[i] = bin.charCodeAt(i);
    var file = new File([bytes], 'receipt_' + Date.now() + '.jpg', { type: 'image/jpeg' });
    var dt = new DataTransfer(); dt.items.add(file);
    inp.files = dt.files;
    inp.dispatchEvent(new Event('change', { bubbles: true }));
    L('أعطى سلة صورة الإيصال');
    if (!(await until(function () { return deepText('Upload complete') || deepText('اكتمل') ? 1 : null; }, 20000, 'اكتمال رفع الإيصال'))) return false;
    // the form only takes it once the server path is written in: wait for it
    var path = await until(function () { return all().filter(function (e) { return e.tagName == 'INPUT' && e.type == 'hidden' && /^https?:\/\/.*salla/.test(e.value || ''); })[0]; }, 6000, null);
    if (!path) L('⚠️ مسار الإيصال ما انكتب في النموذج');
    await sleep(700); // let the form take the path before «حفظ»
    return true;
  }
  // Salla said the receipt is missing (its path didn't register): take it off and upload it again
  async function reupload(b64) {
    var rm = all().filter(function (e) { return e.tagName == 'BUTTON' && /^remove$/i.test(clean(e.innerText || e.textContent)) && vis(e); })[0];
    if (rm) { rm.click(); await sleep(800); }
    return await uploadReceipt(b64);
  }
  // an error Salla shows about the payment receipt (a toast or a field message)
  function receiptError() {
    return all().some(function (e) {
      if (!e.children || e.children.length || !vis(e)) return false;
      var t = clean(e.textContent);
      return t.length < 120 && /(الإيصال|ايصال|إيصال|receipt|صورة التحويل)/i.test(t) && /(مطلوب|يجب|required|ارفاق|إرفاق|ناقص|خطأ|error)/i.test(t);
    });
  }
  async function saveTab(label, panelSel, failFast) {
    var s = await until(function () { var b = buttons(label)[0]; return b && !b.disabled && !b.hasAttribute('disabled') ? b : null; }, 6000, 'زر ' + label);
    if (!s) return false;
    function okToast() { return hasText('تم الحفظ بنجاح') || hasText('تم حفظ الطلب بنجاح'); }
    function saved() { var p = document.querySelector(panelSel); return !p || !vis(p) || okToast(); }
    function confirmBtn() { var c = buttons('حفظ التعديلات'); return c.length ? c[c.length - 1] : null; }
    // a «تم الحفظ بنجاح» still on screen from the save before would read as this one's: wait till it's gone
    if (okToast()) {
      L('ينتظر «تم الحفظ بنجاح» السابقة تختفي');
      var gone = await until(function () { return okToast() ? null : 1; }, 8000, null);
      if (!gone) {
        // still there: close it, so only a new one counts
        all().filter(function (e) { return vis(e) && e.getAttribute && e.getAttribute('role') == 'alert'; }).forEach(function (al) {
          var x = all(al.parentElement || al).filter(function (b) { return b.tagName == 'BUTTON' && /close/i.test(b.getAttribute('aria-label') || ''); })[0];
          if (x) x.click();
        });
        await until(function () { return okToast() ? null : 1; }, 3000, null);
        if (okToast()) { L('⛔ «تم الحفظ بنجاح» القديمة ما اختفت — ما أقدر أتأكد من الحفظ'); return false; }
      }
    }
    var ok = null;
    for (var tries = 1; tries <= 3 && !ok; tries++) {
      if (tries == 1) await press(s, label);
      else {
        // the press didn't take (Salla was still busy with the ticks): press the real button inside it
        var b2 = buttons(label)[0] || s;
        var real = (b2.shadowRoot && b2.shadowRoot.querySelector('button')) || b2;
        if (!onScreen(real)) { real.scrollIntoView({ block: 'center' }); await sleep(400); }
        tapEvents(real); real.click();
        L(label + ' — مرة ' + tries);
      }
      ok = await until(function () { return saved() ? 'done' : confirmBtn(); }, tries == 1 ? 1800 : 3000, null);
    }
    if (ok == 'done') { L('✅ انحفظ بدون تأكيد'); return true; }
    if (!ok) L('⛔ ما طلع: تأكيد الحفظ');
    if (!ok) {
      var why = all().filter(function (e) { return vis(e) && e.children && e.children.length == 0 && /مطلوب|required|يجب/.test(clean(e.textContent)); }).map(function (e) { return clean(e.textContent); }).slice(0, 3).join(' | ');
      if (why) L('سلة تقول: ' + why);
      return false;
    }
    var ff = failFast && !failFast() ? failFast : null; // only a message that shows up after this press counts
    await press(ok, 'حفظ التعديلات');
    var r = await until(function () { return saved() ? 1 : ff && ff() ? 'fail' : null; }, 20000, 'انحفظ');
    if (r == 'fail') { L('سلة رفضت الحفظ على طول'); return false; }
    return !!r;
  }
  // test 3: paid in full, bank transfer, the first bank account, a receipt, save
  // cash on delivery: «مدفوع كاملًا» → «دفع عند الاستلام» (open once the address and SMSA are in)
  async function paymentCod() {
    if (!keepT0) T0 = Date.now();
    try {
      if (!(await openTab('payment', 'تعديل الدفع'))) return;
      if (!(await choosePaid())) return;
      var r = await until(function () { var p = payPanel(); return p && [].slice.call(p.querySelectorAll('input[type=radio]')).filter(function (e) { return e.value == 'cod'; })[0]; }, 6000, 'خيار دفع عند الاستلام');
      if (!r) return;
      if (r.disabled) { L('⛔ «دفع عند الاستلام» مقفول في سلة لهذا الطلب'); return; }
      if (!(await chooseMethod('cod', 'دفع عند الاستلام'))) return;
      if (!(await saveTab('حفظ تعديلات الدفع', '#mobile-edit-panel-payment'))) return;
      await sleep(600);
      L('✅ انحفظ الدفع — عند الاستلام — المجموع ' + ((Date.now() - T0) / 1000).toFixed(1) + ' ثانية');
      return true;
    } catch (e) { L('⛔ ' + e); }
  }
  // the order's grand total (after shipping and any cash-on-delivery fee)
  // the order on screen needs no shipping («لا يتطلب شحن» / pickup)
  function noShipOV() {
    return [].slice.call(document.querySelectorAll('s-panel')).some(function (p) { var h = p.querySelector('s-panel-head'); return h && clean(h.innerText).indexOf('عنوان التوصيل') == 0 && /لا يتطلب شحن|استلام من/.test(clean(p.innerText)); });
  }
  function panelNamed(re) { return [].slice.call(document.querySelectorAll('s-panel')).filter(function (p) { var h = p.querySelector('s-panel-head'); return h && re.test(clean(h.textContent)); }).pop() || null; }
  // Salla shows no «ملخص سعر الطلب» before the payment is chosen: the draft's own figures then — each product line's price
  // (after its weight) + the shipping written at «شركة التوصيل» («مجاني» = 0). null when any of it can't be read: never a guess
  function draftTotal() {
    var pp = panelNamed(/^المنتجات/); if (!pp) return null;
    var pt = clean(digits(deepTxt(pp)).replace(/٫/g, '.')), m, sum = 0, n = 0, re = /(?:كجم|جم|كغ|غ)\s*([0-9][0-9.,]*)/g;
    while ((m = re.exec(pt))) { sum += parseFloat(m[1].replace(/,/g, '')); n++; }
    var cnt = (clean(pp.querySelector('s-panel-head').textContent).match(/\((\d+)\)/) || [])[1];
    if (!n) return null;
    var ship;
    if (noShipOV()) ship = 0;
    else {
      var sp = panelNamed(/^شركة التوصيل/); if (!sp) return null;
      var st = clean(digits(deepTxt(sp)).replace(/٫/g, '.'));
      if (/لم يتم اختيار شركة/.test(st)) return null;
      var sm = st.replace(/^شركة التوصيل/, '').match(/([0-9][0-9.,]*)/);
      if (/مجاني/.test(st)) ship = 0; else if (sm) ship = parseFloat(sm[1].replace(/,/g, '')); else return null;
    }
    var tot = Math.round((sum + ship) * 100) / 100;
    if (window.__dtLast != tot) { window.__dtLast = tot; L('ما فيه ملخص — من المسودة: المنتجات ' + Math.round(sum * 100) / 100 + (cnt ? ' (' + n + ' سطر)' : '') + ' + الشحن ' + (ship ? ship : 'مجاني/0') + ' = ' + tot); }
    return tot;
  }
  function grandTotal() {
    // no summary on the page at all (Salla shows it only once a payment is chosen): the draft's own figures
    if (!panelNamed(/ملخص سعر الطلب/)) return draftTotal();
    // the summary's own digits sit in shadow roots in a special font: read them as orderSum does
    var t = sumText();
    var re = /(?:^|[^ل])(?:الإجمالي|الاجمالي)(?!\s*السلة)[^0-9]{0,12}([0-9][0-9.,]*)/g, m, last = null;
    while ((m = re.exec(t))) last = m[1];
    if (last) return parseFloat(last.replace(/,/g, ''));
    // no «الإجمالي» line: cart + shipping + the cash-on-delivery fee
    var sum = orderSum();
    if (!sum) return null;
    var fee = t.match(/رسوم الدفع عند الاستلام[^0-9]{0,20}([0-9][0-9.,]*)/);
    if (!fee && t.indexOf('رسوم الدفع') >= 0) return null; // the fee is there but not readable yet
    return Math.round((sum.total + (fee ? parseFloat(fee[1].replace(/,/g, '')) : 0)) * 100) / 100;
  }
  // a fee (cash on delivery) pushed the total over what the customer pays: take it off the flexible product
  async function fixTotal(lines, amt) {
    if (!(amt >= 0)) return true;
    var flex = -1;
    for (var k = 0; k < lines.length; k++) if (!lines[k].price) flex = k;
    if (flex < 0) flex = lines.length - 1;
    // the summary sits at the bottom: brought into view so it renders (no map in a new order's page view)
    var sbox = [].slice.call(document.querySelectorAll('s-panel')).filter(function (p) { var h = p.querySelector('s-panel-head'); return h && clean(h.textContent).indexOf('ملخص سعر الطلب') >= 0; }).pop();
    if (sbox) { try { sbox.scrollIntoView({ block: 'center' }); } catch (e) {} await sleep(800); }
    var tot = await until(grandTotal, 8000, null);
    if (tot == null && !sbox && noShipOV()) {
      // no shipping and no payment chosen yet: Salla shows no summary — the products' own totals are the total
      var pp = [].slice.call(document.querySelectorAll('s-panel')).filter(function (p) { var h = p.querySelector('s-panel-head'); return h && /^المنتجات/.test(clean(h.textContent)); }).pop();
      var pt = pp ? clean(digits(deepTxt(pp)).replace(/٫/g, '.')) : '', m, sum = 0, n = 0, re = /كجم\s*([0-9][0-9.,]*)/g;
      while ((m = re.exec(pt))) { sum += parseFloat(m[1].replace(/,/g, '')); n++; }
      sum = Math.round(sum * 100) / 100;
      L('ما فيه ملخص (بدون شحن) — مجموع المنتجات ' + (n ? sum : '؟') + ' والمطلوب ' + amt);
      if (n && Math.abs(sum - amt) <= 0.01) return true;
      L('⛔ مجموع المنتجات مو نفس المبلغ — ما أنشئ الطلب'); window.__why = 'مجموع المنتجات ' + sum + ' مو ' + amt; return false;
    }
    if (tot == null) { L('⛔ ما قريت إجمالي الطلب — ما أنشئ الطلب بمبلغ غلط'); L('الملخص اللي شفته: ' + (sumText().slice(0, 160) || '(فاضي)')); window.__why = 'ما قريت إجمالي الطلب'; return false; }
    if (Math.abs(tot - amt) <= 0.5) { L('الإجمالي ' + tot + ' ✓'); return true; }
    var fq = Math.max(1, parseInt(lines[flex].qty) || 1);
    if (!(await openProducts())) return false;
    var rr = await readyRow(clean(lines[flex].name)); if (!rr) return false;
    var cur = parseFloat(val(inRow(rr, 'editable-input')));
    if (isNaN(cur)) { L('⛔ ما قريت سعر «' + lines[flex].name + '»'); return false; }
    var nu = Math.max(1, Math.round((cur + (amt - tot) / fq) * 100) / 100);
    L('الإجمالي ' + tot + ' بدل ' + amt + ' (رسوم) — السعر ' + cur + ' ← ' + nu);
    var r = await setPrice(clean(lines[flex].name), String(nu));
    if (r && r !== 'same') { if (!(await saveProducts())) return false; await sleep(800); await settle(); }
    // check it came out right before the order is made
    var t2 = await until(function () { var g = grandTotal(); return g != null && Math.abs(g - amt) <= 0.5 ? g : null; }, 6000, null);
    if (t2 == null) { var g2 = grandTotal(); L('⛔ الإجمالي بعد التعديل ' + (g2 == null ? 'ما انقرى' : g2) + ' مو ' + amt); window.__why = 'الإجمالي ما طابق ' + amt; return false; }
    L('✅ الإجمالي ' + t2 + ' ✓');
    return true;
  }
  // waiting for payment: «غير مدفوع», and the payment methods he ticked in «إعدادات متجري»
  async function paymentUnpaid(methods) {
    if (!keepT0) T0 = Date.now();
    try {
      if (!(await openTab('payment', 'تعديل الدفع'))) return;
      var r = await until(function () { return byIdDeep('option_pending_payment'); }, 6000, 'خيار غير مدفوع'); if (!r) return;
      if (!r.checked) {
        var lab = all().filter(function (e) { return e.tagName == 'LABEL' && clean(e.innerText) == 'غير مدفوع' && vis(e); })[0];
        (lab || r).click();
        if (!(await until(function () { var x = byIdDeep('option_pending_payment'); return x && x.checked ? 1 : null; }, 4000, 'تأشير غير مدفوع'))) return;
      }
      L('غير مدفوع');
      var want = (methods || []).map(String);
      function payBoxes() {
        var p = payPanel(); if (!p) return [];
        return all(p).filter(function (e) { return e.tagName == 'INPUT' && e.type == 'checkbox' && e.value && e.value != 'undefined' && e.value != 'on'; });
      }
      var boxes = await until(function () { var b = payBoxes(); return b.length ? b : null; }, 8000, null);
      if (!boxes) {
        // reopen «غير مدفوع» once: Salla sometimes draws the methods only after the choice is clicked again
        var lab2 = all().filter(function (e) { return e.tagName == 'LABEL' && clean(e.innerText) == 'غير مدفوع' && vis(e); })[0];
        if (lab2) { lab2.click(); boxes = await until(function () { var b = payBoxes(); return b.length ? b : null; }, 6000, null); }
      }
      if (!boxes) { L('⛔ ما لقيت مربعات طرق الدفع'); return; }
      L('مربعات الدفع: ' + boxes.map(function (b) { return b.value; }).join('، '));
      var done = [];
      for (var i = 0; i < boxes.length; i++) {
        var b = boxes[i], on = want.indexOf(b.value) >= 0;
        if (b.disabled) continue;
        if (b.checked != on) {
          var root = b.getRootNode(), lb = root && root.querySelector && root.querySelector('label[for="' + b.id + '"]');
          if (!lb) { var host = root && root.host; lb = host && all(host.shadowRoot || host).filter(function (e) { return e.tagName == 'LABEL' && vis(e); })[0]; }
          (lb || b).click();
          await until(function () { return b.checked == on ? 1 : null; }, 2000, null);
          if (b.checked != on) { b.click(); await sleep(300); }
        }
        if (b.checked) done.push(b.value);
      }
      L('طرق الدفع: ' + (done.join('، ') || 'ولا وحدة'));
      if (!(await saveTab('حفظ تعديلات الدفع', '#mobile-edit-panel-payment'))) return;
      await sleep(800);
      L('✅ انحفظ الدفع — غير مدفوع — المجموع ' + ((Date.now() - T0) / 1000).toFixed(1) + ' ثانية');
      return true;
    } catch (e) { L('⛔ ' + e); }
  }
  // the draft itself says «الطلب مدفوع» (the save went through, its message just didn't show in time)
  async function paidOnDraft() {
    var ok = await until(function () {
      var pp = [].slice.call(document.querySelectorAll('s-panel')).filter(function (x) { var h = x.querySelector('s-panel-head'); return h && clean(h.innerText) == 'الدفع' && vis(x); })[0];
      var ep = document.querySelector('#mobile-edit-panel-payment');
      return pp && clean(pp.innerText).indexOf('الطلب مدفوع') >= 0 && !(ep && vis(ep)) ? 1 : null;
    }, 5000, null);
    if (ok) L('✅ المسودة تقول «الطلب مدفوع» — الدفع انحفظ');
    return !!ok;
  }
  async function payment(b64) {
    if (!keepT0) T0 = Date.now();
    try {
      if (!(await openTab('payment', 'تعديل الدفع'))) return;
      if (!(await choosePaid())) return;
      if (!(await chooseMethod('bank', 'تحويل بنكي'))) return;
      if (!(await chooseFirstBank())) return;
      if (!(await uploadReceipt(b64))) return;
      L('الإيصال انرفع');
      var bs = payPanel() && payPanel().querySelector('s-select');
      if (bs && bankLabel(bs).indexOf('الراجحي') < 0) { L('⛔ البنك راح قبل الحفظ (' + bankLabel(bs) + ')'); return; }
      if (!(await saveTab('حفظ تعديلات الدفع', '#mobile-edit-panel-payment', receiptError)) && !(await paidOnDraft())) {
        if (!(deepText('receipt') || deepText('الإيصال') || deepText('صورة التحويل'))) return;
        L('سلة تقول الإيصال ناقص — أرفعه مرة ثانية');
        await sleep(1000);
        if (!(await reupload(b64))) return;
        if (!(await saveTab('حفظ تعديلات الدفع', '#mobile-edit-panel-payment'))) return;
      }
      await until(function () { return hasText('الطلب مدفوع') ? 1 : null; }, 3000, null);
      L('✅ انحفظ الدفع' + (hasText('الطلب مدفوع') ? ' — «الطلب مدفوع»' : '') + ' — المجموع ' + ((Date.now() - T0) / 1000).toFixed(1) + ' ثانية');
      return true;
    } catch (e) { L('⛔ ' + e); }
  }

  // ---- customer tab ----
  function custPanel() { var p = document.querySelector('#mobile-edit-panel-customer'); return p && vis(p) ? p : null; }
  function typeInto(el, v) {
    setVal(el, v);
    var o = { bubbles: true, composed: true };
    try { el.dispatchEvent(new InputEvent('input', Object.assign({ inputType: 'insertText', data: v }, o))); } catch (e) {}
    el.dispatchEvent(new KeyboardEvent('keyup', Object.assign({ key: v.slice(-1) }, o)));
  }
  // the result row for this phone: the smallest visible element showing it, outside the search box
  function custRow(phone) {
    var p = custPanel(); if (!p) return null;
    var hits = all(p).filter(function (e) {
      if (!vis(e) || e.tagName == 'INPUT' || String(e.tagName).toLowerCase() == 's-input') return false;
      return digitsOnly(e.innerText || e.textContent).indexOf(phone) >= 0 && clean(e.innerText).indexOf('عميل جديد') < 0;
    });
    hits.sort(function (a, b) { var ra = rect(a), rb = rect(b); return ra.width * ra.height - rb.width * rb.height; });
    return hits[0] || null;
  }
  function digitsOnly(s) { return String(digits(s) || s || '').replace(/\D/g, ''); }
  function custAvatar() {
    var p = custPanel(); if (!p) return null;
    return all(p).filter(function (e) { var n = e.getAttribute && clean(e.getAttribute('aria-label')); return e.getAttribute('role') == 'img' && n && n != 'Avatar' && vis(e); })[0] || null;
  }
  function custPicked() { var p = custPanel(); return p && buttons('تغيير العميل').some(function (b) { return p.contains(b); }) ? 1 : null; }
  function custName() { var a = custAvatar(); return a ? clean(a.getAttribute('aria-label')) : ''; }
  function custSaveOn() { var b = buttons('حفظ تعديلات العميل')[0]; return b && !b.disabled && !b.hasAttribute('disabled') ? b : null; }
  // test 4: search the customer by phone, take the existing one, save
  // a customer Salla doesn't have yet: «عميل جديد» → first / last name + mobile
  function inputsIn(p, type) { return all(p).filter(function (e) { return e.tagName == 'INPUT' && e.type == type && vis(e); }); }
  async function newCustomer(phone, full, dial) {
    var dc = String(dial || '966'), reDc = new RegExp(dc);
    var nb = await until(function () { var p = custPanel(); return p ? buttons('عميل جديد').filter(function (b) { return p.contains(b) || (b.getRootNode && p.contains(b.getRootNode().host)); })[0] || buttons('عميل جديد')[0] : null; }, 6000, 'زر عميل جديد');
    if (!nb) return false;
    await press(nb, 'عميل جديد');
    var tel = await until(function () { var p = custPanel(); var t = p && inputsIn(p, 'tel')[0]; return t || null; }, 8000, 'نموذج العميل الجديد');
    if (!tel) return false;
    await sleep(500);
    var words = clean(String(full || '').replace(/[^\u0600-\u06FFa-zA-Z\s]/g, ' ')).split(' ').filter(function (w) { return w; });
    var first = words[0] || 'عميل', last = words.slice(1).join(' ') || (words[0] ? words[0] : phone.slice(-4));
    var texts = inputsIn(custPanel(), 'text').filter(function (e) { return !/ابحث/.test(e.placeholder || ''); });
    if (texts.length < 2) { L('⛔ ما لقيت خانات الاسم'); return false; }
    typeInto(texts[0], first); typeInto(texts[1], last);
    texts[0].blur && texts[0].blur();
    L('عميل جديد: «' + first + '» «' + last + '»');
    // the mobile box is a phone widget: it only takes real typing (insertText), and needs the country set
    function telBox() { var p = custPanel(); return p && inputsIn(p, 'tel')[0]; }
    function country() { var p = custPanel(); var c = p && all(p).filter(function (e) { return e.getAttribute && e.getAttribute('role') == 'combobox'; })[0]; return c ? clean(c.innerText || c.textContent) : ''; }
    // the country list must itself say +974 (typing «+974…» doesn't switch it: Salla then saves +966 974…)
    function ccOk() { return new RegExp('\\+\\s*' + dc + '(?!\\d)').test(country()); }
    function telOk() { var t = telBox(); return t && String(t.value).replace(/\D/g, '').indexOf(phone) >= 0 && (dc == '966' ? reDc.test(country() + ' ' + t.value) : ccOk()) ? 1 : null; }
    var ISO = { '974': 'qa', '971': 'ae', '965': 'kw', '973': 'bh', '968': 'om', '962': 'jo', '20': 'eg', '964': 'iq', '967': 'ye', '1': 'us', '44': 'gb' };
    // 1) the phone widget itself told to switch (intl-tel-input), no list needed
    async function ccDirect() {
      var iso = ISO[dc], t = telBox(); if (!iso || !t) return false;
      var hostEl = t.getRootNode && t.getRootNode().host, tried = [];
      var gs = [window.intlTelInputGlobals, window.intlTelInput];
      for (var g = 0; g < gs.length; g++) {
        try { var inst = gs[g] && gs[g].getInstance && gs[g].getInstance(t); if (inst && inst.setCountry) { inst.setCountry(iso); tried.push('intlTelInput'); } } catch (e) {}
      }
      for (var hp = hostEl, k = 0; hp && k < 3; k++, hp = hp.getRootNode && hp.getRootNode().host) {
        ['setCountry', 'selectCountry', 'setCountryCode'].forEach(function (m) { try { if (typeof hp[m] == 'function') { hp[m](iso); tried.push(hp.tagName.toLowerCase() + '.' + m); } } catch (e) {} });
        ['iti', 'intlTelInput', 'telInput', 'instance'].forEach(function (m) { try { if (hp[m] && typeof hp[m].setCountry == 'function') { hp[m].setCountry(iso); tried.push(hp.tagName.toLowerCase() + '.' + m); } } catch (e) {} });
      }
      t.dispatchEvent(new Event('countrychange', { bubbles: true, composed: true }));
      await sleep(500);
      L('مفتاح الدولة مباشرة: ' + (tried.length ? tried.join('، ') : 'ما لقيت طريقة') + ' ← «' + country() + '»');
      return ccOk();
    }
    async function pickCc() {
      var p = custPanel(), cb = p && all(p).filter(function (e) { return e.getAttribute && e.getAttribute('role') == 'combobox'; })[0];
      if (!cb) { L('⛔ ما لقيت قائمة مفتاح الدولة في خانة الجوال'); return false; }
      // 2) a line in the open list carrying the code, even if not marked as an option
      function codeLine() {
        var iso = ISO[dc] || '#';
        return all().filter(function (e) {
          if (!e.getAttribute) return false;
          if (e.getAttribute('data-dial-code') == dc || (e.getAttribute('data-country-code') || '').toLowerCase() == iso) return true;
          return e.tagName == 'LI' && new RegExp('\\+\\s*' + dc + '(?!\\d)').test(clean(e.textContent)) && clean(e.textContent).length < 60;
        })[0] || null;
      }
      var before = all().filter(function (e) { return e.tagName == 'INPUT' && vis(e); });
      tapEvents(cb); await sleep(300); try { cb.click(); } catch (e) {}
      function opts() { return all().filter(function (e) { return e.getAttribute && /^(option|menuitem)$/.test(e.getAttribute('role') || '') && clean(e.textContent); }); }
      await until(function () { return opts().length ? 1 : null; }, 4000, null);
      var sb = all().filter(function (e) { return e.tagName == 'INPUT' && vis(e) && before.indexOf(e) < 0 && e.type != 'tel'; })[0];
      if (sb) { typeInto(sb, dc); await sleep(900); }
      var re = new RegExp('\\+\\s*' + dc + '(?!\\d)');
      var os = opts(), hit = os.filter(function (o) { return re.test(clean(o.textContent)); })[0] || codeLine();
      for (var sc = 0; sc < 15 && !hit && os.length; sc++) { os[os.length - 1].scrollIntoView({ block: 'end' }); await sleep(300); os = opts(); hit = os.filter(function (o) { return re.test(clean(o.textContent)); })[0]; }
      if (!hit) {
        // 3) what opened, so its shape can be read from the log
        var ctl = cb.getAttribute('aria-controls'), lst = ctl && (cb.getRootNode().getElementById ? cb.getRootNode().getElementById(ctl) : null);
        var dd = all().filter(function (e) { return e.getAttribute && (e.hasAttribute('data-dial-code') || e.hasAttribute('data-country-code')); });
        var lis = all().filter(function (e) { return e.tagName == 'LI' && vis(e); });
        L('⛔ مفتاح +' + dc + ' ما لقيته (' + os.length + ' خيار' + (sb ? '، فيها بحث' : '') + ') — expanded=' + cb.getAttribute('aria-expanded') + ' controls=' + (ctl || '-') + (lst ? ' (' + lst.children.length + ' داخلها)' : '') +
          ' | data-dial=' + dd.length + ' | li ظاهرة=' + lis.length + (lis.length ? ' مثل: ' + lis.slice(0, 3).map(function (l) { return clean(l.textContent).slice(0, 25); }).join(' / ') : '') +
          ' | combobox: ' + cb.tagName.toLowerCase() + ' ' + [].slice.call(cb.attributes).map(function (x) { return x.name + '=' + String(x.value).slice(0, 25); }).join(' '));
        document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true })); return false;
      }
      hit.scrollIntoView({ block: 'center' });
      L('مفتاح الدولة: اخترت «' + clean(hit.textContent) + '»');
      tapEvents(hit); await sleep(300); if (!ccOk()) { try { hit.click(); } catch (e) {} }
      return !!(await until(function () { return ccOk() ? 1 : null; }, 3000, null));
    }
    if (dc != '966' && !ccOk()) {
      L('مفتاح الجوال الحين «' + country() + '» — أبيه +' + dc);
      if (!(await ccDirect()) && !(await pickCc()) && !(await pickCc())) { window.__why = 'ما قدرت أغيّر مفتاح الجوال لـ +' + dc; return false; }
    }
    for (var tries = 1; tries <= 3 && !telOk(); tries++) {
      var t = telBox(); if (!t) break;
      t.focus(); t.click && t.click();
      try { t.select(); } catch (e) {}
      var txt = dc != '966' ? phone : tries == 1 && reDc.test(country()) ? phone : '+' + dc + phone;
      var done = false;
      try { done = document.execCommand('insertText', false, txt); } catch (e) {}
      if (!done || String(t.value).replace(/\D/g, '').indexOf(phone) < 0) {
        setVal(t, ''); 
        for (var k = 0; k < txt.length; k++) {
          var ch = txt[k];
          t.dispatchEvent(new KeyboardEvent('keydown', { key: ch, bubbles: true, composed: true }));
          setVal(t, t.value + ch);
          try { t.dispatchEvent(new InputEvent('input', { inputType: 'insertText', data: ch, bubbles: true, composed: true })); } catch (e) {}
          t.dispatchEvent(new KeyboardEvent('keyup', { key: ch, bubbles: true, composed: true }));
        }
      }
      await sleep(600);
      L('الجوال (محاولة ' + tries + '): «' + t.value + '» الدولة «' + country() + '»');
    }
    var tb = telBox(); if (tb) { tb.dispatchEvent(new Event('change', { bubbles: true, composed: true })); tb.blur && tb.blur(); }
    if (!telOk()) { L('⛔ خانة الجوال ما قبلت الرقم'); return false; }
    await sleep(500);
    return first + ' ' + last;
  }
  async function customer(num, full, dial) {
    if (!keepT0) T0 = Date.now();
    try {
      dial = String(dial || '').replace(/\D/g, '');
      var gulf = dial && dial != '966';
      var phone = gulf ? String(num || '').replace(/\D/g, '').replace(/^00/, '').replace(new RegExp('^' + dial), '').replace(/^0/, '')
        : String(num || '').replace(/\D/g, '').replace(/^00/, '').replace(/^966/, '').replace(/^0/, '');
      if (phone.length < (gulf ? 7 : 9)) { L('⛔ الرقم ناقص: ' + num); return; }
      if (!(await openTab('customer', 'تعديل العميل'))) return;
      var box = await until(function () { var p = custPanel(); var si = p && p.querySelector('s-input'); var i = inner(si); return i && vis(i) ? i : null; }, 6000, 'خانة ابحث عن عميل');
      if (!box) return;
      typeInto(box, phone); L('كتب ' + phone);
      // found = Salla shows the customer's picture with their name (the save button alone opens too early)
      // an existing customer shows in a second or three; a new number shows nothing (or «no results»): stop waiting early
      var name = null, w0 = Date.now(), cap = SLOW >= 2.5 ? 8000 : 6000;
      while (Date.now() - w0 < cap) {
        name = custName(); if (name) break;
        var cp = custPanel(), ct = cp ? clean(cp.innerText) : '';
        if (/لا توجد نتائج|لا يوجد نتائج|لا يوجد عملاء|لم يتم العثور|لا توجد بيانات/.test(ct)) { await sleep(400); name = custName(); if (!name) L('سلة: ما فيه نتائج'); break; }
        await sleep(150);
      }
      var fresh = false;
      if (!name) {
        L('ما طلع عميل بهالرقم — أضيفه عميل جديد');
        name = await newCustomer(phone, full, gulf ? dial : '966');
        if (!name) { L('⛔ ما قدر يضيف العميل الجديد'); return; }
        fresh = true;
      } else L('طلع العميل «' + name + '»');
      // the card is only Salla's suggestion: tap it to take the customer («تغيير العميل» shows when taken)
      var el = fresh ? null : custAvatar(), hops = 0;
      while (el && !custPicked() && hops < 6) {
        try { el.click(); } catch (e) {}
        L('ضغط على بطاقة العميل' + (hops ? ' (مستوى ' + (hops + 1) + ')' : ''));
        if (await until(custPicked, 2000, null)) break;
        var up = el.parentElement || (el.getRootNode && el.getRootNode().host);
        if (!up || up == custPanel()) break;
        el = up; hops++;
      }
      if (!fresh && !custPicked()) { L('⛔ العميل ما انختار (ما طلع «تغيير العميل»)'); return; }
      if (!fresh) L('اختار العميل — «تغيير العميل» طلع');
      await sleep(400);
      var saved = false;
      for (var t = 1; t <= 2 && !saved; t++) {
        var sb = custSaveOn(); if (!sb) break;
        if (!onScreen(sb)) { sb.scrollIntoView({ block: 'center' }); await sleep(400); }
        sb.click(); L('حفظ تعديلات العميل' + (t > 1 ? ' (مرة ' + t + ')' : ''));
        var sign = await until(function () {
          var c = buttons('حفظ التعديلات'); if (c.length) return c[c.length - 1];
          if (!custPanel()) return 'closed';
          if (!deepText('لم يُضف عميل بعد')) return 'filled';
          return null;
        }, 4000, null);
        if (!sign) continue;
        if (sign !== 'closed' && sign !== 'filled') {
          sign.click(); L('حفظ التعديلات');
          await until(function () { return !custPanel() || !deepText('لم يُضف عميل بعد') ? 1 : null; }, 8000, 'انحفظ');
        }
        saved = true;
      }
      if (!saved) {
        var p = custPanel();
        var seen = p ? all(p).filter(function (e) { return vis(e) && e.children && e.children.length == 0 && clean(e.textContent); }).map(function (e) { return clean(e.textContent); }).slice(0, 6).join(' | ') : '';
        var need = all().filter(function (e) { return vis(e) && e.children && e.children.length == 0 && /مطلوب|required|يجب|غير صحيح|invalid/i.test(clean(e.textContent)); }).map(function (e) { return clean(e.textContent); }).slice(0, 4).join(' | ');
        L('⛔ الحفظ ما مشى' + (need ? ' — سلة تقول: ' + need : '') + ' — على الشاشة: ' + seen);
        return;
      }
      await sleep(800);
      var ok = !!(await until(function () { return !deepText('لم يُضف عميل بعد') || hasText('تم الحفظ بنجاح') ? 1 : null; }, 8000, null));
      L((ok ? '✅ انحفظ العميل' : '⚠️ ضغط الحفظ بس المسودة باقي «لم يُضف عميل بعد»') + ' «' + name + '» — المجموع ' + ((Date.now() - T0) / 1000).toFixed(1) + ' ثانية');
      return ok;
    } catch (e) { L('⛔ ' + e); }
  }

  // ---- address tab ----
  function addrPanel() { var p = document.querySelector('#mobile-edit-panel-address'); return p && vis(p) ? p : null; }
  async function chooseRadioLabel(id, text) {
    var x = byIdDeep(id); if (x && x.checked) return true;
    var lab = await until(function () { return all().filter(function (e) { return e.tagName == 'LABEL' && clean(e.innerText) == text && vis(e); })[0]; }, 6000, null);
    if (!lab) { L('⛔ ما لقيت «' + text + '»'); return false; }
    x = byIdDeep(id); if (x && x.checked) return true;
    await press(lab, text);
    return !!(await until(function () { var y = byIdDeep(id); return y && y.checked ? 1 : null; }, 4000, 'تأشير ' + text));
  }
  function shortBox() {
    var p = addrPanel(); if (!p) return null;
    var c = all(p).filter(function (e) { return e.tagName == 'INPUT' && e.getAttribute('role') == 'combobox' && vis(e); });
    return c.filter(function (e) { return (e.placeholder || '').indexOf('المختصر') >= 0; })[0] || null;
  }
  function couriers() {
    var p = addrPanel(); if (!p) return [];
    return [].slice.call(p.querySelectorAll('input[type=radio]')).filter(function (e) { return /^radio-/.test(e.id); });
  }
  function noCouriers() { var p = addrPanel(); return p && clean(p.innerText).indexOf('لا توجد طرق شحن') >= 0; }
  async function pickShort(code) {
    var box = await until(shortBox, 6000, 'خانة العنوان الوطني المختصر'); if (!box) return false;
    if (!onScreen(box)) { box.scrollIntoView({ block: 'center' }); await sleep(400); }
    box.focus(); typeInto(box, ''); typeInto(box, code); L('كتب الرمز ' + code);
    var root = box.getRootNode();
    var opt = await until(function () {
      var os = [].slice.call(root.querySelectorAll('[role=option]')).filter(vis);
      return os.filter(function (o) { return clean(o.innerText).toUpperCase().indexOf(code.toUpperCase()) >= 0; })[0] || os[0] || null;
    }, 8000, 'اقتراح العنوان');
    if (!opt) return false;
    L('الاقتراح: ' + clean(opt.innerText).slice(0, 50));
    opt.click();
    if (await until(function () { return couriers().length ? 1 : null; }, 4000, null)) return true;
    if (opt.isConnected && vis(opt)) { tapEvents(opt); L('ضغط الاقتراح مرة ثانية'); }
    return !!(await until(function () { return couriers().length ? 1 : null; }, 6000, null));
  }
  // test 5: delivery — 'none' (no shipping) or 'ksa' (national short code, SMSA, shipping price)
  // a courier as Salla names it → the pattern for its option («سمسا - شحن عادي», «أرامكس - …», «DHL Express»)
  function courierRe(name) {
    var n = clean(name || '');
    if (/سمس|smsa/i.test(n)) return /سمسا|smsa/i;
    if (/رامكس|رمكس|راميكس|aramex/i.test(n)) return /أرامكس|ارامكس|آرامكس|aramex/i;
    if (/dhl|دي\s?[اإآ]?تش/i.test(n)) return /dhl/i;
    return new RegExp(n.replace(/[.*+?^${}()|[\]\\]/g, '\\$&'), 'i');
  }
  async function address(mode, code, price, amt, units, courier) {
    window.__ship = 0;
    if (!keepT0) T0 = Date.now();
    try {
      if (!(await openTab('address', 'تعديل عنوان التوصيل'))) return;
      if (mode == 'none') {
        if (!(await chooseRadioLabel('option_not_required_shipping', 'لا يتطلب شحن'))) return;
      } else {
        code = clean(code).replace(/\s/g, '').toUpperCase();
        if (!(await chooseRadioLabel('option_shipping', 'شحن وتوصيل'))) return;
        var got = await pickShort(code);
        if (!got) { L('ما طلعت شركات الشحن — يعيد كتابة الرمز'); got = await pickShort(code); }
        if (!got) { L('⛔ ما طلعت شركات الشحن' + (noCouriers() ? ' («لا توجد طرق شحن متاحة»)' : '')); return; }
        var p = addrPanel();
        var street = all(p).filter(function (e) { return e.tagName == 'INPUT' && e.type == 'text' && e.value && vis(e) && e.getAttribute('role') != 'combobox' && !/^editable-input/.test(e.id); }).map(function (e) { return e.value; }).slice(0, 4).join(' / ');
        L('العنوان تعبى: ' + street);
        var cs = couriers(), want = courier || 'سمسا', wre = courierRe(want);
        // the courier he wants (the message's, else his default) — never «the first one in the list»
        var smsa = cs.filter(function (r) { return wre.test(r.getAttribute('aria-label') || ''); })[0];
        if (!smsa) {
          var have = cs.map(function (r) { return (r.getAttribute('aria-label') || '').replace('Select ', ''); }).join(' | ');
          L('⛔ «' + want + '» مو موجودة في شركات الشحن لهالعنوان — الموجود: ' + (have || 'ولا شي'));
          window.__why = '«' + want + '» مو موجودة في شركات الشحن لهالعنوان في سلة (الموجود: ' + (have || 'ولا شي') + ')';
          return;
        }
        if (!smsa.checked) await press(smsa, 'اختار ' + (smsa.getAttribute('aria-label') || 'الشركة').replace('Select ', ''));
        if (!(await until(function () { return smsa.checked ? 1 : null; }, 3000, 'تأشير ' + want))) return;
        var pi = inner(document.getElementById('editable-input-' + smsa.value) || byIdDeep('editable-input-' + smsa.value));
        var cur = pi ? parseFloat(digits(pi.value)) : NaN;
        if ((price === '' || price == null) && amt >= 0 && !isNaN(cur) && amt - cur < units) {
          price = String(Math.max(0, amt - units));
          L('المبلغ ' + amt + ' ما يغطي الشحن ' + cur + ' — المنتجات ريال للحبة والشحن ' + price);
        }
        if (pi && price !== '' && price != null) {
          setVal(pi, String(price)); pi.blur && pi.blur();
          L('سعر الشحن ' + pi.value);
          cur = parseFloat(digits(pi.value));
        } else if (!isNaN(cur)) L('سعر الشحن من سلة ' + cur);
        window.__ship = isNaN(cur) ? 0 : cur;
      }
      if (!(await saveTab('حفظ تعديلات العنوان', '#mobile-edit-panel-address'))) return;
      await sleep(800);
      var ok = !!(await until(function () { return !deepText('لم يُضف عنوان بعد') || hasText('تم الحفظ بنجاح') ? 1 : null; }, 8000, null));
      L((ok ? '✅ انحفظ العنوان' : '⚠️ ضغط الحفظ بس المسودة باقي «لم يُضف عنوان بعد»') + (mode == 'none' ? ' (لا يتطلب شحن)' : '') + ' — المجموع ' + ((Date.now() - T0) / 1000).toFixed(1) + ' ثانية');
      return ok;
    } catch (e) { L('⛔ ' + e); }
  }

  // ---- a new international order: the country from its list, then the same map + English fields as «طلب دولي» ----
  var CNAMES = { 'قطر': ['قطر', 'Qatar', 'دولة قطر', 'State of Qatar'], 'الكويت': ['الكويت', 'Kuwait', 'دولة الكويت'], 'الإمارات': ['الإمارات', 'الامارات', 'الإمارات العربية المتحدة', 'الامارات العربية المتحدة', 'United Arab Emirates', 'Emirates', 'UAE'], 'البحرين': ['البحرين', 'Bahrain', 'مملكة البحرين'], 'عُمان': ['عمان', 'عُمان', 'سلطنة عمان', 'Oman'] };
  function addrDrops() {
    var out = [], cur = null;
    all(addrPanel() || document).forEach(function (e) {
      if (e.id == 'af-dropdown-label') { cur = { label: clean(e.textContent), btn: null }; }
      else if (cur && !cur.btn && e.tagName == 'BUTTON') cur.btn = e;
      else if (cur && e.id == 'af-dropdown-value') { cur.val = clean(e.textContent); out.push(cur); cur = null; }
    });
    return out;
  }
  function countryDrop() { return addrDrops().filter(function (d) { return /الدولة|country/i.test(d.label); })[0] || null; }
  // the map's own search box and its suggestions (Google places) — never the country list
  function inMap(e) {
    if (e.getAttribute && /predictions-list/.test((e.getAttribute('aria-controls') || '') + (e.getAttribute('aria-owns') || ''))) return true;
    for (var n = e, k = 0; n && k < 40; k++) {
      if (n.id == 'predictions-list' || (n.getAttribute && n.getAttribute('aria-label') == 'الخريطة')) return true;
      if (k > 0 && k < 4 && n.querySelector && n.querySelector('#predictions-list')) return true;
      n = n.parentNode; if (n && n.nodeType == 11) n = n.host;
    }
    return false;
  }
  // a line that is the country's name itself («قطر» / «قطر قطر» / «Qatar») — not «قطرة الثلج» or «Embassy Qatar، جدة»
  function isCountryExact(v, names) {
    var t = String(v == null ? '' : v).split(/[\s\p{P}\p{S}]+/u).map(norm).filter(function (x) { return x; });
    if (!t.length) return false;
    var ws = names.map(norm);
    if (ws.indexOf(norm('السعودية')) < 0 && t.some(function (x) { return x == norm('السعودية') || /^saudi/i.test(x); })) return false;
    var whole = t.join('');
    if (ws.indexOf(whole) >= 0) return true;
    return t.every(function (x) { return ws.indexOf(x) >= 0; });
  }
  function isCountry(v, names) { var n = norm(v); return !!n && names.some(function (x) { var m = norm(x); return n == m || n.indexOf(m) >= 0; }); }
  // the list opened, the name typed in its search (if it has one), the matching line pressed
  async function pickCountry(names) {
    var d = countryDrop(); if (!d || !d.btn) return false;
    function leaves() { return all().filter(function (e) { return e.children && e.children.length == 0 && vis(e) && clean(e.textContent) && e.tagName != 'INPUT' && e.tagName != 'SCRIPT' && e.tagName != 'STYLE'; }); }
    var seen0 = leaves(), before = all().filter(function (e) { return e.tagName == 'INPUT' && vis(e); });
    tapEvents(d.btn); await sleep(400);
    if (leaves().length - seen0.length < 2) { try { d.btn.click(); } catch (e) {} }
    await sleep(1200);
    function opts() {
      var r = all().filter(function (e) { return e.getAttribute && /^(option|menuitem|menuitemradio)$/.test(e.getAttribute('role') || '') && vis(e) && clean(e.textContent) && !inMap(e); });
      if (r.length) return r;
      return leaves().filter(function (e) { var t = clean(e.textContent); return seen0.indexOf(e) < 0 && t.length < 50 && !/^(ابحث|اختر|لا توجد|لم يتم)/.test(t) && !inMap(e); });
    }
    var box = all().filter(function (e) { return e.tagName == 'INPUT' && vis(e) && before.indexOf(e) < 0 && (e.type || 'text') == 'text' && !inMap(e) && e.getAttribute('role') != 'combobox'; })[0]
      || all().filter(function (e) { return e.tagName == 'INPUT' && vis(e) && before.indexOf(e) < 0 && /^(text|search)$/.test(e.type || 'text') && !inMap(e) && /بحث|search/i.test(e.placeholder || ''); })[0];
    for (var k = 0; k < names.length; k++) {
      if (box) { typeInto(box, ''); typeInto(box, names[k]); await sleep(1200); }
      var os = opts();
      if (k == 0) L('قائمة الدولة: ' + os.length + ' خيارات' + (box ? ' (فيها بحث)' : '') + (os.length ? ' — ' + os.slice(0, 5).map(function (o) { return clean(o.textContent); }).join(' | ') : ''));
      var hit = os.filter(function (o) { return isCountryExact(o.textContent, names); })[0];
      if (!hit && !box) { for (var sc = 0; sc < 8 && !hit; sc++) { var lst = os[os.length - 1]; if (lst) lst.scrollIntoView({ block: 'end' }); await sleep(400); os = opts(); hit = os.filter(function (o) { return isCountryExact(o.textContent, names); })[0]; } }
      if (hit) {
        var tg = hit.closest('[role=option],li,button,label') || hit;
        L('قائمة الدولة: اخترت «' + clean(hit.textContent) + '»');
        tapEvents(tg); await sleep(300); if (vis(tg)) { try { tg.click(); } catch (e) {} }
        if (await until(function () { var c = countryDrop(); return c && isCountry(c.val, names) ? 1 : null; }, 4000, null)) return true;
      }
      if (!box) break;
    }
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    return false;
  }
  // the city from the message's address («قطر - الدوحة - الوكرة» → الدوحة): the country's own names taken out
  // a city's names (Arabic / English spellings), to check the map and Salla kept the city he wrote
  var CITY_AL = [
    ['دبي', 'dubai'], ['أبو ظبي', 'ابو ظبي', 'أبوظبي', 'ابوظبي', 'abu dhabi', 'abudhabi'], ['الشارقة', 'sharjah'], ['عجمان', 'ajman'], ['العين', 'al ain', 'al-ain', 'alain'],
    ['رأس الخيمة', 'راس الخيمة', 'ras al khaimah', 'ras al-khaimah'], ['الفجيرة', 'fujairah'], ['أم القيوين', 'ام القيوين', 'umm al quwain'],
    ['الدوحة', 'doha'], ['الريان', 'al rayyan', 'ar rayyan', 'ar-rayyan', 'rayyan'], ['الوكرة', 'al wakrah', 'wakrah', 'al wakra'], ['الخور', 'al khor', 'khor'],
    ['الشيحانية', 'al shahaniya', 'al-shahaniya', 'shahaniya', 'ash shahaniyah', 'al shahaniyah'], ['أم صلال', 'ام صلال', 'umm salal'], ['الظعاين', 'al daayen', 'al daayen'],
    ['مسقط', 'muscat'], ['صلالة', 'salalah'], ['صحار', 'sohar'], ['نزوى', 'nizwa'], ['السيب', 'seeb', 'as seeb'], ['بوشر', 'bawshar', 'bausher'],
    ['الكويت', 'مدينة الكويت', 'kuwait city', 'kuwait'], ['حولي', 'hawalli'], ['الجهراء', 'jahra', 'al jahra'], ['الفروانية', 'farwaniya', 'al farwaniyah'], ['الأحمدي', 'الاحمدي', 'ahmadi', 'al ahmadi'], ['مبارك الكبير', 'mubarak al-kabeer', 'mubarak al kabeer'],
    ['المنامة', 'manama'], ['المحرق', 'muharraq'], ['الرفاع', 'riffa'], ['مدينة عيسى', 'isa town'], ['مدينة حمد', 'hamad town']
  ];
  function cityNames(c) {
    var n = norm(c || ''); if (!n) return [];
    for (var i = 0; i < CITY_AL.length; i++) if (CITY_AL[i].some(function (x) { return norm(x) == n; })) return CITY_AL[i];
    return [c];
  }
  function cityIn(text, c) {
    var t = norm(text || ''), al = cityNames(c);
    return al.some(function (x) { var nx = norm(x); return nx && t.indexOf(nx) >= 0; });
  }
  function cityFrom(addr, names) {
    var parts = clean(addr).split(/\s*[-–،,\/]\s*|\n/).map(clean).filter(function (x) { return x && !isCountry(x, names) && !/^\d+$/.test(x); });
    return parts[0] || '';
  }
  async function intlAddress(o) {
    window.__ship = 0;
    if (!keepT0) T0 = Date.now();
    try {
      var names = CNAMES[o.country] || [o.country];
      if (!(await openTab('address', 'تعديل عنوان التوصيل'))) return;
      if (!(await chooseRadioLabel('option_shipping', 'شحن وتوصيل'))) return;
      var cd = await until(countryDrop, 8000, 'قائمة الدولة');
      if (!cd) {
        var lb = addrDrops().map(function (d) { return d.label + '=' + d.val; }).join(' | ');
        L('⛔ ما لقيت قائمة الدولة في تبويب العنوان' + (lb ? ' — القوائم: ' + lb : ''));
        window.__why = 'ما لقيت قائمة الدولة في العنوان'; return;
      }
      L('الدولة الحين «' + cd.val + '» — أبيها «' + o.country + '»');
      if (!isCountry(cd.val, names) && !(await pickCountry(names))) { window.__why = 'ما قدرت أختار الدولة «' + o.country + '»'; L('⛔ ' + window.__why); return; }
      L('✅ الدولة: ' + countryDrop().val);
      await sleep(1500);
      var city = clean(o.city || '') || cityFrom(o.addr || '', names);
      L('المدينة من الرسالة: «' + (city || '—') + '» — الشحن ' + (o.courier || '؟'));
      window.__why = '';
      if (!(await fixPostal(null, o.postal || '00000', { fresh: true, city: city, courier: o.courier || '' }))) { window.__why = window.__why || 'ما قدر يضبط العنوان الدولي'; return; }
      await sleep(800);
      var ok = !!(await until(function () { return !deepText('لم يُضف عنوان بعد') || hasText('تم الحفظ بنجاح') ? 1 : null; }, 8000, null));
      L((ok ? '✅ انحفظ العنوان الدولي' : '⚠️ ضغط الحفظ بس المسودة باقي «لم يُضف عنوان بعد»') + ' — المجموع ' + ((Date.now() - T0) / 1000).toFixed(1) + ' ثانية');
      return ok;
    } catch (e) { L('⛔ ' + e); }
  }

  // ---- create the order, then its invoice ----
  function orderNo() { var m = clean(document.body.innerText).match(/رقم الطلب\s*#\s*(\d{6,})/); return m ? m[1] : ''; }
  function orderId() { var m = location.pathname.match(/\/orders\/(\d+)/); return m ? m[1] : ''; }
  function createBtn() { return buttons('إنشاء الطلب').filter(function (e) { return e.id != 'confirmBtn' && !dialogWith('هل أنت متأكد من إنشاء الطلب'); })[0] || null; }
  function created() { return hasText('تم إنشاء الطلب بنجاح') || buttons('فاتورة الطلب').length ? 1 : null; }
  // the customer and the amount, for the WhatsApp message
  function orderInfo() {
    var t = digits(clean(document.body.innerText));
    var cp = [].slice.call(document.querySelectorAll('s-panel')).filter(function (p) { var h = p.querySelector('s-panel-head'); return h && clean(h.innerText) == 'العميل' && vis(p); })[0];
    var phone = cp ? ([].slice.call(cp.querySelectorAll('s-button')).filter(function (e) { return /^\+\d{8,}$/.test(clean(e.innerText)); })[0] || {}).innerText || '' : '';
    var name = cp && cp.querySelector('a') ? clean(cp.querySelector('a').innerText) : '';
    var total = '';
    // the summary's grand total (cash-on-delivery fee included), read through its shadow digits
    var gt = null; try { gt = grandTotal(); } catch (e) {}
    if (gt != null) total = String(gt);
    var g = total ? null : t.match(/(?:الإجمالي|المجموع)(?:\s*الكلي)?[^0-9]{0,8}([0-9][0-9.,]*)/);
    if (g && t.indexOf('إجمالي السلة ' + g[1]) < 0) total = g[1];
    // the amount written in his message is what the customer pays
    var want = window.__amt;
    if (want >= 0 && total && Math.abs(parseFloat(total.replace(/,/g, '')) - want) > 0.5) { L('⚠️ الإجمالي في الصفحة ' + total + ' — في الرسالة أكتب ' + want); total = String(want); }
    if (want >= 0 && !total) total = String(want);
    if (!total) {
      var c = t.match(/إجمالي السلة[^0-9]{0,8}([0-9][0-9.,]*)/), sh = t.match(/تكلفة الشحن[^0-9]{0,8}([0-9][0-9.,]*)/);
      var sum = (c ? parseFloat(c[1].replace(/,/g, '')) : 0) + (sh ? parseFloat(sh[1].replace(/,/g, '')) : 0);
      if (sum) total = String(Math.round(sum * 100) / 100);
    }
    return { name: name, phone: clean(phone), total: total, no: orderNo(), paid: hasText('الطلب مدفوع') };
  }
  // test 6: «إنشاء الطلب» → confirm → the invoice as a PDF (if the order is already made: the invoice only)
  async function create() {
    if (!keepT0) T0 = Date.now();
    try {
      var no = orderNo();
      if (!created()) {
        var b = await until(createBtn, 6000, 'زر إنشاء الطلب'); if (!b) return;
        await press(b, 'إنشاء الطلب' + (no ? ' #' + no : ''));
        var cb = await until(function () { var d = dialogWith('هل أنت متأكد من إنشاء الطلب'); var c = d && d.querySelector('#confirmBtn'); return c && vis(c) ? c : null; }, 6000, 'نافذة التأكيد');
        if (!cb) return;
        await sleep(600); // the window still sliding in ignores a tap
        var inb = cb.shadowRoot && cb.shadowRoot.querySelector('button');
        (inb || cb).click(); L('أكد «إنشاء الطلب»');
        // a second tap only if, after 2.5 s, the dialog is still there and the order is not made (never two orders)
        await until(function () { return created() || !dialogWith('هل أنت متأكد من إنشاء الطلب') ? 1 : null; }, 2500, null);
        if (!created() && dialogWith('هل أنت متأكد من إنشاء الطلب')) {
          cb.click(); L('أكد مرة ثانية');
        }
        if (!(await until(created, 15000, 'تم إنشاء الطلب'))) return;
        L('✅ انشأ الطلب' + (no ? ' #' + no : ''));
      } else L('الطلب منشأ من قبل' + (no ? ' #' + no : '') + ' — الفاتورة بس');
      var id = orderId();
      if (!id) { L('⛔ ما لقيت الرقم الداخلي في الرابط: ' + location.pathname); return; }
      var info = orderInfo();
      // how it's paid: from his message (never from the page: the list behind has other orders' «عند الاستلام»)
      if (window.__pay) { info.paid = window.__pay == 'paid'; info.cod = window.__pay == 'cod'; }
      else {
        var vt = clean((orderView(no) || document.body).innerText);
        info.paid = vt.indexOf('الطلب مدفوع') >= 0;
        info.cod = !info.paid && vt.indexOf('عند الاستلام') >= 0;
      }
      if (!info.paid && !info.cod) info.link = await payLink(no);
      L('الفاتورة: order_id=' + id + ' — ' + info.name + ' ' + info.phone + ' — ' + (info.total ? info.total + ' ريال' : 'المبلغ من الفاتورة') + (info.paid ? '' : info.cod ? ' — عند الاستلام' : ' — غير مدفوع' + (info.link ? ' + الرابط' : ' (بدون رابط)')));
      Pilot.invoice(no || id, id, JSON.stringify(info));
      return true;
    } catch (e) { L('⛔ ' + e); }
  }

  // the bar's «إرسال رابط الدفع» (inside this order) opens a window: «نسخ رابط الدفع» copies the link — catch it
  async function payLink(no) {
    window.__copied = '';
    var view = function () { return orderView(no) || orderView(); };
    var b = await until(function () {
      var v = view(); if (!v) return null;
      // a split button: the text part sends Salla's own message to the customer — never that one, even alone;
      // only the part with the aria-label (it opens the menu with «نسخ رابط الدفع») is pressed
      return buttons('إرسال رابط الدفع').filter(function (e) {
        return v.contains(e) && !e.disabled && !e.hasAttribute('disabled') && clean(e.getAttribute && e.getAttribute('aria-label')) == 'إرسال رابط الدفع';
      })[0] || null;
    }, 10000, 'زر قائمة «إرسال رابط الدفع» في الطلب');
    if (!b) { L('⛔ ما لقيت زر قائمة «إرسال رابط الدفع» — ما ضغطت شي (عشان سلة ما ترسل بنفسها)'); return ''; }
    await press(b, 'إرسال رابط الدفع');
    var cp = await until(function () { var d = dialogWith('نسخ رابط الدفع'); return d ? inside(d, 'نسخ رابط الدفع') : null; }, 8000, 'نافذة «نسخ رابط الدفع»');
    if (!cp) { L('⛔ نافذة «نسخ رابط الدفع» ما طلعت — ما ضغطت شي ثاني'); document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true })); return ''; }
    await sleep(400);
    await press(cp, 'نسخ رابط الدفع');
    var link = await until(function () { var m = String(window.__copied || '').match(/https?:\/\/\S+/); return m ? m[0] : null; }, 4000, null);
    if (!link) {
      // the phone's clipboard (readable while the app is on screen)
      try { var c = String(Pilot.clip() || ''); var m = c.match(/https?:\/\/\S+/); if (m) { link = m[0]; L('📋 الرابط من حافظة الجوال'); } } catch (e) {}
    }
    L(link ? '✅ رابط الدفع: ' + link : '⚠️ ما مسك رابط الدفع — الرسالة تروح بدونه');
    if (dialogWith('نسخ رابط الدفع')) document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    return link || '';
  }

  // the order's products: rows, quantities, prices; the line without a price takes what's left of the amount
  // the cart amount from which this store makes shipping free (learnt from earlier orders)
  function freeShipGet() { try { var v = parseFloat(localStorage.getItem('__freeShipFrom')); return isNaN(v) ? 0 : v; } catch (e) { return 0; } }
  function freeShipSet(v) { try { if (v > 0) localStorage.setItem('__freeShipFrom', '' + v); else localStorage.removeItem('__freeShipFrom'); } catch (e) {} }
  async function setLines(lines, amt, ship) {
    var quoted = ship, fsFrom = freeShipGet();
    if (ship > 0 && amt >= 0 && fsFrom > 0 && amt >= fsFrom) {
      L('الشحن مجاني فوق ' + fsFrom + ' في هذا المتجر (من طلب سابق) — ما أنقص الشحن من السعر');
      ship = 0;
    }
    if (!(await openProducts())) return false;
    var rdy = await readyRow(clean(lines[0].name));
    for (var rt = 2; !rdy && rt <= 3; rt++) {
      L('النافذة ما جهزت — أفتحها مرة ثانية (' + rt + ')');
      await settle();
      if (!(await openProducts())) return false;
      rdy = await readyRow(clean(lines[0].name));
    }
    if (!rdy) { L('⛔ نافذة المنتجات ما جهزت'); return false; }
    var units = lines.reduce(function (u, l) { return u + Math.max(1, parseInt(l.qty) || 1); }, 0);
    var oneRiyal = amt >= 0 && amt - ship < units;
    var changed = false; // nothing to change: Salla keeps «حفظ» off, so no save
    for (var i = 0; i < lines.length; i++) {
      var n = clean(lines[i].name), q = Math.max(1, parseInt(lines[i].qty) || 1);
      if (!row(n)) { if (!(await addProduct(n))) return false; changed = true; await sleep(700); } // a new row: let Salla finish filling it (its own price) first
      if (window.__ren[n]) { n = window.__ren[n]; lines[i].name = n; }
      if (q > 1) { if (!(await setQty(n, q))) return false; changed = true; }
    }
    var flex = -1, want = {};
    if (amt >= 0 && !oneRiyal) for (var k = 0; k < lines.length; k++) if (!lines[k].price) flex = k;
    for (var j = 0; j < lines.length; j++) {
      if (j == flex) continue;
      var pr = oneRiyal ? '1' : lines[j].price;
      if (pr) { var sp = await setPrice(clean(lines[j].name), pr); if (!sp) return false; if (sp !== 'same') changed = true; want[j] = parseFloat(pr); }
    }
    if (flex >= 0) {
      var others = 0;
      for (var m = 0; m < lines.length; m++) {
        if (m == flex) continue;
        var r = row(clean(lines[m].name));
        var u = parseFloat(lines[m].price || (r ? val(inRow(r, 'editable-input')) : ''));
        if (isNaN(u)) { L('⛔ ما قريت سعر «' + lines[m].name + '» في سلة'); return false; }
        others += u * Math.max(1, parseInt(lines[m].qty) || 1);
      }
      var fq = Math.max(1, parseInt(lines[flex].qty) || 1);
      var rest = amt - ship - others;
      if (rest < fq) { L('الباقي ' + rest + ' أقل من الكمية — ريال للحبة'); rest = fq; }
      var unit = Math.round(rest / fq * 100) / 100;
      L('سعر «' + lines[flex].name + '»: ' + amt + ' − شحن ' + ship + ' − ' + others + ' = ' + rest + (fq > 1 ? ' (÷' + fq + ')' : ''));
      var fp = await setPrice(clean(lines[flex].name), String(unit)); if (!fp) return false;
      if (fp !== 'same') changed = true;
      want[flex] = unit;
    }
    // Salla sometimes puts a just-added product's own price back: check every price we typed before saving
    for (var w in want) {
      for (var t2 = 0; t2 < 2; t2++) {
        var rw = row(clean(lines[w].name));
        var have = rw ? parseFloat(val(inRow(rw, 'editable-input'))) : NaN;
        if (!isNaN(have) && Math.abs(have - want[w]) < 0.01) break;
        L('سعر «' + lines[w].name + '» رجع ' + have + ' — أكتبه ' + want[w] + ' مرة ثانية');
        await sleep(600);
        var f3 = await setPrice(clean(lines[w].name), String(want[w])); if (!f3) return false;
        changed = true;
      }
    }
    if (!changed) { L('المنتجات زي ما هي — ما يحتاج حفظ'); return true; }
    if (!(await saveProducts())) return false;
    await sleep(1200);
    L('✅ المنتجات' + (cartTotal() ? ' — إجمالي السلة ' + cartTotal() : ''));
    // the store may make shipping free over an amount: then the total drifts from what the customer paid
    if (flex >= 0 && amt >= 0) {
      await brief(function () { return panel() ? null : 1; }, 4000);
      var sp = [].slice.call(document.querySelectorAll('s-panel')).filter(function (p) { var h = p.querySelector('s-panel-head'); return h && clean(h.textContent).indexOf('ملخص سعر الطلب') >= 0; }).pop();
      if (sp && !onScreen(sp)) { try { sp.scrollIntoView({ block: 'center' }); } catch (x) {} }
      // no summary on the page at all: don't sit waiting for it
      var hasSum = await brief(function () { return [].slice.call(document.querySelectorAll('s-panel')).some(function (p) { var h = p.querySelector('s-panel-head'); return h && clean(h.textContent).indexOf('ملخص سعر الطلب') >= 0; }) || hasText('إجمالي السلة') ? 1 : null; }, 1500);
      var sum = hasSum ? await brief(orderSum, 3000) : null;
      if (!sum) {
        var sps = [].slice.call(document.querySelectorAll('s-panel')).filter(function (p) { var h = p.querySelector('s-panel-head'); return h && clean(h.textContent).indexOf('ملخص سعر الطلب') >= 0; });
        var st = sumText(), si = st.indexOf('إجمالي السلة');
        L('⚠️ ما قدر يقرأ ملخص سعر الطلب (لوحات: ' + sps.length + ' — ' + (si >= 0 ? '«' + st.slice(si, si + 45) + '»' : 'ما فيه «إجمالي السلة»') + ') — أكمل');
      } else {
        L('الملخص: السلة ' + sum.cart + ' + الشحن ' + sum.ship + ' = ' + sum.total);
        if (quoted > 0 && sum.ship == 0 && (!fsFrom || sum.cart < fsFrom)) { freeShipSet(sum.cart); L('📝 أتذكر: الشحن مجاني من ' + sum.cart); }
        if (sum.ship > 0 && fsFrom && sum.cart >= fsFrom) { freeShipSet(0); L('📝 الشحن ما صار مجاني عند ' + sum.cart + ' — نسيت الحد'); }
      }
      if (sum && Math.abs(sum.total - amt) > 0.5) {
        var fq2 = Math.max(1, parseInt(lines[flex].qty) || 1);
        var rr = row(clean(lines[flex].name));
        if (!rr) { if (!(await openProducts())) return true; rr = await readyRow(clean(lines[flex].name)); }
        var cur = rr ? parseFloat(val(inRow(rr, 'editable-input'))) : NaN;
        if (!isNaN(cur)) {
          var nu = Math.round((cur + (amt - sum.total) / fq2) * 100) / 100;
          L('الشحن صار ' + sum.ship + ' (مو ' + ship + ') — الإجمالي ' + sum.total + ' بدل ' + amt + ' — أعدّل السعر إلى ' + nu);
          var f2 = await setPrice(clean(lines[flex].name), String(nu));
          if (f2 && f2 !== 'same') { if (!(await saveProducts())) return false; await sleep(1000); await settle(); }
        }
      }
    }
    return true;
  }
  // the order summary: cart + shipping (free = 0)
  function orderSum() {
    var t = sumText();
    var c = t.match(/إجمالي السلة[^0-9]{0,20}([0-9][0-9.,]*)/);
    if (!c) return null;
    var sh = t.match(/تكلفة الشحن[^0-9]{0,20}([0-9][0-9.,]*)/);
    var free = [].slice.call(document.querySelectorAll('s-panel')).some(function (p) { var h = p.querySelector('s-panel-head'); return h && clean(h.innerText).indexOf('شركة التوصيل') == 0 && clean(p.innerText).indexOf('مجاني') >= 0; });
    if (!sh && /تكلفة الشحن\s*[-–—−‐‑]/.test(t)) free = true; // no shipping (pickup): «-» (any kind of dash)
    // the address says no shipping at all: shipping is 0
    if (!sh && !free && [].slice.call(document.querySelectorAll('s-panel')).some(function (p) { var h = p.querySelector('s-panel-head'); return h && clean(h.innerText).indexOf('عنوان التوصيل') == 0 && /لا يتطلب شحن|استلام من/.test(clean(p.innerText)); })) free = true;
    if (!sh && !free) return null; // shipping not shown yet: don't guess
    var cart = parseFloat(c[1].replace(/,/g, '')), ship = sh ? parseFloat(sh[1].replace(/,/g, '')) : 0;
    return { cart: cart, ship: ship, total: Math.round((cart + ship) * 100) / 100 };
  }
  // ---- the shipping label (بوليصة) of the order open on screen ----
  // only inside the open order (the list behind has an «إصدار البوليصة» on every row)
  function orderView(no) {
    var d = all().filter(function (e) {
      return e.getAttribute && e.getAttribute('role') == 'dialog' && vis(e) && clean(e.innerText).indexOf('تفاصيل الطلب') >= 0 && (!no || clean(e.innerText).indexOf('#' + no) >= 0);
    }).pop();
    return d || (location.pathname.match(/\/orders\/\d+/) && !no ? document.body : null);
  }
  function shipPanel(no) {
    var v = orderView(no) || document;
    return [].slice.call(v.querySelectorAll('s-panel')).filter(function (p) { var h = p.querySelector('s-panel-head'); return h && clean(h.innerText).indexOf('شركة التوصيل') == 0 && vis(p); })[0] || null;
  }
  function inside(box, w) { return box ? buttons(w).filter(function (b) { return box.contains(b); })[0] || null : null; }
  function labelIssued(no) { return inside(shipPanel(no), 'طباعة بوليصة الشحن') ? 1 : null; }
  async function pickBoxes(dlg) {
    var sel = all(dlg).filter(function (e) { return e.id == 'boxes' && String(e.tagName).toLowerCase() == 's-select'; })[0];
    if (!sel) { L('⛔ ما لقيت «عدد الكراتين»'); return false; }
    if (bankLabel(sel) == '1') return true;
    var root = sel.shadowRoot || sel;
    for (var tries = 1; tries <= 3; tries++) {
      var opener = all(root).filter(function (e) { return e.getAttribute && e.getAttribute('role') == 'button' && vis(e); })[0];
      if (opener) { tapEvents(opener); L('فتح «عدد الكراتين»'); }
      var item = await until(function () {
        var li = all(root).filter(function (e) { return e.id == 'o-1'; })[0];
        var it = li && (all(li).filter(function (e) { return e.getAttribute && e.getAttribute('role') == 'menuitem'; })[0] || li);
        return it && vis(it) ? it : null;
      }, 2500, null);
      if (item) { tapEvents(item); await sleep(700); if (bankLabel(sel) == '1') { L('الكراتين: 1'); return true; } }
      var ns = all(root).filter(function (e) { return e.tagName == 'SELECT'; })[0];
      if (ns) { ns.value = '1'; ns.dispatchEvent(new Event('change', { bubbles: true, composed: true })); await sleep(500); if (bankLabel(sel) == '1') { L('الكراتين: 1'); return true; } }
    }
    L('⛔ «عدد الكراتين» ما انختار');
    return false;
  }
  async function closeLog() {
    var lg = await until(function () { return dialogWith('سجل العمليات'); }, 4000, null);
    if (!lg) return;
    var x = all(lg).filter(function (e) { return clickable(e) && vis(e) && (!clean(e.innerText) || /close|إغلاق/i.test(e.getAttribute('aria-label') || '')); })[0];
    if (x) x.click(); else document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    if (!(await until(function () { return dialogWith('سجل العمليات') ? null : 1; }, 3000, null)))
      document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    L('سكّر «سجل العمليات»');
  }
  // «إصدار البوليصة» → 1 carton → issue → close the log → «طباعة بوليصة الشحن» (the app catches the file)
  async function waybill(no) {
    function fail(why) { L('⛔ البوليصة: ' + why); window.__why = why; Pilot.labelFailed(why); return false; }
    var t = Date.now();
    if (!(await until(function () { return shipPanel(no); }, 10000, 'قسم «شركة التوصيل»'))) return fail('ما لقيت قسم شركة التوصيل');
    if (!labelIssued(no)) {
      var ib = await until(function () { return inside(shipPanel(no), 'إصدار البوليصة'); }, 8000, 'زر إصدار البوليصة');
      if (!ib) return fail('ما فيه زر «إصدار البوليصة» (الطلب بدون شحن؟)');
      await press(ib, 'إصدار البوليصة');
      var dlg = await until(function () { return dialogWith('عدد الكراتين'); }, 10000, 'نافذة إصدار البوليصة');
      if (!dlg) return fail('نافذة الإصدار ما فتحت');
      await sleep(700);
      if (!(await pickBoxes(dlg))) return fail('ما قدر يختار عدد الكراتين');
      await sleep(600);
      // «جاهزية المنتج للشحن الدولي غير مكتملة» is only a notice: the label still issues — go on
      if (/جاهزية المنتج للشحن الدولي غير مكتملة/.test(clean((dialogWith('عدد الكراتين') || dlg).innerText))) L('ℹ️ تنبيه سلة: جاهزية المنتج للشحن الدولي غير مكتملة — أكمل الإصدار');
      // international (DHL): «نوع المنتجات» must be filled
      var ty = all(dlg).filter(function (e) { return e.id == 'types' && String(e.tagName).toLowerCase() == 's-input'; })[0];
      if (ty && inner(ty) && !clean(inner(ty).value)) {
        var tv = window.__intlTypes || 'Oud sample';
        setVal(inner(ty), tv); inner(ty).blur && inner(ty).blur(); L('نوع المنتجات: ' + tv); await sleep(400);
      }
      // the price summary loads a moment after the window: wait for the fee (up to 12 s)
      await until(function () { var d = dialogWith('عدد الكراتين'); return d && /رسوم إصدار البوليصة[^0-9]{0,8}[0-9]/.test(digits(clean(d.innerText))) ? 1 : null; }, 12000, null);
      dlg = dialogWith('عدد الكراتين') || dlg;
      var dt = digits(clean(dlg.innerText));
      if (dt.indexOf('متبقي لإصدار البوليصة') >= 0) {
        var m = dt.match(/متبقي لإصدار البوليصة[^0-9]{0,8}([0-9][0-9.,]*)/);
        return fail('رصيد المحفظة ما يكفي — ناقص ' + (m ? m[1] : '?') + ' ريال. اشحن المحفظة');
      }
      var fee = dt.match(/رسوم إصدار البوليصة[^0-9]{0,8}([0-9][0-9.,]*)/);
      if (window.__maxFee > 0) {
        // international: not issued when the fee is over the limit, or can't be read
        var fv = fee ? parseFloat(fee[1].replace(/,/g, '')) : NaN;
        if (isNaN(fv) || fv > window.__maxFee) {
          var cn = inside(dialogWith('عدد الكراتين'), 'إلغاء'); if (cn) cn.click(); else document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
          await sleep(800);
          return fail(isNaN(fv) ? 'ما قدرت أقرأ رسوم البوليصة — ما أصدرتها' : 'رسوم البوليصة ' + fv + ' ريال، أكثر من ' + window.__maxFee + ' — ما أصدرتها');
        }
      }
      var go = await until(function () { return inside(dialogWith('عدد الكراتين'), 'إصدار البوليصة'); }, 6000, 'زر الإصدار في النافذة');
      if (!go) return fail('ما لقيت زر الإصدار في النافذة');
      await press(go, 'أكد الإصدار' + (fee ? ' (الرسوم ' + fee[1] + ')' : ''));
      var feeV = fee ? parseFloat(fee[1].replace(/,/g, '')) : NaN;
      var ok = await until(function () { return labelIssued(no) || deepText('تم إصدار البوليصة') ? 1 : null; }, 40000, null);
      if (!ok) {
        // the carrier's own refusal sits in «سجل العمليات» («فشل إرسال الطلب … رسالة الخطأ من الشركة: …»)
        var lg0 = dialogWith('سجل العمليات');
        var lt = lg0 ? clean(lg0.innerText) : '';
        if (lt.indexOf('فشل') >= 0) { await closeLog(); return fail('شركة الشحن رفضت: ' + lt.replace(/^سجل العمليات\s*/, '').slice(0, 220)); }
        if (hasText('جاهزية المنتج للشحن الدولي غير مكتملة')) return fail('ما انصدرت — وسلة منبّهة إن بيانات المنتج للشحن الدولي ناقصة. جرّب «إكمال بيانات المنتج» أو أصدرها بيدك');
        var why = all().filter(function (e) { return vis(e) && e.children && e.children.length == 0 && /خطأ|فشل|تعذر|غير|error/i.test(clean(e.textContent)); }).map(function (e) { return clean(e.textContent); }).slice(0, 2).join(' | ');
        return fail('سلة ما أصدرت البوليصة' + (why ? ': ' + why : ''));
      }
      var tr = clean((shipPanel(no) || document.body).innerText).match(/\b(\d{10,})\b/);
      L('✅ انصدرت البوليصة' + (tr ? ' — التتبع ' + tr[1] : '') + ' (' + ((Date.now() - t) / 1000).toFixed(1) + ' ث)');
      await closeLog();
      await until(function () { return labelIssued(no); }, 10000, null);
    } else L('البوليصة صادرة من قبل — أطبعها بس');
    var pb = await until(function () { return inside(shipPanel(no), 'طباعة بوليصة الشحن'); }, 8000, 'زر طباعة البوليصة');
    if (!pb) return fail('ما لقيت زر «طباعة بوليصة الشحن»');
    Pilot.labelArm(no || orderNo());
    await press(pb, 'طباعة بوليصة الشحن');
    return true;
  }
  // the label file didn't come: press «طباعة بوليصة الشحن» once more (printing again costs nothing)
  async function reprint(no) {
    var pb = await until(function () { return inside(shipPanel(no), 'طباعة بوليصة الشحن'); }, 8000, 'زر طباعة البوليصة');
    if (!pb) { Pilot.labelFailed('ما لقيت زر «طباعة بوليصة الشحن»'); return false; }
    Pilot.labelArm(no || orderNo());
    await press(pb, 'طباعة بوليصة الشحن (مرة ثانية)');
    return true;
  }
  // an order made before: find it by its number, issue its label, then its invoice (and WhatsApp)
  // opt (👀 بإنتظار المراجعة, 17.84): noIssue = print only a label already issued (none issued: the invoice alone, or skipped);
  // inv = false: no invoice at all (the label file is all the app waits for)
  async function labelOnly(no, opt) {
    opt = opt || {};
    var wantInv = opt.inv !== false;
    keepT0 = true; T0 = Date.now();
    window.__abort = 0; window.__why = ''; window.__amt = -1; window.__pay = '';
    try {
      L('📦 بوليصة للطلب #' + no);
      try { Pilot.progress(5, 'يفتح الطلب'); } catch (e) {}
      var net = await netCheck();
      if (net < 0) { L('⛔ النت مقطوع'); Pilot.labelFailed('النت مقطوع'); return false; }
      SLOW = net < 500 ? 1 : net < 2000 ? 1.5 : 2.5;
      if (!orderView(no)) {
        var sb = await until(function () { var s = document.querySelector('#resource-search'); var i = inner(s); return i && vis(i) ? i : null; }, 10000, 'خانة البحث في الطلبات');
        if (!sb) { Pilot.labelFailed('ما لقيت خانة البحث في الطلبات'); return false; }
        sb.focus(); typeInto(sb, no);
        sb.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', keyCode: 13, bubbles: true, composed: true }));
        sb.dispatchEvent(new KeyboardEvent('keyup', { key: 'Enter', keyCode: 13, bubbles: true, composed: true }));
        L('يبحث عن #' + no);
        var li = await until(function () { return [].slice.call(document.querySelectorAll('li')).filter(function (e) { return vis(e) && clean(e.innerText).indexOf('#' + no) >= 0; })[0]; }, 15000, 'الطلب #' + no + ' في القائمة');
        if (!li) { Pilot.labelFailed('ما لقيت الطلب #' + no + ' في سلة'); return false; }
        var h = [].slice.call(li.querySelectorAll('*')).filter(function (e) { return e.children.length == 0 && clean(e.textContent).indexOf('#' + no) >= 0; })[0] || li;
        await press(h, 'فتح الطلب #' + no);
        if (!(await until(function () { return orderView(no); }, 8000, null))) {
          // the press went unheard: the row itself, as a finger does
          var li2 = [].slice.call(document.querySelectorAll('li')).filter(function (e) { return vis(e) && clean(e.innerText).indexOf('#' + no) >= 0; })[0];
          if (li2) { try { li2.scrollIntoView({ block: 'center' }); } catch (e) {} await sleep(400); tapEvents(li2); L('ضغط صف الطلب مرة ثانية'); }
          if (!(await until(function () { return orderView(no); }, 12000, 'صفحة الطلب'))) { Pilot.labelFailed('صفحة الطلب ما فتحت'); return false; }
        }
        await sleep(800);
      }
      var ov = clean((orderView(no) || document.body).innerText); // this order only, not the list behind
      var issued = !!(await until(function () { return labelIssued(no) ? 1 : inside(shipPanel(no), 'إصدار البوليصة') ? 2 : null; }, 8000, null) == 1);
      if (opt.noIssue && !issued) {
        // printing only: its label is not out — never issued here
        L('— #' + no + ' البوليصة ما هي صادرة' + (wantInv ? ' — الفاتورة بس' : ''));
        if (!wantInv) { Pilot.rvSkip(no, 'البوليصة ما هي صادرة'); return false; }
        Pilot.rvNoLabel(no);
      } else {
        if (!issued && ov.indexOf('الطلب مدفوع') < 0 && ov.indexOf('عند الاستلام') < 0) { Pilot.labelFailed('الطلب غير مدفوع — ما تنصدر بوليصة قبل الدفع'); return false; }
        try { Pilot.progress(40, 'البوليصة'); } catch (e) {}
        if (!(await waybill(no))) return false;
        if (!wantInv) { L('📄 البوليصة بس — بدون فاتورة'); return true; }
      }
      try { Pilot.progress(80, 'الفاتورة'); } catch (e) {}
      var id = orderId();
      var info = orderInfo();
      if (!info.no) info.no = no;
      L('الفاتورة: order_id=' + id + ' — ' + info.name + ' ' + info.phone + ' — ' + info.total + ' ريال');
      if (id) Pilot.invoice(no, id, JSON.stringify(info)); else Pilot.labelFailed('ما لقيت الرقم الداخلي للفاتورة');
      return true;
    } catch (e) { L('⛔ ' + e); Pilot.labelFailed(String(e)); return false; }
    finally { keepT0 = false; SLOW = 1; }
  }


  // ================= international orders (DHL): one product instead of many, postal code, label → his own WhatsApp =================
  function prodPanelOV(no) {
    var v = orderView(no) || document;
    return [].slice.call(v.querySelectorAll('s-panel')).filter(function (p) { var h = p.querySelector('s-panel-head'); return h && clean(h.innerText).indexOf('المنتجات (') == 0 && vis(p); })[0] || null;
  }
  function payTextOV(no) {
    var v = orderView(no) || document;
    var p = [].slice.call(v.querySelectorAll('s-panel')).filter(function (p) { var h = p.querySelector('s-panel-head'); return h && clean(h.innerText).indexOf('الدفع') == 0; })[0];
    return p ? digits(clean(p.innerText)) : '';
  }
  // «أعد فارق المبلغ للعميل … فارق المبلغ الناتج عن تعديل الطلب: 10.79» → 10.79
  function overpaid(no) {
    var t = payTextOV(no);
    if (t.indexOf('فارق المبلغ') < 0 || t.indexOf('أعد') < 0) return 0;
    var m = t.match(/فارق المبلغ الناتج[^0-9]{0,40}([0-9][0-9.,]*)/) || t.match(/فارق المبلغ[^0-9]{0,40}([0-9][0-9.,]*)/);
    return m ? parseFloat(m[1].replace(/,/g, '')) : 0;
  }
  function remainingOV(no) { var m = payTextOV(no).match(/متبقي على العميل[^0-9]{0,6}([0-9][0-9.,]*)/); return m ? parseFloat(m[1].replace(/,/g, '')) : 0; }
  // the draft's number (its header «#303…» / «رقم الطلب #…»), kept to reopen it if Salla closes it midway
  function draftNoNow() {
    var od = orderDialog(), t = od ? clean(od.innerText) : '';
    var m = t.match(/رقم الطلب\s*#?\s*(\d{6,})/) || t.match(/#(\d{8,})/);
    if (!m) { var h = document.querySelector('#page-header-slot'); m = h && clean(h.innerText).match(/#(\d{8,})/); }
    return m ? m[1] : '';
  }
  async function noteDraft() {
    var n = await until(function () { return draftNoNow() || null; }, 3000, null);
    if (n) { window.__draftNo = n; L('رقم المسودة #' + n); }
  }
  // Salla closed the order midway (back to the list): open the same draft again and go on
  async function backToDraft() {
    var no = window.__draftNo;
    if (!no || (window.__reopens || 0) >= 2) return false;
    var od = orderDialog();
    if (od && clean(od.innerText).indexOf('#' + no) >= 0) return false;
    window.__reopens = (window.__reopens || 0) + 1;
    L('↩️ سلة سكّرت الطلب — أفتح المسودة #' + no + ' وأكمل');
    return await openOrder(no);
  }
  // the order page closed by its own ✕ (Escape alone often leaves it open)
  // the order page closed the old way (Escape, as before 17.64); true = closed
  async function closeOrder() {
    if (orderDialog() && learned('close')) { var lc = await tryClose(learned('close')); if (lc == 'closed') return true; }
    for (var k = 0; k < 4 && orderDialog(); k++) { document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true })); await sleep(900); }
    // opened as its own page (/orders/<id>): back to the list the way the phone's Back would
    if (orderDialog() && /\/orders\/\d+/.test(location.pathname)) { history.back(); await until(function () { return orderDialog() ? null : 1; }, 4000, null); }
    return !orderDialog();
  }
  function orderDialog() { return all().filter(function (e) { return e.getAttribute && e.getAttribute('role') == 'dialog' && vis(e) && clean(e.innerText).indexOf('تفاصيل الطلب') >= 0; }).pop() || null; }
  async function openOrder(no) {
    var od = orderDialog();
    if (od && clean(od.innerText).indexOf('#' + no) >= 0) return true;
    // another order still open: close it first
    for (var k = 0; k < 4 && orderDialog(); k++) { document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true })); await sleep(900); }
    if (orderDialog()) L('⚠️ صفحة الطلب السابق لسه مفتوحة');
    await sleep(1500);
    var sb = await until(function () { var s = document.querySelector('#resource-search'); var i = inner(s); return i && vis(i) ? i : null; }, 10000, 'خانة البحث في الطلبات');
    if (!sb) return false;
    sb.focus(); typeInto(sb, ''); typeInto(sb, no);
    sb.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', keyCode: 13, bubbles: true, composed: true }));
    sb.dispatchEvent(new KeyboardEvent('keyup', { key: 'Enter', keyCode: 13, bubbles: true, composed: true }));
    L('يبحث عن #' + no);
    var li = await until(function () { return [].slice.call(document.querySelectorAll('li')).filter(function (e) { return vis(e) && clean(e.innerText).indexOf('#' + no) >= 0; })[0]; }, 15000, 'الطلب #' + no);
    if (!li) { L('⛔ #' + no + ' ما طلع في قائمة البحث'); return false; }
    await sleep(1500); // the list settles before the press
    var h = [].slice.call(li.querySelectorAll('*')).filter(function (e) { return e.children.length == 0 && clean(e.textContent).indexOf('#' + no) >= 0; })[0] || li;
    var ways = [function () { return press(h, 'فتح الطلب #' + no); }, function () { return press(li, 'فتح الطلب (السطر كامل)'); }, async function () { tapEvents(li); L('فتح الطلب (ضغطة لمس)'); }];
    for (var w = 0; w < ways.length; w++) {
      var cur = [].slice.call(document.querySelectorAll('li')).filter(function (e) { return vis(e) && clean(e.innerText).indexOf('#' + no) >= 0; })[0];
      if (cur) { li = cur; h = [].slice.call(li.querySelectorAll('*')).filter(function (e) { return e.children.length == 0 && clean(e.textContent).indexOf('#' + no) >= 0; })[0] || li; }
      await ways[w]();
      var wait = window.__slowOpen ? 25000 : 8000; window.__slowOpen = 0;
      if (await until(function () { return orderView(no); }, wait, null)) { await sleep(2000); return true; }
      L('ضغطت وما انفتح #' + no);
    }
    return false;
  }
  // the order's own products, from the products tab: name, quantity, unit price, options
  function readRows() {
    var p = panel(); if (!p) return [];
    var out = [];
    p.querySelectorAll('h2').forEach(function (h) {
      var name = clean(h.innerText); var r = row(name); if (!r) return;
      var q = parseFloat(val(inRow(r, 'الكمية')) || '1'), pr = parseFloat(val(inRow(r, 'editable-input')) || '0');
      var opts = clean(r.innerText).replace(name, '').replace(/الكمية[^•]*•\s*الوزن[^كجم]*كجم/, '').replace(/[+−]|تعديل الخيارات|حذف/g, ' ');
      out.push({ name: name, qty: q, price: pr, opts: clean(opts).slice(0, 120) });
    });
    return out;
  }
  async function saveProductsOV() {
    if (!(await saveProducts())) return false;
    await until(function () { return panel() ? null : 1; }, 6000, null);
    await sleep(2200);
    return true;
  }
  async function returnRows(no, originals) {
    var pp = prodPanelOV(no);
    var rb = inside(pp, 'استرجاع منتجات');
    if (!rb) { L('⛔ ما لقيت «استرجاع منتجات»'); return false; }
    var rem = remainingOV(no);
    await press(rb, 'استرجاع منتجات');
    var dlg = await until(function () { return dialogWith('حدد المنتجات المسترجعة'); }, 8000, 'نافذة الاسترجاع');
    if (!dlg) return false;
    await sleep(600);
    for (var i = 0; i < originals.length; i++) {
      var o = originals[i];
      for (var k = 0; k < (o.qty || 1) + 3; k++) {
        dlg = dialogWith('حدد المنتجات المسترجعة') || dlg;
        // the smallest panel holding the name (not one wrapping every row)
        var rw = [].slice.call(dlg.querySelectorAll('s-panel')).filter(function (p) { return norm(p.innerText).indexOf(norm(o.name)) >= 0; })
          .sort(function (a, b) { return a.innerText.length - b.innerText.length; })[0];
        if (!rw) break;
        var minus = [].slice.call(rw.querySelectorAll('s-button')).filter(function (b) { var a = clean(b.getAttribute('aria-label')); return (a == 'تقليل الكمية' || a == 'حذف' || clean(b.innerText) == '−') && vis(b); })[0];
        if (!minus) break;
        await press(minus, '− «' + o.name + '»');
        await sleep(350);
      }
    }
    await sleep(500);
    var dt = digits(clean((dialogWith('حدد المنتجات المسترجعة') || dlg).innerText));
    var m = dt.match(/ارجاع مبلغ للعميل[^0-9]{0,6}([0-9][0-9.,]*)/);
    var back = m ? parseFloat(m[1].replace(/,/g, '')) : 0;
    L('الاسترجاع: يرجع للعميل ' + back + ' — المتبقي عليه ' + rem);
    if (back > rem + 1) {
      // saving would give the customer money back: stop before it
      document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
      L('⛔ الاسترجاع بيرجع للعميل ' + (back - rem).toFixed(2) + ' ريال — ما حفظت');
      window.__why = 'الاسترجاع بيرجع للعميل مبلغ — ما حفظت';
      return false;
    }
    var sv = await until(function () { var d = dialogWith('حدد المنتجات المسترجعة'); var b = d && inside(d, 'حفظ'); return b && !b.disabled && !b.hasAttribute('disabled') ? b : null; }, 5000, 'زر حفظ الاسترجاع');
    if (!sv) return false;
    await press(sv, 'حفظ الاسترجاع');
    var c = await until(function () { if (!dialogWith('حدد المنتجات المسترجعة')) return 'gone'; var b = buttons('تأكيد')[0] || buttons('حفظ التعديلات')[0]; return b || null; }, 8000, null);
    if (c && c !== 'gone') { await press(c, 'تأكيد الاسترجاع'); await until(function () { return dialogWith('حدد المنتجات المسترجعة') ? null : 1; }, 8000, null); }
    await sleep(2500);
    return true;
  }
  // an empty postal code (DHL refuses it): the default one, DHL pressed again, same shipping price
  async function fixPostal(no, postal, opts) {
    opts = opts || {};
    var fresh = !!opts.fresh; // a new order: the tab is already open on the country, nothing saved before
    var sp = fresh ? null : digits(clean((shipPanel(no) || document.body).innerText)).match(/([0-9]+\.[0-9]{2})/);
    var ship0 = sp ? parseFloat(sp[1]) : NaN;
    // the courier: the message's, else the order's own (an order from the site keeps its company), else DHL — never «the first in the list»
    // the courier he chose (the message's, else his default) — nothing guessed
    var wantC = clean(opts.courier || '');
    L('شركة الشحن: ' + (wantC || 'المتاحة في سلة (الرسالة ما فيها شركة)'));
    window.__areaNote = ''; window.__areaPick = '';
    // the city as the order shows it («Muscat، MUSCAT Muscat, OM» → Muscat)
    var apS = [].slice.call((orderView(no) || document).querySelectorAll('s-panel')).filter(function (x) { var h = x.querySelector('s-panel-head'); return h && clean(h.innerText).indexOf('عنوان التوصيل') == 0; })[0];
    var savedCity = apS ? clean(clean(apS.innerText).replace('عنوان التوصيل', '').split(/[،,]/)[0]) : '';
    if (/^اختر|^ابحث/.test(savedCity)) savedCity = '';
    if (fresh) savedCity = opts.city || '';
    var refCity = opts.city || savedCity || ''; // the map may not move the order out of this city
    if (!fresh && !(await openTab('address', 'تعديل عنوان التوصيل'))) return false;
    var p = await until(addrPanel, 5000, null); if (!p) return false;
    // a required field by its label (the input right after it, inside the shadow root)
    function field(w) {
      var els = all(addrPanel() || p);
      var lb = els.filter(function (e) { return e.tagName == 'LABEL' && clean(e.textContent).indexOf(w) == 0; })[0];
      if (!lb) return null;
      return els.slice(els.indexOf(lb) + 1).filter(function (e) { return e.tagName == 'INPUT'; })[0] || null;
    }
    var pin = await until(function () { return field('الرمز البريدي'); }, 8000, 'خانة الرمز البريدي');
    if (!pin) {
      var lbs = all(addrPanel() || p).filter(function (e) { return e.tagName == 'LABEL' && clean(e.textContent); }).map(function (e) { return clean(e.textContent); });
      L('⛔ ما لقيت خانة «الرمز البريدي» — الخانات: ' + lbs.slice(0, 12).join(' | '));
      window.__why = 'ما لقيت خانة الرمز البريدي في العنوان'; return false;
    }
    // never touch the map: no scrolling, no focus, no taps — the value is set quietly, then checked the country stayed
    function quiet(el, v) {
      Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set.call(el, v);
      el.dispatchEvent(new Event('input', { bubbles: true, composed: true }));
      el.dispatchEvent(new Event('change', { bubbles: true, composed: true }));
    }
    // the country and the city as Salla shows them (its two dropdowns)
    function where() {
      // each dropdown's value under its own label («اختر الدولة» / «اختر المدينة»); a placeholder («اختر …») counts as empty
      var els = all(addrPanel() || p), lab = '', got = {};
      els.forEach(function (e) {
        if (e.id == 'af-dropdown-label') lab = clean(e.textContent);
        else if (e.id == 'af-dropdown-value') {
          var v = clean(e.textContent); if (/^(اختر|ابحث)/.test(v)) v = '';   // a placeholder («اختر …» / «ابحث عن …») is empty
          if (/الدولة/.test(lab) && got.country == null) got.country = v;
          else if (/المدينة/.test(lab) && got.city == null) got.city = v;
          else if (/المنطقة/.test(lab) && got.area == null) got.area = v;
        }
      });
      return { country: got.country || '', city: got.city != null ? got.city : (got.area || ''), short: !!shortBox() };
    }
    var w0 = where();
    async function moved() {
      var w = where();
      // the same place written another way counts as the same (الامارات = الإمارات العربية المتحدة, DUBAI = Dubai = دبي)
      var SAME = [/امارات|إمارات|emirates|uae/i, /dubai|دبي/i, /abu ?dhabi|أبوظبي|ابوظبي|أبو ظبي/i, /sharjah|الشارقة/i, /ajman|عجمان/i, /kuwait|الكويت/i, /qatar|قطر/i, /bahrain|البحرين/i, /oman|عمان/i, /jordan|الأردن|الاردن/i, /egypt|مصر/i];
      function same(a, b) {
        if (!a || !b) return true; // one side empty: not a real change
        if (norm(a) == norm(b) || a.toLowerCase() == b.toLowerCase()) return true;
        return SAME.some(function (r) { return r.test(a) && r.test(b); });
      }
      var ksa = /السعودية|saudi/i.test(w.country) && !/السعودية|saudi/i.test(w0.country);
      var lost = !!w0.country && !w.country; // the country emptied by the map's pick (a place in another country)
      var cityBad = (window.__areaPick && w.city && norm(w.city) == norm(window.__areaPick)) ? false : refCity ? (!!w.city && !cityIn(w.city, refCity) && !same(w.city, refCity)) : !same(w.city, w0.city);
      // the Saudi short-address box showing up = the pin fell in the wrong place
      var bad = ksa || lost || (w.short && !w0.short) || !same(w.country, w0.country) || cityBad;
      L('الخريطة: قبل «' + w0.country + ' / ' + w0.city + '» ← بعد «' + w.country + ' / ' + w.city + '»' + (w.short && !w0.short ? ' (ظهرت خانة العنوان المختصر)' : ''));
      if (bad) {
        L('⛔ الخريطة غيّرت ' + (lost || ksa ? 'الدولة' : 'العنوان') + ' — ألغيت تعديلات العنوان وما حفظت');
        window.__why = 'الخريطة غيّرت ' + (lost || ksa ? 'الدولة' : 'العنوان') + ' — ما حفظت شي في العنوان، كمّله بيدك';
        var cx = buttons('إلغاء تعديلات العنوان')[0]; if (cx) cx.click();
        await until(function () { return addrPanel() ? null : 1; }, 4000, null);
        var lv = buttons('مغادرة')[0]; if (lv && vis(lv)) lv.click();
        return true;
      }
      return false;
    }
    var needSt = !!field('الشارع') && !clean(field('الشارع').value), needPo = !clean(pin.value);
    if (!fresh && !needSt && !needPo) {
      L('العنوان كامل (الشارع والرمز البريدي) — خليته زي ما هو');
      if (opts.city && !cityIn(where().city + ' ' + savedCity, opts.city)) L('⚠️ المدينة في الرسالة «' + opts.city + '» غير اللي في الطلب «' + (where().city || savedCity) + '» — ما غيّرت شي، عدّلها بيدك لو لازم');
      var cx = buttons('إلغاء تعديلات العنوان')[0]; if (cx) cx.click();
      await until(function () { return addrPanel() ? null : 1; }, 4000, null);
      var lv = buttons('مغادرة')[0]; if (lv && vis(lv)) lv.click();
      return true;
    }
    // Salla wants a spot on the map: «بحث عن عنوان» above it, the city + country, its first suggestion (the map itself is never touched)
    var EN = { 'الامارات': 'UAE', 'الإمارات': 'UAE', 'الكويت': 'Kuwait', 'قطر': 'Qatar', 'البحرين': 'Bahrain', 'عمان': 'Oman', 'سلطنة عمان': 'Oman', 'الأردن': 'Jordan', 'الاردن': 'Jordan', 'مصر': 'Egypt', 'العراق': 'Iraq', 'لبنان': 'Lebanon' };
    var cName = EN[w0.country] || '';
    // the city alone («Dubai»): the city dropdown, else the district, else the first part of «وصف العنوان»
    var dist0 = field('اختر الحي'), desc0 = field('وصف العنوان');
    var desc0v = desc0 ? clean(desc0.value) : '';
    var ARx = /[\u0600-\u06FF]/;
    function orig(w) { var f = field(w), v = f ? clean(f.value) : ''; return v && !ARx.test(v) && !/^(اختر|ابحث)/.test(v) ? v : ''; }
    var ORIG = { 'اختر الحي': orig('اختر الحي'), 'الشارع': orig('الشارع'), 'رقم المبنى': orig('رقم المبنى') };
    if (ORIG['الشارع'] || ORIG['اختر الحي']) L('العنوان الأصلي: الحي «' + ORIG['اختر الحي'] + '» — الشارع «' + ORIG['الشارع'] + '» — المبنى «' + ORIG['رقم المبنى'] + '» (أرجّعها بعد الخريطة)');
    var city = !fresh && opts.city ? opts.city : fresh ? (w0.city || savedCity) : w0.city || (dist0 && clean(dist0.value)) || (desc0 ? clean(desc0.value).split(/[,،]/)[0] : '') || savedCity;
    if (/^اختر/.test(city)) city = '';
    // an Arabic city from the message: its English name (Google and the English fields both want it)
    var AR2EN = { 'الدوحة': 'Doha', 'الدوحه': 'Doha', 'الوكرة': 'Al Wakrah', 'الوكره': 'Al Wakrah', 'الريان': 'Al Rayyan', 'الخور': 'Al Khor', 'مسقط': 'Muscat', 'صلالة': 'Salalah', 'صحار': 'Sohar', 'نزوى': 'Nizwa', 'صور': 'Sur',
      'دبي': 'Dubai', 'أبوظبي': 'Abu Dhabi', 'ابوظبي': 'Abu Dhabi', 'أبو ظبي': 'Abu Dhabi', 'الشارقة': 'Sharjah', 'عجمان': 'Ajman', 'العين': 'Al Ain', 'رأس الخيمة': 'Ras Al Khaimah', 'راس الخيمة': 'Ras Al Khaimah', 'الفجيرة': 'Fujairah',
      'الكويت': 'Kuwait City', 'حولي': 'Hawalli', 'الجهراء': 'Jahra', 'الفروانية': 'Farwaniya', 'الأحمدي': 'Ahmadi', 'الاحمدي': 'Ahmadi', 'المنامة': 'Manama', 'المحرق': 'Muharraq', 'الرفاع': 'Riffa', 'عمّان': 'Amman', 'القاهرة': 'Cairo' };
    if (AR2EN[clean(city)]) city = AR2EN[clean(city)];
    city = city ? city.charAt(0).toUpperCase() + city.slice(1).toLowerCase() : '';
    // nothing to go by (no city, district or description): the country itself («Qatar», «UAE» …)
    var COUNTRY = { 'UAE': 'United Arab Emirates', 'Kuwait': 'Kuwait', 'Qatar': 'Qatar', 'Bahrain': 'Bahrain', 'Oman': 'Oman', 'Jordan': 'Jordan', 'Egypt': 'Egypt', 'Iraq': 'Iraq', 'Lebanon': 'Lebanon' };
    var q = city || COUNTRY[cName] || w0.country;
    if (!city) L('الخريطة: ما فيه مدينة ولا حي — أبحث بالدولة «' + q + '»');
    var pickedText = '';
    // the search box above the map: by its label («بحث عن عنوان» as aria-label / placeholder / title), else the one combobox that isn't the short-address one
    function searchBox() {
      var sh = shortBox();
      var ins = all(addrPanel() || p).concat(all()).filter(function (e) { return e.tagName == 'INPUT' && e !== sh && (e.type || 'text') != 'radio' && (e.type || 'text') != 'checkbox'; });
      var byName = ins.filter(function (e) { return /بحث عن عنوان|search for an address/i.test((e.getAttribute('aria-label') || '') + ' ' + (e.placeholder || '') + ' ' + (e.title || '')); })[0];
      if (byName) return byName;
      var cb = all(addrPanel() || p).filter(function (e) { return e.tagName == 'INPUT' && e !== sh && e.getAttribute('role') == 'combobox'; });
      return cb.length ? cb[0] : null;
    }
    // typed like a keyboard: one letter at a time, so Google's suggestions wake up
    async function keyType(el, v) {
      var set = Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set;
      var o = { bubbles: true, composed: true, cancelable: true };
      el.focus();
      set.call(el, ''); el.dispatchEvent(new Event('input', o));
      for (var i = 0; i < v.length; i++) {
        var ch = v[i];
        el.dispatchEvent(new KeyboardEvent('keydown', Object.assign({ key: ch }, o)));
        el.dispatchEvent(new KeyboardEvent('keypress', Object.assign({ key: ch, charCode: ch.charCodeAt(0) }, o)));
        set.call(el, v.slice(0, i + 1));
        try { el.dispatchEvent(new InputEvent('input', Object.assign({ inputType: 'insertText', data: ch }, o))); } catch (e) { el.dispatchEvent(new Event('input', o)); }
        el.dispatchEvent(new KeyboardEvent('keyup', Object.assign({ key: ch }, o)));
        await sleep(60);
      }
    }
    function options(sb) {
      var root = sb.getRootNode();
      var o = [].slice.call(root.querySelectorAll('[role=option]'));
      if (!o.length) o = all().filter(function (e) { return e.getAttribute && e.getAttribute('role') == 'option'; });
      return o.filter(function (e) { return clean(e.textContent) && vis(e); });
    }
    // Google's map (and its search box) loads a moment after the tab: wait for it
    var sb = await until(searchBox, 15000, null);
    var picked = false;
    if (!sb) {
      L('⛔ ما لقيت خانة «بحث عن عنوان» فوق الخريطة');
      // what inputs were there (to know its real name next time)
      var seen = all(addrPanel() || p).filter(function (e) { return e.tagName == 'INPUT'; }).map(function (e) {
        return (e.type || 'text') + (e.getAttribute('role') ? '/' + e.getAttribute('role') : '') + ' ph=«' + (e.placeholder || '') + '» aria=«' + (e.getAttribute('aria-label') || '') + '» val=«' + clean(e.value || '').slice(0, 20) + '»';
      });
      L('الخانات في تبويب العنوان (' + seen.length + '): ' + seen.join(' | '));
      window.__why = 'ما لقيت خانة البحث فوق الخريطة';
    }
    else L('لقيت خانة البحث فوق الخريطة');
    if (sb) {
      var dv0 = dist0 ? clean(dist0.value) : '';
      var cityOnly = clean(String(city || '').replace(/[0-9]+/g, ' '));
      var dEn = ORIG['اختر الحي'] && norm(ORIG['اختر الحي']) != norm(cityOnly) ? ORIG['اختر الحي'] : '';
      var tries = [dEn && cityOnly ? dEn + ', ' + cityOnly + ' ' + (COUNTRY[cName] || w0.country) : '', cityOnly && (COUNTRY[cName] || w0.country) ? cityOnly + ' ' + (COUNTRY[cName] || w0.country) : '', q, dv0, COUNTRY[cName] || w0.country].filter(function (x, i, a) { return x && !/^اختر/.test(x) && a.indexOf(x) == i; });
      for (var tq = 0; tq < tries.length && !picked; tq++) {
        var qq = tries[tq];
        L('الخريطة: محاولة ' + (tq + 1) + ' من ' + tries.length);
        await keyType(sb, qq); L('الخريطة: كتبت «' + qq + '»');
        var sugg = await until(function () { var o = options(sb); return o.length ? o : null; }, 8000, null);
        if (!sugg) { L('الخريطة: ما طلعت اقتراحات'); continue; }
        L('الخريطة: طلعت ' + sugg.length + ' اقتراحات');
        // only a place in the order's country: «470 Al Doha، جدة السعودية» is not Doha in Qatar
        var CN_RE = { 'UAE': /امارات|إمارات|emirates|uae/i, 'Kuwait': /kuwait|الكويت/i, 'Qatar': /qatar|قطر/i, 'Bahrain': /bahrain|البحرين/i, 'Oman': /oman|عمان|عُمان/i,
                      'Jordan': /jordan|الأردن|الاردن/i, 'Egypt': /egypt|مصر/i, 'Iraq': /iraq|العراق/i, 'Lebanon': /lebanon|لبنان/i };
        var cre = CN_RE[cName] || null, homeKsa = /السعودية|saudi/i.test(w0.country);
        var good = sugg.filter(function (e) {
          var tx = clean(e.textContent);
          if (!homeKsa && /السعودية|saudi arabia/i.test(tx)) return false;
          return !cre || cre.test(tx);
        });
        if (!good.length) { L('الخريطة: ولا اقتراح في ' + (w0.country || cName) + ' — ' + sugg.slice(0, 3).map(function (e) { return clean(e.textContent); }).join(' | ')); continue; }
        var cw = refCity;
        var inCity = cw ? good.filter(function (e) { return cityIn(clean(e.textContent), cw); }) : good;
        if (cw && !inCity.length) { L('الخريطة: ولا اقتراح في «' + cw + '» — ' + good.slice(0, 3).map(function (e) { return clean(e.textContent); }).join(' | ')); continue; }
        var op = inCity[0];
        var ot = clean(op.textContent); pickedText = ot;
        L('الخريطة: اخترت «' + ot + '»');
        tapEvents(op);
        await sleep(500);
        if (options(sb).length) { try { op.click(); } catch (e) {} await sleep(500); }
        if (options(sb).length) {
          // the keyboard way: ↓ then Enter
          var ko = { bubbles: true, composed: true, cancelable: true };
          sb.dispatchEvent(new KeyboardEvent('keydown', Object.assign({ key: 'ArrowDown', code: 'ArrowDown', keyCode: 40 }, ko)));
          await sleep(200);
          sb.dispatchEvent(new KeyboardEvent('keydown', Object.assign({ key: 'Enter', code: 'Enter', keyCode: 13 }, ko)));
          await sleep(500);
        }
        picked = !options(sb).length;
        if (!picked) L('الخريطة: الاختيار ما سجّل');
        await sleep(2500);
      }
    }
    if (!picked) {
      L('⛔ ما قدرت أحدد الموقع على الخريطة');
      window.__why = window.__why || 'ما قدرت أحدد الموقع على الخريطة';
      var cx2 = buttons('إلغاء تعديلات العنوان')[0]; if (cx2) cx2.click();
      await until(function () { return addrPanel() ? null : 1; }, 4000, null);
      var lv2 = buttons('مغادرة')[0]; if (lv2 && vis(lv2)) lv2.click();
      return false;
    }
    if (await moved()) return false;
    // dropdowns still empty after the spot (Oman: «ابحث عن الولاية» / «ابحث عن المنطقة»): each one opened, the city typed, the closest picked
    var AR_CITY = { 'muscat': 'مسقط', 'doha': 'الدوحة', 'dubai': 'دبي', 'abu dhabi': 'أبوظبي', 'sharjah': 'الشارقة', 'kuwait': 'الكويت', 'manama': 'المنامة', 'salalah': 'صلالة', 'sohar': 'صحار', 'nizwa': 'نزوى', 'amman': 'عمّان', 'cairo': 'القاهرة' };
    function drops() {
      var out = [], cur = null;
      all(addrPanel() || p).forEach(function (e) {
        if (e.id == 'af-dropdown-label') { cur = { label: clean(e.textContent), btn: null }; }
        else if (cur && !cur.btn && e.tagName == 'BUTTON') cur.btn = e;
        else if (cur && e.id == 'af-dropdown-value') { cur.val = clean(e.textContent); out.push(cur); cur = null; }
      });
      return out;
    }
    var cityKey = (city || savedCity || '').toLowerCase(), cityAr = AR_CITY[cityKey] || '';
    for (var dd = 0; dd < 4; dd++) {
      var empty = drops().filter(function (d) { return d.btn && !/الدولة/.test(d.label) && (!d.val || /^(ابحث|اختر)/.test(d.val)); })[0];
      if (!empty) break;
      L('القائمة «' + empty.label + '» فاضية — أختار لها');
      // what's on screen before: whatever shows up after the press is its list (any kind of element)
      function leaves() { return all().filter(function (e) { return e.children && e.children.length == 0 && vis(e) && clean(e.textContent) && e.tagName != 'INPUT' && e.tagName != 'SCRIPT' && e.tagName != 'STYLE'; }); }
      var seen0 = leaves();
      var before = all().filter(function (e) { return e.tagName == 'INPUT' && vis(e); });
      tapEvents(empty.btn); await sleep(300);
      if (leaves().length - seen0.length < 2) { try { empty.btn.click(); } catch (e) {} }
      await sleep(1200);
      function dopts() {
        var roleOpts = all().filter(function (e) { return e.getAttribute && /^(option|menuitem|menuitemradio)$/.test(e.getAttribute('role') || '') && vis(e) && clean(e.textContent); });
        if (roleOpts.length) return roleOpts;
        return leaves().filter(function (e) { var t = clean(e.textContent); return seen0.indexOf(e) < 0 && t.length < 60 && !/^(ابحث|اختر|لا توجد|لم يتم)/.test(t); });
      }
      var din = all().filter(function (e) { return e.tagName == 'INPUT' && vis(e) && before.indexOf(e) < 0 && (e.type || 'text') == 'text'; })[0];
      var os = dopts();
      L('«' + empty.label + '»: ' + os.length + ' خيارات' + (os.length ? ' — ' + os.slice(0, 5).map(function (o) { return clean(o.textContent); }).join(' | ') : '') + (din ? ' (فيها بحث)' : ''));
      if (din && (cityAr || cityKey)) {
        await keyType(din, cityAr || city || savedCity); await sleep(1200);
        var os2 = dopts();
        if (!os2.length && cityAr && (city || savedCity)) { await keyType(din, city || savedCity); await sleep(1200); os2 = dopts(); }
        if (!os2.length) { await keyType(din, ''); await sleep(1000); os2 = dopts(); }
        if (os2.length) os = os2;
      }
      if (!os.length) { L('⛔ «' + empty.label + '»: ما طلعت خيارات'); document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true })); break; }
      var best = os.filter(function (o) { var t = clean(o.textContent).toLowerCase(); return (cityAr && t.indexOf(cityAr) >= 0) || (cityKey && t.indexOf(cityKey) >= 0); })[0];
      var how = '';
      if (!best && (cityKey || cityAr)) {
        // the same sounds: «Al Ansab» = «الأنصب» (letters only, no vowels, no «al»)
        var sk = skel(cityAr || cityKey), sc = os.map(function (o) { return { o: o, d: lev(skel(clean(o.textContent)), sk) }; }).sort(function (a, b) { return a.d - b.d; });
        if (sc.length && sc[0].d <= Math.max(1, Math.floor(sk.length / 3))) { best = sc[0].o; how = sc[0].d ? 'أقرب اسم' : 'نفس الاسم'; }
      }
      if (!best) {
        // the map's place: any word of it among the choices
        var mw = clean(pickedText || '').split(/[\s,،\-]+/).filter(function (x) { return x.length > 2; });
        best = os.filter(function (o) { var t = norm(clean(o.textContent)); return mw.some(function (x) { return norm(x) && (t == norm(x) || skel(o.textContent) == skel(x)); }); })[0];
        if (best) how = 'من الخريطة';
      }
      if (!best) { best = os[0]; how = 'أول خيار — ما فيه اسم قريب'; }
      var bt = clean(best.textContent);
      if (how && how != 'نفس الاسم') { window.__areaPick = bt; window.__areaNote = '⚠️ ' + empty.label.replace(/\*$/, '').replace(/^(اختر|ابحث عن) /, '') + ': اخترت «' + bt + '» بدل «' + (city || savedCity) + '» (' + how + ') — راجعها لو تبي'; }
      else if (how == 'نفس الاسم') window.__areaPick = bt;
      L('«' + empty.label + '»: اخترت «' + bt + '»' + (how ? ' — ' + how : ''));
      var tgt = best.closest('[role=option],li,button,label') || best;
      tapEvents(tgt); await sleep(300); if (vis(tgt)) { try { tgt.click(); } catch (e) {} }
      await sleep(1800); // the next list loads after this one
    }
    // after the spot: the street and the postal code (picking it may have wiped them)
    // after the spot: every text field in English (Salla refuses Arabic in the district and the street), the postal code filled
    var AR = /[\u0600-\u06FF]/;
    // the district in English: the city typed, else the picked place's first part, else the country
    var firstPart = clean((pickedText.split(' - ')[0] || '').split(',')[0]);
    var fw = firstPart.split(' '); if (fw.length % 2 == 0 && fw.slice(0, fw.length / 2).join(' ') == fw.slice(fw.length / 2).join(' ')) firstPart = fw.slice(0, fw.length / 2).join(' ');
    var cityEn = city && !AR.test(city) ? city : (firstPart && !AR.test(firstPart) ? firstPart : (COUNTRY[cName] || cName || 'City'));
    var engDesc = desc0v && !AR.test(desc0v) ? desc0v : cityEn + (cName ? ', ' + cName : '');
    function streetEn() {
      var part = engDesc.split(/[,،]/).map(clean).filter(function (x) { return /street|\bst\b|road|\brd\b|avenue/i.test(x) && !AR.test(x); })[0];
      return part || 'Main Street';
    }
    var WANT = [
      ['اختر الحي', function () { return cityEn; }, false],
      ['المحافظة', function () { return cityEn; }, false], // Salla takes it in English only (the map fills it in Arabic)
      ['الشارع', streetEn, true],
      ['الرمز البريدي', function () { return postal; }, true],
      ['رقم المبنى', function () { return ''; }, false],
      ['وصف العنوان', function () { return engDesc; }, false]
    ];
    function english(log) {
      var did = 0;
      WANT.forEach(function (w) {
        var f = field(w[0]); if (!f) return;
        var v = clean(f.value);
        var o = ORIG[w[0]];
        if (o && v != o) { quiet(f, o); did++; if (log) L(w[0] + ': رجّعت الأصلي «' + o + '»' + (v ? ' (بدل «' + v + '»)' : '')); return; }
        if (AR.test(v) || (w[2] && !v)) {
          var nv = w[1]();
          quiet(f, nv); did++;
          if (log) L(w[0] + ': ' + (v ? '«' + v + '» ← ' : '') + (nv ? '«' + nv + '»' : 'مسحته'));
        }
      });
      return did;
    }
    english(true);
    // still English and filled two seconds later? (Salla may refill or wipe them after the map spot) — up to three times
    for (var rf = 0; rf < 3; rf++) {
      await sleep(2000);
      if (!english(true)) break;
      L('الخانات رجعت عربي أو انمسحت — كتبتها مرة ثانية');
    }
    await sleep(1500);
    if (await moved()) return false;
    var tc0 = Date.now();
    var cs = await until(function () { var c = couriers(); return c.length ? c : (noCouriers() && Date.now() - tc0 > 6000 ? 'none' : null); }, 10000, 'شركات الشحن بعد الرمز');
    if (cs === 'none') cs = null;
    if (!cs) {
      var nm = drops().filter(function (d) { return !d.val || /^(ابحث|اختر)/.test(d.val); }).map(function (d) { return d.label.replace(/\*$/, '').replace(/^اختر /, ''); });
      window.__why = 'لا توجد طرق شحن — العنوان ناقص' + (nm.length ? ' (' + nm.join('، ') + ')' : '') + '، كمّله بيدك';
      L('⛔ ' + window.__why);
      var cx3 = buttons('إلغاء تعديلات العنوان')[0]; if (cx3) cx3.click();
      await until(function () { return addrPanel() ? null : 1; }, 4000, null);
      var lv3 = buttons('مغادرة')[0]; if (lv3 && vis(lv3)) lv3.click();
      return false;
    }
    var wantRe = wantC ? courierRe(wantC) : null, wantName = wantC;
    L('شركات الشحن: ' + cs.map(function (r) { return (r.getAttribute('aria-label') || '').replace('Select ', ''); }).join(' | '));
    var dhl = wantRe ? cs.filter(function (r) { return wantRe.test(r.getAttribute('aria-label') || ''); })[0] || null : cs[0];
    if (!dhl) {
      window.__why = wantName + ' ما تشحن لهالعنوان في سلة (الموجود: ' + cs.map(function (r) { return (r.getAttribute('aria-label') || '').replace('Select ', ''); }).join('، ') + ')';
      L('⛔ ' + window.__why);
      var cx4 = buttons('إلغاء تعديلات العنوان')[0]; if (cx4) cx4.click();
      await until(function () { return addrPanel() ? null : 1; }, 4000, null);
      var lv4 = buttons('مغادرة')[0]; if (lv4 && vis(lv4)) lv4.click();
      return false;
    }
    // a direct click on the radio itself (no scrolling, no tap on its place on screen)
    dhl.click(); L('اختار ' + (dhl.getAttribute('aria-label') || 'الشركة').replace('Select ', ''));
    if (!(await until(function () { return dhl.checked ? 1 : null; }, 3000, null))) {
      dhl.checked = true; dhl.dispatchEvent(new Event('change', { bubbles: true, composed: true }));
    }
    var pi = inner(byIdDeep('editable-input-' + dhl.value));
    if (pi && !isNaN(ship0) && Math.abs(parseFloat(digits(pi.value)) - ship0) > 0.01) { quiet(pi, String(ship0)); L('سعر الشحن رجّعته ' + ship0); }
    if (fresh) { var sc = pi ? parseFloat(digits(pi.value)) : NaN; window.__ship = isNaN(sc) ? 0 : sc; L('سعر الشحن من سلة ' + window.__ship); }
    await sleep(800);
    if (await moved()) return false;
    if (refCity) {
      var wc = where().city;
      if (!cityIn(wc, refCity) && !(wc && norm(wc) == norm(refCity)) && !(window.__areaPick && wc && norm(wc) == norm(window.__areaPick))) {
        L('⛔ المدينة في سلة «' + (wc || 'فاضية') + '» — في ' + (opts.city ? 'الرسالة' : 'الطلب') + ' «' + refCity + '» — ما حفظت');
        window.__why = 'المدينة طلعت «' + (wc || '؟') + '» بدل «' + refCity + '» — ما حفظت شي في العنوان، اختره بيدك';
        var cx3 = buttons('إلغاء تعديلات العنوان')[0]; if (cx3) cx3.click();
        await until(function () { return addrPanel() ? null : 1; }, 4000, null);
        var lv3 = buttons('مغادرة')[0]; if (lv3 && vis(lv3)) lv3.click();
        return false;
      }
      L('✅ المدينة «' + wc + '» = «' + refCity + '»');
    }
    var ok = await saveTab('حفظ تعديلات العنوان', '#mobile-edit-panel-address');
    if (!ok) {
      // what Salla says under its fields («الشارع مطلوب» …)
      var al = all(addrPanel() || document).concat([].slice.call(document.querySelectorAll('[role=alert]'))).filter(function (e) { return e.getAttribute && e.getAttribute('role') == 'alert' && clean(e.textContent); }).map(function (e) { return clean(e.textContent); }).filter(function (x, i, a) { return a.indexOf(x) == i; });
      if (al.length) { L('⛔ العنوان: ' + al.join('، ')); window.__why = 'العنوان: ' + al.join('، '); }
    }
    return ok;
  }
  // the products already swapped before (a second run): what was returned, from «المنتجات المسترجعة»
  function returnedRows(no) {
    var box = (orderView(no) || document).querySelector('#refunded-product-list') || byIdDeep('refunded-product-list');
    if (!box) return [];
    return [].slice.call(box.querySelectorAll('s-panel-body')).map(function (b) {
      var t = digits(clean(b.textContent)); var m = t.match(/^(.*?)الكمية\s*(\d+)/);
      return m ? { name: clean(m[1]), qty: parseInt(m[2]), price: 0, opts: '' } : null;
    }).filter(Boolean);
  }
  async function intlOne(no, cfg) {
    var P = cfg.product;
    if (!(await openOrder(no))) {
      L('ما انفتح #' + no + ' — أجرب مرة ثانية');
      document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
      await sleep(2000);
      if (!(await openOrder(no))) { window.__why = 'ما لقيت الطلب #' + no + ' في سلة'; return false; }
    }
    // a city written beside the number: never on a label already out (cancel it first)
    if (!cfg.print && cfg.cities && cfg.cities[no] && labelIssued(no)) { window.__why = 'بوليصته صادرة — ألغها أول بـ«إلغاء بوليصات» عشان أغيّر المدينة لـ«' + cfg.cities[no] + '»'; return false; }
    // «طباعة بوليصة»: only an order whose label is out — nothing in it is touched
    if (cfg.print) {
      if (!labelIssued(no)) { window.__why = 'ما لها بوليصة — ما لمسته'; return false; }
      window.__orig = returnedRows(no);
      L('🖨️ البوليصة صادرة — المنتجات المسترجعة: ' + (window.__orig.map(function (o) { return o.name + ' ×' + o.qty; }).join(' + ') || 'ما لقيتها'));
    } else {
    var pt0 = payTextOV(no);
    L('قسم الدفع: ' + pt0.slice(0, 120));
    if (/غير مدفوع|بانتظار الدفع|بإنتظار الدفع/.test(pt0)) { window.__why = 'الطلب غير مدفوع'; return false; }
    var originals = [];
    if (labelIssued(no)) window.__orig = returnedRows(no);
    if (!labelIssued(no)) {
      // 1) the products → one «P» at their total
      try { Pilot.progress(window.__pBase + 3, '#' + no + ' — المنتجات'); } catch (e) {}
      if (!(await openProducts())) { window.__why = 'ما انفتح تعديل المنتجات'; return false; }
      var rows = readRows();
      originals = rows.filter(function (r) { return !sameName(r.name, P); });
      window.__orig = originals.length ? originals : returnedRows(no);
      L('المنتجات الأصلية: ' + originals.map(function (o) { return o.name + ' ×' + o.qty + ' (' + o.price + ')'; }).join(' + '));
      if (originals.length) {
        var sum = Math.round(originals.reduce(function (a, o) { return a + o.qty * o.price; }, 0) * 100) / 100;
        if (!row(P)) { if (!(await addProduct(P))) return false; if (!(await saveProductsOV())) { window.__why = 'ما انحفظت إضافة ' + P; return false; } }
        else await (async function () { var c = buttons('الغاء تعديلات المنتجات')[0]; if (c) await press(c, 'الغاء تعديلات المنتجات'); await sleep(800); })();
        for (var t = 1; t <= 2; t++) {
          if (!(await openProducts())) return false;
          var r0 = await readyRow(P); if (!r0) return false;
          if (Math.abs(parseFloat(val(inRow(r0, 'editable-input'))) - sum) < 0.01) { var c2 = buttons('الغاء تعديلات المنتجات')[0]; if (c2) await press(c2, 'الغاء تعديلات المنتجات'); await sleep(800); break; }
          if (!(await setPrice(P, String(sum)))) return false;
          if (!(await saveProductsOV())) { window.__why = 'ما انحفظ سعر ' + P; return false; }
        }
        L('«' + P + '» = ' + sum + ' — المتبقي على العميل ' + remainingOV(no));
        try { Pilot.progress(window.__pBase + 6, '#' + no + ' — الاسترجاع'); } catch (e) {}
        if (!(await returnRows(no, originals))) { if (!window.__why) window.__why = 'الاسترجاع ما ضبط'; return false; }
        var rem = remainingOV(no);
        if (rem > 0.01 && rem < sum) {
          // the shipping moved with the weight: take the difference off «P»
          L('باقي على العميل ' + rem + ' — أنزل سعر «' + P + '»');
          if (!(await openProducts())) return false;
          if (!(await setPrice(P, String(Math.round((sum - rem) * 100) / 100)))) return false;
          if (!(await saveProductsOV())) return false;
          rem = remainingOV(no);
        }
        var pt = payTextOV(no);
        L('قسم الدفع: ' + pt.slice(0, 120));
        if (rem > 0.01 || /غير مدفوع|بانتظار الدفع|بإنتظار الدفع/.test(pt)) { window.__why = 'بعد التبديل الدفع مو «مدفوع» (متبقي ' + rem + ')'; return false; }
        L('✅ الطلب: «' + P + '» بس، ومدفوع'); window.__touched = 1;
      }
      // the customer paid more than the new total (lighter → cheaper shipping): «P» raised by the difference, never «إرجاع المبلغ»
      var ovp = overpaid(no);
      if (ovp > 0.01) {
        L('العميل دافع زيادة ' + ovp + ' — أرفع سعر «' + P + '» بنفس الفرق');
        if (!(await openProducts())) return false;
        var r1 = await readyRow(P); if (!r1) return false;
        var cur = parseFloat(digits(val(inRow(r1, 'editable-input'))));
        if (!(await setPrice(P, String(Math.round((cur + ovp) * 100) / 100)))) return false;
        if (!(await saveProductsOV())) { window.__why = 'ما انحفظ سعر ' + P; return false; }
        var left = overpaid(no);
        if (left > 0.01) { window.__why = 'باقي فرق للعميل ' + left + ' بعد رفع السعر'; return false; }
        L('✅ «' + P + '» = ' + (Math.round((cur + ovp) * 100) / 100) + ' — ما فيه فرق');
        window.__touched = 1;
      }
      // 2) postal code
      try { Pilot.progress(window.__pBase + 9, '#' + no + ' — العنوان'); } catch (e) {}
      window.__why = ''; if (!(await fixPostal(no, cfg.postal || '00000', { courier: (cfg.couriers && cfg.couriers[no]) || cfg.courier || '', city: (cfg.cities && cfg.cities[no]) || '' }))) { window.__why = window.__why || 'ما قدر يضبط العنوان'; return false; }
      window.__touched = 1;
      await sleep(2000);
    } else L('البوليصة صادرة من قبل — أطبعها وأرسل');
    }
    // 3) the label (the app catches its PDF), then the invoice
    try { Pilot.progress(window.__pBase + 12, '#' + no + ' — البوليصة'); } catch (e) {}
    window.__intlTypes = cfg.types; window.__maxFee = parseFloat(cfg.maxFee) || 0;
    if (!(await waybill(no))) { window.__why = window.__why || 'البوليصة ما انصدرت'; return 'failed-told'; }
    var id = orderId();
    var info = orderInfo(); if (!info.no) info.no = no;
    info.intl = true;
    info.courier = (cfg.couriers && cfg.couriers[no]) || cfg.courier || courierOf(no) || '';
    var tr = clean((shipPanel(no) || document.body).innerText).match(/\b(\d{10,})\b/);
    info.track = tr ? tr[1] : '';
    var ap = [].slice.call((orderView(no) || document).querySelectorAll('s-panel')).filter(function (p) { var h = p.querySelector('s-panel-head'); return h && clean(h.innerText).indexOf('عنوان التوصيل') == 0; })[0];
    info.addr = ap ? clean(ap.innerText).replace('عنوان التوصيل', '').trim().slice(0, 160) : '';
    info.items = (window.__orig || []).map(function (o) { return { name: o.name, qty: o.qty, opts: o.opts }; });
    if (!info.items.length) info.items = [{ name: '(ما لقيت المنتجات المسترجعة — شيّك على الطلب)', qty: 1, opts: '' }];
    if (cfg.print) info.print = true;
    if (!id) { window.__why = 'ما لقيت الرقم الداخلي للفاتورة'; return false; }
    Pilot.invoice(no, id, JSON.stringify(info));
    return true;
  }
  // an order already changed (products / address) but not finished: told on WhatsApp, waited till sent
  async function warn(no, why) {
    if (!window.__touched || window.__abort) return;
    window.__warnDone = 0;
    try { Pilot.intlWarn('⚠️ #' + no + ' — المنتجات والعنوان انعدلت، بس البوليصة/الأوراق ما كملت:\n' + why + '\nكمّله بيدك أو شغّله مرة ثانية.'); } catch (e) { return; }
    await until(function () { return window.__warnDone || null; }, 90000, null);
  }
  async function intlBatch(nos, cfg) {
    keepT0 = true; T0 = Date.now();
    window.__abort = 0; window.__amt = -1; window.__pay = '';
    var done = [], bad = [];
    try {
      var net = await netCheck();
      if (net < 0) { Pilot.intlEnd('⛔ النت مقطوع — ما سويت شي'); return; }
      SLOW = Math.max(1.5, net < 500 ? 1 : net < 2000 ? 1.5 : 2.5);
      L('الانتظار ×' + SLOW + ' (الطلبات الدولية)');
      for (var i = 0; i < nos.length; i++) {
        var no = nos[i];
        window.__why = ''; window.__orig = []; window.__intlDone = 0; window.__intlWhy = ''; window.__touched = 0; window.__maxFee = 0;
        var t1 = Date.now();
        window.__pBase = Math.round(i * 100 / nos.length);
        L('🌍 طلب ' + (i + 1) + ' من ' + nos.length + ': #' + no);
        try { Pilot.intlStart(no, i + 1, nos.length); } catch (e) {}
        var r;
        try { r = await intlOne(no, cfg); } catch (e) { if (String(e).indexOf('أوقفته') >= 0) throw e; window.__why = String(e); r = false; }
        if (r === true) {
          // the label file, the invoice and WhatsApp: the app says when it's through
          var d = await until(function () { return window.__intlDone || null; }, 180000, null);
          if (d == 1) done.push('#' + no + (window.__areaNote ? ' ' + window.__areaNote : '')); else { bad.push('#' + no + ': ' + (window.__intlWhy || 'الإرسال ما كمل')); await warn(no, window.__intlWhy || 'الإرسال ما كمل'); }
        } else {
          bad.push('#' + no + ': ' + (window.__why || 'ما ضبط'));
          if (r !== 'failed-told') { try { Pilot.intlSkip(no, window.__why || 'ما ضبط'); } catch (e) {} }
          await warn(no, window.__why || 'ما ضبط');
          // back to a clean list for the next one
          document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
          await sleep(800);
        }
        await sleep(3000); // a breath between orders
        // a slow page (the phone throttles it): longer waits for the next ones
        var took = (Date.now() - t1) / 1000;
        if (took > 150 && SLOW < 3) { SLOW = Math.min(3, SLOW + 0.5); L('🐢 الطلب أخذ ' + took.toFixed(0) + ' ث — الانتظار صار ×' + SLOW); }
      }
    } catch (e) { bad.push(String(e)); }
    finally { keepT0 = false; SLOW = 1; window.__maxFee = 0; }
    var sum = (cfg.print ? '🖨️ طباعة البوالص: ✅ ' : '🌍 الطلبات الدولية: ✅ ') + done.length + (bad.length ? ' — ⛔ ' + bad.length : '') +
      (done.length ? '\n✅ ' + done.join('، ') : '') + (bad.length ? '\n⛔ ' + bad.join('\n⛔ ') : '');
    L(sum);
    Pilot.intlEnd(sum);
  }

  // «بوليصات» + numbers: each order opened; a label that's out is printed (the app gathers the files), one that isn't is only reported
  async function labelsBatch(nos) {
    keepT0 = true; T0 = Date.now();
    window.__abort = 0;
    var ok = [], none = [], bad = [];
    try {
      var net = await netCheck();
      if (net < 0) { Pilot.labelsEnd('[]', '[]', JSON.stringify(['النت مقطوع — ما سويت شي'])); return; }
      SLOW = net < 500 ? 1 : net < 2000 ? 1.5 : 2.5;
      for (var i = 0; i < nos.length; i++) {
        var no = nos[i];
        try { Pilot.progress(Math.round(i * 100 / nos.length), '#' + no); } catch (e) {}
        L('🖨️ ' + (i + 1) + ' من ' + nos.length + ': #' + no);
        var opened = await openOrder(no);
        if (!opened) {
          document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
          await sleep(1500);
          opened = await openOrder(no);
        }
        if (!opened) { bad.push('#' + no + ': ما لقيته في سلة'); continue; }
        // the shipping panel: «طباعة بوليصة الشحن» (out) or «إصدار البوليصة» (not out)
        await until(function () { return labelIssued(no) || inside(shipPanel(no), 'إصدار البوليصة') ? 1 : null; }, 8000, null);
        if (!labelIssued(no)) {
          none.push(no); L('— #' + no + ' البوليصة ما هي صادرة');
        } else {
          window.__lblDone = 0; window.__lblWhy = '';
          await reprint(no);
          var d = await until(function () { return window.__lblDone || null; }, 75000, null);
          if (d == 1) { ok.push(no); L('✅ #' + no); }
          else bad.push('#' + no + ': ' + (window.__lblWhy || 'ملف البوليصة ما وصل'));
        }
        document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
        await sleep(1200);
      }
    } catch (e) { bad.push(String(e)); }
    finally { keepT0 = false; SLOW = 1; }
    Pilot.labelsEnd(JSON.stringify(ok), JSON.stringify(none), JSON.stringify(bad));
  }

  // «إلغاء بوليصات» + numbers: each label cancelled, then the order opened again to be sure it's gone
  async function cancelOne(no) {
    var opened = await openOrder(no);
    if (!opened) { document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true })); await sleep(1500); opened = await openOrder(no); }
    if (!opened) return { r: 'bad', why: 'ما لقيته في سلة' };
    await until(function () { return labelIssued(no) || inside(shipPanel(no), 'إصدار البوليصة') ? 1 : null; }, 8000, null);
    if (!labelIssued(no)) return { r: 'none' };
    var trk = (clean((shipPanel(no) || document.body).innerText).match(/\b(\d{8,})\b/) || [])[1] || '';
    L('رقم التتبع قبل الإلغاء: ' + (trk || 'ما لقيته'));
    // the arrow of the split button (the one with the aria-label) — never the text part (that prints)
    var arrow = await until(function () {
      var v = orderView(no) || document.body, sp = shipPanel(no);
      return buttons('طباعة بوليصة الشحن').filter(function (e) {
        return v.contains(e) && !(sp && sp.contains(e)) && clean(e.getAttribute && e.getAttribute('aria-label')) == 'طباعة بوليصة الشحن';
      })[0] || null;
    }, 8000, 'سهم «طباعة بوليصة الشحن»');
    if (!arrow) return { r: 'bad', why: 'ما لقيت سهم قائمة البوليصة' };
    await press(arrow, 'قائمة البوليصة');
    var cb = await until(function () { var d = dialogWith('إلغاء بوليصة الشحن'); return d ? inside(d, 'إلغاء بوليصة الشحن') : null; }, 8000, '«إلغاء بوليصة الشحن»');
    if (!cb) { document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true })); return { r: 'bad', why: 'القائمة ما فيها «إلغاء بوليصة الشحن»' }; }
    if (cb.disabled || cb.hasAttribute('disabled')) { document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true })); return { r: 'bad', why: 'سلة ما تسمح بالإلغاء (الزر مقفل)' }; }
    await sleep(400);
    await press(cb, 'إلغاء بوليصة الشحن');
    // «سجل العمليات»: «جاري الغاء…» → «تم الغاء…» (it can take a while)
    function log() { var d = dialogWith('سجل العمليات'); return d ? clean(d.innerText).replace('سجل العمليات', '').trim() : ''; }
    var res = await until(function () {
      var t = log();
      if (!t || /جاري/.test(t)) return null;
      return t;
    }, 120000, null);
    L('سجل العمليات: ' + (res || log() || 'ما طلع شي'));
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    await sleep(800);
    if (!res) return { r: 'unsure', why: 'سلة ما ردت خلال دقيقتين' + (log() ? ' (' + log() + ')' : '') };
    if (!/تم ال[غإ]اء/.test(res)) return { r: 'bad', why: res };
    // be sure: the order opened afresh — «إصدار البوليصة» back, the old tracking number gone
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    await sleep(1500);
    if (!(await openOrder(no))) return { r: 'unsure', why: 'انلغت حسب سلة، بس ما قدرت أفتح الطلب أتأكد' };
    var ok = await until(function () {
      var sp = shipPanel(no); if (!sp) return null;
      return !labelIssued(no) && inside(sp, 'إصدار البوليصة') && !(trk && clean(sp.innerText).indexOf(trk) >= 0) ? 1 : null;
    }, 10000, null);
    if (!ok) return { r: 'unsure', why: 'سلة قالت «تم» بس الطلب لسه فيه البوليصة أو رقم التتبع' };
    return { r: 'ok' };
  }
  async function cancelBatch(nos) {
    keepT0 = true; T0 = Date.now();
    window.__abort = 0;
    var out = { ok: [], none: [], bad: [], unsure: [] };
    try {
      var net = await netCheck();
      if (net < 0) { out.bad.push('النت مقطوع — ما سويت شي'); Pilot.cancelEnd(JSON.stringify(out)); return; }
      SLOW = net < 500 ? 1 : net < 2000 ? 1.5 : 2.5;
      for (var i = 0; i < nos.length; i++) {
        var no = nos[i];
        try { Pilot.progress(Math.round(i * 100 / nos.length), 'إلغاء #' + no); } catch (e) {}
        L('🚫 ' + (i + 1) + ' من ' + nos.length + ': #' + no);
        var r;
        try { r = await cancelOne(no); } catch (e) { if (String(e).indexOf('أوقفته') >= 0) throw e; r = { r: 'bad', why: String(e) }; }
        if (r.r == 'ok') { out.ok.push(no); L('✅ #' + no + ' انلغت وتأكدت'); }
        else if (r.r == 'none') { out.none.push(no); L('— #' + no + ' ما لها بوليصة'); }
        else if (r.r == 'unsure') { out.unsure.push('#' + no + ': ' + r.why); L('⚠️ #' + no + ': ' + r.why); }
        else { out.bad.push('#' + no + ': ' + r.why); L('⛔ #' + no + ': ' + r.why); }
        document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
        await sleep(1200);
      }
    } catch (e) { out.bad.push(String(e)); }
    finally { keepT0 = false; SLOW = 1; }
    Pilot.cancelEnd(JSON.stringify(out));
  }

  // «حذف» + numbers (from the Claude chat, after he said yes): each order opened, its number checked,
  // «إجراءات الطلب» → «حذف الطلب» → Salla's confirm; then searched again to be sure. Anything unknown: stop, no guessing.
  function esc() { document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true })); }
  async function deleteOne(no) {
    var opened = await openOrder(no);
    if (!opened) { esc(); await sleep(1500); opened = await openOrder(no); }
    if (!opened) return { r: 'bad', why: 'ما لقيته في سلة' };
    var v = orderView(no);
    if (!v || clean(v.innerText).indexOf('#' + no) < 0) return { r: 'bad', why: 'الطلب المفتوح مو #' + no + ' — ما حذفت' };
    var act = await until(function () {
      var vv = orderView(no), bs = buttons('إجراءات الطلب').filter(function (b) { return !b.closest('li'); });
      return bs.filter(function (b) { return vv && vv.contains(b); })[0] || bs[0] || null;
    }, 8000, '«إجراءات الطلب»');
    if (!act) return { r: 'bad', why: 'ما لقيت «إجراءات الطلب»' };
    await press(act, 'إجراءات الطلب');
    var del = await until(function () { var d = dialogWith('إجراءات الطلب'); return d ? inside(d, 'حذف الطلب') : null; }, 8000, '«حذف الطلب»');
    if (!del) { esc(); return { r: 'bad', why: 'القائمة ما فيها «حذف الطلب»' }; }
    if (del.disabled || del.hasAttribute('disabled')) { esc(); return { r: 'bad', why: 'سلة ما تسمح بحذفه (الزر مقفل)' }; }
    await sleep(400);
    await press(del, 'حذف الطلب');
    // Salla's own question: its yes button («حذف» / «تأكيد» / «نعم») — never one that needs typing
    var OK = /^(حذف|حذف الطلب|تأكيد|تأكيد الحذف|نعم|نعم، احذف|نعم احذف)$/;
    var ask = await until(function () {
      var ds = all().filter(function (e) {
        var t = String(e.tagName || '').toLowerCase();
        return (t == 's-modal' || (e.getAttribute && e.getAttribute('role') == 'dialog') || t == 'dialog') && vis(e)
          && /حذف/.test(clean(e.innerText)) && clean(e.innerText).indexOf('إجراءات الطلب') < 0 && clean(e.innerText).indexOf('تفاصيل الطلب') < 0;
      });
      var d = ds.pop(); if (!d) return null;
      var yes = all(d).filter(function (b) { return clickable(b) && vis(b) && OK.test(label(b) || ''); }).pop();
      return yes ? { d: d, yes: yes } : null;
    }, 8000, 'تأكيد الحذف');
    if (!ask) { L('⚠️ ما طلع سؤال تأكيد معروف بعد «حذف الطلب»'); esc(); await sleep(800); esc(); return { r: 'bad', why: 'ما لقيت زر تأكيد الحذف — ما حذفت' }; }
    var typing = all(ask.d).filter(function (e) { return (e.tagName == 'TEXTAREA' || (e.tagName == 'INPUT' && /^(text|)$/.test(e.type || ''))) && vis(e); });
    if (typing.length) { L('⛔ سلة تطلب كتابة شي قبل الحذف: ' + clean(ask.d.innerText).slice(0, 80)); esc(); await sleep(800); esc(); return { r: 'bad', why: 'سلة تطلب سبب أو كتابة قبل الحذف — ما حذفت' }; }
    L('سؤال سلة: ' + clean(ask.d.innerText).slice(0, 80));
    await press(ask.yes, 'تأكيد الحذف («' + label(ask.yes) + '»)');
    // Salla's question closing = it took it (the list on screen doesn't refresh after a delete, so it isn't asked)
    var closed = await until(function () { return vis(ask.d) ? null : 1; }, 10000, null);
    await sleep(1200);
    for (var k = 0; k < 4 && (orderDialog() || dialogWith('إجراءات الطلب')); k++) { esc(); await sleep(900); }
    return closed ? { r: 'ok', how: 'سلة أكدت' } : { r: 'unsure', why: 'ضغطت «حذف» بس رسالة سلة ما سكّرت' };
  }
  async function deleteBatch(nos) {
    keepT0 = true; T0 = Date.now();
    window.__abort = 0;
    var out = { ok: [], none: [], bad: [], unsure: [] };
    try {
      var net = await netCheck();
      if (net < 0) { out.bad.push('النت مقطوع — ما سويت شي'); Pilot.cancelEnd(JSON.stringify(out)); return; }
      SLOW = net < 500 ? 1 : net < 2000 ? 1.5 : 2.5;
      for (var i = 0; i < nos.length; i++) {
        var no = nos[i];
        try { Pilot.progress(Math.round(i * 100 / nos.length), 'حذف #' + no); } catch (e) {}
        L('🗑 ' + (i + 1) + ' من ' + nos.length + ': #' + no);
        var r;
        try { r = await deleteOne(no); } catch (e) { if (String(e).indexOf('أوقفته') >= 0) throw e; r = { r: 'bad', why: String(e) }; }
        if (r.r == 'ok') { out.ok.push(no); L('✅ #' + no + ' انحذف (' + r.how + ')'); }
        else if (r.r == 'unsure') { out.unsure.push('#' + no + ': ' + r.why); L('⚠️ #' + no + ': ' + r.why); }
        else { out.bad.push('#' + no + ': ' + r.why); L('⛔ #' + no + ': ' + r.why); }
        esc();
        await sleep(1200);
      }
    } catch (e) { out.bad.push(String(e)); }
    finally { keepT0 = false; SLOW = 1; }
    Pilot.deleteEnd(JSON.stringify(out));
  }

  // «قائمة: <حالة>» (from the Claude chat): the orders page, that status tab, scrolled to the end; read only
  // Salla's «منذ …» in days (0 = minutes/hours)
  function agoDays(s) {
    var m = digits(String(s || '')).match(/منذ\s*(\d+)?\s*(ثانية|ثوان|دقيقة|دقيقتين|دقائق|ساعة|ساعتين|ساعات|يومين|يوم|أيام|ايام|أسبوعين|أسبوع|أسابيع|اسبوع|شهرين|شهر|أشهر|اشهر|سنتين|سنة|سنوات|عامين|عام|أعوام|اعوام)/);
    if (!m) return 9999;
    var n = m[1] ? +m[1] : 1, u = m[2];
    if (/ثان|ثوان|دقي|ساع/.test(u)) return 0;
    if (u == 'يومين') return 2; if (/يوم|أيام|ايام/.test(u)) return n;
    if (u == 'أسبوعين') return 14; if (/سبوع|سابيع/.test(u)) return n * 7;
    if (u == 'شهرين') return 60; if (/شهر|أشهر|اشهر/.test(u)) return n * 30;
    if (/سنتين|عامين/.test(u)) return 730; return n * 365;
  }
  async function listStatus(st, limit, labelsOnly, courierName, maxAge) {
    if (maxAge == null) maxAge = -1;
    keepT0 = true; T0 = Date.now(); window.__abort = 0;
    limit = +limit || 50; // never the whole store: 50 unless asked
    var out = { status: st || 'الكل', count: '', rows: [], err: '', filter: '' };
    try {
      var net = await netCheck();
      if (net < 0) { out.err = 'النت مقطوع'; return; }
      SLOW = net < 500 ? 1 : net < 2000 ? 1.5 : 2.5;
      for (var k = 0; k < 4 && (orderDialog() || dialogWith('إجراءات الطلب')); k++) { esc(); await sleep(900); }
      // an old search would hide orders: emptied first
      var sb = inner(document.querySelector('#resource-search'));
      if (sb && clean(sb.value)) { sb.focus(); typeInto(sb, ''); sb.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', keyCode: 13, bubbles: true, composed: true })); await sleep(2500); }
      if (courierName) {
        L('🔎 أختار «' + courierName + '» من فلتر سلة');
        var fe = await filterCourier(courierName);
        if (fe) { out.err = fe; return; }
      }
      var tag = all().filter(function (e) { return String(e.tagName).toLowerCase() == 's-tag' && vis(e) && /:/.test(clean(e.innerText)); })[0];
      if (tag) { out.filter = clean(tag.innerText); L('🔎 الفلتر: ' + out.filter); }
      function rows() { return [].slice.call(document.querySelectorAll('li')).filter(function (e) { return /#\d{6,}/.test(e.innerText || ''); }); }
      function wanted() { return rows().filter(function (e) { return !labelsOnly || /طباعة بوليصة/.test(e.innerText || ''); }); }
      if (!st || /^(الكل|كل الطلبات)$/.test(st.trim())) {
        // the «all» tab itself, in case Salla kept another tab open from before (no date, no status)
        var allTab = all().filter(function (e) { return e.tagName == 'BUTTON' && vis(e) && /^(الكل|جميع الطلبات|كل الطلبات)\s*[0-9٠-٩]*$/.test(clean(e.innerText)); })[0];
        if (allTab) { out.count = digits(clean(allTab.innerText)).replace(/[^0-9]/g, ''); await press(allTab, 'تبويب الكل'); await sleep(2000); }
        var got = await until(function () { return rows().length ? 1 : null; }, 20000, 'الطلبات');
        if (!got) { out.err = 'ما طلعت أي طلبات في صفحة سلة' + (out.filter ? ' (فيه فلتر: ' + out.filter + ')' : ' (يمكن الصفحة ما حمّلت)'); return; }
      } else {
      var want = norm(st);
      var tab = await until(function () {
        return all().filter(function (e) { return e.tagName == 'BUTTON' && vis(e) && norm(clean(e.innerText).replace(/[0-9٠-٩]+$/, '')) == want; })[0]
          || all().filter(function (e) { return e.tagName == 'BUTTON' && vis(e) && norm(clean(e.innerText)).indexOf(want) == 0; })[0] || null;
      }, 10000, 'تبويب «' + st + '»');
      if (!tab) { out.err = 'ما لقيت تبويب «' + st + '»'; return; }
      out.count = digits(clean(tab.innerText)).replace(/[^0-9]/g, '');
      L('📋 «' + st + '» فيه ' + out.count + ' — أفتحه');
      await press(tab, 'تبويب ' + st);
      await sleep(3000);
      }
      // down only as far as needed: «limit» orders (with a label, if asked), or the tab's end
      var n = -1, still = 0;
      for (var r = 0; r < 40 && still < 3; r++) {
        var cur = rows().length;
        if (wanted().length >= limit) break;
        // a period asked («اليوم» / «هالأسبوع»): down only till the orders get older than it
        if (maxAge >= 0) { var lr = rows().pop(); if (lr && agoDays(lr.innerText) > maxAge) break; }
        if (out.count && cur >= +out.count) break;
        if (cur == n) still++; else { still = 0; n = cur; }
        var last = rows().pop(); if (last) { try { last.scrollIntoView({ block: 'end' }); } catch (e) {} }
        window.scrollTo(0, document.body.scrollHeight);
        var more = buttons('عرض المزيد')[0]; if (more) { try { more.click(); } catch (e) {} }
        await sleep(1500);
      }
      var seen = {};
      wanted().forEach(function (li) {
        if (out.rows.length >= limit) return;
        var t = digits(clean(li.innerText)), m = t.match(/#(\d{6,})/);
        if (!m || seen[m[1]]) return; seen[m[1]] = 1;
        var lab = /طباعة بوليصة/.test(t) ? '🏷 ' : '';
        out.rows.push(m[1] + ' | ' + lab + t.replace(/\s*(إصدار البوليصة|طباعة بوليصة الشحن)\s*/g, ' ').slice(0, 150));
      });
      L('📋 قريت ' + out.rows.length + (out.count ? ' من ' + out.count : '') + ' طلب');
    } catch (e) { out.err = String(e); }
    finally { keepT0 = false; SLOW = 1; Pilot.listEnd(JSON.stringify(out)); }
  }

  // 🧰 Salla's filter, «شركة الشحن» opened: {d: the filter dialog, acc: that section} — or an error text
  async function courierBox() {
    await until(function () { return document.querySelector('#resource-search') ? 1 : null; }, 10000, 'صفحة الطلبات');
    var sb = document.querySelector('#resource-search');
    if (!sb) return 'ما لقيت صفحة الطلبات';
    var tried = [];
    for (var row = sb.parentElement, up = 0; row && up < 5 && !dialogWith('تصفية'); row = row.parentElement, up++) {
      var cands = all(row).filter(function (e) {
        var t = String(e.tagName || '').toLowerCase();
        return t == 's-button' && vis(e) && !clean(e.innerText) && tried.indexOf(e) < 0 && !(e.compareDocumentPosition(sb) & 8);
      });
      for (var i = 0; i < cands.length && !dialogWith('تصفية'); i++) {
        tried.push(cands[i]);
        await press(cands[i], 'زر جنب البحث');
        if (await until(function () { return dialogWith('تصفية') ? 1 : null; }, 2500, null)) break;
        esc(); await sleep(600);
        for (var k = 0; k < 3 && dialogWith(''); k++) { esc(); await sleep(400); }
      }
    }
    var d = dialogWith('تصفية');
    if (!d) return 'ما لقيت زر الفلتر';
    var h = all(d).filter(function (e) { return e.tagName == 'H3' && clean(e.innerText) == 'شركة الشحن'; })[0];
    if (!h) return 'ما فيه «شركة الشحن» في الفلتر';
    try { h.scrollIntoView({ block: 'center' }); } catch (e) {}
    await press(h, 'شركة الشحن');
    await sleep(900);
    var acc = h.closest('s-accordion') || h.parentElement;
    return { d: d, acc: acc };
  }
  // a finger's tap, not only a click: some of Salla's lists listen to pointer/mouse down
  function tap(el) {
    var r = rect(el), x = r.left + r.width / 2, y = r.top + r.height / 2;
    ['pointerdown', 'mousedown', 'pointerup', 'mouseup', 'click'].forEach(function (t) {
      var o = { bubbles: true, composed: true, cancelable: true, clientX: x, clientY: y };
      try { el.dispatchEvent(t.indexOf('pointer') == 0 ? new PointerEvent(t, o) : new MouseEvent(t, o)); } catch (e) {}
    });
  }
  // the courier list's own <select> (inside Salla's s-select) and the s-select itself
  function courierSelect(acc) {
    var host = all(acc).filter(function (e) { return String(e.tagName).toLowerCase() == 's-select'; })[0] || null;
    var sel = all(acc).filter(function (e) { return e.tagName == 'SELECT'; })[0] || null;
    return { host: host, sel: sel };
  }
  function hostValue(h) { if (!h) return ''; var v = String(h.value == null ? '' : h.value) || h.getAttribute('value') || ''; return v.replace(/[^0-9,]/g, ''); }
  // pick one courier in that <select>: the s-select then holds its id
  async function pickNative(acc, idx) {
    var c = courierSelect(acc);
    if (!c.sel || idx < 0 || idx >= c.sel.options.length) return '';
    c.sel.selectedIndex = idx;
    try { c.sel.options[idx].selected = true; } catch (e) {}
    ['input', 'change'].forEach(function (t) { c.sel.dispatchEvent(new Event(t, { bubbles: true, composed: true })); });
    await sleep(700);
    return hostValue(c.host);
  }
  // the list opened like a finger would (for its ticks)
  async function openCourierList(acc) {
    var opener = all(acc).filter(function (e) { return e.getAttribute && e.getAttribute('aria-label') == 'Select dropdown' && vis(e); })[0];
    if (!opener) return false;
    tap(opener); await sleep(1200);
    if (courierTicks().length) return true;
    await press(opener, 'قائمة الشركات'); await sleep(1200);
    return courierTicks().length > 0;
  }
  // the courier ticks in that list: {box, id, name} (anywhere on the page, shadow roots too)
  function courierTicks() {
    return all().filter(function (e) {
      return String(e.tagName).toLowerCase() == 's-checkbox' && !/select-all|checkbox_all/.test(e.id || '') && vis(e);
    }).map(function (b) {
      var inp = all(b).filter(function (e) { return e.tagName == 'INPUT'; })[0];
      var id = String((inp && inp.value) || b.getAttribute('value') || b.value || '');
      var lb = all(b).filter(function (e) { return e.tagName == 'LABEL'; })[0];
      return { box: b, id: /^\d+$/.test(id) ? id : '', name: clean(lb ? lb.textContent : b.textContent) };
    }).filter(function (x) { return x.name && x.name != 'تحديد الكل'; });
  }
  async function closeAll() { for (var k = 0; k < 4 && dialogWith(''); k++) { esc(); await sleep(500); } }

  // 🧰 this store's couriers ({id, name}) — ids when Salla shows them, names always
  async function courierList() {
    var out = { list: [], err: '' };
    try {
      var c = await courierBox();
      if (typeof c == 'string') { out.err = c; return; }
      // 1) its own <select>: each courier picked in turn, the id read back
      var cs = courierSelect(c.acc);
      L('🚚 القائمة الداخلية: ' + (cs.sel ? cs.sel.options.length + ' خيار' : 'ما لقيتها') + (cs.host ? '' : ' — ما فيه s-select'));
      if (cs.sel) for (var i = 0; i < cs.sel.options.length; i++) {
        var nm = clean(cs.sel.options[i].textContent);
        var id = await pickNative(c.acc, i);
        // a list that keeps several: the id is the one that wasn't there before
        if (id.indexOf(',') >= 0) id = id.split(',').filter(function (x) { return x && !out.list.some(function (o) { return o.id == x; }); }).pop() || '';
        L('🚚 ' + nm + ' = ' + (id || '؟'));
        if (nm) out.list.push({ id: /^\d+$/.test(id) ? id : '', name: nm });
      }
      // 2) no ids that way: the list opened by a tap, ids from its ticks
      if (!out.list.some(function (x) { return x.id; })) {
        var opened = await openCourierList(c.acc);
        var ticks = courierTicks();
        L('🚚 مربعات الشركات (' + (opened ? 'انفتحت' : 'ما انفتحت') + '): ' + ticks.map(function (t) { return t.name + '=' + (t.id || '؟'); }).join('، '));
        ticks.forEach(function (t) {
          var x = out.list.filter(function (o) { return norm(o.name) == norm(t.name); })[0];
          if (x) { if (t.id) x.id = t.id; } else out.list.push({ id: t.id, name: t.name });
        });
      }
      if (!out.list.length) out.err = 'ما قدرت أقرأ الشركات';
      L('🚚 شركات الشحن: ' + out.list.map(function (x) { return x.name + (x.id ? '' : ' (بالاسم)'); }).join('، '));
    } catch (e) { out.err = String(e); }
    finally { await closeAll(); Pilot.couriersEnd(JSON.stringify(out)); }
  }
  // one courier picked in Salla's filter by its name, then «عرض النتائج»
  async function filterCourier(name) {
    var c = await courierBox();
    if (typeof c == 'string') return c;
    // «smsa» / «aramex» asked in English: Salla lists them in Arabic
    var want = norm(name).replace(/smsa/g, 'سمسا').replace(/aramex/g, 'ارامكس').replace(/express|اكسبرس/g, ''), picked = false;
    // 1) its own <select>
    var cs = courierSelect(c.acc);
    if (cs.sel) for (var i = 0; i < cs.sel.options.length && !picked; i++) {
      var on = norm(clean(cs.sel.options[i].textContent));
      if (on == want || on.indexOf(want) >= 0) { var id = await pickNative(c.acc, i); picked = !!id; L('🔎 «' + name + '» من القائمة الداخلية: ' + (id || 'ما ثبت')); }
    }
    // 2) the list opened by a tap, its tick pressed
    if (!picked) {
      await openCourierList(c.acc);
      var t = await until(function () { return courierTicks().filter(function (x) { return norm(x.name) == want || norm(x.name).indexOf(want) >= 0; })[0] || null; }, 5000, '«' + name + '»');
      if (!t) { await closeAll(); return 'ما لقيت «' + name + '» في الفلتر'; }
      tap(t.box); await sleep(800);
      picked = true;
      esc(); await sleep(500); // the dropdown closes, the filter stays
    }
    var go = await until(function () { var d = dialogWith('تصفية'); return d ? inside(d, 'عرض النتائج') : null; }, 5000, '«عرض النتائج»');
    if (!go) { await closeAll(); return 'ما لقيت «عرض النتائج»'; }
    await press(go, 'عرض النتائج');
    await until(function () { return dialogWith('تصفية') ? null : 1; }, 8000, null);
    await sleep(2500);
    // Salla shows the filter it took as a tag: «شركة الشحن: …»
    var tagOk = all().some(function (e) { return String(e.tagName).toLowerCase() == 's-tag' && vis(e) && norm(clean(e.innerText)).indexOf(want) >= 0; });
    if (!tagOk) return 'سلة ما أخذت فلتر «' + name + '»';
    return '';
  }

  // «تتبع بوليصات» + numbers: each order's courier and tracking number (the app reads the courier's page after)
  async function trackBatch(nos, tok) {
    keepT0 = true; T0 = Date.now();
    window.__abort = 0;
    window.__trkRun = tok || 1;
    var list = [];
    // each number reaches the app as soon as it's read: a Salla reload loses nothing already read
    function got(it) { list.push(it); try { Pilot.trackItem(String(tok || ''), JSON.stringify(it)); } catch (e) {} }
    try {
      var net = await netCheck();
      if (net < 0) { Pilot.trackList(String(tok || ''), '[]', 'النت مقطوع'); return; }
      SLOW = net < 500 ? 1 : net < 2000 ? 1.5 : 2.5;
      for (var i = 0; i < nos.length; i++) {
        var no = nos[i];
        try { Pilot.progress(Math.round(i * 60 / nos.length), 'تتبع #' + no); } catch (e) {}
        if (orderDialog() && !(await closeOrder()) && !(await until(function () { return orderDialog() ? null : 1; }, 3000, null))) {
          // the last order's page won't close: searching under it hangs Salla — the app reloads the page and goes on from here
          L('⚠️ صفحة الطلب ما تسكّرت — أعيد فتح سلة');
          try { Pilot.trackStuck(String(tok || '')); } catch (e) {}
          return;
        }
        try { Pilot.trackAt(String(tok || ''), no); } catch (e) {}
        if (i == 0) window.__slowOpen = 1;
        L('🔎 ' + (i + 1) + ' من ' + nos.length + ': #' + no);
        var opened = await openOrder(no);
        if (!opened) { document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true })); await sleep(1500); opened = await openOrder(no); }
        if (!opened) {
          // not an order: a 10-digit number is taken as a DHL tracking number itself
          if (/^\d{10}$/.test(no)) got({ no: no, courier: 'DHL', trk: no });
          else got({ no: no, why: 'ما لقيته في سلة' });
          continue;
        }
        await until(function () { return labelIssued(no) || inside(shipPanel(no), 'إصدار البوليصة') ? 1 : null; }, 8000, null);
        var sp = shipPanel(no), tx = sp ? clean(sp.innerText) : '';
        var trk = (tx.match(/\b(\d{8,})\b/) || [])[1] || '';
        var cr = /DHL/i.test(tx) ? 'DHL' : /أرامكس|ارامكس|aramex/i.test(tx) ? 'أرامكس' : /سمسا|smsa/i.test(tx) ? 'سمسا' : '';
        if (!trk || (!labelIssued(no) && !cr)) got({ no: no, courier: cr, why: 'ما لها بوليصة/رقم تتبع في سلة' });
        else got({ no: no, courier: cr, trk: trk });
        L('#' + no + ' — ' + (cr || '؟') + ' ' + (trk || 'بدون رقم تتبع'));
        document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
        await sleep(1000);
      }
    } catch (e) { list.push({ no: '', why: String(e) }); }
    finally { keepT0 = false; SLOW = 1; }
    Pilot.trackList(String(tok || ''), JSON.stringify(list), '');
  }

  // «بيانات طلبات» + numbers: each order read (nothing changed) and written back as a ready «طلب دولي جديد» message
  var CC = { '974': 'قطر', '971': 'الإمارات', '965': 'الكويت', '973': 'البحرين', '968': 'عُمان', '966': 'السعودية' };
  async function readBatch(nos, courier) {
    keepT0 = true; T0 = Date.now();
    window.__abort = 0;
    var out = [];
    try {
      var net = await netCheck();
      if (net < 0) { Pilot.readEnd('[]', 'النت مقطوع'); return; }
      SLOW = net < 500 ? 1 : net < 2000 ? 1.5 : 2.5;
      for (var i = 0; i < nos.length; i++) {
        var no = nos[i];
        try { Pilot.progress(Math.round(i * 100 / nos.length), 'يقرأ #' + no); } catch (e) {}
        L('📖 ' + (i + 1) + ' من ' + nos.length + ': #' + no);
        var opened = await openOrder(no);
        if (!opened) { document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true })); await sleep(1500); opened = await openOrder(no); }
        if (!opened) { out.push({ no: no, why: 'ما لقيته في سلة' }); continue; }
        await sleep(1200);
        var v = orderView(no) || document.body;
        function panel(h0) { return [].slice.call(v.querySelectorAll('s-panel')).filter(function (p) { var h = p.querySelector('s-panel-head'); return h && clean(h.innerText).indexOf(h0) == 0; })[0]; }
        var cp = panel('العميل');
        var name = cp && cp.querySelector('a') ? clean(cp.querySelector('a').innerText) : '';
        var phone = cp ? clean(([].slice.call(cp.querySelectorAll('s-button')).filter(function (e) { return /^\+\d{8,}$/.test(clean(e.innerText)); })[0] || {}).innerText || '') : '';
        var ap = panel('عنوان التوصيل');
        var addr = ap ? clean(ap.innerText).replace('عنوان التوصيل', '').replace(/تعديل عنوان التوصيل/g, '').trim() : '';
        var items = returnedRows(no);
        if (!items.length) {
          // nothing returned before: the products as they are
          var pp = panel('المنتجات');
          if (pp) [].slice.call(pp.querySelectorAll('s-panel-body')).forEach(function (b) {
            var t = digits(clean(b.innerText)); var m = t.match(/^\d*\s*(.*?)\s*الكمية:?\s*(\d+)/);
            if (m) items.push({ name: clean(m[1]), qty: parseInt(m[2]), opts: '' });
          });
        }
        var cc = (phone.replace(/\D/g, '').match(/^(974|971|965|973|968|966)/) || [])[1] || '';
        var country = CC[cc] || '';
        // «Qatar، DOHA, SHAHANIYA Main Street, Qatar, …» → the city, then the street
        var after = addr.split('،').slice(1).join('،') || addr;
        var parts = after.split(',').map(function (x) { return clean(x); }).filter(Boolean);
        var city = parts[0] || '', street = parts[1] || '';
        L('#' + no + ': ' + name + ' ' + phone + ' — ' + (country || '؟') + ' / ' + city + ' / ' + street + ' — ' + items.map(function (x) { return x.name + ' ×' + x.qty; }).join(' + '));
        if (!name || !phone || !items.length) { out.push({ no: no, why: 'ناقص: ' + [!name ? 'الاسم' : '', !phone ? 'الجوال' : '', !items.length ? 'المنتجات' : ''].filter(Boolean).join('، ') }); }
        else {
          var msg = ['الاسم: ' + name, 'الجوال: ' + phone, 'المدينة: ' + city, 'العنوان: ' + (street || city)]
            .concat(items.map(function (x, k) { return (k ? '' : 'الطلب: ') + x.name + (x.opts ? ' (' + x.opts + ')' : '') + ' ×' + x.qty; }))
            .concat(['تم التحويل', courier || 'ارامكس']).join('\n');
          out.push({ no: no, msg: msg });
        }
        document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
        await sleep(1000);
      }
    } catch (e) { out.push({ no: '', why: String(e) }); }
    finally { keepT0 = false; SLOW = 1; }
    Pilot.readEnd(JSON.stringify(out), '');
  }

  async function findRecent(phone, name) {
    var found = '';
    try {
      var sb = await until(function () { var s0 = document.querySelector('#resource-search'); var i = inner(s0); return i && vis(i) ? i : null; }, 10000, 'خانة البحث في الطلبات');
      if (sb) {
        var keys = [String(phone || '').replace(/\D/g, '').slice(-8), clean(name || '')].filter(function (x) { return x && x.length >= 4; });
        for (var k = 0; k < keys.length && !found; k++) {
          sb.focus(); typeInto(sb, keys[k]);
          sb.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', keyCode: 13, bubbles: true, composed: true }));
          sb.dispatchEvent(new KeyboardEvent('keyup', { key: 'Enter', keyCode: 13, bubbles: true, composed: true }));
          L('يدوّر هل انشأ من قبل: «' + keys[k] + '»');
          await sleep(4000);
          var rows = [].slice.call(document.querySelectorAll('li')).map(function (e) { return clean(e.innerText); })
            .filter(function (t) { return /#\d{6,}/.test(t) && /منذ\s*(\d+\s*)?(ثوان|ثانية|دقيق|دقائق|ساعة واحدة|ساعتين)/.test(t) && !/مسودة/.test(t); });
          if (k == 1) rows = rows.filter(function (t) { return t.indexOf(clean(name)) >= 0; });
          if (rows.length) found = rows[0].match(/#(\d{6,})/)[1];
        }
        typeInto(sb, '');
      }
    } catch (e) { L('⚠️ ' + e); }
    L(found ? '✅ لقيته منشأ: #' + found : '— ما لقيته، أنشئه');
    Pilot.recentFound(found);
  }

  // one small request to Salla: ms it took, -1 = no answer in 8 s
  async function netCheck() {
    var t = Date.now();
    try {
      var r = await Promise.race([
        fetch('/orders?ping=' + t, { method: 'HEAD', credentials: 'include', cache: 'no-store' }),
        new Promise(function (_, no) { setTimeout(function () { no('timeout'); }, 8000); })]);
      return r ? Date.now() - t : -1;
    } catch (e) { return -1; }
  }
  // 🚀 one press: new order → shipping → products → customer → payment → create → invoice → WhatsApp
  async function full(o) {
    keepT0 = true; T0 = Date.now();
    window.__abort = 0; window.__why = '';
    window.__amt = o.amount === '' || o.amount == null ? -1 : parseFloat(o.amount);
    window.__pay = o.cod ? 'cod' : o.paid === false ? 'unpaid' : 'paid';
    var marks = [], last = T0;
    var PCT = { 'طلب جديد': 10, 'العنوان': 25, 'المنتجات': 40, 'العميل': 55, 'الدفع': 70, 'إنشاء': 80, 'البوليصة': 90, 'البوليصة ⛔': 90 };
    var NEXT = { 'طلب جديد': 'العنوان', 'العنوان': 'المنتجات', 'المنتجات': 'العميل', 'العميل': 'الدفع', 'الدفع': 'إنشاء الطلب', 'إنشاء': o.label ? 'البوليصة' : 'الفاتورة', 'البوليصة': 'الفاتورة', 'البوليصة ⛔': 'الفاتورة' };
    function mark(n) {
      try { Pilot.progress(PCT[n] || 0, NEXT[n] || ''); } catch (e) {}
      var now = Date.now(), took = (now - last) / 1000;
      marks.push(n + ' ' + took.toFixed(1)); last = now;
      // «طلب جديد» is slow by the product search / an old draft, not the net
      if (n != 'طلب جديد' && took > 20 * SLOW && SLOW < 3) { SLOW = Math.min(3, SLOW + 0.5); L('🐢 «' + n + '» أخذت ' + took.toFixed(0) + ' ث — الانتظار صار ×' + SLOW); }
    }
    function stop(n) { if (window.__why) n = window.__why; L('⛔ وقف عند «' + n + '» — ما انعمل الطلب'); Pilot.stopped(n); return false; }
    try {
      try { Pilot.progress(1, 'طلب جديد'); } catch (e) {}
      var lines = o.lines || [];
      if (!lines.length) { L('⛔ ما فيه منتجات'); return false; }
      var amt = o.amount === '' || o.amount == null ? -1 : parseFloat(o.amount);
      var units = lines.reduce(function (u, l) { return u + Math.max(1, parseInt(l.qty) || 1); }, 0);
      L('🚀 ' + lines.map(function (l) { return l.name + ' ×' + l.qty + (l.price ? ' بـ' + l.price : ''); }).join(' + ') + (amt >= 0 ? ' — المبلغ ' + amt : '') + ' — ' + (o.intl ? '+' + o.dial + ' ' + o.phone + ' — 🌍 ' + o.country + ' (' + (o.courier || '؟') + ')' : o.phone + ' — ' + (o.code ? o.code + ' — ' + (o.courier || 'سمسا') : 'لا يتطلب شحن')));
      var net = await netCheck();
      if (net < 0) { L('⛔ النت مقطوع (سلة ما ردّت) — ما بدأت'); return stop('النت مقطوع'); }
      SLOW = net < 500 ? 1 : net < 2000 ? 1.5 : 2.5;
      L('🌐 النت ' + (SLOW == 1 ? 'سريع' : SLOW == 1.5 ? 'متوسط' : 'بطيء') + ' (' + net + ' ms) — الانتظار ×' + SLOW);
      // the old dashboard has none of what this works with: stop before touching anything
      var page = await until(function () {
        if (document.querySelector('#add-new')) return 'new';
        // the old dashboard: its own «طلب جديد» (#add-btn), and Salla's «انتقل إلى اللوحة الجديدة»
        if (document.querySelector('#add-btn') && document.querySelector('#legacy_redirect_modal, #legacy_redirect_modal_cta')) return 'old';
        return null;
      }, 6000, null);
      if (page == 'old') {
        var tried = 0;
        try { tried = +sessionStorage.getItem('__toNew') || 0; } catch (e) {}
        if (Date.now() - tried < 120000) {
          L('⛔ سلة فتحت اللوحة القديمة، وما قدرت أنقلها للجديدة — بدّلها من صفحة سلة');
          return stop('اللوحة القديمة');
        }
        try { sessionStorage.setItem('__toNew', '' + Date.now()); } catch (e) {}
        var cta = document.querySelector('#legacy_redirect_modal_cta');
        var href = cta && cta.getAttribute('href');
        L('🔀 سلة فتحت اللوحة القديمة — أنقلها للجديدة' + (href ? ' (' + href + ')' : ''));
        if (href && href.charAt(0) != '#' && href.indexOf('javascript') != 0) {
          try { await fetch(href, { credentials: 'include', redirect: 'follow' }); } catch (e) {}
        } else if (cta) {
          try { cta.click(); } catch (e) {}
          await sleep(2500);
        }
        return stop('صفحة الطلبات'); // the app opens the orders page again and starts over
      }
      if (!page) {
        L('⛔ صفحة الطلبات ما حمّلت (ما فيه زر «طلب جديد») — ' + location.pathname);
        return stop('صفحة الطلبات');
      }
      window.__ren = {}; window.__opt = {};
      if (!(await test(lines[0].name))) return stop('طلب جديد'); mark('طلب جديد');
      lines.forEach(function (l) { var r = window.__ren[clean(l.name)]; if (r) l.name = r; });
      await settle();
      if (o.intl) { if (!(await intlAddress(o))) return stop('العنوان الدولي'); }
      else if (!(await address(o.code ? 'ksa' : 'none', o.code, o.ship || '', amt, units, o.courier || ''))) return stop(window.__why || 'العنوان');
      mark('العنوان');
      await settle();
      if (!(await setLines(lines, amt, window.__ship || 0))) return stop('المنتجات'); mark('المنتجات');
      await settle();
      if (!(await customer(o.phone, o.name, o.intl ? o.dial : ''))) return stop('العميل'); mark('العميل');
      await settle();
      window.__cod = !!o.cod;
      // the amount he wrote is what the customer pays: check the order's total before payment (cash on delivery checks after, with its fee)
      if (!o.cod && amt >= 0 && amt - (window.__ship || 0) >= units) {
        await settle();
        if (!(await fixTotal(lines, amt))) return stop('تعديل السعر للإجمالي');
        await settle();
      }
      if (o.cod) { if (!(await paymentCod())) return stop('الدفع (عند الاستلام)'); await settle(); if (!(await fixTotal(lines, amt))) return stop('تعديل السعر للإجمالي'); }
      else if (o.paid === false) { if (!(await paymentUnpaid(o.methods))) return stop('الدفع'); }
      else if (!(await payment(o.receipt))) return stop('الدفع');
      mark('الدفع');
      await sleep(800);
      await settle();
      var payOk = await until(function () {
        var pp = [].slice.call(document.querySelectorAll('s-panel')).filter(function (x) { var h = x.querySelector('s-panel-head'); return h && clean(h.innerText) == 'الدفع' && vis(x); })[0];
        var pt = pp ? clean(pp.innerText) + ' ' + all(pp).map(function (e) { return e.children && e.children.length == 0 ? clean(e.textContent) : ''; }).join(' ') : '';
        if (o.cod) return pt.indexOf('عند الاستلام') >= 0 ? 1 : null;
        if (o.paid === false) return pt && pt.indexOf('لم يتم اختيار طريقة دفع') < 0 ? 1 : null;
        return pt.indexOf('الطلب مدفوع') >= 0 || hasText('الطلب مدفوع') ? 1 : null;
      }, 6000, null);
      if (!payOk) { L('⛔ الدفع ما بان محفوظ في المسودة (' + (o.cod ? 'عند الاستلام' : o.paid === false ? 'غير مدفوع' : '«الطلب مدفوع» ما ظهر') + ') — ما أنشأت الطلب'); return stop('تأكيد الدفع'); }
      if (!(await create())) return stop('إنشاء الطلب'); mark('إنشاء');
      if (o.label) { await settle(); var lb = await waybill(orderNo()); mark(lb ? 'البوليصة' : 'البوليصة ⛔'); }
      L('🏁 ' + marks.join(' | ') + ' — المجموع ' + ((Date.now() - T0) / 1000).toFixed(1) + ' ثانية (والفاتورة والواتساب بعدها)');
      return true;
    } catch (e) { L('⛔ ' + e); Pilot.stopped(String(e)); return false; }
    finally { keepT0 = false; SLOW = 1; }
  }

  // ------------------------------------------------------------------ 📋 المتابعة (follow-ups)
  // The orders list filtered by a status (بإنتظار الدفع / جاري التوصيل / بإنتظار المراجعة), read row by row;
  // then, one order at a time: its customer, payment link or tracking number → the app sends the WhatsApp message.
  function statusBtn(w) {
    return all().filter(function (e) {
      if (!clickable(e) || !vis(e)) return false;
      var root = e.getRootNode && e.getRootNode();
      if (root && root.host && String(root.host.tagName).toLowerCase() == 's-button') return false;
      var l = digits(label(e));
      return l.indexOf(w) == 0 && /\d+$/.test(l);
    })[0] || null;
  }
  function orderRows() {
    return [].slice.call(document.querySelectorAll('li')).filter(function (e) { return vis(e) && /#\s*\d{6,}/.test(digits(clean(e.innerText))); });
  }
  function parseRow(li) {
    var t = digits(clean(li.innerText));
    var m = t.match(/#\s*(\d{6,})/); if (!m) return null;
    var ago = clean((t.match(/منذ[^#]*?(?=\s*-\s*#|#)/) || [''])[0]);
    var after = clean(t.slice(t.indexOf(m[0]) + m[0].length));
    var am = after.match(/([0-9][0-9,]*\.[0-9]{2})/);
    var cut = am ? after.indexOf(am[0]) : after.search(/\s(عند الاستلام|توصيل|استلام من الفرع|لا يتطلب شحن)/);
    var name = clean(cut >= 0 ? after.slice(0, cut) : after.split(' ').slice(0, 3).join(' ')).replace(/-{2,}/g, '').trim();
    return { no: m[1], name: name, amount: am ? am[1].replace(/,/g, '') : '', cod: after.indexOf('عند الاستلام') >= 0, ago: ago, lbl: t.indexOf('طباعة بوليصة الشحن') >= 0 ? 1 : t.indexOf('إصدار البوليصة') >= 0 ? 0 : -1 };
  }
  // «منذ 3 أيام» / «منذ 12 ساعات» / «منذ يومين» / «أمس» / «منذ 3 أعوام» → days; -1 when not understood
  function ageDays(ago) {
    var t = digits(clean(ago || ''));
    if (!t) return -1;
    if (t.indexOf('أمس') >= 0 || t.indexOf('امس') >= 0) return 1;
    var m = t.match(/(\d+)/), n = m ? parseInt(m[1], 10) : 1;
    if (!m && /(يومين|ساعتين|أسبوعين|اسبوعين|شهرين|دقيقتين|سنتين|عامين)/.test(t)) n = 2;
    if (/دقيق|دقائق|ثاني|الآن|الان/.test(t)) return n / 1440;
    if (/ساع/.test(t)) return n / 24;
    if (/أسبوع|اسبوع|أسابيع|اسابيع/.test(t)) return n * 7;
    if (/شهر|أشهر|اشهر|شهور/.test(t)) return n * 30;
    if (/سنة|سنه|سنوات|سنين|سنتين|عام|أعوام|اعوام/.test(t)) return n * 365;
    if (/يوم|أيام|ايام/.test(t)) return n;
    return -1;
  }
  // the full date Salla writes above the orders («الإثنين 30 نوفمبر 2026») — the last one before this row; -1 when none
  var MONTHS = { 'يناير': 0, 'فبراير': 1, 'مارس': 2, 'أبريل': 3, 'ابريل': 3, 'مايو': 4, 'يونيو': 5, 'يوليو': 6, 'أغسطس': 7, 'اغسطس': 7, 'سبتمبر': 8, 'أكتوبر': 9, 'اكتوبر': 9, 'نوفمبر': 10, 'ديسمبر': 11 };
  var DATE_RE = /(\d{1,2})\s+(يناير|فبراير|مارس|أبريل|ابريل|مايو|يونيو|يوليو|أغسطس|اغسطس|سبتمبر|أكتوبر|اكتوبر|نوفمبر|ديسمبر)\s+(\d{4})/;
  function dateMarks() {
    return all().filter(function (e) {
      if (!e.childNodes || !vis(e) || e.closest && e.closest('li')) return false;
      var own = ''; for (var c = e.firstChild; c; c = c.nextSibling) if (c.nodeType == 3) own += c.nodeValue;
      return DATE_RE.test(digits(clean(own)));
    });
  }
  function dateAge(li, marks) {
    var last = null;
    marks.forEach(function (m) { if (m.compareDocumentPosition(li) & Node.DOCUMENT_POSITION_FOLLOWING) last = m; });
    if (!last) return -1;
    var own = ''; for (var c = last.firstChild; c; c = c.nextSibling) if (c.nodeType == 3) own += c.nodeValue;
    var d = digits(clean(own)).match(DATE_RE);
    if (!d) return -1;
    var when = new Date(parseInt(d[3], 10), MONTHS[d[2]], parseInt(d[1], 10));
    return Math.max(0, (Date.now() - when.getTime()) / 86400000);
  }
  // a row's age: the older of its date and its «منذ …» (the date is written once above a group, so it can be newer than the row);
  // neither understood → treated as old
  function rowAge(li, r, marks) {
    var a = ageDays(r.ago), d = dateAge(li, marks);
    if (a < 0 && d < 0) return Infinity;
    return Math.max(a, d);
  }
  async function followList(kind, status, days) {
    days = days || 0;
    T0 = Date.now(); window.__abort = 0;
    try {
      var any = await until(function () { return statusBtn('كل الطلبات') || statusBtn(status); }, 20000, 'فلاتر الطلبات');
      if (!any) { Pilot.followList(kind, '', 'صفحة الطلبات ما حمّلت (ما لقيت فلاتر الحالات)'); return; }
      await sleep(800);
      var b = statusBtn(status);
      if (!b) { Pilot.followList(kind, JSON.stringify({ count: 0, rows: [] }), ''); return; }
      var count = parseInt((digits(label(b)).match(/(\d+)$/) || [0, '0'])[1], 10) || 0;
      await press(b, status + ' (' + count + ')');
      // «افتحها في سلة»: the list pressed and left on screen for him
      if (kind == 'reviewOpen') { Pilot.followList(kind, JSON.stringify({ count: count, rows: [] }), ''); return; }
      await sleep(2500);
      if (count > 0) await until(function () { return orderRows().length ? 1 : null; }, 15000, 'قائمة «' + status + '»');
      await sleep(1000);
      // newest first: reading stops at the first orders older than «days» (0 = all)
      var seen = {}, out = [], old = 0, want = Math.min(count || 300, 300);
      for (var k = 0; k < 30 && old < 2; k++) {
        var marks = dateMarks();
        orderRows().forEach(function (li) {
          var r = parseRow(li);
          if (!r || seen[r.no]) return;
          seen[r.no] = 1;
          var age = rowAge(li, r, marks);
          r.age = age === Infinity ? -1 : Math.round(age * 10) / 10;
          if (days > 0 && age > days) { old++; L('📅 #' + r.no + ' «' + r.ago + '» أقدم من ' + days + ' يوم' + (age === Infinity ? ' (ما فهمت عمره)' : '')); return; }
          out.push(r);
        });
        if (out.length >= want || old >= 2) break;
        window.scrollTo(0, document.body.scrollHeight);
        [].slice.call(document.querySelectorAll('ul,ol')).forEach(function (u) { try { u.scrollTop = u.scrollHeight; } catch (e) {} });
        await sleep(1800);
      }
      L('📋 ' + status + ': ' + out.length + ' من ' + count + (days > 0 ? ' (آخر ' + days + ' يوم)' : ''));
      Pilot.followList(kind, JSON.stringify({ count: count, rows: out }), '');
    } catch (e) { Pilot.followList(kind, '', String(e)); }
  }
  function closeOrderQuick() { for (var k = 0; k < 2; k++) document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true })); }
  function courierOf(no) {
    var sp = shipPanel(no);
    var t = sp ? clean(sp.innerText) : '';
    var names = ['سمسا', 'أرامكس', 'ارامكس', 'DHL', 'سبل', 'ناقل', 'ريدبوكس', 'J&T', 'جي اند تي', 'عناية', 'زاجل', 'ساعي', 'فاست لو', 'Aramex', 'SMSA'];
    for (var i = 0; i < names.length; i++) if (t.indexOf(names[i]) >= 0) return names[i];
    return '';
  }
  /** One order opened: its customer and (pay) the remaining amount + payment link, or (track) its tracking number. */
  async function followOne(kind, no) {
    if (!(await openOrder(no))) return 'ما انفتح';
    var view = orderView(no) || document.body;
    var t = digits(clean(view.innerText));
    var info = orderInfo();
    if (!info.phone) { var pm = t.match(/\+\d{10,14}/); if (pm) info.phone = pm[0]; }
    info.no = no;
    if (!info.phone) return 'ما لقيت جوال العميل';
    if (kind == 'pay') {
      if (t.indexOf('الطلب مدفوع') >= 0) return 'صار مدفوع';
      var left = t.match(/متبقي على العميل\s*:?\s*([0-9][0-9.,]*)/);
      if (left) info.total = left[1].replace(/,/g, '');
      info.link = await payLink(no);
      if (!info.link) return 'ما قدرت آخذ رابط الدفع — ما أرسلت له شي';
    } else if (kind == 'track') {
      var tm = t.match(/رقم التتبع\s*([A-Za-z0-9-]{6,})/) || t.match(/بوليصة الشحن\s*([A-Za-z0-9-]{8,})/);
      info.track = tm ? tm[1] : '';
      info.courier = courierOf(no);
      if (!info.track) return 'ما فيه رقم تتبع';
    }
    return info;
  }
  async function followBatch(kind, nos) {
    keepT0 = true; T0 = Date.now(); window.__abort = 0;
    var ok = 0, bad = [], infos = [];
    try {
      await until(function () { return statusBtn('كل الطلبات') || document.querySelector('#resource-search'); }, 20000, 'صفحة الطلبات');
      for (var i = 0; i < nos.length; i++) {
        var no = nos[i];
        try { Pilot.progress(Math.max(1, Math.round(i * 80 / nos.length)), '#' + no + ' (' + (i + 1) + '/' + nos.length + ')'); } catch (e) {}
        L('📋 ' + (i + 1) + '/' + nos.length + ' — #' + no);
        var r = await followOne(kind, no);
        if (typeof r == 'string') { bad.push('#' + no + ': ' + r); L('⛔ #' + no + ': ' + r); }
        else infos.push(r);
        closeOrderQuick();
        await sleep(2000);
      }
      // a customer with several orders gets one message (payment: every order's number, total and link)
      var groups = [], byPhone = {};
      infos.forEach(function (x) {
        var k = digitsOnly(x.phone);
        if ((kind == 'pay' || kind == 'review') && byPhone[k]) byPhone[k].push(x);
        else { byPhone[k] = [x]; groups.push(byPhone[k]); }
      });
      for (var g = 0; g < groups.length; g++) {
        var os = groups[g], first = os[0];
        var m = { name: first.name, phone: first.phone, no: first.no, nos: os.map(function (o) { return o.no; }) };
        if (kind == 'pay') {
          var sum = 0, sumOk = true;
          os.forEach(function (o) { var v = parseFloat(String(o.total || '').replace(/,/g, '')); if (isNaN(v)) sumOk = false; else sum += v; });
          m.no = m.nos.join('، #');
          m.total = sumOk ? String(Math.round(sum * 100) / 100) : '';
          m.link = os.map(function (o) { return (os.length > 1 ? '#' + o.no + ': ' : '') + o.link; }).join('\n');
        } else if (kind == 'review') { m.no = m.nos.join('، #'); m.total = first.total; }
        else { m.track = first.track; m.courier = first.courier; m.total = first.total; }
        window.__fDone = 0; window.__fWhy = '';
        try { Pilot.progress(80 + Math.round(g * 20 / groups.length), 'الإرسال ' + (g + 1) + '/' + groups.length); } catch (e) {}
        Pilot.followSend(kind, JSON.stringify(m));
        var d = await until(function () { return window.__fDone || null; }, 150000, null);
        if (d == 1) ok += os.length; else bad.push('#' + m.nos.join('، #') + ': ' + (window.__fWhy || 'الإرسال ما كمل'));
        if (d == 3) {
          // 🔢 today's limit reached: the rest waits for tomorrow
          for (var g2 = g + 1; g2 < groups.length; g2++) bad.push('#' + groups[g2].map(function (o) { return o.no; }).join('، #') + ': وصلت حد اليوم — بكرة');
          break;
        }
        await sleep(2000);
        // ⏳ a random 20–40 s between two messages, so WhatsApp doesn't see a burst of the same text
        if (d == 1 && g < groups.length - 1) {
          var wait = 20 + Math.floor(Math.random() * 21);
          L('⏳ ينتظر ' + wait + ' ث قبل العميل الجاي');
          for (var w = wait; w > 0 && !window.__abort; w--) {
            try { Pilot.progress(80 + Math.round((g + 1) * 20 / groups.length), '⏳ ينتظر ' + w + ' ث — الجاي ' + (g + 2) + '/' + groups.length); } catch (e) {}
            await sleep(1000);
          }
          if (window.__abort) break;
        }
      }
    } catch (e) { bad.push(String(e)); }
    finally { keepT0 = false; }
    L('📋 خلص: ✅ ' + ok + (bad.length ? ' — ⛔ ' + bad.length : ''));
    Pilot.followEnd(kind, ok, bad.join('\n'));
  }
  // abandoned carts: each row has «أُنشئت منذ …» and «حالة السلة»
  function cartRows() {
    var rows = [];
    all().forEach(function (e) {
      if (!e.children || e.children.length || !vis(e)) return;
      if (clean(e.textContent).indexOf('أُنشئت منذ') < 0 && clean(e.textContent).indexOf('أنشئت منذ') < 0) return;
      var r = e;
      for (var k = 0; k < 8 && r.parentElement; k++) { r = r.parentElement; if (clean(r.innerText).indexOf('حالة السلة') >= 0) break; }
      if (rows.indexOf(r) < 0 && clean(r.innerText).indexOf('حالة السلة') >= 0) rows.push(r);
    });
    return rows;
  }
  function parseCart(r, i) {
    var t = digits(clean(r.innerText));
    var am = t.match(/([0-9][0-9,]*\.[0-9]{2})/);
    var ag = t.match(/أ?ُ?نشئت منذ\s*(\d+)\s*(\S+)/);
    var a = ag ? t.indexOf(ag[0]) + ag[0].length : 0, b = t.indexOf('حالة السلة');
    var name = clean(b > a ? t.slice(a, b) : '');
    var rest = clean(b >= 0 ? t.slice(b + 'حالة السلة'.length) : '');
    var tid = r.querySelector('[data-testid^="checkout-stage-toggle-"]');
    return { i: i, id: tid ? tid.getAttribute('data-testid').replace('checkout-stage-toggle-', '') : '', name: name, amount: am ? am[1].replace(/,/g, '') : '',
             ago: ag ? ag[1] + ' ' + ag[2] : '', status: rest };
  }
  async function carts() {
    T0 = Date.now(); window.__abort = 0;
    try {
      if (!(await until(function () { return cartRows().length || hasText('لا توجد') ? 1 : null; }, 20000, 'السلات المتروكة'))) { Pilot.cartList('', 'صفحة السلات ما حمّلت'); return; }
      await sleep(1200);
      var out = cartRows().map(parseCart);
      L('🛒 ' + out.length + ' سلة');
      Pilot.cartList(JSON.stringify(out), '');
    } catch (e) { Pilot.cartList('', String(e)); }
  }
  // one cart: its customer's name pressed — the customer's card shows their phone
  async function cartPhone(i, name) {
    T0 = Date.now(); window.__abort = 0;
    try {
      await until(function () { return cartRows().length ? 1 : null; }, 20000, 'السلات المتروكة');
      await sleep(1000);
      var rows = cartRows().map(parseCart), r = rows.filter(function (x) { return x.name == name; })[0] || rows[i];
      var row = r ? cartRows()[rows.indexOf(r)] : null;
      if (!row) { Pilot.cartPhone(name, '', 'ما لقيت السلة'); return; }
      var before = digits(clean(document.body.innerText));
      var nb = [].slice.call(row.querySelectorAll('*')).filter(function (e) { return vis(e) && clean(e.innerText) == r.name && (e.getAttribute('role') == 'button' || clickable(e)); })[0]
            || [].slice.call(row.querySelectorAll('*')).filter(function (e) { return vis(e) && e.children.length == 0 && clean(e.textContent) == r.name; })[0];
      var phone = '';
      if (nb) {
        await press(nb, 'العميل ' + r.name);
        phone = await until(function () {
          var t = digits(clean(document.body.innerText));
          var m = t.match(/(\+?966\s?5\d{8}|\b05\d{8}\b|\+\d{10,14})/g) || [];
          var old = before.match(/(\+?966\s?5\d{8}|\b05\d{8}\b|\+\d{10,14})/g) || [];
          var fresh = m.filter(function (x) { return old.indexOf(x) < 0; });
          return fresh[0] || null;
        }, 8000, null) || '';
      }
      L(phone ? '🛒 جوال ' + r.name + ': ' + phone : '🛒 ما بان جوال ' + r.name);
      Pilot.cartPhone(r.name, phone.replace(/\s/g, ''), phone ? '' : 'ما بان الجوال');
    } catch (e) { Pilot.cartPhone(name, '', String(e)); }
  }

  var busy = false;
  function once(f) {
    return async function () {
      if (window.__spBusy) { Pilot.log('⏳ فيه تجربة شغالة — انتظرها تخلص'); return; }
      window.__spBusy = true;
      try { await f.apply(null, arguments); } finally { window.__spBusy = false; }
    };
  }

  // ------------------------------------------------------------------ 🧠 learned steps + 📦 products
  // what the app learned (window.__learn, set by the app before each call): a CSS selector per step
  function learned(step) { try { return (window.__learn || {})[step] || ''; } catch (e) { return ''; } }
  function pick(sel, root) { if (!sel) return []; return all(root).filter(function (e) { try { return e.matches && e.matches(sel) && vis(e); } catch (x) { return false; } }); }
  function sigOf(e) {
    var t = String(e.tagName || '').toLowerCase();
    var cls = String(typeof e.className == 'string' ? e.className : '').split(/\s+/).filter(function (c) { return c && !/\d{3,}|^(active|selected|hover|open|show)$/.test(c); }).slice(0, 2);
    return t + cls.map(function (c) { return '.' + (window.CSS && CSS.escape ? CSS.escape(c) : c); }).join('');
  }
  var DANGER = /حذف|إلغاء|الغاء|إصدار|دفع|تأكيد|delete|cancel|remove|pay/i;
  // the clickable things inside a box, short, for Claude to choose from
  function outlineClicks(root) {
    var out = [];
    all(root).filter(function (e) { return (clickable(e) || typeof e.onclick == 'function') && vis(e); }).slice(0, 60).forEach(function (e, i) {
      var al = (e.getAttribute && (e.getAttribute('aria-label') || e.getAttribute('title'))) || '';
      var sel = al ? String(e.tagName).toLowerCase() + '[' + (e.getAttribute('aria-label') ? 'aria-label' : 'title') + '="' + al.replace(/"/g, '') + '"]' : sigOf(e);
      sel += '|' + pick(sel.split('|')[0], root).indexOf(e); // which one of those that match
      var r = rect(e);
      out.push({ i: i, sel: sel, text: clean(e.innerText).slice(0, 30), label: al.slice(0, 30), html: String(e.innerHTML || '').replace(/\s+/g, ' ').slice(0, 80), x: Math.round(r.left), y: Math.round(r.top), w: Math.round(r.width) });
    });
    return out;
  }
  function outlineDialog() { var d = orderDialog(); return JSON.stringify(d ? outlineClicks(d) : []); }
  // a learned/proposed close control: never one whose words are dangerous; true = the order page closed
  async function tryClose(sel) {
    var d = orderDialog(); if (!d) return 'closed';
    var sp = String(sel).split('|'), m = pick(sp[0], d), k = +(sp[1] || 0);
    var x = m[k >= 0 && k < m.length ? k : 0];
    // only a quiet control (no words, or «إغلاق» / ✕) — never one that does something
    if (!x || DANGER.test(clean(x.innerText) + ' ' + (x.getAttribute('aria-label') || '') + ' ' + (x.getAttribute('title') || ''))) return 'none';
    if (clean(x.innerText) && !/^(إغلاق|اغلاق|close|×|✕|x)$/i.test(clean(x.innerText))) return 'none';
    x.click();
    return (await until(function () { return orderDialog() ? null : 1; }, 3000, null)) ? 'closed' : 'open';
  }
  async function tryCloseRun(sel) { var r = await tryClose(sel); try { Pilot.healDone('close', sel, r); } catch (e) {} }

  // ------------------------------------------------------------------ 📦 Salla's products page (the new one), read whole and deleted from (17.75)
  // one product = li.item-entry[data-id]: name and price are s-input values, the stock a button's words, its menu the «⋯» button
  function prodKind() {
    if (document.querySelector('li.item-entry[data-id]') || document.querySelector('#resource-search')) return 'new';
    if (document.querySelector('div.product-box, #products_div, a.products-migration-banner__cta')) return 'legacy';
    return null;
  }
  function prodRows() { return Array.prototype.slice.call(document.querySelectorAll('li.item-entry[data-id]')); }
  function prodRow(id) { return document.querySelector('li.item-entry[data-id="' + String(id).replace(/[^\w-]/g, '') + '"]'); }
  // an s-input's words: its inner field's, else its own value
  function sVal(h) {
    if (!h) return '';
    var inner = h.shadowRoot && h.shadowRoot.querySelector('input,textarea');
    if (inner && typeof inner.value == 'string' && inner.value !== '') return clean(inner.value);
    if (typeof h.value == 'string' && h.value !== '') return clean(h.value);
    return clean(h.getAttribute('value') || '');
  }
  function prodOf(li) {
    var ins = Array.prototype.slice.call(li.querySelectorAll('s-input'));
    var priceEl = ins.filter(function (h) { return h.getAttribute('type') == 'number' || /price|السعر/i.test(h.getAttribute('placeholder') || ''); })[0] || null;
    var nameEl = ins.filter(function (h) { return h !== priceEl; })[0] || null;
    var qb = Array.prototype.slice.call(li.querySelectorAll('s-button')).filter(function (b) { return b.querySelector('i.hgi-package'); })[0];
    var ty = li.querySelector('b');
    var hid = li.querySelector('[data-testid="product-visibility-icon"]');
    var q = qb ? clean(qb.innerText) : '', s = [];
    if (/^0+$/.test(digits(q))) s.push('خلصان');
    if (hid) { var al = clean(hid.getAttribute('aria-label') || ''); if (/مخفي/.test(al)) s.push(al.replace(/^مخفي من قنوات العرض التالية:\s*/, 'مخفي من ')); }
    return { id: String(li.getAttribute('data-id') || ''), n: sVal(nameEl), p: sVal(priceEl), q: q, t: ty ? clean(ty.innerText) : '', s: s.join('، ') };
  }
  // the list's own requests, watched while a products job runs: is a page of it on its way, and Salla's total when an answer carries one
  function prodHook() {
    if (window.__pNet) return window.__pNet;
    var st = window.__pNet = { busy: 0, last: 0, total: null, urls: [] };
    function isList(u) { return /\/products(\?|$)/.test(String(u || '')); }
    function note(u) { var s = String(u || '').replace(/^https?:\/\//, '').replace(/\?.*$/, '').slice(0, 90); if (st.urls.length < 5 && st.urls.indexOf(s) < 0) st.urls.push(s); }
    function totalIn(o) {
      try {
        if (!o || typeof o != 'object' || !Array.isArray(o.data)) return null;
        var c = [o.pagination, o.meta && o.meta.pagination, o.meta];
        for (var i = 0; i < c.length; i++) if (c[i] && typeof c[i] == 'object' && typeof c[i].total == 'number') return c[i].total;
        if (typeof o.total == 'number') return o.total;
      } catch (e) {}
      return null;
    }
    function done(u, json) { st.busy = Math.max(0, st.busy - 1); st.last = Date.now(); if (json) { var t = totalIn(json); if (t != null) st.total = t; } }
    try {
      var of = window.fetch;
      if (of) window.fetch = function (input) {
        var u = typeof input == 'string' ? input : (input && input.url) || '';
        var mine = isList(u);
        if (mine) { st.busy++; st.last = Date.now(); note(u); }
        var p = of.apply(this, arguments);
        if (mine) p.then(function (r) { try { r.clone().json().then(function (o) { done(u, o); }, function () { done(u, null); }); } catch (e) { done(u, null); } }, function () { done(u, null); });
        return p;
      };
    } catch (e) {}
    try {
      var xo = XMLHttpRequest.prototype.open, xs = XMLHttpRequest.prototype.send;
      XMLHttpRequest.prototype.open = function (m, u) { try { this.__pu = u; } catch (e) {} return xo.apply(this, arguments); };
      XMLHttpRequest.prototype.send = function () {
        var x = this, u = x.__pu;
        if (isList(u)) {
          st.busy++; st.last = Date.now(); note(u);
          try { x.addEventListener('loadend', function () {
            var o = null;
            try { o = x.responseType == 'json' ? x.response : (x.responseType == '' || x.responseType == 'text') ? JSON.parse(x.responseText) : null; } catch (e) {}
            done(u, o);
          }); } catch (e) { done(u, null); }
        }
        return xs.apply(this, arguments);
      };
    } catch (e) {}
    return st;
  }
  // the list loads as it scrolls: down until nothing more comes (or stop() says enough). true = stop() got what it wanted
  async function prodLoadAll(limit, stop, tell) {
    var st = prodHook(), n = -1, still = 0;
    for (var r = 0; r < 800; r++) {
      if (stop && stop()) return true;
      var rows = prodRows(), cur = rows.length;
      if (cur >= limit) break;
      if (cur != n) { still = 0; n = cur; if (tell) tell(cur); } else still++;
      if (still >= 4 && !st.busy) break;     // four tries, nothing new, nothing on its way
      if (still >= 12) break;
      var last = rows[cur - 1];
      if (last) { try { last.scrollIntoView({ block: 'end' }); } catch (e) {} }
      window.scrollTo(0, document.documentElement.scrollHeight);
      if (still == 2) xScrollers().forEach(function (s) { s.scrollTop = s.scrollHeight; });
      await sleep((still ? 1300 : 800) * SLOW);
      var t0 = Date.now();
      while (st.busy && Date.now() - t0 < 20000) await sleep(250);          // a page of the list on its way
      if (st.last && Date.now() - st.last < 500) await sleep(600);           // just landed: let it draw
    }
    return stop ? !!stop() : true;
  }
  async function readProducts(limit) {
    keepT0 = true; T0 = Date.now(); window.__abort = 0;
    limit = +limit || 5000;
    var out = { rows: [], err: '', total: null, complete: false, kind: '', urls: [] };
    try {
      var net = await netCheck();
      if (net < 0) { out.err = 'النت مقطوع'; return; }
      SLOW = net < 500 ? 1 : net < 2000 ? 1.5 : 2.5;
      var kind = await until(prodKind, 25000, null);
      out.kind = kind || '';
      if (kind == 'legacy') return;                 // the app opens the new page and asks again
      if (!kind) { out.err = 'ما لقيت صفحة المنتجات'; return; }
      var st = prodHook();
      // the first rows (an empty store has none)
      await until(function () { return prodRows().length ? 1 : null; }, 12000, null);
      await prodLoadAll(limit, null, function (c) { try { Pilot.progress(Math.min(92, 8 + Math.round(c / 3)), 'المنتجات ' + c); } catch (e) {} });
      var seen = {};
      prodRows().forEach(function (li) { var p = prodOf(li); if (!p.id || seen[p.id]) return; seen[p.id] = 1; out.rows.push(p); });
      out.total = typeof st.total == 'number' ? st.total : null;
      out.urls = st.urls;
      if (out.rows.length >= limit) out.err = 'المنتجات أكثر من ' + limit + ' — ما قريتها كلها';
      else if (out.total != null && out.total != out.rows.length) out.err = 'قريت ' + out.rows.length + ' وسلة تقول ' + out.total;
      else out.complete = true;
      L('📦 قريت ' + out.rows.length + ' منتج' + (out.total != null ? ' — سلة تقول ' + out.total : ' — لآخر القائمة'));
    } catch (e) { out.err = String(e); }
    finally { keepT0 = false; SLOW = 1; Pilot.productsEnd(JSON.stringify(out)); }
  }

  // --- 🗑 deleting products: each one by its own «⋯» → «حذف المنتج» → Salla's question, its name checked first
  function prodDlgs(base) {
    return all().filter(function (e) {
      var tg = String(e.tagName || '').toLowerCase(), role = (e.getAttribute && e.getAttribute('role')) || '';
      if (!(tg == 's-modal' || tg == 'dialog' || role == 'dialog' || role == 'alertdialog')) return false;
      if (e.getAttribute('data-state') == 'closed' || (base && base.has(e))) return false;
      return vis(e);
    });
  }
  function prodDlgDump(base) {
    return prodDlgs(base).map(function (d) {
      return '«' + clean(d.innerText).slice(0, 160) + '» أزرار: ' + all(d).filter(function (b) { return clickable(b) && vis(b) && label(b); }).map(label).filter(function (t, i, a) { return a.indexOf(t) == i; }).slice(0, 14).join(' | ');
    }).join(' ‖ ') || '(ما فيه نافذة مفتوحة)';
  }
  async function prodCloseAll(base) {
    for (var k = 0; k < 4; k++) {
      var open = prodDlgs(base);
      if (!open.length) return true;
      esc();
      await sleep(650);
      open = prodDlgs(base);
      if (!open.length) return true;
      var x = all(open[open.length - 1]).filter(function (e) { return e.tagName == 'I' && /hgi-cancel/.test(xClass(e)); })[0];   // its own ✕
      if (x) { try { x.click(); } catch (e) {} }
      await sleep(750);
    }
    return !prodDlgs(base).length;
  }
  var PROD_YES = /^(حذف|حذف المنتج|حذف نهائي|حذف نهائيا|حذف نهائياً|تأكيد|تأكيد الحذف|نعم|نعم، احذف|نعم احذف|نعم، حذف|موافق|احذف)$/;
  async function prodDeleteOne(t, base) {
    // 1) its row (the list loads as it scrolls: down until it shows)
    var li = prodRow(t.id);
    if (!li) { await prodLoadAll(1e9, function () { return prodRow(t.id); }, null); li = prodRow(t.id); }
    if (!li) return { r: 'bad', why: 'ما لقيته في القائمة' };
    var now = prodOf(li);
    if (!sameName(now.n, t.n)) return { r: 'bad', why: 'اسمه في سلة صار «' + now.n + '» — ما حذفته' };
    // 2) nothing open from before
    await prodCloseAll(base);
    if (prodDlgs(base).length) return { r: 'bad', why: 'فيه نافذة مفتوحة ما تسكّرت — ما حذفته' };
    // 3) «⋯» → إجراءات المنتج
    var ic = all(li).filter(function (e) { return e.tagName == 'I' && /hgi-more-horizontal/.test(xClass(e)); })[0];
    if (!ic) return { r: 'bad', why: 'ما لقيت زر «⋯» حق المنتج' };
    try { li.scrollIntoView({ block: 'center' }); } catch (e0) {}
    await sleep(300);
    var findDel = function () {
      var ds = prodDlgs(base).filter(function (d) { return clean(d.innerText).indexOf('إجراءات المنتج') >= 0; });
      if (ds.length != 1) return null;
      return all(ds[0]).filter(function (b) { return clickable(b) && label(b) == 'حذف المنتج' && String(b.tagName).toLowerCase() != 'button'; })[0]
        || all(ds[0]).filter(function (b) { return clickable(b) && label(b) == 'حذف المنتج'; })[0] || null;
    };
    ic.click();
    var del = await until(findDel, 6000, null);
    if (!del) { var host = xHost(ic, 's-button'); if (host) { tap(host); del = await until(findDel, 6000, null); } }
    if (!del) { var seen = prodDlgDump(base); await prodCloseAll(base); return { r: 'bad', why: 'ما طلعت «إجراءات المنتج» وفيها «حذف المنتج» — اللي طلع: ' + seen }; }
    if (del.disabled === true || (del.hasAttribute && del.hasAttribute('disabled') && del.getAttribute('disabled') != 'false')) { await prodCloseAll(base); return { r: 'bad', why: 'سلة ما تسمح بحذفه (الزر مقفل)' }; }
    await sleep(400);
    del.click();
    // 4) Salla's own question: its yes button — never one that wants something typed
    var findAsk = function () {
      var d = prodDlgs(base).filter(function (x) { var tx = clean(x.innerText); return /حذف/.test(tx) && tx.indexOf('إجراءات المنتج') < 0; }).pop();
      if (!d) return null;
      var yes = all(d).filter(function (b) { return clickable(b) && vis(b) && PROD_YES.test(label(b) || ''); }).pop();
      return yes ? { d: d, yes: yes } : null;
    };
    var ask = await until(function () { return findAsk() || (prodRow(t.id) ? null : 'gone'); }, 9000, null);
    if (ask == 'gone') { await prodCloseAll(base); return { r: 'ok', how: 'راح من القائمة بدون سؤال' }; }
    if (!ask) { var seen2 = prodDlgDump(base); await prodCloseAll(base); return { r: 'bad', why: 'ما لقيت زر تأكيد الحذف — ما حذفته. اللي طلع: ' + seen2 }; }
    var typing = all(ask.d).filter(function (e) { return (e.tagName == 'TEXTAREA' || (e.tagName == 'INPUT' && /^(text|search|)$/.test(e.type || ''))) && vis(e); });
    if (typing.length) { var q0 = clean(ask.d.innerText).slice(0, 120); await prodCloseAll(base); return { r: 'bad', why: 'سلة تطلب كتابة شي قبل الحذف («' + q0 + '») — ما حذفته' }; }
    L('سؤال سلة: «' + clean(ask.d.innerText).slice(0, 140) + '» ← «' + label(ask.yes) + '»');
    await sleep(350);
    ask.yes.click();
    // 5) done = its row leaves the list, or at least the question closes
    var askOpen = function () { return ask.d.isConnected && ask.d.getAttribute('data-state') != 'closed' && vis(ask.d); };
    var closedAt = 0;
    var end = await until(function () {
      if (!prodRow(t.id)) return 'gone';
      if (!askOpen()) { if (!closedAt) closedAt = Date.now(); if (Date.now() - closedAt > 3000) return 'closed'; }   // the question closed; the row may stay on screen
      return null;
    }, 15000, null);
    // what Salla said after (a toast / an alert)
    var said = all().filter(function (e) { var k = xClass(e) + ' ' + ((e.getAttribute && e.getAttribute('role')) || ''); return /toast|alert|notif|snack/i.test(k) && vis(e) && clean(e.innerText).length > 2 && clean(e.innerText).length < 200; }).map(function (e) { return clean(e.innerText); }).filter(function (x, i, a) { return a.indexOf(x) == i; }).slice(0, 2).join(' / ');
    if (said) L('📣 سلة: ' + said);
    await prodCloseAll(base);
    if (end == 'gone') return { r: 'ok', how: 'راح من القائمة' };
    if (/تعذ|خطأ|خطا|فشل|لا يمكن|غير مسموح|لم يتم|error|fail/i.test(said)) return { r: 'bad', why: 'سلة رفضت: ' + said };
    if (end == 'closed') return { r: 'ok', how: 'سلة قبلت الحذف (السطر باقي على الشاشة)' };
    return { r: 'unsure', why: 'ضغطت تأكيد الحذف بس سؤال سلة ما سكّر' + (said ? ' — ' + said : '') };
  }
  // the nearest <tag> around e, through shadow roots
  function xHost(e, tag) {
    for (var n = e; n; n = (n.parentNode && n.parentNode.nodeType == 11) ? n.parentNode.host : n.parentNode) if (n.tagName && String(n.tagName).toLowerCase() == tag) return n;
    return null;
  }
  // targets: [{id, n}] (as read just before, chosen by him). Each one's end goes to the app as it happens.
  async function prodDelete(targets, tok) {
    keepT0 = true; T0 = Date.now(); window.__abort = 0;
    tok = String(tok || '');
    var out = { ok: [], bad: [], unsure: [], err: '', kind: '' };
    try {
      var net = await netCheck();
      if (net < 0) { out.err = 'النت مقطوع — ما حذفت شي'; return; }
      SLOW = net < 500 ? 1 : net < 2000 ? 1.5 : 2.5;
      var kind = await until(prodKind, 25000, null);
      out.kind = kind || '';
      if (kind == 'legacy') return;                 // the app opens the new page and asks again
      if (!kind) { out.err = 'ما لقيت صفحة المنتجات — ما حذفت شي'; return; }
      prodHook();
      await until(function () { return prodRows().length ? 1 : null; }, 12000, null);
      await sleep(600);
      var base = new Set(prodDlgs(null));          // whatever is always up on this page: not ours to close
      for (var i = 0; i < targets.length; i++) {
        var t = targets[i] || {};
        try { Pilot.progress(Math.round(i * 100 / targets.length), 'حذف ' + (i + 1) + '/' + targets.length); } catch (e) {}
        L('🗑 ' + (i + 1) + ' من ' + targets.length + ': ' + t.n + ' (' + t.id + ')');
        var r;
        try { r = await prodDeleteOne(t, base); } catch (e) { if (String(e).indexOf('أوقفته') >= 0) throw e; r = { r: 'bad', why: String(e) }; }
        if (r.r == 'ok') { out.ok.push(String(t.id)); L('✅ انحذف: ' + t.n + ' — ' + r.how); try { Pilot.prodDeleted(tok, String(t.id), r.how); } catch (e) {} }
        else if (r.r == 'unsure') { out.unsure.push({ id: String(t.id), n: t.n, why: r.why }); L('⚠️ ' + t.n + ': ' + r.why); }
        else { out.bad.push({ id: String(t.id), n: t.n, why: r.why }); L('⛔ ' + t.n + ': ' + r.why); }
        await sleep(700);
      }
    } catch (e) { out.err = String(e); try { esc(); } catch (e2) {} }
    finally { keepT0 = false; SLOW = 1; try { Pilot.prodDeleteEnd(tok, JSON.stringify(out)); } catch (e3) {} }
  }



  // ------------------------------------------------------------------ 🎁 Salla's coupons page (17.78): read whole, deleted from
  // The list keeps only the cards near the screen (about seven of some sixty) and brings more as it goes down, ending with
  // «عُرضت جميع الصفوف» — so it is read a short step at a time from the top, each card taken as it passes.
  // One coupon = li.st-card: its code is the heading, then «الخصم … تاريخ البداية … تاريخ الانتهاء … حالة الكوبون …»; its menu the «⋮» button.
  // In the log a code is never written whole (the log leaves the phone): its first and last letter, its length, its Salla number.
  function cpMask(c) { c = String(c == null ? '' : c); return c ? c.charAt(0) + '***' + c.charAt(c.length - 1) + ' (' + c.length + ')' : '(بدون رمز)'; }
  function cpName(t) { return cpMask(t && t.c) + (t && t.id ? ' #' + t.id : ''); }
  function cpCards() {
    var l = Array.prototype.slice.call(document.querySelectorAll('li.st-card'));
    if (!l.length) l = all().filter(function (e) { return e.tagName == 'LI' && /(^|\s)st-card(\s|$)/.test(xClass(e)); });
    return l.filter(vis);
  }
  function cpCodeOf(li) { var h = li.querySelector('h2[aria-label]') || li.querySelector('h2'); return h ? clean(h.innerText) : ''; }
  // «label value» inside a card: the words beside the label
  function cpField(li, name) {
    var lab = all(li).filter(function (e) { return e.tagName == 'LABEL' && clean(e.innerText) == name; })[0];
    for (var box = lab && lab.parentElement, k = 0; box && box !== li && k < 2; box = box.parentElement, k++) {
      var t = clean(box.innerText);
      if (t.indexOf(name) == 0 && t.length > name.length) return clean(t.slice(name.length));
    }
    return '';
  }
  // the same four from the card's words as a whole, when its labels are not where they were («… الخصم 100 تاريخ البداية - تاريخ الانتهاء … حالة الكوبون مفعل»)
  function cpByText(li) {
    var A = 'الخصم', S = 'تاريخ البداية', E = 'تاريخ الانتهاء', T = 'حالة الكوبون';
    var t = clean(li.innerText), i2 = t.lastIndexOf(S), i3 = t.lastIndexOf(E), i4 = t.lastIndexOf(T), i1 = i2 > 0 ? t.lastIndexOf(A, i2) : -1;
    var cut = function (a, n, b) { return a < 0 ? '' : clean(b > a ? t.slice(a + n, b) : t.slice(a + n)); };
    return { a: cut(i1, A.length, i2), s: cut(i2, S.length, i3), e: cut(i3, E.length, i4), st: cut(i4, T.length, -1) };
  }
  function cpOf(li) {
    var tag = all(li).filter(function (e) { return String(e.tagName).toLowerCase() == 's-tag' && /^\d+$/.test(e.id || ''); })[0]
      || all(li).filter(function (e) { return String(e.tagName).toLowerCase() == 's-tag' && /status/.test(xClass(e)); })[0] || null;
    var d = li.querySelector('span.truncate'), desc = d ? clean(d.innerText) : '';
    var st = tag ? clean(tag.innerText) : '', f = null;
    var get = function (name, k) { var v = cpField(li, name); if (v) return v; f = f || cpByText(li); return f[k]; };
    return { id: tag && /^\d+$/.test(tag.id || '') ? tag.id : '', c: cpCodeOf(li), d: /^بدون وصف$/.test(desc) ? '' : desc,
      a: get('الخصم', 'a'), s: get('تاريخ البداية', 's'), e: get('تاريخ الانتهاء', 'e'), st: st || get('حالة الكوبون', 'st') };
  }
  function cpKey(c) { return c.id ? '#' + c.id : c.c; }
  function cpCard(t) {
    return cpCards().filter(function (li) { var c = cpOf(li); return c.c === t.c && (!t.id || !c.id || String(c.id) == String(t.id)); })[0] || null;
  }
  // the coupons list's own requests (Salla's total, and whether a page of it is on its way) — as prodHook does for products
  function cpHook() {
    if (window.__cNet) return window.__cNet;
    var st = window.__cNet = { busy: 0, last: 0, total: null, urls: [] };
    function isList(u) { return /\/coupons(\?|\/|$)/.test(String(u || '')); }
    function note(u) { var s = String(u || '').replace(/^https?:\/\//, '').replace(/\?.*$/, '').replace(/\d{5,}/g, '…').slice(0, 90); if (st.urls.length < 5 && st.urls.indexOf(s) < 0) st.urls.push(s); }
    function totalIn(o) {
      try {
        if (!o || typeof o != 'object' || !Array.isArray(o.data)) return null;
        var c = [o.pagination, o.meta && o.meta.pagination, o.meta];
        for (var i = 0; i < c.length; i++) if (c[i] && typeof c[i] == 'object' && typeof c[i].total == 'number') return c[i].total;
        if (typeof o.total == 'number') return o.total;
      } catch (e) {}
      return null;
    }
    // a list's answer is taken as the total only while nothing is searched or filtered (the read asks for «الكل» first)
    function done(u, json) { st.busy = Math.max(0, st.busy - 1); st.last = Date.now(); if (json && st.take) { var t = totalIn(json); if (t != null) st.total = t; } }
    try {
      var of = window.fetch;
      if (of) window.fetch = function (input) {
        var u = typeof input == 'string' ? input : (input && input.url) || '';
        var mine = isList(u);
        if (mine) { st.busy++; st.last = Date.now(); note(u); }
        var p = of.apply(this, arguments);
        if (mine) p.then(function (r) { try { r.clone().json().then(function (o) { done(u, o); }, function () { done(u, null); }); } catch (e) { done(u, null); } }, function () { done(u, null); });
        return p;
      };
    } catch (e) {}
    try {
      var xo = XMLHttpRequest.prototype.open, xs = XMLHttpRequest.prototype.send;
      XMLHttpRequest.prototype.open = function (m, u) { try { this.__cu = u; } catch (e) {} return xo.apply(this, arguments); };
      XMLHttpRequest.prototype.send = function () {
        var x = this, u = x.__cu;
        if (isList(u)) {
          st.busy++; st.last = Date.now(); note(u);
          try { x.addEventListener('loadend', function () {
            var o = null;
            try { o = x.responseType == 'json' ? x.response : (x.responseType == '' || x.responseType == 'text') ? JSON.parse(x.responseText) : null; } catch (e) {}
            done(u, o);
          }); } catch (e) { done(u, null); }
        }
        return xs.apply(this, arguments);
      };
    } catch (e) {}
    return st;
  }
  function cpY() { return window.scrollY || document.documentElement.scrollTop || 0; }
  function cpMax() { return Math.max(0, document.documentElement.scrollHeight - innerHeight); }
  function cpTo(y) { window.scrollTo(0, Math.max(0, Math.round(y))); }
  function cpStep() { var f = cpCards()[0], h = f ? rect(f).height : 0; return Math.round(Math.max(110, Math.min(h ? h * 0.85 : 200, innerHeight * 0.5))); }
  // Salla's own word that the list is all there
  function cpDoneMark() {
    var m = document.querySelector('.st-footer-done');
    if (m) return m;
    return all().filter(function (e) { return /(^|\s)st-footer(\s|$)/.test(xClass(e)) && /جميع الصفوف/.test(clean(e.innerText)); })[0] || null;
  }
  // after a scroll the list draws its window again: wait for that (the cards on it change), a moment more for their words
  async function cpSettle(before) {
    var key = before.join('|'), t = Date.now();
    while (Date.now() - t < 520 * SLOW) { await sleep(60); if (cpCards().map(cpCodeOf).join('|') != key) break; }
    await sleep(80);
  }
  async function cpWaitNet(st, ms) { var t0 = Date.now(); while (st.busy && Date.now() - t0 < ms) await sleep(250); if (st.last && Date.now() - st.last < 400) await sleep(450); }
  // the whole list from the top, a card's height at a time. gap = two looks with no card in common (a row may have slipped by)
  async function cpSweep(limit, tell) {
    var st = cpHook(), seen = {}, rows = [], prev = [], idle = 0, gap = 0, done = false, end = false;
    cpTo(0);
    await sleep(600);
    var step = cpStep();
    for (var r = 0; r < 8000; r++) {
      var cur = [], added = 0;
      cpCards().forEach(function (li) {
        var c = cpOf(li);
        if (!c.c) return;
        var k = cpKey(c);
        cur.push(k);
        if (!seen[k]) { seen[k] = 1; rows.push(c); added++; }
      });
      if (added && tell) tell(rows.length);
      if (prev.length && cur.length && !cur.some(function (k) { return prev.indexOf(k) >= 0; })) gap++;
      if (cur.length) prev = cur;
      if (rows.length >= limit) break;
      var y = cpY(), max = cpMax();
      done = !!cpDoneMark();
      if (y >= max - 3) {
        if (added) idle = 0; else idle++;
        if (done && idle >= 2) { end = true; break; }
        if (!done && idle >= 7 && !st.busy) { end = true; break; }
        await sleep((done ? 250 : 900) * SLOW);
        await cpWaitNet(st, 20000);
        continue;
      }
      idle = 0;
      cpTo(Math.min(max, y + step));
      await cpSettle(cur);
    }
    return { rows: rows, gap: gap, done: done, end: end };
  }
  function cpTabs() { return Array.prototype.slice.call(document.querySelectorAll('button.filter-entry')).filter(vis); }
  function cpActiveTab() { var a = cpTabs().filter(function (b) { return /(^|\s)active(\s|$)/.test(xClass(b)); })[0]; return a ? clean(a.innerText) : ''; }
  // the page is the coupons list: its tabs or its cards are up
  function cpPage() {
    if (!/\/coupons\/?$/.test(location.pathname)) return null;
    return cpTabs().length || cpCards().length || cpDoneMark() ? 1 : null;
  }
  // every coupon, not one state of them, and nothing typed in the search: '' = so, else why not
  async function cpWhole() {
    var tabs = cpTabs();
    if (tabs.length && cpActiveTab() != 'الكل') {
      var b = tabs.filter(function (x) { return clean(x.innerText) == 'الكل'; })[0];
      if (!b) return 'ما لقيت تبويب «الكل»';
      b.click();
      if (!(await until(function () { return cpActiveTab() == 'الكل' ? 1 : null; }, 6000, null))) return 'ما انفتح تبويب «الكل»';
      await sleep(1200);
      await cpWaitNet(cpHook(), 15000);
    }
    var s = all().filter(function (e) { return e.tagName == 'INPUT' && e.id == 'resource-search'; })[0];
    if (s && clean(s.value)) return 'خانة البحث في صفحة الكوبونات فيها كلام — امسحه وجرّب';
    return '';
  }
  async function readCoupons(limit) {
    keepT0 = true; T0 = Date.now(); window.__abort = 0;
    limit = +limit || 5000;
    var out = { rows: [], err: '', total: null, complete: false, page: false, urls: [] };
    try {
      var net = await netCheck();
      if (net < 0) { out.err = 'النت مقطوع'; return; }
      SLOW = net < 500 ? 1 : net < 2000 ? 1.5 : 2.5;
      if (!(await until(cpPage, 25000, null))) { out.err = 'ما لقيت صفحة الكوبونات'; return; }
      out.page = true;
      var st = cpHook();
      var why = await cpWhole();
      if (why) { out.err = why; return; }
      st.take = true;
      await until(function () { return cpCards().length || cpDoneMark() ? 1 : null; }, 12000, null);
      var got = await cpSweep(limit, function (c) { try { Pilot.progress(Math.min(92, 6 + Math.round(c * 1.2)), 'الكوبونات ' + c); } catch (e) {} });
      out.rows = got.rows;
      out.total = typeof st.total == 'number' ? st.total : null;
      out.urls = st.urls;
      if (out.rows.length >= limit) out.err = 'الكوبونات أكثر من ' + limit + ' — ما قريتها كلها';
      else if (got.gap) out.err = 'القائمة قفزت وأنا أقراها — ما أضمن إنها كاملة';
      else if (out.total != null && out.total != out.rows.length) out.err = 'قريت ' + out.rows.length + ' وسلة تقول ' + out.total;
      else if (!got.done && out.total == null) out.err = 'ما تأكدت إني وصلت آخر القائمة';
      else out.complete = true;
      L('🎁 قريت ' + out.rows.length + ' كوبون' + (out.total != null ? ' — سلة تقول ' + out.total : '') + (got.done ? ' — سلة: «عُرضت جميع الصفوف»' : '') + (got.gap ? ' — قفزات: ' + got.gap : ''));
    } catch (e) { out.err = String(e); }
    finally { keepT0 = false; SLOW = 1; try { cpTo(0); } catch (e1) {} Pilot.couponsEnd(JSON.stringify(out)); }
  }

  // --- 🗑 deleting coupons: each one by its own «⋮» → «حذف الكوبون» → Salla's question, its code checked first
  // an open window as a whole: when its frame sits in a component's own tree, that component (what is put into it counts)
  function cpDlgs(base) {
    var out = [];
    all().forEach(function (e) {
      var tg = String(e.tagName || '').toLowerCase(), role = (e.getAttribute && e.getAttribute('role')) || '';
      if (!(tg == 's-modal' || tg == 'dialog' || role == 'dialog' || role == 'alertdialog')) return;
      if (e.getAttribute('data-state') == 'closed' || !vis(e)) return;
      var root = e.getRootNode && e.getRootNode(), top = root && root.host ? root.host : e;
      if (out.indexOf(top) < 0 && !(base && base.has(top))) out.push(top);
    });
    return out;
  }
  function cpDeep(d) { var o = all(d); if (d.shadowRoot) all(d.shadowRoot, o); return o; }
  function cpText(d) {
    var t = clean(d.innerText);
    if (d.shadowRoot) Array.prototype.forEach.call(d.shadowRoot.children, function (c) { var x = clean(c.innerText); if (x && t.indexOf(x) < 0) t += ' ' + x; });
    return clean(t);
  }
  function cpDump(base) {
    return cpDlgs(base).map(function (d) {
      return '«' + cpText(d).slice(0, 160) + '» أزرار: ' + cpDeep(d).filter(function (b) { return clickable(b) && vis(b) && label(b); }).map(label).filter(function (t, i, a) { return a.indexOf(t) == i; }).slice(0, 14).join(' | ');
    }).join(' ‖ ') || '(ما فيه نافذة مفتوحة)';
  }
  async function cpCloseAll(base) {
    for (var k = 0; k < 4; k++) {
      var open = cpDlgs(base);
      if (!open.length) return true;
      esc();
      await sleep(650);
      open = cpDlgs(base);
      if (!open.length) return true;
      var x = cpDeep(open[open.length - 1]).filter(function (e) { return e.tagName == 'I' && /hgi-cancel/.test(xClass(e)) && vis(e); })[0];   // its own ✕
      if (x) { try { x.click(); } catch (e) {} }
      await sleep(750);
    }
    return !cpDlgs(base).length;
  }
  // its card brought into the list's window: where the screen is, on down to the end, then once more from the top
  async function cpFind(t) {
    var li = cpCard(t);
    if (li) return li;
    var st = cpHook(), step = cpStep(), wrapped = false, idle = 0;
    for (var r = 0; r < 8000; r++) {
      var y = cpY(), max = cpMax();
      if (y >= max - 3) {
        idle++;
        var done = !!cpDoneMark();
        if ((done && idle >= 2) || (idle >= 7 && !st.busy)) {
          if (wrapped) return null;
          wrapped = true; idle = 0;
          cpTo(0);
          await sleep(700);
        } else { await sleep((done ? 250 : 900) * SLOW); await cpWaitNet(st, 20000); }
      } else {
        idle = 0;
        var before = cpCards().map(cpCodeOf);
        cpTo(Math.min(max, y + step));
        await cpSettle(before);
      }
      li = cpCard(t);
      if (li) return li;
    }
    return null;
  }
  var CP_YES = /^(نعم|حذف|حذف الكوبون|حذف نهائي|حذف نهائيا|حذف نهائياً|تأكيد|تأكيد الحذف|نعم، احذف|نعم احذف|نعم، حذف|موافق|احذف)$/;
  async function cpDeleteOne(t, base) {
    // 1) its card (the list shows a few at a time: down until it comes)
    var li = await cpFind(t);
    if (!li) return { r: 'bad', why: 'ما لقيته في القائمة' };
    // 2) nothing open from before
    await cpCloseAll(base);
    if (cpDlgs(base).length) return { r: 'bad', why: 'فيه نافذة مفتوحة ما تسكّرت — ما حذفته' };
    li = cpCard(t);
    if (!li) return { r: 'bad', why: 'ما لقيته في القائمة' };
    try { li.scrollIntoView({ block: 'center' }); } catch (e0) {}
    await sleep(350);
    li = cpCard(t);                              // the list may have drawn it anew
    if (!li) return { r: 'bad', why: 'ما لقيته في القائمة' };
    var now = cpOf(li);
    if (now.c !== t.c) return { r: 'bad', why: 'رمزه في سلة تغيّر — ما حذفته' };
    if (t.id && now.id && String(t.id) != String(now.id)) return { r: 'bad', why: 'كوبون ثاني بنفس الرمز (رقمه في سلة غير) — ما حذفته' };
    // 3) «⋮» → the sheet with «حذف الكوبون»
    var ic = all(li).filter(function (e) { return e.tagName == 'I' && /hgi-more-(vertical|horizontal)/.test(xClass(e)); })[0];
    if (!ic) return { r: 'bad', why: 'ما لقيت زر «⋮» حق الكوبون' };
    var findDel = function () {
      var its = all().filter(function (e) { return String(e.tagName).toLowerCase() == 's-list-item' && e.getAttribute('data-value') == 'delete_coupon' && vis(e); });
      if (!its.length) its = all().filter(function (e) { return (String(e.tagName).toLowerCase() == 's-list-item' || clickable(e)) && vis(e) && label(e) == 'حذف الكوبون'; });
      return its.length == 1 ? its[0] : null;      // two of them = two menus open: whose is whose is not sure
    };
    if (findDel()) return { r: 'bad', why: 'قائمة كوبون ثاني مفتوحة — ما حذفته' };
    var host = xHost(ic, 's-button');
    (host || ic).click();
    var del = await until(findDel, 6000, null);
    if (!del && host) { tap(host); del = await until(findDel, 6000, null); }
    if (!del) { var seen = cpDump(base); await cpCloseAll(base); return { r: 'bad', why: 'ما طلعت قائمة الكوبون وفيها «حذف الكوبون» — اللي طلع: ' + seen }; }
    if (del.disabled === true || (del.hasAttribute && del.hasAttribute('disabled') && del.getAttribute('disabled') != 'false')) { await cpCloseAll(base); return { r: 'bad', why: 'سلة ما تسمح بحذفه (الزر مقفل)' }; }
    await sleep(400);
    del.click();
    // 4) Salla's own question (not the sheet, which has «تعديل الكوبون»): its yes button — never one that wants something typed
    var findAsk = function () {
      var ds = cpDlgs(base).filter(function (x) { var tx = cpText(x); return /حذف|متأكد|متاكد|التراجع/.test(tx) && tx.indexOf('تعديل الكوبون') < 0 && cpDeep(x).indexOf(del) < 0; });   // (never the menu itself, whatever it holds)
      for (var k = ds.length - 1; k >= 0; k--) {
        var yes = cpDeep(ds[k]).filter(function (b) { return b !== del && clickable(b) && vis(b) && CP_YES.test(label(b) || ''); }).pop();   // (the innermost: as with products)
        if (yes) return { d: ds[k], yes: yes };
      }
      return null;
    };
    var sheetGone = function () { return findDel() ? null : 1; };
    var ask = await until(function () { return findAsk() || (sheetGone() && !cpDlgs(base).length && !cpCard(t) ? 'gone' : null); }, 9000, null);
    if (ask == 'gone') return { r: 'ok', how: 'راح من القائمة بدون سؤال' };
    if (!ask) { var seen2 = cpDump(base); await cpCloseAll(base); return { r: 'bad', why: 'ما لقيت زر تأكيد الحذف — ما حذفته. اللي طلع: ' + seen2 }; }
    var typing = cpDeep(ask.d).filter(function (e) { return (e.tagName == 'TEXTAREA' || (e.tagName == 'INPUT' && /^(text|search|)$/.test(e.type || ''))) && vis(e); });
    if (typing.length) { var q0 = cpText(ask.d).slice(0, 120); await cpCloseAll(base); return { r: 'bad', why: 'سلة تطلب كتابة شي قبل الحذف («' + q0 + '») — ما حذفته' }; }
    L('سؤال سلة: «' + cpText(ask.d).replace(t.c, cpMask(t.c)).slice(0, 140) + '» ← «' + label(ask.yes) + '»');
    await sleep(350);
    ask.yes.click();
    // 5) done = the question closes and its card is not in the list's window any more
    var askOpen = function () { return ask.d.isConnected && vis(ask.d) && cpDlgs(base).indexOf(ask.d) >= 0; };
    var closedAt = 0;
    var end = await until(function () {
      if (askOpen()) return null;
      if (!closedAt) closedAt = Date.now();
      if (Date.now() - closedAt < 500) return null;        // the list a moment to draw again
      if (!cpCard(t)) return 'gone';
      return Date.now() - closedAt > 3500 ? 'closed' : null;
    }, 15000, null);
    var said = all().filter(function (e) { var k = xClass(e) + ' ' + ((e.getAttribute && e.getAttribute('role')) || ''); return /toast|alert|notif|snack/i.test(k) && !/(^|\s)st-footer(\s|$)/.test(xClass(e)) && vis(e) && clean(e.innerText).length > 2 && clean(e.innerText).length < 200; }).map(function (e) { return clean(e.innerText); }).filter(function (x, i, a) { return a.indexOf(x) == i; }).slice(0, 2).join(' / ');
    if (said) L('📣 سلة: ' + said.replace(t.c, cpMask(t.c)));
    await cpCloseAll(base);
    if (/تعذ|خطأ|خطا|فشل|لا يمكن|غير مسموح|لم يتم|error|fail/i.test(said)) return { r: 'bad', why: 'سلة رفضت: ' + said };
    if (end == 'gone') return { r: 'ok', how: 'راح من القائمة' };
    if (end == 'closed') return { r: 'unsure', why: 'سلة سكّرت سؤالها بس الكوبون باقي قدامي في القائمة' };
    return { r: 'unsure', why: 'ضغطت تأكيد الحذف بس سؤال سلة ما سكّر' + (said ? ' — ' + said : '') };
  }
  // targets: [{c, id}] (as read just before, chosen by him). Each one's end goes to the app as it happens.
  async function cpDelete(targets, tok) {
    keepT0 = true; T0 = Date.now(); window.__abort = 0;
    tok = String(tok || '');
    var out = { ok: [], bad: [], unsure: [], err: '', page: false };
    try {
      var net = await netCheck();
      if (net < 0) { out.err = 'النت مقطوع — ما حذفت شي'; return; }
      SLOW = net < 500 ? 1 : net < 2000 ? 1.5 : 2.5;
      if (!(await until(cpPage, 25000, null))) { out.err = 'ما لقيت صفحة الكوبونات — ما حذفت شي'; return; }
      out.page = true;
      cpHook();
      var why = await cpWhole();
      if (why) { out.err = why + ' — ما حذفت شي'; return; }
      await until(function () { return cpCards().length || cpDoneMark() ? 1 : null; }, 12000, null);
      await sleep(600);
      var base = new Set(cpDlgs(null));            // whatever is always up on this page: not ours to close
      for (var i = 0; i < targets.length; i++) {
        var t = targets[i] || {};
        try { Pilot.progress(Math.round(i * 100 / targets.length), 'حذف ' + (i + 1) + '/' + targets.length); } catch (e) {}
        L('🗑 ' + (i + 1) + ' من ' + targets.length + ': ' + cpName(t));
        var r;
        if (!t.c) r = { r: 'bad', why: 'بدون رمز' };
        else { try { r = await cpDeleteOne(t, base); } catch (e) { if (String(e).indexOf('أوقفته') >= 0) throw e; r = { r: 'bad', why: String(e) }; } }
        if (r.r == 'ok') { out.ok.push(String(t.c)); L('✅ انحذف: ' + cpName(t) + ' — ' + r.how); try { Pilot.couponDeleted(tok, String(t.c), r.how); } catch (e) {} }
        else if (r.r == 'unsure') { out.unsure.push({ c: String(t.c), why: r.why }); L('⚠️ ' + cpName(t) + ': ' + String(r.why).split(String(t.c || '\u0000')).join(cpMask(t.c))); }
        else { out.bad.push({ c: String(t.c), why: r.why }); L('⛔ ' + cpName(t) + ': ' + String(r.why).split(String(t.c || '\u0000')).join(cpMask(t.c))); }
        await sleep(700);
      }
    } catch (e) { out.err = String(e); try { esc(); } catch (e2) {} }
    finally { keepT0 = false; SLOW = 1; try { Pilot.couponDeleteEnd(tok, JSON.stringify(out)); } catch (e3) {} }
  }


  // --- ➕ a new coupon: Salla's own «كوبون مخصص» form filled, read back, and saved only when what it holds is what was asked (17.79)
  // spec: { c code, n name (Salla's own note: the customer never sees it), t 'percentage' | 'fixed', a amount,
  //         exp [y, m, d, h, mi] or null, lim uses for everyone or 0, per uses per customer or 0, min least purchase or 0, max most discount or 0 }
  // dry: filled and read back, never saved (to try the form from the chat).
  function cpNewForm() { return all().filter(function (e) { return String(e.tagName).toLowerCase() == 'form-builder' && /^new-coupon/.test(e.id || ''); })[0] || null; }
  function cpTag(e, t) { return String(e.tagName || '').toLowerCase() == t; }
  // a field's own <input> (it sits inside Salla's s-input; a calendar has a hidden one too: not that)
  function cpIn(id) { return all().filter(function (e) { return e.tagName == 'INPUT' && e.id == id && !/^(hidden|checkbox|radio)$/.test(e.type || ''); })[0] || null; }
  function cpBox(id) { return all().filter(function (e) { return e.tagName == 'INPUT' && e.id == 'option_' + id && /^(checkbox|radio)$/.test(e.type || ''); })[0] || null; }
  // the discount's own field: Salla shows «amount» for a percentage and puts «fixed» in its place for a fixed sum
  function cpAmountId(t) {
    var ids = t == 'fixed' ? ['fixed', 'amount'] : ['amount', 'fixed'];
    for (var k = 0; k < ids.length; k++) { var e = cpIn(ids[k]); if (e && vis(e)) return ids[k]; }
    return ids[0];
  }
  function cpHostOf(e, t) { for (var n = e; n; n = n.parentNode || n.host || null) { if (n.nodeType == 1 && cpTag(n, t)) return n; } return null; }
  // a box or a choice set as wanted: pressed on its words as a finger does, then on the box itself if that was not heard
  async function cpTick(id, want, what) {
    var b = cpBox(id);
    if (!b) return 'ما لقيت «' + what + '» في نموذج سلة';
    if (!!b.checked == !!want) return '';
    if (b.type == 'radio' && !want) return '';
    var root = b.getRootNode ? b.getRootNode() : document;
    var lab = (root.querySelector && root.querySelector('label[for="' + b.id + '"]')) || cpHostOf(b, 'label');
    var word = lab && (lab.querySelector('h4') || lab);
    var is = function () { var x = cpBox(id); return x && !!x.checked == !!want ? 1 : null; };
    if (word) { if (!onScreen(word)) { try { word.scrollIntoView({ block: 'center' }); } catch (e) {} await sleep(350); } word.click(); }
    if (!(await until(is, 2500, null)) && lab && lab !== word) { lab.click(); await until(is, 2000, null); }
    if (!is()) { var b2 = cpBox(id); if (b2) b2.click(); await until(is, 2500, null); }
    return is() ? '' : 'ما قدرت ' + (want ? 'أفعّل' : 'أشيل') + ' «' + what + '»';
  }
  // the panel a field sits in, opened if it is shut (its own arrow, inside its head)
  async function cpOpenPanel(inner) {
    if (vis(inner)) return true;
    var p = cpHostOf(inner, 's-panel');
    if (!p) return false;
    var head = all(p).filter(function (e) { return cpTag(e, 's-panel-head'); })[0];
    var btn = head && cpDeep(head).filter(function (e) { return e.tagName == 'BUTTON' && /collapse/.test(xClass(e)); })[0];
    if (!btn) return false;
    btn.click();
    if (await until(function () { return vis(inner) ? 1 : null; }, 5000, null)) return true;
    tap(btn);
    return !!(await until(function () { return vis(inner) ? 1 : null; }, 4000, null));
  }
  async function cpType(id, v, what) {
    var e = await until(function () { var x = cpIn(id); return x && vis(x) ? x : null; }, 6000, null);
    if (!e) return 'ما لقيت خانة «' + what + '»';
    if (!onScreen(e)) { try { e.scrollIntoView({ block: 'center' }); } catch (x1) {} await sleep(300); }
    typeInto(e, String(v));
    await sleep(350);
    e = cpIn(id);
    try { e.dispatchEvent(new Event('blur', { bubbles: false })); e.dispatchEvent(new Event('focusout', { bubbles: true, composed: true })); } catch (x2) {}
    await sleep(200);
    return '';
  }
  function cpCal(id) {
    var hid = all().filter(function (e) { return e.tagName == 'INPUT' && e.id == id && (/flatpickr-input/.test(xClass(e)) || e.type == 'hidden'); })[0] || null;
    var host = all().filter(function (e) { return cpTag(e, 's-calendar') && e.id == id; })[0] || null;
    var fp = (hid && hid._flatpickr) || null;
    if (!fp && host) all(host.shadowRoot || host).forEach(function (e) { if (!fp && e._flatpickr && typeof e._flatpickr.setDate == 'function') fp = e._flatpickr; });
    return { hid: hid, host: host, fp: fp };
  }
  function cpPad(n) { return (n < 10 ? '0' : '') + n; }
  // what the calendar holds, as [y, m, d, h, mi] — from the calendar itself, else from the words in its hidden field
  function cpCalAt(id) {
    var c = cpCal(id), d = c.fp && c.fp.selectedDates && c.fp.selectedDates[0];
    if (d) return [d.getFullYear(), d.getMonth() + 1, d.getDate(), d.getHours(), d.getMinutes()];
    var m = c.hid && String(c.hid.value || '').match(/(\d{4})-(\d{1,2})-(\d{1,2})(?:[ T](\d{1,2}):(\d{2})(?::\d{2})?\s*(AM|PM|ص|م)?)?/i);
    if (!m) return null;
    var h = m[4] == null ? -1 : +m[4];
    if (h >= 0 && m[6]) { var pm = /PM|م/i.test(m[6]); h = h % 12 + (pm ? 12 : 0); }
    return [+m[1], +m[2], +m[3], h, m[5] == null ? -1 : +m[5]];
  }
  function cpSameDate(x, a) { return !!x && x[0] == a[0] && x[1] == a[1] && x[2] == a[2] && (x[3] < 0 || (x[3] == a[3] && x[4] == a[4])); }
  // a = [y, m, d, h, mi], set in Salla's calendar: by the calendar's own handle; without one, by its buttons as a finger would
  async function cpSetDate(id, a, what) {
    var c = await until(function () { var x = cpCal(id); return x.host && vis(x.host) ? x : null; }, 6000, null);
    if (!c) return 'ما لقيت خانة «' + what + '»';
    var want = new Date(a[0], a[1] - 1, a[2], a[3], a[4], 0, 0);
    if (c.fp) {
      try { c.fp.setDate(want, true); } catch (e) { L('⚠️ التقويم: ' + e); }
      await sleep(400);
      if (cpSameDate(cpCalAt(id), a)) return '';
    }
    // by hand: open it, the year, the month, the day, the hour and the minute
    var root = c.host.shadowRoot || c.host, q = function (s) { return root.querySelector(s); };
    var alt = all(root).filter(function (e) { return e.tagName == 'INPUT' && e.type != 'hidden' && !/numInput/.test(xClass(e)) && vis(e); })[0];
    if (alt) { alt.click(); try { alt.dispatchEvent(new Event('focus')); } catch (e0) {} await sleep(500); }
    var yr = q('input.cur-year'), mo = q('select.flatpickr-monthDropdown-months');
    if (!yr || !mo) return 'ما عرفت تقويم سلة — ما حطيت «' + what + '»';
    if (+yr.value != a[0]) { setVal(yr, String(a[0])); yr.dispatchEvent(new KeyboardEvent('keyup', { bubbles: true, composed: true, key: 'Enter' })); await sleep(350); }
    mo = q('select.flatpickr-monthDropdown-months');
    if (mo && +mo.value != a[1] - 1) { mo.value = String(a[1] - 1); mo.dispatchEvent(new Event('change', { bubbles: true, composed: true })); await sleep(350); }
    var day = all(root).filter(function (e) { return /(^|\s)flatpickr-day(\s|$)/.test(xClass(e)) && !/prevMonthDay|nextMonthDay|flatpickr-disabled/.test(xClass(e)) && clean(e.textContent) == String(a[2]); })[0];
    if (!day) return 'ما لقيت يوم ' + a[2] + ' في تقويم سلة — ما حطيت «' + what + '»';
    tapEvents(day);
    await sleep(400);
    var hr = q('input.flatpickr-hour'), mi = q('input.flatpickr-minute'), ap = q('.flatpickr-am-pm');
    if (hr && mi) {
      var h = a[3], apText = ap ? clean(ap.textContent) : '';
      if (ap) {
        var pm = h >= 12, nowPm = /PM|م/i.test(apText) && !/AM|ص/i.test(apText);
        if (apText && pm != nowPm) { tapEvents(ap); await sleep(250); }
        h = h % 12; if (h == 0) h = 12;
      }
      var setT = function (el, n) { el.focus(); el.value = cpPad(n); el.dispatchEvent(new Event('input', { bubbles: true, composed: true })); el.dispatchEvent(new FocusEvent('blur', { bubbles: false, composed: true })); };
      setT(hr, h); await sleep(200); setT(mi, a[4]); await sleep(350);
      // morning or evening not told by its words (or told wrong): the same day twelve hours off — its switch pressed once
      var at = cpCalAt(id);
      if (ap && at && at[0] == a[0] && at[1] == a[1] && at[2] == a[2] && at[4] == a[4] && Math.abs(at[3] - a[3]) == 12) { tapEvents(ap); await sleep(350); }
    }
    try { document.body.click(); } catch (e1) {}
    await sleep(300);
    return cpSameDate(cpCalAt(id), a) ? '' : 'التاريخ ما انحط في تقويم سلة — ما حطيت «' + what + '»';
  }
  // what Salla says right now, outside the form's own words (its messages come and go: the ones up before the save are not about it)
  function cpNotes() {
    return all().filter(function (e) {
      var k = xClass(e) + ' ' + ((e.getAttribute && e.getAttribute('role')) || '');
      if (!/toast|alert|notif|snack|error|danger|invalid|text-red/i.test(k) || !vis(e)) return false;
      var t = clean(e.innerText);
      return t.length > 2 && t.length < 220;
    });
  }
  // what Salla's own field (the part around the <input>) holds — '' when it does not say. If it says something else than what
  // was typed into it, the typing was not heard, and a save would take the old value
  function cpHeld(id) {
    var e = cpIn(id), h = e && cpHostOf(e, 's-input'), v = h ? h.value : null;
    return v == null ? '' : String(v);
  }
  function cpNum(v) { var s = String(v == null ? '' : v).replace(/[٠-٩]/g, function (d) { return '٠١٢٣٤٥٦٧٨٩'.indexOf(d); }).replace(/,/g, '').trim(); return /^\d+(\.\d+)?$/.test(s) ? +s : NaN; }
  function cpSeen() {
    var g = function (id) { var e = cpIn(id); return e && vis(e) ? String(e.value) : null; }, on = function (id) { var b = cpBox(id); return b ? !!b.checked : null; };
    var kind = on('fixed') ? 'fixed' : on('percentage') ? 'percentage' : '';
    return { n: g('name'), c: g('code'), t: kind, a: g(cpAmountId(kind)), aId: cpAmountId(kind),
      expOn: on('coupon_expiry_date'), exp: cpCalAt('expiry_date'), expText: (cpCal('expiry_date').hid || {}).value || '',
      limOn: on('coupon_usage_limit'), lim: g('usage_limit'), perOn: on('coupon_usage_limit_per_user'), per: g('usage_limit_per_user'),
      minOn: on('coupon_minimum_amount'), min: g('minimum_amount'), maxOn: on('coupon_maximum_amount'), max: g('maximum_amount'),
      startOn: on('coupon_start_date'), landsOn: on('coupon_countries'), domOn: on('coupon_beneficiary_domain'),
      held: { code: cpHeld('code'), a: cpHeld(cpAmountId(kind)), lim: cpHeld('usage_limit'), per: cpHeld('usage_limit_per_user'), min: cpHeld('minimum_amount'), max: cpHeld('maximum_amount'), name: cpHeld('name') ? 1 : 0 } };
  }
  // '' when the form holds exactly what was asked; otherwise the first thing that differs
  function cpDiff(spec, s) {
    if (s.c == null || s.c.toLowerCase() != String(spec.c).toLowerCase()) return 'الرمز في النموذج غير اللي طلبته';
    if (s.t != spec.t) return 'نوع الخصم في النموذج غير اللي طلبته';
    if (!(cpNum(s.a) == cpNum(spec.a))) return 'قيمة الخصم في النموذج «' + s.a + '» غير اللي طلبته';
    if (!s.n) return 'اسم الكوبون فاضي في النموذج';
    // Salla's own fields say what they hold: when one says something else than what is written in it, the writing was not taken
    var deaf = function (held, shown, what) { return held && shown != null && held.toLowerCase() != String(shown).toLowerCase() && !(cpNum(held) == cpNum(shown)) ? 'سلة ما أخذت اللي انكتب في «' + what + '»' : ''; };
    var d0 = deaf(s.held.code, s.c, 'رمز الكوبون') || deaf(s.held.a, s.a, 'قيمة الخصم') || (s.limOn ? deaf(s.held.lim, s.lim, 'عدد مرات الاستخدام') : '') || (s.perOn ? deaf(s.held.per, s.per, 'مرات الاستخدام للعميل') : '')
      || (s.minOn ? deaf(s.held.min, s.min, 'الحد الأدنى للمشتريات') : '') || (s.maxOn ? deaf(s.held.max, s.max, 'الحد الأقصى للخصم') : '');
    if (d0) return d0;
    var opt = function (on, val, want, what) {
      if (!want) return on ? '«' + what + '» مفعّل في النموذج وأنا ما طلبته' : '';
      if (!on) return '«' + what + '» ما تفعّل';
      return cpNum(val) == want ? '' : '«' + what + '» في النموذج «' + val + '» غير اللي طلبته';
    };
    var w = opt(s.limOn, s.lim, spec.lim, 'عدد مرات الاستخدام') || opt(s.perOn, s.per, spec.per, 'مرات الاستخدام للعميل') || opt(s.minOn, s.min, spec.min, 'الحد الأدنى للمشتريات') || opt(s.maxOn, s.max, spec.max, 'الحد الأقصى للخصم');
    if (w) return w;
    if (spec.exp) { if (!s.expOn) return '«تاريخ الانتهاء» ما تفعّل'; if (!cpSameDate(s.exp, spec.exp)) return 'تاريخ الانتهاء في النموذج غير اللي طلبته'; }
    else if (s.expOn) return '«تاريخ الانتهاء» مفعّل في النموذج وأنا ما طلبته';
    if (s.startOn) return '«تاريخ البداية» مفعّل في النموذج وأنا ما طلبته';
    if (s.landsOn || s.domOn) return 'تخصيص الدول أو الدومين مفعّل في النموذج وأنا ما طلبته';
    return '';
  }
  async function cpCreate(spec, tok, dry) {
    keepT0 = true; T0 = Date.now(); window.__abort = 0;
    tok = String(tok || ''); spec = spec || {};
    var out = { ok: false, err: '', page: false, pressed: false, left: false, said: '', dry: !!dry, seen: null };
    var who = cpMask(spec.c);
    try {
      var net = await netCheck();
      if (net < 0) { out.err = 'النت مقطوع — ما سويت شي'; return; }
      SLOW = net < 500 ? 1 : net < 2000 ? 1.5 : 2.5;
      if (!spec.c || !/^(percentage|fixed)$/.test(spec.t || '') || !(cpNum(spec.a) > 0)) { out.err = 'بيانات الكوبون ناقصة — ما سويت شي'; return; }
      var form = await until(function () { return cpNewForm() && cpIn('code') && cpIn('amount') && cpBox('percentage') ? cpNewForm() : null; }, 25000, null);
      if (!form) { out.err = 'ما لقيت نموذج الكوبون الجديد في سلة — ما سويت شي'; return; }
      out.page = true;
      await sleep(900);                       // Salla writes its own name and code into the form a moment after it opens
      L('➕ كوبون ' + who + ' — ' + (spec.t == 'fixed' ? 'مبلغ' : 'نسبة') + ' ' + spec.a + (spec.exp ? ' — ينتهي ' + spec.exp[0] + '-' + cpPad(spec.exp[1]) + '-' + cpPad(spec.exp[2]) : '') + (dry ? ' — تجربة بدون حفظ' : ''));
      var why = '';
      // 1) the basics
      if (spec.n) why = await cpType('name', spec.n, 'اسم الكوبون');
      if (!why) why = await cpType('code', spec.c, 'رمز الكوبون');
      if (!why) why = await cpTick(spec.t, true, spec.t == 'fixed' ? 'مبلغ ثابت' : 'نسبة');
      if (!why) {
        // the field for this kind of discount takes a moment to come in place of the other
        await until(function () { var e = cpIn(spec.t == 'fixed' ? 'fixed' : 'amount'); return e && vis(e) ? 1 : null; }, 3000, null);
        why = await cpType(cpAmountId(spec.t), spec.a, 'قيمة الخصم');
      }
      // 2) the conditions asked for (their panel is shut at first)
      var conds = [['coupon_expiry_date', !!spec.exp, 'تاريخ انتهاء الكوبون'], ['coupon_usage_limit', !!spec.lim, 'عدد مرات الاستخدام لكل العملاء'],
        ['coupon_usage_limit_per_user', !!spec.per, 'عدد مرات الاستخدام للعميل الواحد'], ['coupon_minimum_amount', !!spec.min, 'الحد الأدنى للمشتريات'], ['coupon_maximum_amount', !!spec.max, 'الحد الأقصى لمبلغ الخصم']];
      var anyCond = conds.some(function (x) { return x[1]; });
      if (!why && anyCond) {
        var first = cpBox('coupon_expiry_date'), host = first && cpHostOf(first, 's-checkbox');
        if (!host) why = 'ما لقيت شروط الكوبون في نموذج سلة';
        else if (!(await cpOpenPanel(host))) why = 'ما انفتح قسم «الشروط» في نموذج سلة';
        for (var k = 0; !why && k < conds.length; k++) { if (conds[k][1]) why = await cpTick(conds[k][0], true, conds[k][2]); }
        if (!why && spec.exp) why = await cpSetDate('expiry_date', spec.exp, 'تاريخ انتهاء الكوبون');
        if (!why && spec.lim) why = await cpType('usage_limit', spec.lim, 'عدد مرات الاستخدام');
        if (!why && spec.per) why = await cpType('usage_limit_per_user', spec.per, 'مرات الاستخدام للعميل');
        if (!why && spec.min) why = await cpType('minimum_amount', spec.min, 'الحد الأدنى للمشتريات');
        if (!why && spec.max) why = await cpType('maximum_amount', spec.max, 'الحد الأقصى للخصم');
      }
      if (why) { out.err = why + ' — ما حفظت شي'; return; }
      // 3) read back: saved only if the form holds what was asked, nothing more
      await sleep(500);
      var seen = cpSeen();
      out.seen = { c: cpMask(seen.c || ''), t: seen.t, a: seen.a, aId: seen.aId, n: seen.n ? 1 : 0, exp: seen.exp, expText: seen.expText, lim: seen.limOn ? seen.lim : null, per: seen.perOn ? seen.per : null, min: seen.minOn ? seen.min : null, max: seen.maxOn ? seen.max : null, start: seen.startOn, fp: !!cpCal('expiry_date').fp,
        held: { code: seen.held.code ? cpMask(seen.held.code) : '', a: seen.held.a, lim: seen.held.lim, per: seen.held.per, min: seen.held.min, max: seen.held.max, name: seen.held.name } };
      L('👀 النموذج: ' + JSON.stringify(out.seen));
      var diff = cpDiff(spec, seen);
      if (diff) { out.err = diff + ' — ما حفظت شي'; return; }
      out.code = seen.c;
      var sub = all().filter(function (e) { return cpTag(e, 's-button') && /^form-new-coupon.*submit-button$/.test(e.id || ''); })[0];
      if (!sub) { out.err = 'ما لقيت زر «حفظ» في نموذج سلة — ما حفظت شي'; return; }
      if (dry) { out.ok = true; L('🧪 تجربة: النموذج مطابق — ما ضغطت «حفظ»'); return; }
      // 4) save, once; then what Salla does: leaves the form, or says why not
      try { sub.scrollIntoView({ block: 'center' }); } catch (e4) {}
      await sleep(500);
      var before = new Set(cpNotes()), texts = cpNotes().map(function (e) { return clean(e.innerText); });
      var sign = function () {
        if (!/\/coupons\/new/.test(location.pathname)) return 'left';
        var fresh = cpNotes().filter(function (e) { return !before.has(e) || texts.indexOf(clean(e.innerText)) < 0; }).map(function (e) { return clean(e.innerText); }).join(' | ');
        return fresh ? 'said:' + fresh : null;
      };
      out.pressed = true;
      L('💾 ضغطت «حفظ»');
      try { Pilot.couponNewPressed(tok, String(seen.c || '')); } catch (e5) {}     // (if Salla opens a whole new page after the save, this page never gets to say how it ended)
      sub.click();
      var end = await until(sign, 7000, null);
      if (!end) {
        // no sign at all: the press on the button as a whole may not have been heard — its inner one, unless it shows it is already at work
        var inner = cpDeep(sub).filter(function (e) { return e.tagName == 'BUTTON'; })[0];
        var atWork = sub.hasAttribute('loading') || sub.hasAttribute('disabled') || /loading|disabled/.test(xClass(sub)) || (inner && (inner.disabled || /loading|disabled/.test(xClass(inner))));
        if (inner && !atWork) { L('💾 «حفظ» ما رد — ضغطت الزر اللي داخله'); inner.click(); end = await until(sign, 9000, null); }
      }
      if (!end) end = await until(sign, 9000, null);
      if (end && end.indexOf('said:') == 0) {
        out.said = end.slice(5).split(String(spec.c)).join(who).slice(0, 200);
        L('📣 سلة: ' + out.said);
        if (/تعذ|خطأ|خطا|فشل|لا يمكن|غير مسموح|لم يتم|مستخدم|موجود مسبق|مطلوب|يجب|غير صالح|غير صحيح|error|fail|invalid|required|already|exists/i.test(out.said)) { out.err = 'سلة ما قبلت الكوبون: ' + out.said; return; }
        if (await until(function () { return /\/coupons\/new/.test(location.pathname) ? null : 1; }, 6000, null)) out.left = true;   // (a word of success: the list comes after it)
        out.ok = true; return;
      }
      if (end == 'left') { out.left = true; out.ok = true; L('✅ سلة طلعت من النموذج بعد الحفظ'); return; }
      out.err = 'ضغطت «حفظ» وسلة ما ردّت بشي واضح';
    } catch (e) { out.err = String(e); }
    finally { keepT0 = false; SLOW = 1; try { Pilot.couponNewEnd(tok, JSON.stringify(out)); } catch (e3) {} }
  }


  // ------------------------------------------------------------------ 🔭 a page explored from the chat (17.74) — read-only
  // steps: [{do:'click'|'tap'|'hover'|'scroll'|'wait'|'count'|'html'|'text'|'outline'|'repeats'|'cap', v:'…'}]; the answer goes back as text.
  // never pressed while exploring: anything that changes the store
  var XDANGER = /حذف|احذف|إلغاء|الغاء|إصدار|اصدار|دفع|تأكيد|تاكيد|حفظ|احفظ|إرسال|ارسال|أرسل|نشر|نسخ|تكرار|استيراد|تصدير|أرشف|ارشف|تفعيل|تعطيل|إخفاء|اخفاء|إظهار|اظهار|إيقاف|ايقاف|خروج|delete|remove|trash|destroy|cancel|\bpay|save|submit|publish|duplicate|\bcopy\b|clone|\bimport\b|\bexport|archive|logout|signout/i;
  function xClass(e) { return String(typeof e.className == 'string' ? e.className : (e.getAttribute && e.getAttribute('class')) || ''); }
  function xDesc(e) {
    var tg = String(e.tagName || '').toLowerCase();
    var cls = xClass(e).split(/\s+/).filter(Boolean).slice(0, 4).join('.');
    return tg + (e.id ? '#' + e.id : '') + (cls ? '.' + cls : '');
  }
  // a new coupon's form, not saved yet: a box ticked or a field opened in it changes nothing in the store (its save button stays forbidden, by its words)
  function xDraftForm(e) {
    if (!/^\/marketing\/coupons\/new/.test(location.pathname)) return false;
    for (var n = e; n; n = n.parentNode || n.host || null) { if (n.nodeType == 1 && String(n.tagName).toLowerCase() == 'form-builder') return true; }
    return false;
  }
  // '' = fine to press; otherwise why not
  function xSafe(e) {
    var tg = String(e.tagName || '').toLowerCase(), draft = xDraftForm(e);
    if (!draft && /^(input|select|textarea|option|label|form)$/.test(tg)) return 'حقل (' + tg + ')';
    var role = (e.getAttribute && e.getAttribute('role')) || '';
    if (!draft && /switch|checkbox|radio|option|menuitem/.test(role)) return 'role=' + role;
    // a box that flips at one press (Salla's own, or any label's): a press on a word inside it flips it too
    for (var f = e, d = 0; !draft && f && d < 7; f = f.parentNode || f.host || null, d++) {
      if (f.nodeType != 1) continue;
      var ft = String(f.tagName || '').toLowerCase(), fr = (f.getAttribute && f.getAttribute('role')) || '';
      if (ft == 'label' || /^s-(checkbox|toggle|switch|radio)/.test(ft) || /switch|checkbox|radio/.test(fr)) return 'داخل حقل يتغيّر بضغطة (' + ft + ')';
    }
    if ((e.type == 'submit' || (tg == 'button' && !e.getAttribute('type'))) && (e.form || (e.closest && e.closest('form')))) return 'زر يرسل نموذج';
    var g = function (n) { return (e.getAttribute && e.getAttribute(n)) || ''; };
    var words = [clean(e.innerText), g('aria-label'), g('title'), typeof e.value == 'string' ? e.value : '', xClass(e), e.id || '', g('name'), g('data-action'), g('onclick'), g('href')].join(' ');
    var m = (words + ' ' + String(e.innerHTML || '').slice(0, 600)).match(XDANGER);
    if (m) return 'فيه «' + m[0] + '»';
    // the save button from inside it (its own tree has no word of it), and in a form not saved yet anything that creates
    for (var a = e, k = 0; a && k < 8; a = a.parentNode || a.host || null, k++) { if (a.nodeType == 1 && /submit/i.test((a.id || '') + ' ' + xClass(a))) return 'داخل زر الحفظ'; }
    if (draft && /إنشاء|انشاء|أنشئ|انشئ/.test(words)) return 'فيه «إنشاء»';
    return '';
  }
  // "css|k" or "text:الكلام|k" (k: which one of the matches, -1 = last) → the matches and the one meant
  function xFind(h) {
    h = String(h || '').trim();
    var k = 0, m = h.match(/\|(-?\d+)$/);
    if (m) { k = +m[1]; h = h.slice(0, m.index).trim(); }
    var list;
    if (h.indexOf('text:') == 0) {
      var w = clean(h.slice(5));
      var same = function (e) { return clean(e.innerText) == w || clean(e.getAttribute && e.getAttribute('aria-label')) == w || (typeof e.value == 'string' && clean(e.value) == w); };
      list = all().filter(function (e) { return vis(e) && same(e); });
      list = list.filter(function (e) { return !list.some(function (c) { return c !== e && e.contains(c); }); }); // the innermost ones
    } else list = all().filter(function (e) { try { return e.matches && e.matches(h); } catch (x) { return false; } });
    return { list: list, el: list[k < 0 ? list.length + k : k] || null };
  }
  function xLine(e) {
    var r = rect(e);
    var v = (r.width > 0 && r.height > 0) ? (r.top < innerHeight && r.bottom > 0 ? '👁' : '↕') : '∅';
    var tg = String(e.tagName || '').toLowerCase();
    var field = /^(input|textarea|select)$/.test(tg);
    var ty = (typeof e.type == 'string' && e.type && /^(input|button)$/.test(tg)) ? '[' + e.type + ']' : '';
    var role = e.getAttribute && e.getAttribute('role');
    var t = clean(field ? (e.value || '') : (e.innerText || '')).slice(0, 70);
    var ph = field && e.placeholder ? ' ph=«' + clean(e.placeholder).slice(0, 30) + '»' : '';
    var al = clean((e.getAttribute && (e.getAttribute('aria-label') || e.getAttribute('title'))) || '').slice(0, 40);
    var href = tg == 'a' && e.getAttribute('href') ? ' →' + String(e.getAttribute('href')).slice(0, 70) : '';
    var ic = '';
    if (!field) { var icon = all(e).filter(function (c) { return /^(i|svg)$/i.test(c.tagName) || /(^|\s)(sicon|icon|fa|hgi|ri|ti)-/.test(xClass(c)); })[0]; if (icon) ic = ' ico=' + (xClass(icon).split(/\s+/).slice(0, 3).join('.') || String(icon.tagName).toLowerCase()); }
    var sr = e.getRootNode && e.getRootNode() !== document ? ' ⊂' : '';
    return v + ' ' + xDesc(e) + ty + (role ? '{' + role + '}' : '') + (e.checked === true ? ' ✔' : '') + (e.disabled === true ? ' ⛔' : '')
      + ' @' + Math.round(r.left) + ',' + Math.round(r.top) + ' ' + Math.round(r.width) + 'x' + Math.round(r.height) + ' «' + t + '»' + ph + (al ? ' aria=«' + al + '»' : '') + href + ic + sr;
  }
  function xWanted(e) {
    var tg = String(e.tagName || '').toLowerCase();
    if (!tg || /^(script|style|noscript|path|g|defs|circle|rect|line|polyline|polygon|use|br|hr|head|meta|link|title|html|body)$/.test(tg)) return false;
    var g = function (n) { return e.getAttribute && e.getAttribute(n); };
    if (clickable(e) || /^(input|textarea|select|label|h1|h2|h3|h4|th|summary)$/.test(tg) || tg.indexOf('s-') == 0 || g('role') || e.id || g('onclick') || g('data-toggle') || g('aria-haspopup') || g('aria-label')) return true;
    try { return getComputedStyle(e).cursor == 'pointer' && !(e.parentElement && getComputedStyle(e.parentElement).cursor == 'pointer'); } catch (x) { return false; }
  }
  function xOutline(root, cap) {
    var out = [], more = 0;
    all(root).forEach(function (e) {
      if (!xWanted(e)) return;
      if (out.length >= cap) { more++; return; }
      try { out.push(xLine(e)); } catch (x) {}
    });
    if (more) out.push('… و' + more + ' عنصر زيادة (ارفع #حد)');
    return out.join('\n');
  }
  // the element as indented tags (no closing tags): its own attributes, live values, shadow roots; ∅ = not shown
  function xHtml(el, max) {
    var out = [], len = 0, cut = false;
    var KEEP = ['id', 'class', 'type', 'name', 'placeholder', 'href', 'role', 'title', 'for', 'value', 'tabindex', 'contenteditable', 'disabled', 'readonly', 'hidden', 'slot', 'src'];
    function pad(d) { return '                    '.slice(0, Math.min(d, 20)); }
    function attrs(e) {
      var s = '';
      for (var i = 0; i < e.attributes.length; i++) {
        var a = e.attributes[i], n = a.name;
        if (/^data-v-/.test(n) || !(KEEP.indexOf(n) >= 0 || n.indexOf('aria-') == 0 || n.indexOf('data-') == 0)) continue;
        s += ' ' + n + (a.value === '' ? '' : '="' + String(a.value).replace(/\s+/g, ' ').slice(0, n == 'class' ? 120 : 70) + '"');
      }
      var tg = String(e.tagName).toLowerCase();
      if (/^(input|textarea|select)$/.test(tg) && typeof e.value == 'string' && e.value !== e.getAttribute('value')) s += ' value*="' + e.value.replace(/\s+/g, ' ').slice(0, 80) + '"';
      if (e.checked === true) s += ' checked*';
      var r = rect(e); if (!(r.width > 0 && r.height > 0)) s += ' ∅';
      return s;
    }
    function push(line) { out.push(line); len += line.length + 1; }
    function walk(n, d) {
      if (cut) return;
      if (len > max) { cut = true; out.push('…✂ (ارفع الحد)'); return; }
      if (n.nodeType == 3) { var t = clean(n.nodeValue); if (t) push(pad(d) + '"' + t.slice(0, 100) + '"'); return; }
      if (n.nodeType != 1) return;
      var tg = String(n.tagName).toLowerCase();
      if (tg == 'script' || tg == 'style' || tg == 'noscript') return;
      push(pad(d) + '<' + tg + attrs(n) + (tg == 'svg' ? '/>' : '>'));
      if (tg == 'svg') return;
      if (n.shadowRoot) { push(pad(d + 1) + '#shadow'); for (var c = n.shadowRoot.firstChild; c; c = c.nextSibling) walk(c, d + 2); }
      for (var c2 = n.firstChild; c2; c2 = c2.nextSibling) walk(c2, d + 1);
    }
    walk(el, 0);
    return out.join('\n');
  }
  function xScrollers() {
    return all().filter(function (e) {
      if (!e.clientHeight || e.clientHeight < 200 || e.scrollHeight <= e.clientHeight + 40) return false;
      try { return /auto|scroll/.test(getComputedStyle(e).overflowY); } catch (x) { return false; }
    }).slice(0, 6);
  }
  function xRepeats() {
    var groups = {};
    all().forEach(function (e) {
      if (!e.tagName || !vis(e) || /^(BODY|HTML|SCRIPT|STYLE|svg|path|g)$/i.test(e.tagName)) return;
      var t = clean(e.innerText);
      var fields = e.querySelector ? e.querySelector('input,textarea,select') : null;
      if ((t.length < 2 && !fields) || t.length > 800) return;
      var k = sigOf(e); (groups[k] = groups[k] || []).push(e);
    });
    return Object.keys(groups).filter(function (k) { return groups[k].length >= 3; })
      .map(function (k) { var g = groups[k].filter(function (e) { return !groups[k].some(function (o) { return o !== e && o.contains(e); }); }); return { k: k, g: g }; })
      .filter(function (x) { return x.g.length >= 3; })
      .sort(function (a, b) { return b.g.length - a.g.length; }).slice(0, 30)
      .map(function (x) { var r = rect(x.g[0]); return x.k + ' ×' + x.g.length + ' — ' + Math.round(r.width) + 'x' + Math.round(r.height) + ' — «' + clean(x.g[0].innerText).slice(0, 110) + '»'; }).join('\n');
  }
  // ✏️ the owner's own store edited from the chat (17.89): the theme editor and the store's pages only; never a delete, a purchase, a publish
  var XNOEDIT = /حذف|احذف|إلغاء|الغاء|شراء|اشتر|ترقية|دفع|نشر|خروج|استيراد|تصدير|delete|remove|trash|destroy|cancel|\bpay|purchase|upgrade|publish|logout|signout/i;
  function xEditPage() { return /^\/(themes\/editor\/|channel\/pages(\/|$))/.test(location.pathname); }
  function xEditSafe(e) {
    if (!xEditPage()) return 'الصفحة مو من صفحات التصميم: ' + location.pathname;
    for (var a = e, k = 0; a && k < 8; a = a.parentNode || a.host || null, k++) {
      if (a.nodeType != 1) continue;
      var tg = String(a.tagName).toLowerCase(), role = (a.getAttribute && a.getAttribute('role')) || '';
      if (k && !(/^(a|button|s-button|s-list-item|li|label)$/.test(tg) || /^(button|menuitem|option|link)$/.test(role))) continue;
      var g = function (n) { return (a.getAttribute && a.getAttribute(n)) || ''; };
      var ics = all(a).slice(0, 40).map(function (c) { return /^(i|s-icon|svg)$/i.test(c.tagName) ? xClass(c) : ''; }).join(' ');
      var m = [clean(a.innerText), g('aria-label'), g('title'), a.id || '', xClass(a), g('href'), ics].join(' ').match(XNOEDIT);
      if (m) return 'فيه «' + m[0] + '»';
    }
    return '';
  }
  // the field itself: a native one (also inside Salla's own box), or a rich-text box
  function xField(e) {
    if (!e) return null;
    if (/^(input|textarea|select)$/i.test(e.tagName) || e.isContentEditable) return e;
    return (e.shadowRoot ? all(e.shadowRoot) : []).concat(all(e)).filter(function (c) { return (/^(input|textarea|select)$/i.test(c.tagName) && !/^(hidden|file|password)$/.test(c.type)) || c.isContentEditable; })[0] || null;
  }
  function xVal(f) { return f.isContentEditable ? String(f.innerText || '').replace(/\u00a0/g, ' ').trim() : String(f.value == null ? '' : f.value); }
  function xPut(f, text) {
    if (f.isContentEditable) {
      f.focus();
      var sel = getSelection(), rg = document.createRange(); rg.selectNodeContents(f); sel.removeAllRanges(); sel.addRange(rg);
      if (!document.execCommand('insertText', false, text)) f.textContent = text;
      f.dispatchEvent(new Event('input', { bubbles: true, composed: true })); return;
    }
    var proto = /^select$/i.test(f.tagName) ? HTMLSelectElement.prototype : /^textarea$/i.test(f.tagName) ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype;
    try { f.focus(); } catch (x) {}
    Object.getOwnPropertyDescriptor(proto, 'value').set.call(f, text);
    ['input', 'change'].forEach(function (t) { f.dispatchEvent(new Event(t, { bubbles: true, composed: true })); });
  }
  // some words swapped for others inside a rich-text box, the rest (lines, bold, links) left as it is; how many places changed
  function xSwap(f, a, b) {
    if (!f.isContentEditable) { var v = xVal(f), n = v.split(a).length - 1; if (n) xPut(f, v.split(a).join(b)); return n; }
    var w = document.createTreeWalker(f, NodeFilter.SHOW_TEXT), t, hits = 0, nodes = [];
    while ((t = w.nextNode())) nodes.push(t);
    nodes.forEach(function (x) { var c = x.nodeValue.split(a).length - 1; if (c) { hits += c; x.nodeValue = x.nodeValue.split(a).join(b); } });
    if (hits) f.dispatchEvent(new Event('input', { bubbles: true, composed: true }));
    return hits;
  }
  async function explore(steps, edit) {
    keepT0 = true; T0 = Date.now(); window.__abort = 0;
    var o = [];
    function say(s) { o.push(s); }
    try {
      await until(function () { return document.body && clean(document.body.innerText).length > 150 ? 1 : null; }, 20000, null);
      // settled: the number of elements stops changing
      var last = -1, same = 0;
      for (var k = 0; k < 30 && same < 3; k++) { var c = all().length; if (c == last) same++; else { same = 0; last = c; } await sleep(500); }
      say('URL ' + location.href);
      say('العنوان: ' + document.title + ' — عناصر: ' + last + ' — نص: ' + clean(document.body.innerText).length + ' حرف — ارتفاع: ' + document.documentElement.scrollHeight + ' — شاشة: ' + innerWidth + 'x' + innerHeight);
      say('أول الصفحة: ' + clean(document.body.innerText).slice(0, 700));
      var cap = 400, reported = false;
      steps = steps || [];
      for (var i = 0; i < steps.length; i++) {
        var st = steps[i] || {}, what = String(st.do || ''), v = String(st.v == null ? '' : st.v).trim();
        try { Pilot.progress(Math.round(10 + 80 * i / steps.length), 'استكشاف ' + (i + 1) + '/' + steps.length); } catch (e0) {}
        say(''); say('===== ' + (i + 1) + ') ' + what + (v ? ': ' + v : '') + ' =====');
        if (what == 'cap') { cap = Math.max(50, Math.min(3000, +v || 400)); say('الحد ' + cap); continue; }
        if (what == 'wait') { await sleep(Math.max(0.2, Math.min(15, +v || 1)) * 1000); say('انتظرت'); continue; }
        if (what == 'scroll') {
          if (v == 'فوق') { window.scrollTo(0, 0); xScrollers().forEach(function (s) { s.scrollTop = 0; }); await sleep(700); say('رجعت فوق'); continue; }
          var times = Math.max(1, Math.min(40, +v || 1)), h0 = document.documentElement.scrollHeight, n0 = all().length;
          for (var q = 0; q < times; q++) {
            window.scrollTo(0, document.documentElement.scrollHeight);
            xScrollers().forEach(function (s) { s.scrollTop = s.scrollHeight; });
            await sleep(1500);
          }
          say('مرّرت ' + times + ' — الارتفاع: ' + h0 + ' ← ' + document.documentElement.scrollHeight + ' — عناصر: ' + n0 + ' ← ' + all().length + ' — صناديق تمرير: ' + xScrollers().map(xDesc).join(' , '));
          continue;
        }
        if (what == 'count') { var f1 = xFind(v); say('الكل: ' + f1.list.length + ' — الظاهر: ' + f1.list.filter(vis).length); reported = true; continue; }
        if (what == 'write' || what == 'swap') {
          // a change that doesn't take ends the run there: nothing after it (the save) is pressed
          var ps = v.split('=>').map(function (x) { return x.trim(); }), fd = edit && xEditPage() ? xField(xFind(ps[0]).el) : null;
          if (!edit) { say('⛔ الكتابة ممنوعة في الاستكشاف'); break; }
          if (!fd || ps.length != (what == 'swap' ? 3 : 2) || (what == 'swap' && !ps[1])) { say('⛔ ما لقيت الحقل أو الأمر ناقص — وقفت هنا'); break; }
          var was = xVal(fd), put = ps[ps.length - 1], n9 = 1;
          if (what == 'swap') n9 = xSwap(fd, ps[1], put); else xPut(fd, put);
          await sleep(900);
          var now = xVal(xField(xFind(ps[0]).el) || fd);
          var took = what == 'write' ? clean(now) == clean(put) : n9 > 0 && now.indexOf(put) >= 0 && (put.indexOf(ps[1]) >= 0 || now.indexOf(ps[1]) < 0);
          if (!took) { say('⛔ ما ثبت التغيير — وقفت هنا (المواضع: ' + n9 + ')\nقبل: ' + was + '\nالحين: ' + now); break; }
          say('✏️ غيّرت ' + xDesc(fd) + (what == 'swap' ? ' (' + n9 + ' موضع): «' + ps[1] + '» ← «' + put + '»' : '') + '\n--- قبل ---\n' + was + '\n--- بعد ---\n' + now);
          L('✏️ ' + (what == 'swap' ? '«' + ps[1] + '» صارت «' + put + '»' : 'كان «' + was.slice(0, 150) + '» — صار «' + put.slice(0, 150) + '»'));
          reported = true; continue;
        }
        if (what == 'click' || what == 'tap' || what == 'hover') {
          var f2 = xFind(v), e = f2.el;
          if (!e) { say('⛔ ما لقيته (المطابق: ' + f2.list.length + ')'); if (edit) break; continue; }
          if (!onScreen(e)) { try { e.scrollIntoView({ block: 'center' }); } catch (x1) {} await sleep(450); }
          var before = location.href, shown = new Set(all().filter(vis));
          if (what == 'hover') {
            ['pointerover', 'pointerenter', 'mouseover', 'mouseenter', 'mousemove'].forEach(function (t) { try { e.dispatchEvent(new MouseEvent(t, { bubbles: !/enter$/.test(t), cancelable: true, view: window })); } catch (x2) {} });
            say('حومت على: ' + xLine(e));
          } else {
            var why = edit ? xEditSafe(e) : xSafe(e);
            if (why) { say('⛔ ما ضغطته — ممنوع: ' + why + ' — ' + xLine(e)); if (edit) break; continue; }
            if (edit) L('👆 ضغطت «' + clean(e.innerText || e.getAttribute('aria-label') || '').slice(0, 60) + '»');
            say('ضغطت: ' + xLine(e));
            if (what == 'tap') tap(e); else e.click();
          }
          await sleep(1800);
          say('بعدها — URL ' + (location.href == before ? 'نفسه' : location.href));
          // what came up: the elements shown now that weren't before, by their top-most boxes
          var fresh = all().filter(function (x) { return vis(x) && !shown.has(x); });
          var set = new Set(fresh);
          var tops = fresh.filter(function (x) { var p = x.parentNode; if (p && p.nodeType == 11) p = p.host; return !(p && set.has(p)); });
          say('ظهر ' + fresh.length + ' عنصر جديد في ' + tops.length + ' صندوق');
          tops.slice(0, 4).forEach(function (t, ti) { say('--- صندوق جديد ' + (ti + 1) + ': ' + xLine(t)); say(xHtml(t, 3000)); });
          continue;
        }
        if (what == 'html') {
          var mm = v.match(/^(.*?)(?:\s+(\d{3,6}))?$/), f3 = xFind(mm[1]);
          say('المطابق: ' + f3.list.length + (f3.el ? '' : ' — ⛔ ما لقيته'));
          if (f3.el) say(xHtml(f3.el, Math.min(60000, +(mm[2] || 4000))));
          reported = true; continue;
        }
        if (what == 'text') {
          var f4 = xFind(v);
          if (!f4.el) { say('⛔ ما لقيته (المطابق: ' + f4.list.length + ')'); continue; }
          say(String(f4.el.innerText || '').replace(/\n{2,}/g, '\n').slice(0, 3000));
          var vals = all(f4.el).filter(function (x) { return /^(INPUT|TEXTAREA|SELECT)$/.test(x.tagName) && x.value; }).slice(0, 60).map(function (x) { return '  ⌨ ' + xDesc(x) + ' = «' + String(x.value).slice(0, 80) + '»'; });
          if (vals.length) say(vals.join('\n'));
          reported = true; continue;
        }
        if (what == 'outline') { var rt = v ? xFind(v).el : document; if (!rt) { say('⛔ ما لقيت الجذر'); continue; } say(xOutline(rt, cap)); reported = true; continue; }
        if (what == 'repeats') { say(xRepeats()); reported = true; continue; }
        say('⚠️ خطوة ما أعرفها');
      }
      if (!reported) { say(''); say('===== شكل الصفحة ====='); say(xOutline(document, cap)); say(''); say('===== تكرارات ====='); say(xRepeats()); }
    } catch (err) { say('⛔ ' + err); }
    finally { keepT0 = false; try { Pilot.exploreEnd(o.join('\n')); } catch (e2) {} }
  }

  window.SP = { test: once(test), dump: dump, clearDraft: clearDraft, products: once(products), payment: once(payment), customer: once(customer), address: once(address), create: once(create), full: once(full), waybill: once(waybill), labelOnly: once(labelOnly), intlBatch: once(intlBatch), labelsBatch: once(labelsBatch), cancelBatch: once(cancelBatch), deleteBatch: once(deleteBatch), listStatus: once(listStatus), couriers: once(courierList), trackBatch: once(trackBatch), readProducts: once(readProducts), prodDelete: once(prodDelete), readCoupons: once(readCoupons), cpDelete: once(cpDelete), cpCreate: once(cpCreate), explore: once(explore), outlineDialog: outlineDialog, tryCloseRun: tryCloseRun, readBatch: once(readBatch), findRecent: findRecent, reprint: reprint, followList: once(followList), followBatch: once(followBatch), carts: once(carts), cartPhone: once(cartPhone) };
})();
