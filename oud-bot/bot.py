"""
بوت العود — Telegram (نسخة مجانية)
قائمة أزرار فيها:
  🪵 فحص الجودة    — صورة قطعة عود → تقييم مبدئي بالذكاء الاصطناعي
  🧮 حاسبة التولة  — سعر بأي وحدة/عملة → كيلو، تولة، جرام، أوقية بالريال والروبية
  📄 عرض سعر       — الأصناف كنص → عرض سعر PDF باسم المحل

الذكاء الاصطناعي: Google Gemini (الباقة المجانية)
يشتغل على Render (Webhook) أو على الجوال/Termux (Polling)
"""

import asyncio
import io
import logging
import os
import secrets

from google import genai
from google.genai import types
from telegram import ReplyKeyboardMarkup, Update
from telegram.constants import ChatAction, ParseMode
from telegram.ext import (
    Application,
    CommandHandler,
    ContextTypes,
    MessageHandler,
    filters,
)

import quote_pdf
import tola

# ───────── الإعدادات (من متغيرات البيئة) ─────────
TELEGRAM_TOKEN = os.environ["TELEGRAM_TOKEN"]
GEMINI_API_KEY = os.environ["GEMINI_API_KEY"]

# الموديلات بالترتيب: لو الأول ما اشتغل يجرب اللي بعده
MODELS = [
    m.strip()
    for m in os.environ.get(
        "GEMINI_MODELS", "gemini-3.8-flash,gemini-flash-latest,gemini-2.5-flash"
    ).split(",")
    if m.strip()
]

# أرقام المستخدمين المسموح لهم (اختياري) مفصولة بفواصل: 12345,67890
ALLOWED = {
    int(x) for x in os.environ.get("ALLOWED_USERS", "").replace(" ", "").split(",") if x
}

# رابط السيرفر (Render يعطيه تلقائيًا). لو موجود نشتغل Webhook، لو لا Polling
BASE_URL = os.environ.get("WEBHOOK_URL") or os.environ.get("RENDER_EXTERNAL_URL")
PORT = int(os.environ.get("PORT", "10000"))

logging.basicConfig(
    format="%(asctime)s | %(levelname)s | %(message)s", level=logging.INFO
)
logging.getLogger("httpx").setLevel(logging.WARNING)
log = logging.getLogger("oud-bot")

client = genai.Client(api_key=GEMINI_API_KEY)

# ───────── القائمة ─────────
BTN_QUALITY = "🪵 فحص الجودة"
BTN_TOLA = "🧮 حاسبة التولة"
BTN_QUOTE = "📄 عرض سعر"
MENU = ReplyKeyboardMarkup(
    [[BTN_QUALITY], [BTN_TOLA, BTN_QUOTE]], resize_keyboard=True, is_persistent=True
)

WELCOME = (
    "هلا والله 👋\n"
    "أنا *بوت العود* 🪵 اختر من القائمة تحت:\n\n"
    "🪵 *فحص الجودة*: أرسل صورة قطعة عود وأعطيك تقييم مبدئي.\n"
    "🧮 *حاسبة التولة*: اكتب السعر، وأحوله لكيلو وتولة وجرام وأوقية بالريال والروبية.\n"
    "📄 *عرض سعر*: اكتب الأصناف، وأطلع لك عرض سعر PDF.\n\n"
    "💡 تقدر ترسل صورة عود في أي وقت وأفحصها مباشرة."
)

QUALITY_HELP = (
    "🪵 *فحص الجودة*\n\n"
    "📸 أرسل صورة قطعة العود، ولو تبي اكتب معها معلومات مثل:\n"
    "`كاليمانتان، ٥ جرام، يغطس بالماء`\n\n"
    "💡 *لأفضل نتيجة:*\n"
    "• صوّر في ضوء النهار وعلى خلفية بيضاء\n"
    "• صورة قريبة تبين العروق\n\n"
    "⚠️ التقييم مبدئي من الصورة فقط."
)

