package com.example.ai

import android.util.Log
import com.example.data.SongTrack
import com.example.data.TrackSection
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "SongGeneratorService"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

data class GenerationRequest(
    val prompt: String,
    val mode: String, // SongTrack.MODE_FULL_SONG or SongTrack.MODE_IDEA
    val genreOverride: String?,
    val moodOverride: String?,
    val bpmOverride: Int?,
    val instrumental: Boolean
)

class SongGeneratorService {

    private val sectionSchema = Schema.obj(
        properties = mapOf(
            "name" to Schema.string(description = "Section label such as Intro, Verse 1, Chorus, Verse 2, Bridge, Outro"),
            "lyrics" to Schema.string(description = "Complete singable lyrics for this section with line breaks, or empty string if instrumental"),
            "chords" to Schema.array(
                items = Schema.string(),
                description = "Exactly 4 chord symbols for this section such as Cm7, Abmaj7, Eb, Bb"
            ),
            "bars" to Schema.integer(description = "Number of bars for this section, typically 4"),
            "energy" to Schema.double(description = "Section energy level from 0.2 (soft intro/outro) to 1.0 (big chorus)"),
            "melodyNotes" to Schema.array(
                items = Schema.integer(),
                description = "Up to 16 MIDI pitch numbers (60=C4, 62=D4, 64=E4, 67=G4, 69=A4, 72=C5, or 0 for rest) matching the key and chords, 8th-note steps"
            )
        )
    )

    private val trackSchema = Schema.obj(
        properties = mapOf(
            "title" to Schema.string(description = "Evocative original song title"),
            "genre" to Schema.string(description = "Primary music genre"),
            "mood" to Schema.string(description = "Core emotional mood"),
            "bpm" to Schema.integer(description = "Tempo in beats per minute between 65 and 168"),
            "musicalKey" to Schema.string(description = "Musical key such as Am, Cm, F, G, Dm, Eb"),
            "summary" to Schema.string(description = "Brief 1-2 sentence producer concept note describing the sonic arrangement and vibe"),
            "drumStyle" to Schema.enumeration(
                values = listOf("four_on_floor", "boom_bap", "trap", "lofi_swing", "indie_rock", "ambient_pulse", "breakbeat"),
                description = "Drum groove style for synthesizer playback"
            ),
            "leadTimbre" to Schema.enumeration(
                values = listOf("saw_synth", "warm_keys", "bell_pluck", "flute_pad", "guitar_pluck"),
                description = "Lead instrument timbre for synthesizer playback"
            ),
            "bassStyle" to Schema.enumeration(
                values = listOf("sub_sine", "acid_saw", "warm_finger", "synth_octave"),
                description = "Bass synthesizer style"
            ),
            "swingAmount" to Schema.double(description = "Groove swing amount from 0.0 (straight) to 0.28 (heavy swing)"),
            "instruments" to Schema.array(
                items = Schema.string(),
                description = "4 to 6 key instruments used in the track"
            ),
            "sections" to Schema.array(
                items = sectionSchema,
                description = "Ordered song sections"
            )
        )
    )

    private val producerSystemInstruction = content {
        text(
            """
            You are Wavecraft Studio, an expert music producer, songwriter, and composer.
            Transform user prompts into complete, emotionally resonant, musically coherent songs with playable chord progressions, MIDI melodies, drum grooves, and production notes.
            Always ensure:
            - All melodyNotes strictly fit the chosen musicalKey and chord tones (MIDI range 58..84, with occasional 0 rests for musical phrasing).
            - Chord symbols are standard clean symbols like Am, Am7, Fmaj7, C, G, Dm7, Eb, Bb.
            - Each section has 4 chords, 4 bars, an appropriate energy curve (Intro low -> Verse medium -> Chorus high -> Bridge contrast -> Outro fade), and 16 melodyNotes (or 8).
            - If lyrics are requested, write vivid, rhythmic, singable lyrics with authentic imagery and natural line breaks. If instrumental is requested, leave lyrics as an empty string "".
            - Keep titles original, evocative, and concise (under 60 characters).
            """.trimIndent()
        )
    }

