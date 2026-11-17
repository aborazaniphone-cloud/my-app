"""
بوت فحص جودة العود — Telegram (نسخة مجانية)
المستخدم يرسل صورة قطعة عود، والبوت يحللها بالذكاء الاصطناعي (Google Gemini — الباقة المجانية)
ويرجّع تقييم مبدئي: اللون، التعريق، الدهن، علامات الغش، والدرجة المتوقعة.

يشتغل بطريقتين:
- على Render (مجاني): وضع Webhook تلقائيًا
- على الجوال (Termux) أو أي جهاز: وضع Polling
"""

import asyncio
import logging
import os
import secrets

from google import genai
from google.genai import types
from telegram import Update
from telegram.constants import ChatAction, ParseMode
from telegram.ext import (
    Application,
    CommandHandler,
    ContextTypes,
    MessageHandler,
    filters,
)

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

SYSTEM_PROMPT = """أنت خبير في تقييم العود (الأقاروود / Agarwood) بخبرة طويلة في أسواق الخليج وإندونيسيا.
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

WELCOME = (
    "هلا والله 👋\n"
    "أنا *بوت فحص جودة العود* 🪵\n\n"
    "📸 أرسل لي صورة قطعة العود، وأعطيك تقييم مبدئي:\n"
    "اللون، التعريق، الدهن، علامات الغش، والدرجة المتوقعة.\n\n"
    "✍️ تقدر تكتب مع الصورة معلومات إضافية، مثل:\n"
    "`كاليمانتان، ٥ جرام، يغطس بالماء`\n\n"
    "💡 *لأفضل نتيجة:*\n"
    "• صوّر في ضوء النهار الطبيعي\n"
    "• خلفية بيضاء سادة\n"
    "• صورة قريبة وواضحة للعروق\n"
    "• صوّر القطعة من الوجهين لو تقدر\n\n"
    "⚠️ التقييم مبدئي من الصورة فقط، والحكم النهائي بالحرق والشم."
)


def allowed(update: Update) -> bool:
    return not ALLOWED or (update.effective_user and update.effective_user.id in ALLOWED)


async def ask_gemini(image: bytes, mime: str, text: str) -> str:
    """يرسل الصورة لـ Gemini ويجرب الموديلات بالترتيب لو واحد فشل."""
    last_err = None
    for model in MODELS:
        try:
            resp = await asyncio.wait_for(
                client.aio.models.generate_content(
                    model=model,
                    contents=[types.Part.from_bytes(data=image, mime_type=mime), text],
                    config=types.GenerateContentConfig(
                        system_instruction=SYSTEM_PROMPT,
                        max_output_tokens=8000,
                        temperature=0.4,
                    ),
                ),
                timeout=60,
            )
            if resp.text:
                log.info("answered with %s", model)
                return resp.text.strip()
            last_err = RuntimeError("empty response")
        except Exception as e:  # موديل غير متاح / حد الاستخدام
            log.warning("model %s failed: %s", model, e)
            last_err = e
    raise last_err


async def start(update: Update, context: ContextTypes.DEFAULT_TYPE):
    await update.message.reply_text(WELCOME, parse_mode=ParseMode.MARKDOWN)


async def myid(update: Update, context: ContextTypes.DEFAULT_TYPE):
    await update.message.reply_text(
        f"رقمك: `{update.effective_user.id}`", parse_mode=ParseMode.MARKDOWN
    )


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

        result = await ask_gemini(data, mime, text)
        result += "\n\n_⚠️ تقييم مبدئي من الصورة، والحكم النهائي بالحرق والشم._"

        try:
            await waiting.edit_text(result, parse_mode=ParseMode.MARKDOWN)
        except Exception:
            await waiting.edit_text(result.replace("*", "").replace("_", ""))

    except Exception as e:
        log.exception("analysis failed")
        err = str(e)
        if isinstance(e, asyncio.TimeoutError) or "Timeout" in type(e).__name__:
            note = "الفحص طوّل أكثر من اللازم ⏳ أرسل الصورة مرة ثانية."
        elif "429" in err or "RESOURCE_EXHAUSTED" in err:
            note = "خلص حد الاستخدام المجاني مؤقتًا ⏳ جرب بعد دقيقة."
        else:
            note = "صار خطأ أثناء الفحص 😕 جرب مرة ثانية."
        await waiting.edit_text(note)


async def text_only(update: Update, context: ContextTypes.DEFAULT_TYPE):
    await update.message.reply_text("📸 أرسل صورة قطعة العود عشان أفحصها.")


def main():
    app = Application.builder().token(TELEGRAM_TOKEN).build()
    app.add_handler(CommandHandler(["start", "help"], start))
    app.add_handler(CommandHandler("myid", myid))
    app.add_handler(MessageHandler(filters.PHOTO | filters.Document.IMAGE, analyze))
    app.add_handler(MessageHandler(filters.TEXT & ~filters.COMMAND, text_only))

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
        app.run_polling(allowed_updates=Update.ALL_TYPES, drop_pending_updates=False)


if __name__ == "__main__":
    main()
