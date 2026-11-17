"""
📄 عرض سعر PDF
تكتب الأصناف بأي طريقة، والبوت يرتبها ويطلع لك عرض سعر PDF باسم محلك.

مثال:
  للعميل: أبو فهد
  كمبودي 2 تولة 350
  مروكي سوبر 1 كيلو 18000
  دهن هندي 3 تولة 900
  خصم 5%
"""

import io
import json
import os
import re
from datetime import datetime, timedelta, timezone

import arabic_reshaper
from bidi.algorithm import get_display
from reportlab.lib import colors
from reportlab.lib.pagesizes import A4
from reportlab.lib.units import mm
from reportlab.pdfbase import pdfmetrics
from reportlab.pdfbase.ttfonts import TTFont
from reportlab.pdfgen import canvas

HERE = os.path.dirname(os.path.abspath(__file__))
pdfmetrics.registerFont(TTFont("Amiri", os.path.join(HERE, "fonts", "Amiri-Regular.ttf")))
pdfmetrics.registerFont(TTFont("Amiri-Bold", os.path.join(HERE, "fonts", "Amiri-Bold.ttf")))

SHOP_NAME = os.environ.get("SHOP_NAME", "محل العود")
SHOP_PHONE = os.environ.get("SHOP_PHONE", "")
VALID_DAYS = int(os.environ.get("QUOTE_VALID_DAYS", "7"))

KSA = timezone(timedelta(hours=3))
AR_DIGITS = str.maketrans("٠١٢٣٤٥٦٧٨٩٫٬", "0123456789.,")

HELP = (
    "📄 *عرض سعر*\n\n"
    "اكتب الأصناف كل صنف في سطر: *الاسم، الكمية، الوحدة، سعر الوحدة*.\n"
    "ولو تبي، أضف اسم العميل ونسبة الخصم. مثال:\n\n"
    "```\n"
    "للعميل: أبو فهد\n"
    "كمبودي 2 تولة 350\n"
    "مروكي سوبر 1 كيلو 18000\n"
    "دهن هندي 3 تولة 900\n"
    "خصم 5%\n"
    "```\n"
    "وأرسل لك عرض السعر PDF جاهز ترسله للزبون."
)

PARSE_PROMPT = """حوّل طلب عرض السعر التالي إلى JSON فقط، بدون أي كلام ثاني، بهذا الشكل:
{"customer": "اسم العميل أو فاضي",
 "currency": "SAR أو IDR",
 "items": [{"name": "اسم الصنف", "qty": رقم, "unit": "تولة/كيلو/جرام/حبة/علبة...", "price": سعر الوحدة رقم}],
 "discount_percent": رقم أو 0,
 "notes": "ملاحظات إضافية أو فاضي"}
قواعد: الأرقام العربية حوّلها لإنجليزية. price هو سعر الوحدة الواحدة؛ إذا ذُكر المجموع صراحة فاقسمه على الكمية.
"ألف" = 1000، "مليون" = 1000000. لو العملة غير مذكورة فهي SAR. لو الكمية غير مذكورة فهي 1.
النص:
"""


# ───────── تحليل النص ─────────
def _num(s: str) -> float:
    return float(s.translate(AR_DIGITS).replace(",", ""))


def parse_simple(text: str) -> dict:
    """محلل احتياطي بدون ذكاء اصطناعي: سطر = اسم كمية [وحدة] سعر."""
    t = text.translate(AR_DIGITS)
    data = {"customer": "", "currency": "SAR", "items": [], "discount_percent": 0, "notes": ""}
    if re.search(r"روبي|rp|idr", t, re.I):
        data["currency"] = "IDR"
    for line in t.splitlines():
        line = line.strip(" -•*\t")
        if not line:
            continue
        m = re.match(r"(?:لل?عميل|العميل|الزبون|للزبون)\s*[:：]?\s*(.+)", line)
        if m:
            data["customer"] = m.group(1).strip()
            continue
        m = re.search(r"خصم\s*(\d+(?:\.\d+)?)\s*%?", line)
        if m:
            data["discount_percent"] = float(m.group(1))
            continue
        nums = list(re.finditer(r"\d[\d,]*(?:\.\d+)?", line))
        if not nums:
            continue
        name = line[: nums[0].start()].strip(" :-")
        if len(nums) >= 2:
            qty = _num(nums[0].group())
            price = _num(nums[-1].group())
            unit = line[nums[0].end(): nums[-1].start()].strip(" :-×x*")
            unit = re.sub(r"(^|\s)(بـ|ب|بسعر|سعر|الواحد[ةه]?)(\s|$)", " ", unit).strip()
        else:
            qty, price, unit = 1.0, _num(nums[0].group()), ""
        unit = re.sub(r"\s*(ريال|روبية|ر\.?س|rp|idr)\s*", "", unit, flags=re.I).strip()
        if name:
            data["items"].append({"name": name, "qty": qty, "unit": unit, "price": price})
    return data