    private fun buildConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = trackSchema
        maxOutputTokens = 8192
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = buildConfig(ThinkingLevel.LOW),
            systemInstruction = producerSystemInstruction
        )
    }

    private val fallbackModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = buildConfig(ThinkingLevel.MINIMAL),
            systemInstruction = producerSystemInstruction
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primaryModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; falling back", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackModel) }
    }

    suspend fun generateTrack(
        request: GenerationRequest,
        onProgress: (phase: String, charsReceived: Int) -> Unit
    ): SongTrack {
        val isIdea = request.mode == SongTrack.MODE_IDEA
        val sectionGuidance = if (isIdea) {
            "Create a punchy Track Idea sketch with exactly 3 sections (Intro, Main Hook, Outro), 4 bars each."
        } else {
            "Create a complete Full Song with 6 sections (Intro, Verse 1, Chorus, Verse 2, Bridge, Outro), 4 bars each."
        }

        val constraints = buildString {
            appendLine("User prompt: ${request.prompt.trim()}")
            appendLine("Mode: ${if (isIdea) "Quick Track Idea" else "Complete Full Song"}")
            appendLine(sectionGuidance)
            if (!request.genreOverride.isNullOrBlank()) {
                appendLine("Preferred Genre: ${request.genreOverride}")
            }
            if (!request.moodOverride.isNullOrBlank()) {
                appendLine("Preferred Mood: ${request.moodOverride}")
            }
            if (request.bpmOverride != null) {
                appendLine("Target Tempo: ${request.bpmOverride} BPM")
            }
            appendLine(
                if (request.instrumental) {
                    "Instrumental ONLY: set lyrics to empty string \"\" for every section and focus on expressive melodyNotes and chords."
                } else {
                    "Include complete, catchy, singable lyrics for Verse/Chorus/Bridge sections."
                }
            )
        }

        val jsonString = streamStructuredJson(constraints, onProgress)
        return parseTrackJson(
            jsonString = jsonString,
            prompt = request.prompt.trim(),
            mode = request.mode,
            instrumental = request.instrumental
        )
    }

    suspend fun remixTrack(
        original: SongTrack,
        instruction: String,
        onProgress: (phase: String, charsReceived: Int) -> Unit
    ): SongTrack {
        val sectionPreview = original.sections.joinToString("\n") { s ->
            "- ${s.name} (${s.chords.joinToString(", ")}): ${s.lyrics.replace("\n", " / ").take(160)}"
        }

        val remixPrompt = buildString {
            appendLine("Remix and evolve the following existing track based on the user's instruction.")
            appendLine("Original Title: ${original.title}")
            appendLine("Original Genre: ${original.genre} | Mood: ${original.mood} | BPM: ${original.bpm} | Key: ${original.musicalKey}")
            appendLine("Original Mode: ${original.mode} | Instrumental: ${original.instrumental}")
            appendLine("Original Sections:\n$sectionPreview")
            appendLine()
            appendLine("Remix Instruction: ${instruction.trim()}")
            appendLine("Keep the soul of the original idea while thoughtfully upgrading the title, harmony, melodyNotes, drumStyle, lyrics, and arrangement to satisfy the remix instruction.")
        }

        val jsonString = streamStructuredJson(remixPrompt, onProgress)
        val remixed = parseTrackJson(
            jsonString = jsonString,
            prompt = "${original.prompt} [Remix: ${instruction.trim()}]".take(SongTrack.MAX_PROMPT_LEN),
            mode = original.mode,
            instrumental = original.instrumental
        )
        return remixed.copy(favorite = original.favorite)
    }

    private suspend fun streamStructuredJson(
        promptText: String,
        onProgress: (phase: String, charsReceived: Int) -> Unit
    ): String {
        val json = runWithFallback { model ->
            val buffer = StringBuilder()
            onProgress("Connecting to studio AI…", 0)
            model.generateContentStream(promptText).collect { chunk ->
                val delta = chunk.text
                if (!delta.isNullOrEmpty()) {
                    buffer.append(delta)
                    val len = buffer.length
                    val phase = when {
                        len < 220 -> "Designing tempo, key & vibe…"
                        len < 650 -> "Composing chord progressions…"
                        len < 1300 -> "Writing lyrics & song structure…"
                        len < 2100 -> "Arranging melody notes & drums…"
                        else -> "Mastering final track stems…"
                    }
                    onProgress(phase, len)
                }
            }
            buffer.toString()
        }
        if (json.isBlank()) {
            throw IllegalStateException("AI returned an empty track response. Please try again.")
        }
        return json
    }

    private fun parseTrackJson(
        jsonString: String,
        prompt: String,
        mode: String,
        instrumental: Boolean
    ): SongTrack {
        val obj = JSONObject(jsonString)

        val instrumentsArr = obj.optJSONArray("instruments")
        val instruments = mutableListOf<String>()
        if (instrumentsArr != null) {
            for (i in 0 until instrumentsArr.length()) {
                val item = instrumentsArr.optString(i).trim()
                if (item.isNotBlank()) instruments.add(item.take(40))
            }
        }

        val sectionsArr = obj.optJSONArray("sections")
        val sections = mutableListOf<TrackSection>()
        if (sectionsArr != null) {
            for (i in 0 until sectionsArr.length()) {
                val sObj = sectionsArr.optJSONObject(i) ?: continue
                val chordsArr = sObj.optJSONArray("chords")
                val chords = mutableListOf<String>()
                if (chordsArr != null) {
                    for (c in 0 until chordsArr.length()) {
                        val chord = chordsArr.optString(c).trim()
                        if (chord.isNotBlank()) chords.add(chord.take(24))
                    }
                }
                val melodyArr = sObj.optJSONArray("melodyNotes")
                val melody = mutableListOf<Long>()
                if (melodyArr != null) {
                    for (m in 0 until melodyArr.length()) {
                        val note = melodyArr.optLong(m, 0L)
                        melody.add(if (note in 36L..96L) note else 0L)
                    }
                }
                sections.add(
                    TrackSection(
                        name = sObj.optString("name", "Section ${i + 1}").trim().take(60),
                        lyrics = if (instrumental) "" else sObj.optString("lyrics", "").trim().take(SongTrack.MAX_LYRICS_LEN),
                        chords = chords.take(8),
                        bars = sObj.optLong("bars", 4L).coerceIn(2L, 8L),
                        energy = sObj.optDouble("energy", 0.7).coerceIn(0.15, 1.0),
                        melodyNotes = melody.take(32)
                    )
                )
            }
        }

        return SongTrack(
            title = obj.optString("title", "Untitled Composition").trim().take(SongTrack.MAX_TITLE_LEN),
            prompt = prompt.take(SongTrack.MAX_PROMPT_LEN),
            mode = if (mode == SongTrack.MODE_IDEA) SongTrack.MODE_IDEA else SongTrack.MODE_FULL_SONG,
            genre = obj.optString("genre", "Synthwave").trim().take(40),
            mood = obj.optString("mood", "Dreamy").trim().take(40),
            bpm = obj.optLong("bpm", 116L).coerceIn(55L, 185L),
            musicalKey = obj.optString("musicalKey", "Am").trim().take(24),
            summary = obj.optString("summary", "").trim().take(SongTrack.MAX_SUMMARY_LEN),
            instrumental = instrumental,
            favorite = false,
            drumStyle = obj.optString("drumStyle", "four_on_floor").trim().take(40),
            leadTimbre = obj.optString("leadTimbre", "saw_synth").trim().take(40),
            bassStyle = obj.optString("bassStyle", "synth_octave").trim().take(40),
            swingAmount = obj.optDouble("swingAmount", 0.0).coerceIn(0.0, 0.35),
            instruments = instruments.take(SongTrack.MAX_INSTRUMENTS),
            sections = sections.take(SongTrack.MAX_SECTIONS)
        )
    }
}
