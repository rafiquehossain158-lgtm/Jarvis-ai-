package com.example.device

/** Emotion tags understood by ElevenLabs v3. They are spoken as feeling, never shown or read out. */
object VoiceTags {
    val allowed: Set<String> = setOf(
        "softly", "sweetly", "warmly", "tenderly", "shyly", "playfully",
        "sadly", "sorrowful", "sighs", "whispers", "giggles", "laughs softly",
        "pouting", "longingly", "romantic", "excited", "gently"
    )

    private val tagRegex = Regex("\\[([^\\]\\[]{1,30})\\]")
    private val openTail = Regex("\\[[^\\]\\[]{0,30}$")
    private val multiSpace = Regex("[ \\t]{2,}")

    /** Removes the emotion tags (also a half-typed one at the very end while streaming). */
    fun strip(text: String): String {
        var t = tagRegex.replace(text) { m ->
            if (m.groupValues[1].trim().lowercase() in allowed) "" else m.value
        }
        t = openTail.replace(t, "")
        return multiSpace.replace(t, " ").trim()
    }
}
