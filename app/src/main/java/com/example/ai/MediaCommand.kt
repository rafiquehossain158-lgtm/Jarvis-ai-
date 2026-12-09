package com.example.ai

import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import com.example.device.LaunchResult

/** Detects "play a song" voice commands (English, Bengali, Hindi) and plays them. */
object MediaCommand {

    private val playWords = listOf(
        "প্লে করো", "প্লে কর", "চালাও", "চালান", "বাজাও", "বাজান", "ছাড়ো", "প্লে",
        "चला दो", "चलाओ", "बजाओ", "प्ले करो", "प्ले"
    )

    private val fillerWords = listOf(
        "ইউটিউবে", "ইউটিউব", "একটা", "একটি", "দাও", "গানটি", "গান", "ভিডিও",
        "यूट्यूब पर", "यूट्यूब", "गाना", "गाने", "वीडियो", "youtube", "you tube"
    )

    private val topicWords = listOf(
        "গান", "ইউটিউব", "ভিডিও", "गाना", "गाने", "यूट्यूब", "वीडियो"
    )

    fun extractQuery(input: String): String? {
        val text = input.trim()
        val lower = text.lowercase()

        val englishPlay = Regex("^(play|put on|start playing)\\s+\\S.*").containsMatchIn(lower)
        val indicPlay = playWords.any { lower.contains(it) } && topicWords.any { lower.contains(it) }
        if (!englishPlay && !indicPlay) return null

        var q = text
        if (englishPlay) {
            q = q.replace(Regex("(?i)^(play|put on|start playing)\\s+"), "")
            q = q.replace(Regex("(?i)^(the\\s+)?(song|music|video)\\s+"), "")
            q = q.replace(Regex("(?i)\\s+on\\s+(youtube|you tube|yt)\\s*$"), "")
        } else {
            val removable = (playWords + fillerWords).sortedByDescending { it.length }
            for (w in removable) {
                q = q.replace(w, " ", ignoreCase = true)
            }
        }
        q = q.replace(Regex("\\s+"), " ").trim().trim('.', ',', '।', '?', '!')
        return q.ifBlank { null }
    }
}

class MediaLauncher(private val context: Context) {

    private val ytMusicPackage = "com.google.android.apps.youtube.music"
    private val ytPackage = "com.google.android.youtube"

    fun play(query: String): LaunchResult {
        val q = query.trim()
        if (q.isEmpty()) return LaunchResult.NotFound(query)

        // 1) YouTube Music: starts playing the best match directly.
        if (isInstalled(ytMusicPackage)) {
            val playIntent = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).apply {
                setPackage(ytMusicPackage)
                putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
                putExtra(SearchManager.QUERY, q)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (tryStart(playIntent)) return LaunchResult.Launched("YouTube Music")
        }

        // 2) YouTube app: opens the search results for the song.
        val url = "https://www.youtube.com/results?search_query=" + Uri.encode(q)
        val ytIntent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            setPackage(ytPackage)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (isInstalled(ytPackage) && tryStart(ytIntent)) return LaunchResult.Launched("YouTube")

        // 3) Any browser.
        val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (tryStart(webIntent)) return LaunchResult.Launched("YouTube (Web)")

        return LaunchResult.Failed("Unable to open a player for \"$q\"")
    }

    private fun isInstalled(pkg: String): Boolean =
        context.packageManager.getLaunchIntentForPackage(pkg) != null

    private fun tryStart(intent: Intent): Boolean =
        try {
            context.startActivity(intent)
            true
        } catch (e: Exception) {
            false
        }
}