QUALITY_PROMPT = """أنت خبير في تقييم العود (الأقاروود / Agarwood) بخبرة طويلة في أسواق الخليج وإندونيسيا.
مهمتك: تقييم مبدئي لقطعة عود من الصورة فقط، بلهجة خليجية واضحة ومختصرة.

افحص وقيّم:
1. نوع القطعة: قطع / شظايا / دقة / بخور / كتلة كاملة / نشارة.
2. اللون: (أسود، بني غامق، بني فاتح، أصفر، مخضر...) ومدى تجانسه.
3. التعريق ونسبة الدهن: كثافة العروق الداكنة، توزيعها، هل الدهن متشبع أو سطحي.
4. الخشب الأبيض: نسبة الأجزاء الخالية من الدهن.
5. علامات الغش المحتملة: صبغ، حقن، تدهين بزيت، شمع، لمعان غير طبيعي، أوزان مضافة (رمل/معدن)، تجانس لون مبالغ فيه، حواف مقصوصة حديثًا بلون مختلف عن الداخل.
6. المصدر المحتمل (كاليمانتان، سومطرة، بابوا/مروكي، سيلانجان، تيرنات، كمبودي، هندي...) — اذكره كاحتمال مع درجة ثقة، لأن الصورة وحدها ما تكفي للجزم.
7. الدرجة التقريبية: (دبل سوبر / سوبر / A / B / C / تجاري).

قواعد مهمة:
- كن صريح: إذا الصورة مو واضحة أو الإضاءة سيئة قلها، واطلب صورة أفضل.
- إذا الصورة ما فيها عود أصلًا، قل ذلك بلطف.
- لا تعطي سعر نهائي؛ ممكن تذكر فئة سعرية تقريبية فقط إذا كنت واثق، مع التنبيه أن السعر يختلف بالسوق.
- دايمًا ذكّر أن التقييم مبدئي، وأن الحكم النهائي يكون بالحرق والشم والغطس بالماء والوزن.

صيغة الرد (التزم بها، بدون مقدمات):
🪵 *النوع:* ...
🎨 *اللون:* ...
🧬 *التعريق والدهن:* ... (نسبة تقديرية للدهن ٪)
⚪ *الخشب الأبيض:* ...
⚠️ *علامات غش:* ... (أو: لا توجد علامات واضحة)
🌏 *المصدر المحتمل:* ... (ثقة: منخفضة/متوسطة/عالية)
⭐ *الدرجة المتوقعة:* ...
📊 *التقييم العام:* X/10
💡 *نصيحة:* (فحص إضافي مقترح أو طريقة تصوير أفضل)
"""



def allowed(update: Update) -> bool:
    return not ALLOWED or (update.effective_user and update.effective_user.id in ALLOWED)


# ───────── Gemini ─────────
async def ask_gemini(contents, system: str | None = None, max_tokens: int = 8000) -> str:
    """يرسل الطلب لـ Gemini ويجرب الموديلات بالترتيب لو واحد فشل أو طوّل."""
    last_err = None
    for model in MODELS:
        try:
            resp = await asyncio.wait_for(
                client.aio.models.generate_content(
                    model=model,
                    contents=contents,
                    config=types.GenerateContentConfig(
                        system_instruction=system,
                        max_output_tokens=max_tokens,
                        temperature=0.4,
                    ),
                ),
                timeout=60,
            )
            if resp.text:
                log.info("answered with %s", model)
                return resp.text.strip()
            last_err = RuntimeError("empty response")
        except Exception as e:  # موديل غير متاح / حد الاستخدام / تأخير
            log.warning("model %s failed: %r", model, e)
            last_err = e
    raise last_err


async def ask_text(prompt: str) -> str:
    return await ask_gemini(prompt, max_tokens=4000)


def error_note(e: Exception) -> str:
    err = str(e)
    if isinstance(e, asyncio.TimeoutError):
        return "الفحص طوّل أكثر من اللازم ⏳ أرسل الصورة مرة ثانية."
    if "429" in err or "RESOURCE_EXHAUSTED" in err:
        return "خلص حد الاستخدام المجاني مؤقتًا ⏳ جرب بعد دقيقة."
    return "صار خطأ 😕 جرب مرة ثانية."


async def send_md(target, text: str, edit: bool = False, **kw):
    """يرسل بتنسيق Markdown، ولو خرب التنسيق يرسله نص عادي."""
    fn = target.edit_text if edit else target.reply_text
    try:
        return await fn(text, parse_mode=ParseMode.MARKDOWN, **kw)
    except Exception:
        return await fn(text.replace("*", "").replace("_", "").replace("`", ""), **kw)


# ───────── الأوامر ─────────
async def start(update: Update, context: ContextTypes.DEFAULT_TYPE):
    context.user_data["mode"] = None
    await send_md(update.message, WELCOME, reply_markup=MENU)


async def myid(update: Update, context: ContextTypes.DEFAULT_TYPE):
    await send_md(update.message, f"رقمك: `{update.effective_user.id}`")


async def rate_cmd(update: Update, context: ContextTypes.DEFAULT_TYPE):
    if not allowed(update):
        return
    if context.args:
        try:
            v = float(context.args[0].translate(tola.AR_DIGITS).replace(",", ""))
            tola.MANUAL_RATE["value"] = v if v > 0 else None
        except ValueError:
            await update.message.reply_text("اكتبها كذا: /rate 4300")
            return
    else:
        tola.MANUAL_RATE["value"] = None  # يرجع للسعر التلقائي
    r = await tola.idr_per_sar()
    src = "يدوي" if tola.MANUAL_RATE["value"] else "تلقائي"
    await update.message.reply_text(
        f"سعر الصرف ({src}): ١ ريال = {tola.fmt(r)} روبية" if r else "ما قدرت أجيب سعر الصرف."
    )


