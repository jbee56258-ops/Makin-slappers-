package com.example.audio

import com.example.data.SongTrack
import com.example.data.TrackSection
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin
import kotlin.math.tanh
import kotlin.random.Random

data class StemMix(
    val drums: Boolean = true,
    val bass: Boolean = true,
    val chords: Boolean = true,
    val melody: Boolean = true
)

data class CompiledBar(
    val sectionIndex: Int,
    val barInSection: Int,
    val totalBarIndex: Int,
    val chord: ParsedChord,
    val energy: Double,
    val melodySteps: IntArray // 8 eighth-notes per bar (0 = rest)
)

object TrackSynthesizerDsp {
    const val SAMPLE_RATE = 22050
    private const val TWO_PI = 2.0 * PI

    fun compileTrack(track: SongTrack): List<CompiledBar> {
        val bars = mutableListOf<CompiledBar>()
        val safeSections = if (track.sections.isNotEmpty()) {
            track.sections
        } else {
            listOf(
                TrackSection(
                    name = "Idea Loop",
                    lyrics = "",
                    chords = ChordParser.defaultProgressionForKey(track.musicalKey),
                    bars = 4L,
                    energy = 0.75,
                    melodyNotes = emptyList()
                )
            )
        }

        var globalBar = 0
        safeSections.forEachIndexed { sectionIdx, section ->
            val chordSymbols = section.chords.ifEmpty {
                ChordParser.defaultProgressionForKey(track.musicalKey)
            }
            val parsedChords = chordSymbols.map { ChordParser.parseChord(it, track.musicalKey) }
            val sectionBars = section.bars.coerceIn(1L, 16L).toInt()
            val rawMelody = section.melodyNotes.map { it.toInt() }

            for (b in 0 until sectionBars) {
                val chord = parsedChords[b % parsedChords.size]
                val melodySteps = IntArray(8) { step ->
                    val idx = (b * 8 + step)
                    if (rawMelody.isNotEmpty() && rawMelody[idx % rawMelody.size] in 36..96) {
                        rawMelody[idx % rawMelody.size]
                    } else if (rawMelody.isEmpty() && section.energy > 0.35) {
                        // Gentle harmonic arpeggio fallback if AI omitted melody notes on a section
                        val chordNotes = chord.chordMidis
                        when (step) {
                            0 -> chordNotes[0] + 12
                            2 -> chordNotes.getOrElse(1) { chordNotes[0] } + 12
                            4 -> chordNotes.getOrElse(2) { chordNotes[0] } + 12
                            6 -> chordNotes.getOrElse(1) { chordNotes[0] } + 12
                            else -> 0
                        }
                    } else {
                        0
                    }
                }
                bars.add(
                    CompiledBar(
                        sectionIndex = sectionIdx,
                        barInSection = b,
                        totalBarIndex = globalBar++,
                        chord = chord,
                        energy = section.energy.coerceIn(0.15, 1.0),
                        melodySteps = melodySteps
                    )
                )
            }
        }
        return bars
    }

