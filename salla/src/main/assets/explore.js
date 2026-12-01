// «🧭 افهم سلة»: reads the open page only — its menus, links, buttons, fields, tables, tabs and some text.
// Nothing is clicked, typed or submitted. Long numbers (phones, order numbers) and e-mails are masked.
(function () {
  try {
    function t(e) { return ((e && (e.innerText || e.textContent)) || '').replace(/\s+/g, ' ').trim(); }
    function mask(s) {
      return String(s || '').replace(/[0-9٠-٩]{6,}/g, '#').replace(/[^\s@]+@[^\s@]+\.[a-z]{2,}/gi, '@');
    }
    function uniq(arr, v) { if (v && arr.indexOf(v) < 0) arr.push(v); }
    var o = { url: location.href, title: document.title };

    var hs = [];
    document.querySelectorAll('h1,h2,h3,h4').forEach(function (e) { var x = mask(t(e)); if (x.length < 120) uniq(hs, x); });
    o.h = hs.slice(0, 30);

    var links = [], seen = {};
    document.querySelectorAll('a[href]').forEach(function (a) {
      var h = a.href;
      if (!h || h.indexOf('javascript:') === 0 || h.indexOf('mailto:') === 0 || h.indexOf('tel:') === 0) return;
      var x = mask(t(a) || a.getAttribute('title') || a.getAttribute('aria-label') || '').slice(0, 80);
      var k = h + '|' + x;
      if (seen[k]) return;
      seen[k] = 1;
      var nav = !!a.closest('nav,aside,header,[class*=sidebar],[class*=side-menu],[class*=menu],[role=navigation]');
      links.push({ t: x, u: h, n: nav ? 1 : 0 });
    });
    o.links = links.slice(0, 300);

    var bs = [];
    document.querySelectorAll('button,[role=button],input[type=submit],input[type=button]').forEach(function (b) {
      uniq(bs, mask(t(b) || b.value || b.getAttribute('aria-label') || b.title || '').slice(0, 60));
    });
    o.buttons = bs.slice(0, 80);

    var fs = [];
    document.querySelectorAll('input,select,textarea').forEach(function (f) {
      if (f.type === 'hidden' || f.type === 'password') return;
      var lab = '';
      try { if (f.id) { var l = document.querySelector('label[for="' + CSS.escape(f.id) + '"]'); if (l) lab = t(l); } } catch (e) {}
      if (!lab) { var p = f.closest('label,.form-group,[class*=field],[class*=input]'); if (p) lab = t(p); }
      var d = { tag: f.tagName.toLowerCase(), type: f.type || '', name: f.name || '',
                label: mask(lab).slice(0, 60), ph: mask(f.placeholder || '').slice(0, 60) };
      if (f.tagName === 'SELECT') d.opts = [].slice.call(f.options, 0, 15).map(function (x) { return mask(t(x)).slice(0, 40); });
      fs.push(d);
    });
    o.fields = fs.slice(0, 60);

    var tb = [];
    document.querySelectorAll('table').forEach(function (tab) {
      var th = [].map.call(tab.querySelectorAll('th'), function (e) { return t(e).slice(0, 30); }).filter(Boolean);
      if (th.length) tb.push(th.slice(0, 15));
    });
    o.tables = tb.slice(0, 5);

    var tabs = [];
    document.querySelectorAll('[role=tab],.nav-tabs a,.tabs a,[class*=tab-item]').forEach(function (e) { uniq(tabs, mask(t(e)).slice(0, 40)); });
    o.tabs = tabs.slice(0, 30);

    var main = document.querySelector('main,[role=main],.main-content,.content') || document.body;
    // customers' names live in the orders / customers lists: their text is left out
    o.text = /\/(orders|customers)(\/|$|\?)/.test(location.pathname + '/') ? '' : mask(t(main)).slice(0, 900);
    return JSON.stringify(o);
  } catch (err) {
    return JSON.stringify({ url: location.href, title: document.title, error: String(err) });
  }
})()
