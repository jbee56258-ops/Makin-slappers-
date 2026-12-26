package com.example.audio

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import com.example.data.SongTrack
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

private const val TAG = "WavecraftSynth"

data class PlayerState(
    val activeTrack: SongTrack? = null,
    val isPlaying: Boolean = false,
    val currentBarIndex: Int = 0,
    val totalBars: Int = 0,
    val currentSectionIndex: Int = 0,
    val currentChord: String = "",
    val progressFraction: Float = 0f,
    val elapsedSeconds: Int = 0,
    val totalSeconds: Int = 0,
    val bpmScale: Float = 1.0f,
    val loopSection: Boolean = false,
    val stems: StemMix = StemMix(),
    val visualizerBars: FloatArray = FloatArray(32) { 0.10f }
)

class WavecraftSynthEngine {
    private val engineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var playbackJob: Job? = null
    private var audioTrack: AudioTrack? = null

    private var compiledBars: List<CompiledBar> = emptyList()

    private val _state = MutableStateFlow(PlayerState())
    val state: StateFlow<PlayerState> = _state.asStateFlow()

    @Volatile
    private var requestedSeekBar: Int? = null

    @Volatile
    private var currentStems: StemMix = StemMix()

    @Volatile
    private var currentBpmScale: Double = 1.0

    @Volatile
    private var currentLoopSection: Boolean = false

    fun loadTrack(track: SongTrack, autoPlay: Boolean = false) {
        stopPlaybackInternal()
        compiledBars = TrackSynthesizerDsp.compileTrack(track)
        val firstSection = track.sections.firstOrNull()
        val firstChord = firstSection?.chords?.firstOrNull() ?: track.musicalKey
        _state.value = PlayerState(
            activeTrack = track,
            isPlaying = false,
            currentBarIndex = 0,
            totalBars = compiledBars.size,
            currentSectionIndex = 0,
            currentChord = firstChord,
            progressFraction = 0f,
            elapsedSeconds = 0,
            totalSeconds = track.totalDurationSeconds(),
            bpmScale = currentBpmScale.toFloat(),
            loopSection = currentLoopSection,
            stems = currentStems,
            visualizerBars = FloatArray(32) { 0.12f }
        )
        if (autoPlay) {
            play()
        }
    }

    fun loadTrackKeepState(updatedTrack: SongTrack) {
        _state.value = _state.value.copy(activeTrack = updatedTrack)
    }

    fun togglePlayPause() {
        val current = _state.value
        if (current.activeTrack == null) return
        if (current.isPlaying) {
            pause()
        } else {
            play()
        }
    }