    /**
     * Synthesizes a single bar into interleaved mono 16-bit PCM samples AND computes 32 spectrum bars.
     */
    fun renderBarSamples(
        track: SongTrack,
        bar: CompiledBar,
        bpmScale: Double,
        stems: StemMix,
        outSamples: ShortArray,
        delayBuffer: FloatArray,
        delayWriteIdxRef: IntArray,
        visualizerOut: FloatArray? = null
    ) {
        val sampleCount = outSamples.size
        val barDurationSec = sampleCount.toDouble() / SAMPLE_RATE
        val sixteenthLen = barDurationSec / 16.0
        val energy = bar.energy
        val drumStyle = track.drumStyle.lowercase()
        val leadTimbre = track.leadTimbre.lowercase()
        val bassStyle = track.bassStyle.lowercase()
        val swing = track.swingAmount.coerceIn(0.0, 0.32)
        val rng = Random(bar.totalBarIndex * 7919 + 42)

        // Precompute chord frequencies
        val chordFreqs = bar.chord.chordMidis.map { ChordParser.midiToHz(it) }.toDoubleArray()
        val bassHz = ChordParser.midiToHz(bar.chord.bassMidi)
        val bassFifthHz = ChordParser.midiToHz(bar.chord.bassMidi + 7)
        val bassOctaveHz = ChordParser.midiToHz(bar.chord.bassMidi + 12)

        // Precompute drum trigger positions inside the bar (16 steps)
        val kickSteps = kickPattern(drumStyle, energy, bar.barInSection)
        val snareSteps = snarePattern(drumStyle, energy)
        val hatSteps = hatPattern(drumStyle, energy)

        val kickTimes = kickSteps.map { step -> stepTime(step, sixteenthLen, swing) }.toDoubleArray()
        val snareTimes = snareSteps.map { step -> stepTime(step, sixteenthLen, swing) }.toDoubleArray()
        val hatTimes = hatSteps.map { step -> stepTime(step, sixteenthLen, swing) }.toDoubleArray()

        val delayLen = delayBuffer.size
        var delayIdx = delayWriteIdxRef[0]
        var lpStatePad = 0.0
        var lpStateBass = 0.0
        var lpStateHat = 0.0

        val stepLengthEighth = barDurationSec / 8.0
        val padCutoff = (0.045 + 0.08 * energy).coerceIn(0.03, 0.22)
        val bassCutoff = when {
            "acid" in bassStyle -> 0.22
            "synth" in bassStyle -> 0.14
            else -> 0.07
        }

        // Accumulators for lightweight visualizer feedback (32 bands)
        var peakLow = 0.0
        var peakMid = 0.0
        var peakHigh = 0.0
        var peakLead = 0.0

        for (i in 0 until sampleCount) {
            val t = i.toDouble() / SAMPLE_RATE
            val normT = t / barDurationSec

            // 1. Warm Polyphonic Chord Pad / Electric Keys
            var chordSample = 0.0
            if (stems.chords) {
                val attack = (t / 0.08).coerceIn(0.0, 1.0)
                val release = ((barDurationSec - t) / 0.14).coerceIn(0.0, 1.0)
                val env = attack * release
                val pulse = if ("house" in drumStyle || "four" in drumStyle) {
                    // Subtle sidechain ducking on quarter beats
                    val beatPhase = (t * 4.0 / barDurationSec) % 1.0
                    0.55 + 0.45 * (beatPhase / 0.35).coerceIn(0.0, 1.0)
                } else {
                    0.92 + 0.08 * sin(TWO_PI * 0.5 * t)
                }
                var sum = 0.0
                for (c in chordFreqs.indices) {
                    val f = chordFreqs[c]
                    val s1 = sin(TWO_PI * f * t)
                    val s2 = sin(TWO_PI * (f * 1.0035) * t + c * 0.7) * 0.55
                    val s3 = if ("warm_keys" in leadTimbre || "lofi" in drumStyle) {
                        sin(TWO_PI * (f * 2.0) * t) * 0.18 * exp(-t * 1.8)
                    } else {
                        triangleWave(f * 0.997, t) * 0.32
                    }
                    sum += s1 + s2 + s3
                }
                val rawPad = (sum / chordFreqs.size.coerceAtLeast(1)) * env * pulse
                lpStatePad += padCutoff * (rawPad - lpStatePad)
                chordSample = lpStatePad * (0.28 + 0.10 * energy)
            }

            // 2. Bassline Synth
            var bassSample = 0.0
            if (stems.bass && energy >= 0.28) {
                val eighthIdx = (t / stepLengthEighth).toInt().coerceIn(0, 7)
                val eighthLocalT = t - eighthIdx * stepLengthEighth
                val curFreq = when {
                    "octave" in bassStyle && (eighthIdx % 2 == 1) -> bassOctaveHz
                    "finger" in bassStyle && eighthIdx == 6 -> bassFifthHz
                    "acid" in bassStyle && eighthIdx in listOf(3, 7) -> bassOctaveHz
                    else -> bassHz
                }
                val bEnv = if ("sub" in bassStyle || "ambient" in drumStyle) {
                    (eighthLocalT / 0.02).coerceIn(0.0, 1.0) * exp(-eighthLocalT * 1.6)
                } else {
                    (eighthLocalT / 0.008).coerceIn(0.0, 1.0) * exp(-eighthLocalT * 4.5)
                }
                val rawBass = when {
                    "acid" in bassStyle || "octave" in bassStyle ->
                        0.65 * sin(TWO_PI * curFreq * t) + 0.35 * sawWave(curFreq, t)
                    "finger" in bassStyle ->
                        0.8 * sin(TWO_PI * curFreq * t) + 0.2 * triangleWave(curFreq * 2.0, t)
                    else ->
                        sin(TWO_PI * curFreq * t)
                }
                lpStateBass += bassCutoff * (rawBass * bEnv - lpStateBass)
                bassSample = lpStateBass * (0.34 + 0.14 * energy)
            }

            // 3. Lead Melody with gentle echo delay
            var leadSample = 0.0
            if (stems.melody) {
                val step = (t / stepLengthEighth).toInt().coerceIn(0, 7)
                val localT = t - step * stepLengthEighth
                val midi = bar.melodySteps[step]
                if (midi in 36..96) {
                    val f = ChordParser.midiToHz(midi)
                    val vibrato = 1.0 + 0.004 * sin(TWO_PI * 5.2 * t) * (localT * 3.0).coerceIn(0.0, 1.0)
                    val env = when {
                        "bell" in leadTimbre || "guitar" in leadTimbre ->
                            (localT / 0.004).coerceIn(0.0, 1.0) * exp(-localT * 5.8)
                        "flute" in leadTimbre ->
                            (localT / 0.045).coerceIn(0.0, 1.0) * exp(-localT * 2.2)
                        else ->
                            (localT / 0.012).coerceIn(0.0, 1.0) * exp(-localT * 3.4)
                    }
                    val osc = when {
                        "saw" in leadTimbre ->
                            0.55 * sawWave(f * vibrato, t) + 0.45 * sin(TWO_PI * f * vibrato * t)
                        "bell" in leadTimbre ->
                            0.72 * sin(TWO_PI * f * t) + 0.28 * sin(TWO_PI * f * 3.0 * t) * exp(-localT * 9.0)
                        "guitar" in leadTimbre ->
                            0.65 * triangleWave(f, t) + 0.35 * sin(TWO_PI * f * 2.0 * t) * exp(-localT * 7.0)
                        "flute" in leadTimbre ->
                            0.88 * sin(TWO_PI * f * vibrato * t) + 0.12 * triangleWave(f * 2.0, t)
                        else ->
                            0.7 * sin(TWO_PI * f * t) + 0.3 * triangleWave(f, t)
                    }
                    leadSample = osc * env * (0.20 + 0.10 * energy)
                }

                // Soft stereo-style echo delay
                val echo = delayBuffer[delayIdx]
                val withEcho = leadSample + echo * 0.34
                delayBuffer[delayIdx] = (leadSample + echo * 0.42).toFloat()
                delayIdx++
                if (delayIdx >= delayLen) delayIdx = 0
                leadSample = withEcho
            }

            // 4. Procedural Drum Machine
            var kickSample = 0.0
            var snareSample = 0.0
            var hatSample = 0.0
            if (stems.drums && energy >= 0.22) {
                for (kt in kickTimes) {
                    val dt = t - kt
                    if (dt in 0.0..0.28) {
                        val pitchEnv = 48.0 + 145.0 * exp(-dt * 28.0)
                        val ampEnv = exp(-dt * 11.5)
                        kickSample += sin(TWO_PI * pitchEnv * dt) * ampEnv * 0.56
                    }
                }
                for (st in snareTimes) {
                    val dt = t - st
                    if (dt in 0.0..0.20) {
                        val noise = rng.nextDouble(-1.0, 1.0)
                        val tone = sin(TWO_PI * 190.0 * dt) * exp(-dt * 24.0)
                        val env = exp(-dt * 18.0)
                        snareSample += (noise * 0.34 + tone * 0.24) * env
                    }
                }
                for (ht in hatTimes) {
                    val dt = t - ht
                    if (dt in 0.0..0.065) {
                        val rawNoise = rng.nextDouble(-1.0, 1.0)
                        val hpNoise = rawNoise - lpStateHat
                        lpStateHat = rawNoise * 0.65
                        val env = exp(-dt * 52.0)
                        hatSample += hpNoise * env * (0.13 + 0.05 * energy)
                    }
                }
            }

            val drumMix = kickSample + snareSample + hatSample
            val rawMix = (chordSample + bassSample + leadSample + drumMix) * (0.95)
            // Smooth warm analog tape saturation
            val saturated = tanh(rawMix * 1.15) * 0.90
            val pcm = (saturated.coerceIn(-1.0, 1.0) * 32767.0).toInt().toShort()
            outSamples[i] = pcm

            val absLow = abs(bassSample + kickSample)
            val absMid = abs(chordSample + snareSample)
            val absHigh = abs(hatSample)
            val absLead = abs(leadSample)
            if (absLow > peakLow) peakLow = absLow
            if (absMid > peakMid) peakMid = absMid
            if (absHigh > peakHigh) peakHigh = absHigh
            if (absLead > peakLead) peakLead = absLead

            // Light breathing motion if needed
            @Suppress("UNUSED_VARIABLE")
            val unused = normT
        }

        delayWriteIdxRef[0] = delayIdx

        if (visualizerOut != null && visualizerOut.size >= 32) {
            for (b in 0 until 32) {
                val ratio = b / 31.0
                val shape = when {
                    ratio < 0.25 -> peakLow * (0.8 + 0.35 * sin(b * 1.3 + bar.totalBarIndex))
                    ratio < 0.55 -> peakMid * (0.75 + 0.35 * sin(b * 0.9 + bar.totalBarIndex * 1.7))
                    ratio < 0.80 -> peakLead * (0.8 + 0.4 * sin(b * 1.6 + bar.totalBarIndex * 0.8))
                    else -> peakHigh * (0.85 + 0.45 * sin(b * 2.1 + bar.totalBarIndex * 2.3))
                }
                visualizerOut[b] = (shape * 1.65).toFloat().coerceIn(0.08f, 1.0f)
            }
        }
    }