async def parse_with_ai(text: str, ask_text) -> dict:
    """يحاول بالذكاء الاصطناعي أولًا، ولو فشل يستخدم المحلل البسيط."""
    try:
        raw = await ask_text(PARSE_PROMPT + text)
        raw = raw.strip()
        raw = raw[raw.find("{"): raw.rfind("}") + 1]
        data = json.loads(raw)
        items = [
            {
                "name": str(i.get("name", "")).strip(),
                "qty": float(i.get("qty") or 1),
                "unit": str(i.get("unit") or "").strip(),
                "price": float(i.get("price") or 0),
            }
            for i in data.get("items", [])
            if str(i.get("name", "")).strip()
        ]
        if items:
            return {
                "customer": str(data.get("customer") or "").strip(),
                "currency": "IDR" if str(data.get("currency", "")).upper() == "IDR" else "SAR",
                "items": items,
                "discount_percent": float(data.get("discount_percent") or 0),
                "notes": str(data.get("notes") or "").strip(),
            }
    except Exception:
        pass
    return parse_simple(text)


# ───────── الأرقام ─────────
def money(n: float) -> str:
    return f"{n:,.0f}" if abs(n - round(n)) < 0.005 else f"{n:,.2f}"


def qty_str(n: float) -> str:
    return f"{n:g}"


def totals(data: dict) -> tuple[float, float, float]:
    subtotal = sum(i["qty"] * i["price"] for i in data["items"])
    disc = subtotal * data.get("discount_percent", 0) / 100
    return subtotal, disc, subtotal - disc


def cur_name(data: dict) -> str:
    return "روبية" if data["currency"] == "IDR" else "ريال"


def summary_text(data: dict, number: str) -> str:
    sub, disc, total = totals(data)
    c = cur_name(data)
    lines = [f"📄 *عرض سعر رقم {number}*"]
    if data["customer"]:
        lines.append(f"العميل: {data['customer']}")
    lines.append("")
    for i in data["items"]:
        lines.append(f"• {i['name']}: {qty_str(i['qty'])} {i['unit']} × {money(i['price'])} = {money(i['qty'] * i['price'])}")
    lines.append("")
    if disc:
        lines.append(f"المجموع: {money(sub)} {c}")
        lines.append(f"الخصم {qty_str(data['discount_percent'])}٪: −{money(disc)} {c}")
    lines.append(f"*الإجمالي: {money(total)} {c}*")
    return "\n".join(lines)


# ───────── رسم الـ PDF ─────────
def ar(text: str) -> str:
    return get_display(arabic_reshaper.reshape(str(text)))


GOLD = colors.HexColor("#8B5A2B")
DARK = colors.HexColor("#3B2414")
LIGHT = colors.HexColor("#F6EFE6")
LINE = colors.HexColor("#D9C7B0")


