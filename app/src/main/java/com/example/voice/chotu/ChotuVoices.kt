package com.example.voice.chotu

data class ChotuVoiceOption(val id: String, val label: String, val description: String)

const val DEFAULT_CHOTU_VOICE = "af_heart"

val CHOTU_VOICES = listOf(
    ChotuVoiceOption("af_heart", "Heart", "US English • Female"),
    ChotuVoiceOption("af_bella", "Bella", "US English • Female"),
    ChotuVoiceOption("af_nicole", "Nicole", "US English • Female"),
    ChotuVoiceOption("am_adam", "Adam", "US English • Male"),
    ChotuVoiceOption("am_fenrir", "Fenrir", "US English • Male"),
    ChotuVoiceOption("am_michael", "Michael", "US English • Male"),
    ChotuVoiceOption("bf_emma", "Emma", "UK English • Female"),
    ChotuVoiceOption("bm_lewis", "Lewis", "UK English • Male")
)

/** bf_* / bm_* voices need British pronunciation. */
fun isBritishVoice(id: String): Boolean = id.startsWith("bf_") || id.startsWith("bm_")

fun chotuVoiceLabel(id: String): String = CHOTU_VOICES.firstOrNull { it.id == id }?.label ?: "Heart"

/** Chotu v0.3 is English only: any non-Latin letter (Bengali, Hindi...) needs another engine. */
fun chotuCanSpeak(text: String): Boolean =
    text.any { it.isLetterOrDigit() } &&
        text.none { it.isLetter() && Character.UnicodeScript.of(it.code) != Character.UnicodeScript.LATIN }
