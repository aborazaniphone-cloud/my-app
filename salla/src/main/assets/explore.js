// «🧭 افهم سلة» v2 — injected into Salla's dashboard while it is being explored.
// __ex.sig()      the page's size (elements:text) — to know when it has finished building
// __ex.probe()    everything on the screen: element tree, text, fields, what can be pressed, API calls seen
// __ex.click(k)   presses one element found by probe — only if it is a «safe» one (moving around, not changing)
// Guards (installed by every call): confirm/alert/prompt answered «no», new windows and form submits stopped,
// and every request that could change something (POST/PUT/PATCH/DELETE) is blocked and written down.
(function () {
  if (window.__ex && window.__ex.v === 2) return;

  var DENY = new RegExp('(حذف|احذف|إلغاء|الغاء|ألغ|الغِ|حفظ|احفظ|إرسال|ارسال|أرسل|ارسل|تأكيد|أكد|اكد|دفع|ادفع|سداد|نشر|انشر|تفعيل|فعّل|إيقاف|ايقاف|أوقف|اوقف|تعطيل|عطّل|شراء|اشتر|اشتراك|ترقية|استرجاع|استرداد|طباعة|اطبع|تصدير|صدّر|تنزيل|تحميل|خروج|نعم|موافق|إنشاء|انشاء|أنشئ|انشئ|جديد|إضافة|اضافة|أضف|اضف|تحديث|حدّث|نسخ|تكرار|دمج|نقل|أرشفة|ارشفة|أرشف|إعادة|اعادة|رفض|قبول|اقبل|اعتماد|اعتمد|تطبيق|طبّق|ربط|اربط|فصل|تثبيت|ثبّت|إزالة|ازالة|أزل|شحن|اشحن|إصدار|اصدار|بوليصة|استيراد|رفع|ارفع|مسح|امسح|تغيير|غيّر|تعديل|عدّل|حالة|تواصل|اتصال|واتساب|رسالة|تذكير|ذكّر|كوبون|خصم|دعوة|تقييم|حجز|استلام|تسليم|delete|remove|cancel|save|send|submit|confirm|pay|publish|enable|disable|buy|subscribe|upgrade|refund|print|export|download|logout|log out|sign out|\\byes\\b|\\bok\\b|create|\\badd\\b|\\bnew\\b|update|import|upload|apply|install|ship|edit|duplicate|archive|restore|reset|copy)', 'i');
  var READ = /^(GET|HEAD|OPTIONS)$/i;

  function t(e) { return ((e && (e.innerText || e.textContent)) || '').replace(/\s+/g, ' ').trim(); }
  function vis(e) {
    if (!e || !e.getBoundingClientRect) return false;
    var r = e.getBoundingClientRect();
    if (r.width <= 0 || r.height <= 0) return false;
    var s = getComputedStyle(e);
    return s.visibility !== 'hidden' && s.display !== 'none' && s.opacity !== '0';
  }
  function pad(d) { return new Array(Math.min(d, 30) + 1).join(' '); }

  function install() {
    if (window.__exHooked) return;
    window.__exHooked = 1;
    window.__exNet = []; window.__exBlocked = []; window.__exDialogs = [];
    window.confirm = function (m) { __exDialogs.push('confirm (جاوبت لا): ' + m); return false; };
    window.alert = function (m) { __exDialogs.push('alert: ' + m); };
    window.prompt = function (m) { __exDialogs.push('prompt (ما كتبت شي): ' + m); return null; };
    window.open = function (u) { __exBlocked.push('نافذة جديدة: ' + u); return null; };
    document.addEventListener('submit', function (e) { e.preventDefault(); e.stopPropagation(); __exBlocked.push('إرسال نموذج: ' + (e.target && e.target.action)); }, true);
    if (navigator.sendBeacon) navigator.sendBeacon = function (u) { __exBlocked.push('beacon: ' + u); return false; };

    var of = window.fetch;
    if (of) window.fetch = function (input, init) {
      var url = typeof input === 'string' ? input : (input && input.url) || String(input);
      var m = String((init && init.method) || (input && input.method) || 'GET').toUpperCase();
      if (!READ.test(m)) {
        var body = init && typeof init.body === 'string' ? ' — ' + init.body.slice(0, 400) : '';
        __exBlocked.push(m + ' ' + url + body);
        return Promise.reject(new TypeError('blocked by «افهم سلة»'));
      }
      return of.apply(this, arguments).then(function (r) {
        try {
          var ct = r.headers.get('content-type') || '';
          var rec = { m: m, u: url, s: r.status, ct: ct };
          __exNet.push(rec);
          if (ct.indexOf('json') >= 0) r.clone().text().then(function (x) { rec.b = x.slice(0, 2000); }).catch(function () {});
        } catch (e) {}
        return r;
      });
    };
    var XO = XMLHttpRequest.prototype.open, XS = XMLHttpRequest.prototype.send;
    XMLHttpRequest.prototype.open = function (m, u) { this.__m = String(m).toUpperCase(); this.__u = String(u); return XO.apply(this, arguments); };
    XMLHttpRequest.prototype.send = function (body) {
      var x = this;
      if (!READ.test(x.__m || 'GET')) {
        __exBlocked.push(x.__m + ' ' + x.__u + (typeof body === 'string' ? ' — ' + body.slice(0, 400) : ''));
        try { x.abort(); } catch (e) {}
        return;
      }
      x.addEventListener('loadend', function () {
        try {
          var ct = x.getResponseHeader('content-type') || '';
          var rec = { m: x.__m, u: x.__u, s: x.status, ct: ct };
          if (ct.indexOf('json') >= 0 && (x.responseType === '' || x.responseType === 'text')) rec.b = String(x.responseText).slice(0, 2000);
          __exNet.push(rec);
        } catch (e) {}
      });
      return XS.apply(this, arguments);
    };
  }

  function label(e) {
    return (t(e) || e.getAttribute('aria-label') || e.getAttribute('title') || e.getAttribute('alt') || e.value || '').slice(0, 70);
  }

  /** Everything that can be pressed, each with a key (to find it again) and why it is not pressed, if so. */
  function cands() {
    var out = [], seen = {};
    var sel = 'a[href],button,[role=button],[role=tab],[role=menuitem],[role=link],[role=option],summary,[onclick]';
    document.querySelectorAll(sel).forEach(function (e) {
      if (!vis(e)) return;
      var lab = label(e);
      var raw = e.tagName === 'A' ? (e.getAttribute('href') || '') : '';
      var href = raw && raw.indexOf('javascript:') !== 0 && raw !== '#' ? e.href : '';
      var role = e.getAttribute('role') || '';
      var k = e.tagName + '|' + role + '|' + lab + '|' + href.replace(/[?#].*$/, '');
      if (seen[k]) return;
      seen[k] = 1;
      var why = '';
      if (!lab) why = 'بدون اسم';
      else if (DENY.test(lab) || DENY.test(e.getAttribute('aria-label') || '')) why = 'ممكن يغيّر شي';
      else if (e.type === 'submit' || (e.closest('form') && role !== 'tab')) why = 'داخل نموذج';
      else if (role === 'switch' || role === 'checkbox' || e.hasAttribute('aria-checked')) why = 'مفتاح تشغيل';
      else if (href && href.indexOf(location.origin) !== 0) why = 'موقع ثاني';
      var nav = !!e.closest('nav,aside,header,footer,[role=tablist],[role=navigation],[role=menu],[class*=sidebar],[class*=navbar],[class*=menu],[class*=tabs],[class*=bottom-bar],[class*=tabbar]');
      out.push({ k: k, lab: lab, href: href, why: why, nav: nav, el: e });
    });
    return out;
  }

  function fields() {
    var fs = [];
    document.querySelectorAll('input,select,textarea,[contenteditable=true]').forEach(function (f) {
      if (f.type === 'hidden' || !vis(f)) return;
      var lab = '';
      try { if (f.id) { var l = document.querySelector('label[for="' + CSS.escape(f.id) + '"]'); if (l) lab = t(l); } } catch (e) {}
      if (!lab) { var p = f.closest('label,.form-group,[class*=field],[class*=input]'); if (p) lab = t(p); }
      var d = { tag: f.tagName.toLowerCase(), type: f.type || '', name: f.name || '', id: f.id || '',
                label: lab.slice(0, 80), ph: (f.placeholder || '').slice(0, 80), value: f.type === 'password' ? '' : String(f.value || '').slice(0, 60) };
      if (f.tagName === 'SELECT') d.opts = [].slice.call(f.options, 0, 25).map(function (x) { return t(x).slice(0, 50); });
      fs.push(d);
    });
    return fs.slice(0, 80);
  }

  /** The element tree, short: tag#id.class[attrs] "own text"; plain wrappers skipped, long lists cut after 3. */
  function tree() {
    var lines = [], MAX = 350;
    var BORING = /^(p|m|px|py|mx|my|pt|pb|pl|pr|ps|pe|mt|mb|ml|mr|ms|me|w|h|min|max|text|bg|flex|grid|gap|items|justify|self|rounded|border|font|leading|tracking|shadow|overflow|relative|absolute|fixed|sticky|hidden|block|inline|col|row|space|z|top|bottom|left|right|inset|opacity|transition|duration|ease|cursor|truncate|whitespace|sm|md|lg|xl|dark|hover|focus)(-|:|$)/;
    function walk(e, d) {
      if (lines.length >= MAX) return;
      var tag = e.tagName.toLowerCase();
      if (/^(script|style|svg|noscript|link|meta|path|template|br|hr)$/.test(tag) || !vis(e)) return;
      var s = tag;
      if (e.id) s += '#' + e.id;
      var cls = (typeof e.className === 'string' ? e.className : '').trim().split(/\s+/)
        .filter(function (c) { return c && c.length < 32 && !BORING.test(c); }).slice(0, 3);
      if (cls.length) s += '.' + cls.join('.');
      ['role', 'name', 'type', 'placeholder', 'aria-label', 'data-testid', 'data-test', 'href', 'for'].forEach(function (a) {
        var v = e.getAttribute(a);
        if (v) s += '[' + a + '=' + v.slice(0, 60) + ']';
      });
      var own = '';
      for (var c = e.firstChild; c; c = c.nextSibling) if (c.nodeType === 3) own += c.nodeValue;
      own = own.replace(/\s+/g, ' ').trim();
      if (own) s += ' "' + own.slice(0, 80) + '"';
      var kids = [].slice.call(e.children);
      var plain = s === tag && kids.length === 1;
      if (!plain) lines.push(pad(d) + s);
      var nd = plain ? d : d + 1;
      var count = {};
      kids.forEach(function (k) {
        var key = k.tagName + '.' + (typeof k.className === 'string' ? k.className : '');
        count[key] = (count[key] || 0) + 1;
        if (count[key] <= 3) walk(k, nd);
        else if (count[key] === 4) lines.push(pad(nd) + '… (نفس الشكل يتكرر)');
      });
    }
    if (document.body) walk(document.body, 0);
    if (lines.length >= MAX) lines.push('… (الشجرة أطول — انقطعت هنا)');
    return lines.join('\n');
  }

  function drain(name) { var a = window[name] || []; window[name] = []; return a; }

  window.__ex = {
    v: 2,
    install: install,
    sig: function () {
      install();
      var b = document.body;
      return b ? b.getElementsByTagName('*').length + ':' + (b.innerText || '').length : '0';
    },
    probe: function () {
      install();
      try {
        var main = document.querySelector('main,[role=main]') || document.body;
        var cs = cands().map(function (c) { return { k: c.k, lab: c.lab, href: c.href, why: c.why, nav: c.nav }; });
        return JSON.stringify({
          url: location.href, title: document.title, sig: window.__ex.sig(),
          tree: tree(), text: t(main).slice(0, 4000), fields: fields(), cands: cs.slice(0, 150),
          net: drain('__exNet'), blocked: drain('__exBlocked'), dialogs: drain('__exDialogs')
        });
      } catch (err) {
        return JSON.stringify({ url: location.href, title: document.title, error: String(err), net: [], blocked: drain('__exBlocked'), dialogs: [] });
      }
    },
    click: function (k) {
      install();
      var all = cands();
      for (var i = 0; i < all.length; i++) {
        if (all[i].k !== k) continue;
        if (all[i].why) return 'ما ينضغط: ' + all[i].why;
        try { all[i].el.scrollIntoView({ block: 'center' }); } catch (e) {}
        all[i].el.click();
        return 'ok';
      }
      return 'ما لقيته في الصفحة';
    }
  };
})();