def build_pdf(data: dict, number: str) -> bytes:
    buf = io.BytesIO()
    W, H = A4
    c = canvas.Canvas(buf, pagesize=A4)
    c.setTitle(f"Quote {number}")
    R = W - 18 * mm  # الهامش اليمين
    L = 18 * mm

    def rtext(x, y, s, font="Amiri", size=12, color=DARK):
        c.setFont(font, size)
        c.setFillColor(color)
        c.drawRightString(x, y, ar(s))

    def ltext(x, y, s, font="Amiri", size=12, color=DARK):
        c.setFont(font, size)
        c.setFillColor(color)
        c.drawString(x, y, ar(s))

    def ctext(x, y, s, font="Amiri", size=12, color=DARK):
        c.setFont(font, size)
        c.setFillColor(color)
        c.drawCentredString(x, y, ar(s))

    # ── الترويسة
    c.setFillColor(DARK)
    c.rect(0, H - 42 * mm, W, 42 * mm, stroke=0, fill=1)
    rtext(R, H - 20 * mm, SHOP_NAME, "Amiri-Bold", 26, colors.white)
    if SHOP_PHONE:
        rtext(R, H - 30 * mm, f"جوال: {SHOP_PHONE}", "Amiri", 12, colors.HexColor("#E8D9C5"))
    ltext(L, H - 20 * mm, "عرض سعر", "Amiri-Bold", 22, colors.HexColor("#E8C48A"))

    # ── بيانات العرض
    now = datetime.now(KSA)
    y = H - 56 * mm
    rtext(R, y, f"رقم العرض: {number}", "Amiri-Bold", 12)
    ltext(L, y, f"التاريخ: {now:%Y/%m/%d}", "Amiri", 12)
    y -= 8 * mm
    if data["customer"]:
        rtext(R, y, f"العميل: {data['customer']}", "Amiri", 12)
    ltext(L, y, f"صالح حتى: {(now + timedelta(days=VALID_DAYS)):%Y/%m/%d}", "Amiri", 12)

    # ── الجدول (من اليمين لليسار)
    cols = [  # (العنوان، العرض)
        ("م", 10 * mm),
        ("الصنف", 64 * mm),
        ("الكمية", 30 * mm),
        ("سعر الوحدة", 35 * mm),
        ("المجموع", W - 36 * mm - 139 * mm),
    ]
    xs, x = [], R
    for _, w in cols:
        xs.append((x - w, x))
        x -= w

    row_h = 10 * mm
    y -= 14 * mm
    c.setFillColor(GOLD)
    c.rect(L, y - 3 * mm, R - L, row_h, stroke=0, fill=1)
    for (title, _), (x0, x1) in zip(cols, xs):
        ctext((x0 + x1) / 2, y, title, "Amiri-Bold", 12, colors.white)

    cur = cur_name(data)
    for n, it in enumerate(data["items"], 1):
        y -= row_h
        if y < 60 * mm:  # صفحة جديدة لو الأصناف كثيرة
            c.showPage()
            y = H - 30 * mm
        if n % 2 == 0:
            c.setFillColor(LIGHT)
            c.rect(L, y - 3 * mm, R - L, row_h, stroke=0, fill=1)
        vals = [
            str(n),
            it["name"],
            f"{qty_str(it['qty'])} {it['unit']}".strip(),
            money(it["price"]),
            money(it["qty"] * it["price"]),
        ]
        for i, (v, (x0, x1)) in enumerate(zip(vals, xs)):
            if i == 1:
                rtext(x1 - 2 * mm, y, v, "Amiri", 12)
            else:
                ctext((x0 + x1) / 2, y, v, "Amiri", 12)
    c.setStrokeColor(LINE)
    c.line(L, y - 4 * mm, R, y - 4 * mm)

    # ── المجاميع
    sub, disc, total = totals(data)
    y -= 14 * mm
    box_l = L
    box_r = L + 80 * mm
    if disc:
        rtext(box_r, y, f"المجموع: {money(sub)} {cur}", "Amiri", 12)
        y -= 7 * mm
        rtext(box_r, y, f"الخصم ({qty_str(data['discount_percent'])}%): {money(disc)} {cur}", "Amiri", 12)
        y -= 9 * mm
    c.setFillColor(DARK)
    c.roundRect(box_l, y - 4 * mm, box_r - box_l, 12 * mm, 2 * mm, stroke=0, fill=1)
    ctext((box_l + box_r) / 2, y, f"الإجمالي: {money(total)} {cur}", "Amiri-Bold", 15, colors.white)

    # ── ملاحظات
    y -= 18 * mm
    notes = [f"الأسعار بال{cur}.", f"العرض صالح لمدة {VALID_DAYS} أيام من تاريخه."]
    if data.get("notes"):
        notes.insert(0, data["notes"])
    rtext(R, y, "ملاحظات:", "Amiri-Bold", 12, GOLD)
    for note in notes:
        y -= 7 * mm
        rtext(R, y, f"• {note}", "Amiri", 11)

    # ── التذييل
    c.setStrokeColor(LINE)
    c.line(L, 22 * mm, R, 22 * mm)
    ctext(W / 2, 15 * mm, f"{SHOP_NAME} — شكرًا لثقتكم", "Amiri", 11, GOLD)

    c.showPage()
    c.save()
    return buf.getvalue()


def new_number() -> str:
    return datetime.now(KSA).strftime("%y%m%d%H%M")
