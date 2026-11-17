"""
🧮 حاسبة التولة
تكتب السعر بأي وحدة وأي عملة، وتطلع لك الأسعار بكل الوحدات بالريال والروبية.

أمثلة:
  50000                      → ٥٠ ألف ريال للكيلو
  كيلو 50 مليون روبية
  تولة 350
  جرام 30 ريال
  اوقية 900
"""

import os
import re
import time

import httpx

# أوزان الوحدات بالجرام (التولة قابلة للتعديل من متغير البيئة)
TOLA_G = float(os.environ.get("TOLA_GRAMS", "11.66"))
OUNCE_G = 28.35

UNITS = {
    "kilo": ("الكيلو", 1000.0, "للكيلو"),
    "tola": ("التولة", TOLA_G, "للتولة"),
    "gram": ("الجرام", 1.0, "للجرام"),
    "ounce": ("الأوقية", OUNCE_G, "للأوقية"),
}

UNIT_WORDS = [
    ("tola", r"تول|tola"),
    ("ounce", r"اوقي|أوقي|اونص|أونص|ounce|oz"),
    ("gram", r"جرام|غرام|جم\b|gram|\bg\b|gr\b"),
    ("kilo", r"كيلو|كجم|كغ|kg|kilo"),
]

AR_DIGITS = str.maketrans("٠١٢٣٤٥٦٧٨٩٫٬", "0123456789.,")

# ───────── سعر الصرف ─────────
_rate_cache = {"value": None, "at": 0.0}
MANUAL_RATE = {"value": None}  # يتغير بأمر /rate


async def idr_per_sar() -> float | None:
    """كم روبية = ١ ريال. يجيبه من النت ويخزنه ٦ ساعات."""
    if MANUAL_RATE["value"]:
        return MANUAL_RATE["value"]
    env = os.environ.get("IDR_PER_SAR")
    if env:
        return float(env)
    if _rate_cache["value"] and time.time() - _rate_cache["at"] < 6 * 3600:
        return _rate_cache["value"]
    try:
        async with httpx.AsyncClient(timeout=10) as c:
            r = await c.get("https://open.er-api.com/v6/latest/SAR")
            v = float(r.json()["rates"]["IDR"])
        _rate_cache.update(value=v, at=time.time())
        return v
    except Exception:
        return _rate_cache["value"]


# ───────── تحليل النص ─────────
def parse_amount(text: str) -> float | None:
    t = text.translate(AR_DIGITS).lower().replace(",", "")
    m = re.search(r"\d+(?:\.\d+)?", t)
    if not m:
        return None
    n = float(m.group())
    rest = t[m.end():m.end() + 15]
    if re.search(r"مليار|billion", rest):
        n *= 1_000_000_000
    elif re.search(r"مليون|ملايين|million|\bm\b|juta", rest):
        n *= 1_000_000
    elif re.search(r"الف|ألف|آلاف|الاف|k\b|ribu|rb\b", rest):
        n *= 1_000
    return n


def parse_unit(text: str) -> str:
    t = text.lower()
    for key, pat in UNIT_WORDS:
        if re.search(pat, t):
            return key
    return "kilo"


def parse_currency(text: str) -> str:
    t = text.lower()
    if re.search(r"روبي|روبيه|rp|idr|rupiah", t):
        return "IDR"
    return "SAR"


def looks_like_calc(text: str) -> bool:
    return parse_amount(text) is not None and "\n" not in text.strip()


def fmt(n: float) -> str:
    if n >= 100:
        return f"{n:,.0f}"
    if n >= 1:
        return f"{n:,.2f}".rstrip("0").rstrip(".")
    return f"{n:,.3f}".rstrip("0").rstrip(".")


async def calculate(text: str) -> str:
    amount = parse_amount(text)
    if amount is None:
        return HELP
    unit = parse_unit(text)
    cur = parse_currency(text)
    per_gram = amount / UNITS[unit][1]

    rate = await idr_per_sar()

    lines = [f"🧮 *حاسبة التولة*", f"المدخل: {fmt(amount)} {'روبية' if cur == 'IDR' else 'ريال'} {UNITS[unit][2]}", ""]
    for key in ("kilo", "tola", "gram", "ounce"):
        label, grams, _ = UNITS[key]
        price = per_gram * grams
        if cur == "SAR":
            sar, idr = price, (price * rate if rate else None)
        else:
            idr, sar = price, (price / rate if rate else None)
        row = f"• *{label}*: "
        row += f"{fmt(sar)} ريال" if sar is not None else ""
        if idr is not None:
            row += f"  |  {fmt(idr)} روبية"
        lines.append(row)

    lines.append("")
    lines.append(f"_التولة = {fmt(TOLA_G)} جرام، الأوقية = {fmt(OUNCE_G)} جرام_")
    if rate:
        lines.append(f"_الصرف: ١ ريال = {fmt(rate)} روبية_")
    else:
        lines.append("_ما قدرت أجيب سعر الصرف، حدده بـ /rate 4300_")
    return "\n".join(lines)


HELP = (
    "🧮 *حاسبة التولة*\n\n"
    "اكتب السعر والوحدة والعملة، مثل:\n"
    "`50000` ← ٥٠ ألف ريال للكيلو\n"
    "`كيلو 50 مليون روبية`\n"
    "`تولة 350`\n"
    "`جرام 30 ريال`\n\n"
    "وأعطيك سعر الكيلو والتولة والجرام والأوقية بالريال والروبية.\n"
    "لو تبي تحدد سعر الصرف بنفسك: `/rate 4300` (يعني ١ ريال = ٤٣٠٠ روبية)"
)
