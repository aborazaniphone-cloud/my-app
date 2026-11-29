// International orders: Salla's Arabic invoice turned into English in the page itself, before it is printed.
// window.__storeEn = the store's English name ('' = leave it).
(function () {
  if (window.__enDone) return JSON.stringify({ left: [], store: false, again: true });
  window.__enDone = 1;
  var D = [
    ['فاتورة ضريبية مبسطة', 'Simplified Tax Invoice'], ['فاتورة ضريبية', 'Tax Invoice'], ['فاتورة الطلب', 'Order Invoice'], ['فاتورة', 'Invoice'],
    ['رقم الفاتورة', 'Invoice No.'], ['تاريخ الفاتورة', 'Invoice Date'], ['رقم الطلب', 'Order No.'], ['تاريخ الطلب', 'Order Date'],
    ['حالة الطلب', 'Order Status'], ['قيد التنفيذ', 'Processing'], ['بإنتظار المراجعة', 'Under Review'], ['تم التنفيذ', 'Completed'],
    ['الرقم الضريبي', 'VAT No.'], ['رقم السجل التجاري', 'CR No.'], ['السجل التجاري', 'CR'],
    ['بيانات العميل', 'Customer Details'], ['معلومات العميل', 'Customer Details'], ['اسم العميل', 'Customer Name'], ['العميل', 'Customer'],
    ['المتجر الإلكتروني', 'Online Store'], ['المتجر الالكتروني', 'Online Store'], ['الإلكتروني', 'Online'], ['بيانات المتجر', 'Store Details'], ['معلومات المتجر', 'Store Details'], ['المتجر', 'Store'],
    ['عنوان الشحن', 'Shipping Address'], ['عنوان التوصيل', 'Shipping Address'], ['العنوان', 'Address'],
    ['رقم الجوال', 'Mobile'], ['رقم الهاتف', 'Phone'], ['الجوال', 'Mobile'], ['الهاتف', 'Phone'], ['البريد الإلكتروني', 'Email'],
    ['الدولة', 'Country'], ['المدينة', 'City'], ['الحي', 'District'], ['الشارع', 'Street'], ['الرمز البريدي', 'Postal Code'],
    ['شركة الشحن', 'Shipping Company'], ['شركة التوصيل', 'Shipping Company'], ['طريقة الشحن', 'Shipping Method'], ['رقم التتبع', 'Tracking No.'], ['رقم البوليصة', 'AWB No.'],
    ['طريقة الدفع', 'Payment Method'], ['بطاقة ائتمانية', 'Credit Card'], ['الدفع عند الاستلام', 'Cash on Delivery'], ['تحويل بنكي', 'Bank Transfer'],
    ['الطلب مدفوع', 'Paid'], ['غير مدفوع', 'Unpaid'], ['مدفوع', 'Paid'],
    ['المنتجات', 'Products'], ['المنتج', 'Product'], ['اسم المنتج', 'Product'], ['رمز المنتج', 'SKU'], ['الوصف', 'Description'],
    ['الكمية', 'Qty'], ['سعر الوحدة', 'Unit Price'], ['السعر', 'Price'], ['الوزن', 'Weight'], ['كجم', 'kg'],
    ['المجموع الفرعي', 'Subtotal'], ['إجمالي السلة', 'Cart Total'], ['المجموع', 'Subtotal'],
    ['تكلفة الشحن', 'Shipping'], ['رسوم الشحن', 'Shipping'], ['الشحن', 'Shipping'], ['رسوم الدفع عند الاستلام', 'COD Fee'],
    ['الخصم', 'Discount'], ['كوبون', 'Coupon'], ['ضريبة القيمة المضافة', 'VAT'], ['الضريبة', 'VAT'], ['شامل الضريبة', 'VAT incl.'],
    ['المبلغ الإجمالي', 'Total Amount'], ['الإجمالي', 'Total'], ['الاجمالي', 'Total'], ['المبلغ', 'Amount'], ['المتبقي', 'Remaining'],
    ['ر.س', 'SAR'], ['ريال سعودي', 'SAR'], ['ريال', 'SAR'],
    ['المملكة العربية السعودية', 'Saudi Arabia'], ['السعودية', 'Saudi Arabia'], ['الإمارات العربية المتحدة', 'United Arab Emirates'], ['الامارات', 'United Arab Emirates'], ['الإمارات', 'United Arab Emirates'],
    ['الكويت', 'Kuwait'], ['قطر', 'Qatar'], ['البحرين', 'Bahrain'], ['سلطنة عمان', 'Oman'], ['عمان', 'Oman'], ['الأردن', 'Jordan'], ['الاردن', 'Jordan'], ['مصر', 'Egypt'], ['العراق', 'Iraq'], ['لبنان', 'Lebanon'],
    ['شكراً لتسوقكم', 'Thank you for shopping with us'], ['شكرا لتسوقكم', 'Thank you for shopping with us'], ['شكرا لك', 'Thank you'], ['شكراً لك', 'Thank you'],
    ['ملاحظات', 'Notes'], ['التاريخ', 'Date'], ['الوقت', 'Time'], ['الرقم', 'No.'], ['الاسم', 'Name'], ['من', 'From'], ['إلى', 'To'],
    ['يناير', 'Jan'], ['فبراير', 'Feb'], ['مارس', 'Mar'], ['أبريل', 'Apr'], ['مايو', 'May'], ['يونيو', 'Jun'], ['يوليو', 'Jul'], ['أغسطس', 'Aug'], ['سبتمبر', 'Sep'], ['أكتوبر', 'Oct'], ['نوفمبر', 'Nov'], ['ديسمبر', 'Dec'],
    ['أيام', 'days'], ['ايام', 'days'], ['يوم', 'day'], ['حي', 'District'], ['ص', 'AM'], ['م', 'PM']
  ];
  D.sort(function (a, b) { return b[0].length - a[0].length; });
  var AR = /[؀-ۿ]/;
  function esc(s) { return s.replace(/[.*+?^${}()|[\]\\]/g, '\\$&'); }
  // whole words only (an Arabic letter must not touch the match on either side)
  var RX = D.map(function (p) { return [new RegExp('(^|[^ء-ي])' + esc(p[0]) + '(?![ء-ي])', 'g'), p[1]]; });
  function tr(s) {
    s = s.replace(/[٠-٩]/g, function (d) { return String(d.charCodeAt(0) - 0x660); })
         .replace(/[۰-۹]/g, function (d) { return String(d.charCodeAt(0) - 0x6F0); })
         .replace(/٫/g, '.').replace(/٬/g, ',').replace(/،/g, ',').replace(/؛/g, ';').replace(/[‏‎؜]/g, '');
    if (!AR.test(s)) return s;
    for (var i = 0; i < RX.length; i++) s = s.replace(RX[i][0], function (m, pre) { return pre + RX[i][1]; });
    return s;
  }
  var nodes = [], w = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT, null);
  while (w.nextNode()) nodes.push(w.currentNode);
  var left = [];
  nodes.forEach(function (n) {
    var t = n.nodeValue; if (!t || !t.trim()) return;
    var u = tr(t); if (u !== t) n.nodeValue = u;
    if (AR.test(n.nodeValue)) left.push(n);
  });
  // the store's name: the first Arabic text still left near the top of the page
  var store = (window.__storeEn || '').trim(), storeDone = false;
  if (store) {
    for (var k = 0; k < left.length; k++) {
      var el = left[k].parentElement; if (!el) continue;
      var r = el.getBoundingClientRect();
      if (r.top < 350 && left[k].nodeValue.trim().length <= 60) { left[k].nodeValue = store; storeDone = true; left.splice(k, 1); break; }
    }
    document.title = store;
  }
  // the store's address (a line still with Arabic and ending in «SA»): the English one from the settings
  var addr = (window.__storeAddrEn || '').trim();
  if (addr) left = left.filter(function (n) {
    if (/\bSA\s*$/.test(n.nodeValue.trim()) || /Jeddah|جدة/.test(n.nodeValue)) { n.nodeValue = addr; return false; }
    return true;
  });
  ['input', 'textarea'].forEach(function (tg) { [].forEach.call(document.querySelectorAll(tg), function (e) { if (e.value) e.value = tr(e.value); if (e.placeholder) e.placeholder = tr(e.placeholder); }); });
  [].forEach.call(document.querySelectorAll('[alt],[title]'), function (e) { if (e.alt) e.alt = tr(e.alt); if (e.title) e.title = tr(e.title); });
  // left to right, like an English invoice
  document.documentElement.setAttribute('dir', 'ltr'); document.documentElement.setAttribute('lang', 'en');
  [].forEach.call(document.querySelectorAll('[dir]'), function (e) { e.setAttribute('dir', 'ltr'); });
  var st = document.createElement('style');
  st.textContent = 'html,body{direction:ltr!important}*{direction:ltr}';
  document.head.appendChild(st);
  return JSON.stringify({ left: left.map(function (n) { return n.nodeValue.trim(); }).filter(function (x, i, a) { return x && a.indexOf(x) == i; }).slice(0, 25), store: storeDone });
})();