    fun samplesPerBar(bpm: Long, bpmScale: Double = 1.0): Int {
        val safeBpm = (bpm.coerceIn(50L, 200L) * bpmScale).coerceIn(45.0, 220.0)
        val secondsPerBar = (60.0 / safeBpm) * 4.0
        return (secondsPerBar * SAMPLE_RATE).toInt().coerceAtLeast(SAMPLE_RATE)
    }

    fun createDelayBuffer(bpm: Long, bpmScale: Double = 1.0): FloatArray {
        val safeBpm = (bpm.coerceIn(50L, 200L) * bpmScale).coerceIn(45.0, 220.0)
        // Dotted-eighth echo delay
        val dottedEighthSec = (60.0 / safeBpm) * 0.75
        return FloatArray((dottedEighthSec * SAMPLE_RATE).toInt().coerceIn(2048, SAMPLE_RATE))
    }

    private fun stepTime(step: Int, sixteenthLen: Double, swing: Double): Double {
        val swingOffset = if (step % 2 == 1) swing * sixteenthLen * 0.5 else 0.0
        return step * sixteenthLen + swingOffset
    }

    private fun kickPattern(style: String, energy: Double, barInSection: Int): IntArray {
        if (energy < 0.32) return intArrayOf(0)
        return when {
            "four" in style || "house" in style -> intArrayOf(0, 4, 8, 12)
            "boom" in style || "lofi" in style ->
                if (barInSection % 2 == 0) intArrayOf(0, 7, 10) else intArrayOf(0, 6, 10)
            "trap" in style ->
                if (barInSection % 2 == 0) intArrayOf(0, 6, 11) else intArrayOf(0, 3, 10, 14)
            "break" in style -> intArrayOf(0, 10)
            "ambient" in style -> intArrayOf(0, 8)
            else -> intArrayOf(0, 8, 14) // indie / pop groove
        }
    }

    private fun snarePattern(style: String, energy: Double): IntArray {
        if (energy < 0.40) return intArrayOf()
        return when {
            "ambient" in style -> intArrayOf(8)
            "trap" in style -> intArrayOf(8)
            else -> intArrayOf(4, 12)
        }
    }

    private fun hatPattern(style: String, energy: Double): IntArray {
        if (energy < 0.30) return intArrayOf()
        return when {
            "trap" in style -> intArrayOf(0, 2, 4, 6, 7, 8, 10, 12, 13, 14, 15)
            "four" in style || "house" in style -> intArrayOf(2, 6, 10, 14)
            "ambient" in style -> intArrayOf(0, 4, 8, 12)
            else -> intArrayOf(0, 2, 4, 6, 8, 10, 12, 14)
        }
    }

    private fun triangleWave(freq: Double, t: Double): Double {
        val phase = (freq * t) % 1.0
        return if (phase < 0.5) 4.0 * phase - 1.0 else 3.0 - 4.0 * phase
    }

    private fun sawWave(freq: Double, t: Double): Double {
        val phase = (freq * t) % 1.0
        return 2.0 * phase - 1.0
    }
}