    fun play() {
        val track = _state.value.activeTrack ?: return
        if (compiledBars.isEmpty()) {
            compiledBars = TrackSynthesizerDsp.compileTrack(track)
        }
        if (_state.value.isPlaying) return

        val startBar = if (_state.value.currentBarIndex >= compiledBars.size - 1 &&
            _state.value.progressFraction >= 0.98f
        ) {
            0
        } else {
            _state.value.currentBarIndex
        }

        _state.value = _state.value.copy(isPlaying = true)
        playbackJob?.cancel()
        playbackJob = engineScope.launch {
            var localAudioTrack: AudioTrack? = null
            try {
                val minBufBytes = AudioTrack.getMinBufferSize(
                    TrackSynthesizerDsp.SAMPLE_RATE,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT
                ).coerceAtLeast(8192)

                localAudioTrack = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(TrackSynthesizerDsp.SAMPLE_RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(minBufBytes * 2)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()

                audioTrack = localAudioTrack
                localAudioTrack.play()

                var barIndex = startBar.coerceIn(0, (compiledBars.size - 1).coerceAtLeast(0))
                var activeScale = currentBpmScale
                var delayBuf = TrackSynthesizerDsp.createDelayBuffer(track.bpm, activeScale)
                val delayWriteIdx = intArrayOf(0)
                val vizBars = FloatArray(32) { 0.12f }

                while (isActive && barIndex < compiledBars.size) {
                    val seekTarget = requestedSeekBar
                    if (seekTarget != null) {
                        requestedSeekBar = null
                        barIndex = seekTarget.coerceIn(0, (compiledBars.size - 1).coerceAtLeast(0))
                    }

                    activeScale = currentBpmScale
                    val bar = compiledBars[barIndex]
                    val section = track.sections.getOrNull(bar.sectionIndex)
                    val chordsInSection = section?.chords.orEmpty()
                    val chordLabel = if (chordsInSection.isNotEmpty()) {
                        chordsInSection[bar.barInSection % chordsInSection.size]
                    } else {
                        track.musicalKey
                    }

                    val samplesCount = TrackSynthesizerDsp.samplesPerBar(track.bpm, activeScale)
                    val pcm = ShortArray(samplesCount)
                    TrackSynthesizerDsp.renderBarSamples(
                        track = track,
                        bar = bar,
                        bpmScale = activeScale,
                        stems = currentStems,
                        outSamples = pcm,
                        delayBuffer = delayBuf,
                        delayWriteIdxRef = delayWriteIdx,
                        visualizerOut = vizBars
                    )

                    val secPerBar = samplesCount.toDouble() / TrackSynthesizerDsp.SAMPLE_RATE
                    val totalSec = (compiledBars.size * secPerBar).toInt().coerceAtLeast(1)
                    val elapsedSec = (barIndex * secPerBar).toInt()
                    val fraction = if (compiledBars.size > 1) {
                        barIndex.toFloat() / compiledBars.size.toFloat()
                    } else {
                        0f
                    }

                    _state.value = _state.value.copy(
                        isPlaying = true,
                        currentBarIndex = barIndex,
                        currentSectionIndex = bar.sectionIndex,
                        currentChord = chordLabel,
                        progressFraction = fraction,
                        elapsedSeconds = elapsedSec,
                        totalSeconds = totalSec,
                        visualizerBars = vizBars.copyOf()
                    )

                    // Stream in smaller chunks so pause/seek feels instantaneous
                    val chunkSize = 2048
                    var offset = 0
                    while (offset < pcm.size && isActive && requestedSeekBar == null) {
                        val toWrite = minOf(chunkSize, pcm.size - offset)
                        val written = localAudioTrack.write(pcm, offset, toWrite, AudioTrack.WRITE_BLOCKING)
                        if (written <= 0) break
                        offset += written
                    }

                    if (!isActive) break
                    if (requestedSeekBar != null) continue

                    val nextBar = barIndex + 1
                    val shouldLoop = currentLoopSection &&
                        (nextBar >= compiledBars.size || compiledBars[nextBar].sectionIndex != bar.sectionIndex)

                    barIndex = if (shouldLoop) {
                        compiledBars.indexOfFirst { it.sectionIndex == bar.sectionIndex }.coerceAtLeast(0)
                    } else if (nextBar >= compiledBars.size) {
                        // Finished playing the full track
                        _state.value = _state.value.copy(
                            isPlaying = false,
                            currentBarIndex = 0,
                            currentSectionIndex = 0,
                            progressFraction = 0f,
                            elapsedSeconds = 0,
                            visualizerBars = FloatArray(32) { 0.10f }
                        )
                        break
                    } else {
                        nextBar
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "AudioTrack playback error", e)
                _state.value = _state.value.copy(isPlaying = false)
            } finally {
                try {
                    localAudioTrack?.stop()
                    localAudioTrack?.release()
                } catch (_: Exception) {
                }
                if (audioTrack === localAudioTrack) {
                    audioTrack = null
                }
            }
        }
    }

    fun pause() {
        stopPlaybackInternal()
        _state.value = _state.value.copy(
            isPlaying = false,
            visualizerBars = FloatArray(32) { 0.10f }
        )
    }

    fun stop() {
        stopPlaybackInternal()
        _state.value = _state.value.copy(
            isPlaying = false,
            currentBarIndex = 0,
            currentSectionIndex = 0,
            progressFraction = 0f,
            elapsedSeconds = 0,
            visualizerBars = FloatArray(32) { 0.10f }
        )
    }

    fun seekToFraction(fraction: Float) {
        if (compiledBars.isEmpty()) return
        val target = (fraction.coerceIn(0f, 1f) * (compiledBars.size - 1)).toInt()
        seekToBar(target)
    }

    fun jumpToSection(sectionIndex: Int) {
        val barIdx = compiledBars.indexOfFirst { it.sectionIndex == sectionIndex }
        if (barIdx >= 0) {
            seekToBar(barIdx)
            if (!_state.value.isPlaying) {
                play()
            }
        }
    }

    fun stepSection(delta: Int) {
        val sections = _state.value.activeTrack?.sections.orEmpty()
        if (sections.isEmpty()) return
        val target = (_state.value.currentSectionIndex + delta).coerceIn(0, sections.lastIndex)
        jumpToSection(target)
    }

    private fun seekToBar(targetBar: Int) {
        val safeBar = targetBar.coerceIn(0, (compiledBars.size - 1).coerceAtLeast(0))
        val bar = compiledBars.getOrNull(safeBar) ?: return
        val track = _state.value.activeTrack ?: return
        val secPerBar = TrackSynthesizerDsp.samplesPerBar(track.bpm, currentBpmScale).toDouble() /
            TrackSynthesizerDsp.SAMPLE_RATE
        requestedSeekBar = safeBar
        _state.value = _state.value.copy(
            currentBarIndex = safeBar,
            currentSectionIndex = bar.sectionIndex,
            progressFraction = if (compiledBars.size > 1) safeBar.toFloat() / compiledBars.size.toFloat() else 0f,
            elapsedSeconds = (safeBar * secPerBar).toInt()
        )
    }

    fun toggleStem(stemName: String) {
        currentStems = when (stemName) {
            "drums" -> currentStems.copy(drums = !currentStems.drums)
            "bass" -> currentStems.copy(bass = !currentStems.bass)
            "chords" -> currentStems.copy(chords = !currentStems.chords)
            "melody" -> currentStems.copy(melody = !currentStems.melody)
            else -> currentStems
        }
        _state.value = _state.value.copy(stems = currentStems)
    }

    fun setBpmScale(scale: Float) {
        val safe = scale.coerceIn(0.75f, 1.35f)
        currentBpmScale = safe.toDouble()
        val track = _state.value.activeTrack
        val totalSec = if (track != null && compiledBars.isNotEmpty()) {
            val secPerBar = TrackSynthesizerDsp.samplesPerBar(track.bpm, currentBpmScale).toDouble() /
                TrackSynthesizerDsp.SAMPLE_RATE
            (compiledBars.size * secPerBar).toInt().coerceAtLeast(1)
        } else {
            _state.value.totalSeconds
        }
        _state.value = _state.value.copy(bpmScale = safe, totalSeconds = totalSec)
    }

    fun toggleLoopSection() {
        currentLoopSection = !currentLoopSection
        _state.value = _state.value.copy(loopSection = currentLoopSection)
    }

    suspend fun exportTrackToWav(context: Context, track: SongTrack): Result<File> =
        withContext(Dispatchers.IO) {
            try {
                val bars = TrackSynthesizerDsp.compileTrack(track)
                val samplesPerBar = TrackSynthesizerDsp.samplesPerBar(track.bpm, currentBpmScale)
                val delayBuf = TrackSynthesizerDsp.createDelayBuffer(track.bpm, currentBpmScale)
                val delayIdx = intArrayOf(0)
                val pcmOut = ShortArray(samplesPerBar)
                val byteStream = ByteArrayOutputStream(bars.size * samplesPerBar * 2)
                val bb = ByteBuffer.allocate(samplesPerBar * 2).order(ByteOrder.LITTLE_ENDIAN)

                bars.forEach { bar ->
                    TrackSynthesizerDsp.renderBarSamples(
                        track = track,
                        bar = bar,
                        bpmScale = currentBpmScale,
                        stems = currentStems,
                        outSamples = pcmOut,
                        delayBuffer = delayBuf,
                        delayWriteIdxRef = delayIdx
                    )
                    bb.clear()
                    for (s in pcmOut) bb.putShort(s)
                    byteStream.write(bb.array())
                }

                val pcmBytes = byteStream.toByteArray()
                val exportsDir = File(context.cacheDir, "exports").apply { mkdirs() }
                val safeName = track.title.lowercase()
                    .replace(Regex("[^a-z0-9]+"), "_")
                    .trim('_')
                    .ifBlank { "wavecraft_track" }
                val wavFile = File(exportsDir, "${safeName}.wav")

                FileOutputStream(wavFile).use { fos ->
                    fos.write(createWavHeader(pcmBytes.size, TrackSynthesizerDsp.SAMPLE_RATE))
                    fos.write(pcmBytes)
                }
                Result.success(wavFile)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to export WAV", e)
                Result.failure(e)
            }
        }

    private fun createWavHeader(dataSize: Int, sampleRate: Int): ByteArray {
        val totalDataLen = dataSize + 36
        val byteRate = sampleRate * 2 // mono 16-bit
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray(Charsets.US_ASCII))
        header.putInt(totalDataLen)
        header.put("WAVE".toByteArray(Charsets.US_ASCII))
        header.put("fmt ".toByteArray(Charsets.US_ASCII))
        header.putInt(16) // PCM chunk size
        header.putShort(1) // PCM format
        header.putShort(1) // Mono
        header.putInt(sampleRate)
        header.putInt(byteRate)
        header.putShort(2) // Block align
        header.putShort(16) // Bits per sample
        header.put("data".toByteArray(Charsets.US_ASCII))
        header.putInt(dataSize)
        return header.array()
    }

    private fun stopPlaybackInternal() {
        playbackJob?.cancel()
        playbackJob = null
        try {
            audioTrack?.pause()
            audioTrack?.flush()
            audioTrack?.release()
        } catch (_: Exception) {
        }
        audioTrack = null
    }

    fun release() {
        stopPlaybackInternal()
    }
}
