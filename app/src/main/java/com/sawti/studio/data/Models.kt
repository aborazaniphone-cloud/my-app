package com.sawti.studio.data

import java.io.File

data class Voice(
    val id: String,
    val name: String,
    val gender: String?,      // "male" / "female" / "neutral" / null
    val description: String,
    val previewUrl: String?,
    val cloned: Boolean = false,
)

enum class Tool(val label: String, val tab: Int) {
    TTS("نص ← صوت", 0),
    SFX("مؤثرات صوتية", 1),
    MUSIC("موسيقى", 2),
    STS("مغيّر الصوت", 3),
    STT("صوت ← نص", 4),
    ISO("عزل الضوضاء", 5),
    DIALOGUE("حوار", 0),
    CLONE("استنساخ صوت", 0),
    DESIGN("تصميم صوت", 6),
    DUB("دبلجة", 6),
    SRT("ترجمة SRT", 6),
    DICT("قاموس النطق", 6),
    IMAGE("صورة", 6),
    VIDEO("فيديو", 6),
    AGENT("المساعد الصوتي", 6),
    WA("ردود واتساب", 6),
}

fun fileKind(f: java.io.File?): String = when (f?.extension?.lowercase()) {
    null -> "none"
    "png", "jpg", "jpeg", "webp" -> "image"
    "mp4", "webm", "mov" -> "video"
    "srt", "vtt", "txt" -> "text"
    else -> "audio"
}

fun mimeOf(f: java.io.File): String = when (f.extension.lowercase()) {
    "png" -> "image/png"
    "jpg", "jpeg" -> "image/jpeg"
    "webp" -> "image/webp"
    "mp4" -> "video/mp4"
    "webm" -> "video/webm"
    "flac" -> "audio/flac"
    "wav" -> "audio/wav"
    "srt" -> "application/x-subrip"
    "txt" -> "text/plain"
    else -> "audio/mpeg"
}

val DUB_LANGUAGES = listOf(
    "en" to "الإنجليزية", "ar" to "العربية", "fr" to "الفرنسية", "es" to "الإسبانية",
    "de" to "الألمانية", "tr" to "التركية", "ur" to "الأردية", "hi" to "الهندية",
    "id" to "الإندونيسية", "ms" to "الماليزية", "fil" to "الفلبينية", "ru" to "الروسية",
    "zh" to "الصينية", "ja" to "اليابانية", "ko" to "الكورية", "it" to "الإيطالية", "pt" to "البرتغالية",
)

val DESIGN_PRESETS = listOf(
    "راوي خليجي" to "A deep, warm, middle-aged Gulf Arabic male narrator with a calm and confident tone, perfect for documentaries.",
    "مذيعة أخبار" to "A clear, professional young Arabic female news anchor, crisp articulation, neutral Modern Standard Arabic accent.",
    "شيخ حكيم" to "An elderly wise Arabic man with a slightly raspy, gentle, slow and thoughtful voice.",
    "شاب حماسي" to "An energetic young Saudi man, upbeat and excited, great for social media ads.",
    "طفل" to "A cheerful curious child around 8 years old, high-pitched and playful, speaking Arabic.",
    "صوت فخم للإعلانات" to "A luxurious deep male voice for premium car and perfume commercials, slow, smooth and rich.",
)

/** One line of a two-speaker dialogue; speaker is 0 (أ) or 1 (ب). */
data class DialogueLine(val id: Long, val speaker: Int, val text: String)

/** Eleven v3 audio tags: Arabic label to the English tag the model understands. */
val V3_TAGS = listOf(
    "😄 يضحك" to "[laughs]",
    "🤫 يهمس" to "[whispers]",
    "🤩 متحمس" to "[excited]",
    "😮‍💨 يتنهد" to "[sighs]",
    "😢 حزين" to "[sad]",
    "😠 غاضب" to "[angry]",
    "😏 ساخر" to "[sarcastic]",
    "🤔 فضولي" to "[curious]",
    "📢 يصرخ" to "[shouting]",
)

data class ResultItem(
    val id: Long,
    val tool: Tool,
    val voiceName: String?,
    val time: Long,
    val text: String,
    val file: File?,
    val reusable: Boolean,
)

data class AudioInput(val file: File, val label: String, val mime: String)

class ApiException(message: String) : Exception(message)

val TTS_MODELS = listOf(
    "eleven_v4" to "Eleven v4 — الأحدث وأعلى جودة ⭐",
    "eleven_v4_turbo" to "Eleven v4 Turbo — سريع وجديد",
    "eleven_multilingual_v2" to "Multilingual v2 — ثابت للعربي",
    "eleven_v3" to "Eleven v3 — تعبيري",
    "eleven_flash_v2_5" to "Flash v2.5 — الأسرع",
)

/** Built-in ElevenLabs premade voices, used when GET /voices fails. */
val FALLBACK_VOICES = listOf(
    Voice("EXAVITQu4vr4xnSDxMaL", "Sarah", "female", "ناعم وواثق", null),
    Voice("JBFqnCBsd6RMkjVDRZzb", "George", "male", "دافئ للسرد", null),
    Voice("9BWtsMINqrJLrRacOk9x", "Aria", "female", "معبّر وحيوي", null),
    Voice("CwhRBWXzGAHq8TQ4Fs17", "Roger", "male", "واثق وعفوي", null),
    Voice("FGY2WhTYpPnrIDTdsKH5", "Laura", "female", "شبابي ومرح", null),
    Voice("IKne3meq5aSn9XLyUdCD", "Charlie", "male", "طبيعي وودود", null),
    Voice("N2lVS1w4EtoT3dr4eOWO", "Callum", "male", "خشن وجذاب", null),
    Voice("SAz9YHcvj6GT2YYXdXww", "River", "neutral", "هادئ ومحايد", null),
    Voice("TX3LPaxmHKxFdv7VOQHJ", "Liam", "male", "شبابي واضح", null),
    Voice("XB0fDUnXU5powFXDhCwa", "Charlotte", "female", "راقٍ وهادئ", null),
    Voice("Xb7hH8MSUJpSbSDYk0k2", "Alice", "female", "واضح ومهني", null),
    Voice("XrExE9yKIg1WjnnlVkGX", "Matilda", "female", "ودود ودافئ", null),
    Voice("bIHbv24MWmeRgasZH58o", "Will", "male", "مرح ومتفائل", null),
    Voice("cgSgspJ2msm6clMCkdW9", "Jessica", "female", "حيوي ومعبّر", null),
    Voice("cjVigY5qzO86Huf0OWal", "Eric", "male", "سلس وموثوق", null),
    Voice("iP95p4xoKVk53GoZ742B", "Chris", "male", "عفوي وطبيعي", null),
    Voice("nPczCjzI2devNBz1zQrb", "Brian", "male", "عميق للسرد", null),
    Voice("onwK4e9ZLuTAKqWW03F9", "Daniel", "male", "رسمي إخباري", null),
    Voice("pFZP5JQG7iQjIQuC4Bku", "Lily", "female", "دافئ وناعم", null),
    Voice("pqHfZKP75CMOhOOXzYGt", "Bill", "male", "رزين وناضج", null),
)