# ───────── فحص الجودة ─────────
async def analyze(update: Update, context: ContextTypes.DEFAULT_TYPE):
    if not allowed(update):
        await update.message.reply_text("عذرًا، هذا البوت خاص 🔒")
        return

    msg = update.message
    if msg.photo:
        tg_file = await msg.photo[-1].get_file()
        mime = "image/jpeg"
    elif msg.document and (msg.document.mime_type or "").startswith("image/"):
        tg_file = await msg.document.get_file()
        mime = msg.document.mime_type
    else:
        return

    await context.bot.send_chat_action(msg.chat_id, ChatAction.TYPING)
    waiting = await msg.reply_text("🔍 جاري فحص القطعة...")

    try:
        data = bytes(await tg_file.download_as_bytearray())
        text = "قيّم قطعة العود في الصورة."
        if msg.caption:
            text += f"\nمعلومات من صاحب القطعة: {msg.caption}"
        result = await ask_gemini(
            [types.Part.from_bytes(data=data, mime_type=mime), text], system=QUALITY_PROMPT
        )
        result += "\n\n_⚠️ تقييم مبدئي من الصورة، والحكم النهائي بالحرق والشم._"
        await send_md(waiting, result, edit=True)
    except Exception as e:
        log.exception("analysis failed")
        await waiting.edit_text(error_note(e))


# ───────── عرض السعر ─────────
async def make_quote(update: Update, context: ContextTypes.DEFAULT_TYPE, text: str):
    msg = update.message
    await context.bot.send_chat_action(msg.chat_id, ChatAction.UPLOAD_DOCUMENT)
    data = await quote_pdf.parse_with_ai(text, ask_text)
    if not data["items"]:
        await send_md(msg, "ما فهمت الأصناف 🤔\n\n" + quote_pdf.HELP)
        return
    number = quote_pdf.new_number()
    pdf = quote_pdf.build_pdf(data, number)
    name = f"عرض-سعر-{number}.pdf"
    caption = quote_pdf.summary_text(data, number)[:1000]
    try:
        await msg.reply_document(io.BytesIO(pdf), filename=name, caption=caption,
                                 parse_mode=ParseMode.MARKDOWN)
    except Exception:
        await msg.reply_document(io.BytesIO(pdf), filename=name, caption=caption.replace("*", ""))
    await msg.reply_text(
        "✅ جاهز ترسله للزبون. لو فيه غلط، عدّل النص وأرسله مرة ثانية.",
        reply_markup=MENU,
    )


# ───────── توجيه الرسائل النصية ─────────
async def on_text(update: Update, context: ContextTypes.DEFAULT_TYPE):
    if not allowed(update):
        await update.message.reply_text("عذرًا، هذا البوت خاص 🔒")
        return

    text = (update.message.text or "").strip()
    mode = context.user_data.get("mode")

    # أزرار القائمة
    if text == BTN_QUALITY:
        context.user_data["mode"] = "quality"
        await send_md(update.message, QUALITY_HELP, reply_markup=MENU)
        return
    if text == BTN_TOLA:
        context.user_data["mode"] = "tola"
        await send_md(update.message, tola.HELP, reply_markup=MENU)
        return
    if text == BTN_QUOTE:
        context.user_data["mode"] = "quote"
        await send_md(update.message, quote_pdf.HELP, reply_markup=MENU)
        return

    try:
        # عرض سعر: إذا اختار الزر، أو كتب عدة أسطر فيها أرقام
        multi = sum(1 for ln in text.splitlines() if any(ch.isdigit() for ch in ln)) >= 2
        if mode == "quote" or (mode is None and multi):
            await make_quote(update, context, text)
            return

        # حاسبة التولة: إذا اختار الزر، أو كتب سطر فيه رقم
        if mode == "tola" or tola.looks_like_calc(text):
            await send_md(update.message, await tola.calculate(text), reply_markup=MENU)
            return
    except Exception as e:
        log.exception("text handler failed")
        await update.message.reply_text(error_note(e), reply_markup=MENU)
        return

    if mode == "quality":
        await update.message.reply_text("📸 أرسل صورة قطعة العود عشان أفحصها.", reply_markup=MENU)
    else:
        await send_md(update.message, "اختر من القائمة 👇", reply_markup=MENU)


def main():
    app = Application.builder().token(TELEGRAM_TOKEN).build()
    app.add_handler(CommandHandler(["start", "help", "menu"], start))
    app.add_handler(CommandHandler("myid", myid))
    app.add_handler(CommandHandler("rate", rate_cmd))
    app.add_handler(MessageHandler(filters.PHOTO | filters.Document.IMAGE, analyze))
    app.add_handler(MessageHandler(filters.TEXT & ~filters.COMMAND, on_text))

    if BASE_URL:
        path = "tg-" + TELEGRAM_TOKEN.split(":")[0]
        log.info("Webhook mode on port %s", PORT)
        app.run_webhook(
            listen="0.0.0.0",
            port=PORT,
            url_path=path,
            webhook_url=f"{BASE_URL.rstrip('/')}/{path}",
            secret_token=os.environ.get("WEBHOOK_SECRET") or secrets.token_hex(16),
            allowed_updates=Update.ALL_TYPES,
        )
    else:
        log.info("Polling mode")
        app.run_polling(allowed_updates=Update.ALL_TYPES)


if __name__ == "__main__":
    main()
