package com.example.data

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

@Keep
@IgnoreExtraProperties
data class TrackSection(
    val name: String = "",
    val lyrics: String = "",
    val chords: List<String> = emptyList(),
    val bars: Long = 4L,
    val energy: Double = 0.7,
    val melodyNotes: List<Long> = emptyList()
)

@Keep
@IgnoreExtraProperties
data class SongTrack(
    @DocumentId val id: String = "",
    val userId: String = "",
    val title: String = "",
    val prompt: String = "",
    val mode: String = MODE_FULL_SONG,
    val genre: String = "Synthwave",
    val mood: String = "Euphoric",
    val bpm: Long = 116L,
    val musicalKey: String = "Am",
    val summary: String = "",
    val instrumental: Boolean = false,
    val favorite: Boolean = false,
    val drumStyle: String = "four_on_floor",
    val leadTimbre: String = "saw_synth",
    val bassStyle: String = "synth_octave",
    val swingAmount: Double = 0.0,
    val instruments: List<String> = emptyList(),
    val sections: List<TrackSection> = emptyList(),
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
) {
    companion object {
        const val MODE_FULL_SONG = "FULL_SONG"
        const val MODE_IDEA = "IDEA"

        const val MAX_TITLE_LEN = 120
        const val MAX_PROMPT_LEN = 600
        const val MAX_SUMMARY_LEN = 600
        const val MAX_SECTIONS = 12
        const val MAX_INSTRUMENTS = 12
        const val MAX_LYRICS_LEN = 2500
    }

    fun totalDurationSeconds(): Int {
        val safeBpm = bpm.coerceIn(50L, 200L).toDouble()
        val secondsPerBar = (60.0 / safeBpm) * 4.0
        val totalBars = sections.sumOf { it.bars.coerceIn(1L, 32L) }.coerceAtLeast(4L)
        return (totalBars * secondsPerBar).toInt()
    }

    fun sectionStartSeconds(sectionIndex: Int): Double {
        val safeBpm = bpm.coerceIn(50L, 200L).toDouble()
        val secondsPerBar = (60.0 / safeBpm) * 4.0
        val barsBefore = sections.take(sectionIndex.coerceAtLeast(0))
            .sumOf { it.bars.coerceIn(1L, 32L) }
        return barsBefore * secondsPerBar
    }

    fun toCreateMap(ownerUid: String): Map<String, Any> {
        val sectionMaps = sections.take(MAX_SECTIONS).map { section ->
            mapOf(
                "name" to section.name.trim().ifBlank { "Section" }.take(60),
                "lyrics" to section.lyrics.trim().take(MAX_LYRICS_LEN),
                "chords" to section.chords.take(8).map { it.trim().take(24) },
                "bars" to section.bars.coerceIn(1L, 32L),
                "energy" to section.energy.coerceIn(0.1, 1.0),
                "melodyNotes" to section.melodyNotes.take(32).map { it.coerceIn(0L, 108L) }
            )
        }
        return mapOf(
            "userId" to ownerUid,
            "title" to title.trim().ifBlank { "Untitled Track" }.take(MAX_TITLE_LEN),
            "prompt" to prompt.trim().ifBlank { "Musical idea" }.take(MAX_PROMPT_LEN),
            "mode" to if (mode == MODE_IDEA) MODE_IDEA else MODE_FULL_SONG,
            "genre" to genre.trim().ifBlank { "Synthwave" }.take(40),
            "mood" to mood.trim().ifBlank { "Euphoric" }.take(40),
            "bpm" to bpm.coerceIn(50L, 200L),
            "musicalKey" to musicalKey.trim().ifBlank { "Am" }.take(24),
            "summary" to summary.trim().take(MAX_SUMMARY_LEN),
            "instrumental" to instrumental,
            "favorite" to favorite,
            "drumStyle" to drumStyle.trim().ifBlank { "four_on_floor" }.take(40),
            "leadTimbre" to leadTimbre.trim().ifBlank { "saw_synth" }.take(40),
            "bassStyle" to bassStyle.trim().ifBlank { "synth_octave" }.take(40),
            "swingAmount" to swingAmount.coerceIn(0.0, 0.45),
            "instruments" to instruments.take(MAX_INSTRUMENTS).map { it.trim().take(40) },
            "sections" to sectionMaps,
            "createdAt" to FieldValue.serverTimestamp(),
            "updatedAt" to FieldValue.serverTimestamp()
        )
    }

    fun toShareableLyricSheet(): String = buildString {
        appendLine(title)
        appendLine("$genre • $mood • ${bpm} BPM • Key of $musicalKey")
        if (summary.isNotBlank()) {
            appendLine()
            appendLine(summary)
        }
        if (instruments.isNotEmpty()) {
            appendLine("Instruments: ${instruments.joinToString(", ")}")
        }
        appendLine()
        sections.forEach { section ->
            appendLine("[${section.name}]  (${section.chords.joinToString(" - ")})")
            if (section.lyrics.isNotBlank()) {
                appendLine(section.lyrics.trim())
            } else {
                appendLine("(Instrumental)")
            }
            appendLine()
        }
    }.trim()
}

object StudioPresets {
    val genres = listOf(
        "Synthwave",
        "Lo-Fi",
        "Hip-Hop",
        "Indie Pop",
        "Ambient",
        "House",
        "Jazz",
        "Acoustic",
        "Cinematic",
        "R&B"
    )

    val moods = listOf(
        "Euphoric",
        "Midnight",
        "Dreamy",
        "Energetic",
        "Melancholic",
        "Chill",
        "Epic",
        "Romantic"
    )

    val starterPrompts = listOf(
        "Late night coastal highway drive in 1986 with warm analog synths and nostalgic vocals",
        "Rainy Tokyo café lo-fi beat with dusty Rhodes chords and soft vinyl groove",
        "Anthemic indie pop song about starting over in a new city at sunrise",
        "Emotional cinematic piano and string build-up for a film finale",
        "Smooth boom-bap hip-hop track about chasing dreams under streetlights"
    )

    val remixSuggestions = listOf(
        "Make it faster and more energetic",
        "Rewrite the chorus to be super catchy",
        "Give it a dreamy midnight vibe",
        "Switch to jazzier chord voicings",
        "Strip it back to acoustic & intimate"
    )
}
