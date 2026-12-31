package com.example.voice.kokoro

data class KokoroVoiceOption(val id: String, val label: String, val description: String)

const val DEFAULT_KOKORO_VOICE = "af_heart"

val KOKORO_VOICES = listOf(
    KokoroVoiceOption("af_heart", "Heart", "US English • Female"),
    KokoroVoiceOption("af_bella", "Bella", "US English • Female"),
    KokoroVoiceOption("af_nicole", "Nicole", "US English • Female"),
    KokoroVoiceOption("am_adam", "Adam", "US English • Male"),
    KokoroVoiceOption("am_fenrir", "Fenrir", "US English • Male"),
    KokoroVoiceOption("am_michael", "Michael", "US English • Male"),
    KokoroVoiceOption("bf_emma", "Emma", "UK English • Female"),
    KokoroVoiceOption("bm_lewis", "Lewis", "UK English • Male")
)

/** bf_* / bm_* voices need British pronunciation. */
fun isBritishVoice(id: String): Boolean = id.startsWith("bf_") || id.startsWith("bm_")

fun kokoroVoiceLabel(id: String): String = KOKORO_VOICES.firstOrNull { it.id == id }?.label ?: "Heart"

/** This app ships only the English Kokoro voices: any non-Latin letter (Bengali, Hindi...) needs another engine. */
fun kokoroCanSpeak(text: String): Boolean =
    text.any { it.isLetterOrDigit() } &&
        text.none { it.isLetter() && Character.UnicodeScript.of(it.code) != Character.UnicodeScript.LATIN }
