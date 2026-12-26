package com.example.audio

import kotlin.math.pow

data class ParsedChord(
    val bassMidi: Int,
    val chordMidis: IntArray
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is ParsedChord) return false
        return bassMidi == other.bassMidi && chordMidis.contentEquals(other.chordMidis)
    }

    override fun hashCode(): Int {
        var result = bassMidi
        result = 31 * result + chordMidis.contentHashCode()
        return result
    }
}

object ChordParser {
    private val rootSemitones = mapOf(
        "C" to 0,
        "D" to 2,
        "E" to 4,
        "F" to 5,
        "G" to 7,
        "A" to 9,
        "B" to 11
    )

    fun midiToHz(midi: Int): Double {
        return 440.0 * 2.0.pow((midi - 69) / 12.0)
    }

    fun parseChord(rawSymbol: String, fallbackKey: String = "Am"): ParsedChord {
        val cleaned = rawSymbol.trim()
            .replace("♭", "b")
            .replace("♯", "#")
            .ifBlank { fallbackKey.ifBlank { "Am" } }

        val slashParts = cleaned.split("/")
        val mainPart = slashParts[0].trim()
        val rootInfo = parseNotePrefix(mainPart) ?: return parseChord("Am", "Am")
        val rootPc = rootInfo.first
        val suffix = mainPart.substring(rootInfo.second).trim()

        val bassPc = if (slashParts.size > 1) {
            parseNotePrefix(slashParts[1].trim())?.first ?: rootPc
        } else {
            rootPc
        }

        val intervals = when {
            suffix.startsWith("maj7") || suffix.startsWith("M7") || suffix.startsWith("Δ") ->
                intArrayOf(0, 4, 7, 11)
            suffix.startsWith("maj9") || suffix.startsWith("M9") ->
                intArrayOf(0, 4, 7, 11, 14)
            suffix.startsWith("m7b5") || suffix.startsWith("ø") ->
                intArrayOf(0, 3, 6, 10)
            suffix.startsWith("m9") || suffix.startsWith("min9") ->
                intArrayOf(0, 3, 7, 10, 14)
            suffix.startsWith("m7") || suffix.startsWith("min7") || suffix.startsWith("-7") ->
                intArrayOf(0, 3, 7, 10)
            suffix.startsWith("madd9") ->
                intArrayOf(0, 3, 7, 14)
            suffix.startsWith("dim7") ->
                intArrayOf(0, 3, 6, 9)
            suffix.startsWith("dim") || suffix.startsWith("°") ->
                intArrayOf(0, 3, 6)
            suffix.startsWith("aug") || suffix.startsWith("+") ->
                intArrayOf(0, 4, 8)
            suffix.startsWith("sus2") ->
                intArrayOf(0, 2, 7)
            suffix.startsWith("sus4") || suffix.startsWith("sus") ->
                intArrayOf(0, 5, 7)
            suffix.startsWith("add9") ->
                intArrayOf(0, 4, 7, 14)
            suffix.startsWith("9") ->
                intArrayOf(0, 4, 7, 10, 14)
            suffix.startsWith("7") ->
                intArrayOf(0, 4, 7, 10)
            suffix.startsWith("6") ->
                intArrayOf(0, 4, 7, 9)
            suffix.startsWith("5") ->
                intArrayOf(0, 7, 12)
            suffix.startsWith("m") || suffix.startsWith("min") || suffix.startsWith("-") ->
                intArrayOf(0, 3, 7)
            else ->
                intArrayOf(0, 4, 7)
        }

        // Place bass neatly in octave 2 (MIDI 36..47)
        val bassMidi = 36 + bassPc
        // Voice chord smoothly between MIDI 55..74 for warm pad fullness
        val chordBase = 55 + ((rootPc - 7 + 12) % 12)
        val midis = intervals.map { interval ->
            var note = chordBase + interval
            while (note > 76) note -= 12
            while (note < 52) note += 12
            note
        }.toIntArray()

        return ParsedChord(bassMidi = bassMidi, chordMidis = midis)
    }

    private fun parseNotePrefix(token: String): Pair<Int, Int>? {
        if (token.isEmpty()) return null
        val letter = token[0].uppercaseChar().toString()
        val base = rootSemitones[letter] ?: return null
        var consumed = 1
        var offset = 0
        if (token.length > 1) {
            when (token[1]) {
                '#' -> {
                    offset = 1
                    consumed = 2
                }
                'b', 'B' -> {
                    offset = -1
                    consumed = 2
                }
            }
        }
        return Pair((base + offset + 12) % 12, consumed)
    }

    fun defaultProgressionForKey(musicalKey: String): List<String> {
        val isMinor = musicalKey.contains("m", ignoreCase = true) && !musicalKey.contains("maj", ignoreCase = true)
        val rootInfo = parseNotePrefix(musicalKey.trim()) ?: Pair(9, 1)
        val notes = listOf("C", "Db", "D", "Eb", "E", "F", "Gb", "G", "Ab", "A", "Bb", "B")
        return if (isMinor) {
            val r = rootInfo.first
            listOf(
                "${notes[r]}m7",
                "${notes[(r + 8) % 12]}maj7",
                "${notes[(r + 3) % 12]}",
                "${notes[(r + 10) % 12]}"
            )
        } else {
            val r = rootInfo.first
            listOf(
                notes[r],
                notes[(r + 7) % 12],
                "${notes[(r + 9) % 12]}m7",
                notes[(r + 5) % 12]
            )
        }
    }
}
