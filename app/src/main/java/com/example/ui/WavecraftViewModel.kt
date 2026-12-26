package com.example.ui

import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.ai.GenerationRequest
import com.example.ai.SongGeneratorService
import com.example.audio.PlayerState
import com.example.audio.WavecraftSynthEngine
import com.example.data.SongTrack
import com.example.data.TrackRepository
import com.example.data.TrackSection
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

private const val TAG = "WavecraftViewModel"

sealed interface LibraryUiState {
    data object Loading : LibraryUiState
    data class Success(val tracks: List<SongTrack>) : LibraryUiState
    data class Error(val message: String) : LibraryUiState
}

sealed interface GenerationUiState {
    data object Idle : GenerationUiState
    data class Generating(val phase: String, val charsReceived: Int) : GenerationUiState
    data class Error(val message: String) : GenerationUiState
}

enum class StudioTab(val route: String) {
    STUDIO("studio"),
    PLAYER("player"),
    LIBRARY("library")
}

class WavecraftViewModel(
    private val repository: TrackRepository,
    private val generatorService: SongGeneratorService = SongGeneratorService(),
    val synthEngine: WavecraftSynthEngine = WavecraftSynthEngine()
) : ViewModel() {

    private val _selectedTab = MutableStateFlow(StudioTab.STUDIO)
    val selectedTab: StateFlow<StudioTab> = _selectedTab.asStateFlow()

    val libraryState: StateFlow<LibraryUiState> = repository.observeTracks()
        .map<List<SongTrack>, LibraryUiState> { tracks -> LibraryUiState.Success(tracks) }
        .catch { error ->
            val firestoreError = generateSequence(error) { it.cause }
                .filterIsInstance<FirebaseFirestoreException>()
                .firstOrNull()
            if (firestoreError == null && error is CancellationException) throw error
            val rootError = firestoreError ?: error
            emit(LibraryUiState.Error(rootError.message ?: "Unable to load your saved tracks."))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000L),
            initialValue = LibraryUiState.Loading
        )

    private val _generationState = MutableStateFlow<GenerationUiState>(GenerationUiState.Idle)
    val generationState: StateFlow<GenerationUiState> = _generationState.asStateFlow()

    private val _isExportingWav = MutableStateFlow(false)
    val isExportingWav: StateFlow<Boolean> = _isExportingWav.asStateFlow()

    val playerState: StateFlow<PlayerState> = synthEngine.state

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val events: SharedFlow<String> = _events.asSharedFlow()

    fun selectTab(tab: StudioTab) {
        _selectedTab.value = tab
    }

    fun dismissGenerationError() {
        if (_generationState.value is GenerationUiState.Error) {
            _generationState.value = GenerationUiState.Idle
        }
    }

    fun generateTrack(
        prompt: String,
        mode: String,
        genreOverride: String?,
        moodOverride: String?,
        bpmOverride: Int?,
        instrumental: Boolean
    ) {
        val cleanPrompt = prompt.trim()
        if (cleanPrompt.isEmpty()) {
            _generationState.value = GenerationUiState.Error("Describe a song idea, mood, or story first.")
            return
        }
        if (_generationState.value is GenerationUiState.Generating) return

        viewModelScope.launch {
            _generationState.value = GenerationUiState.Generating("Starting AI studio session…", 0)
            try {
                val generated = generatorService.generateTrack(
                    request = GenerationRequest(
                        prompt = cleanPrompt,
                        mode = mode,
                        genreOverride = genreOverride,
                        moodOverride = moodOverride,
                        bpmOverride = bpmOverride,
                        instrumental = instrumental
                    ),
                    onProgress = { phase, chars ->
                        _generationState.value = GenerationUiState.Generating(phase, chars)
                    }
                )

                val saveResult = repository.saveTrack(generated)
                val finalTrack = saveResult.getOrElse { error ->
                    _events.tryEmit("Created track locally (cloud save failed: ${error.localizedMessage ?: "error"})")
                    generated
                }

                _generationState.value = GenerationUiState.Idle
                synthEngine.loadTrack(finalTrack, autoPlay = true)
                _selectedTab.value = StudioTab.PLAYER
                _events.tryEmit("Created \"${finalTrack.title}\"")
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Song generation timed out", e)
                _generationState.value = GenerationUiState.Error("Composition timed out. Please try again.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Song generation failed", e)
                _generationState.value = GenerationUiState.Error(
                    e.localizedMessage ?: "Failed to generate track. Please try again."
                )
            }
        }
    }

    fun remixActiveTrack(instruction: String) {
        val original = playerState.value.activeTrack ?: return
        val cleanInstruction = instruction.trim()
        if (cleanInstruction.isEmpty()) {
            _events.tryEmit("Tell Wavecraft how to remix this track.")
            return
        }
        if (_generationState.value is GenerationUiState.Generating) return

        viewModelScope.launch {
            _generationState.value = GenerationUiState.Generating("Remixing \"${original.title}\"…", 0)
            try {
                val remixed = generatorService.remixTrack(
                    original = original,
                    instruction = cleanInstruction,
                    onProgress = { phase, chars ->
                        _generationState.value = GenerationUiState.Generating(phase, chars)
                    }
                )
                val saveResult = repository.saveTrack(remixed)
                val savedTrack = saveResult.getOrElse { error ->
                    _events.tryEmit("Remixed locally (cloud save failed: ${error.localizedMessage ?: "error"})")
                    remixed
                }
                _generationState.value = GenerationUiState.Idle
                synthEngine.loadTrack(savedTrack, autoPlay = true)
                _events.tryEmit("Saved remix \"${savedTrack.title}\"")
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "Remix timed out", e)
                _generationState.value = GenerationUiState.Error("Remix timed out. Please try again.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Remix failed", e)
                _generationState.value = GenerationUiState.Error(
                    e.localizedMessage ?: "Failed to remix track."
                )
            }
        }
    }

    fun openAndPlayTrack(track: SongTrack, autoPlay: Boolean = true) {
        val isSameTrack = playerState.value.activeTrack?.id == track.id && track.id.isNotBlank()
        if (isSameTrack) {
            if (autoPlay && !playerState.value.isPlaying) {
                synthEngine.play()
            }
        } else {
            synthEngine.loadTrack(track, autoPlay = autoPlay)
        }
        _selectedTab.value = StudioTab.PLAYER
    }

    fun quickToggleTrack(track: SongTrack) {
        val isSameTrack = playerState.value.activeTrack?.id == track.id && track.id.isNotBlank()
        if (isSameTrack) {
            synthEngine.togglePlayPause()
        } else {
            synthEngine.loadTrack(track, autoPlay = true)
        }
    }

    fun toggleFavorite(track: SongTrack) {
        if (track.id.isBlank()) return
        val nextFavorite = !track.favorite
        // Optimistic update on active track so Player button responds instantly
        val active = playerState.value.activeTrack
        if (active?.id == track.id) {
            synthEngine.loadTrackKeepState(active.copy(favorite = nextFavorite))
        }
        viewModelScope.launch {
            val result = repository.toggleFavorite(track.id, nextFavorite)
            result.onFailure {
                _events.tryEmit("Could not update favorite status.")
                val curr = playerState.value.activeTrack
                if (curr?.id == track.id) {
                    synthEngine.loadTrackKeepState(curr.copy(favorite = !nextFavorite))
                }
            }
        }
    }

    fun renameTrack(track: SongTrack, newTitle: String) {
        if (track.id.isBlank()) return
        val clean = newTitle.trim().take(SongTrack.MAX_TITLE_LEN)
        if (clean.isEmpty()) return
        viewModelScope.launch {
            val result = repository.updateTitle(track.id, clean)
            result.onSuccess {
                val active = playerState.value.activeTrack
                if (active?.id == track.id) {
                    synthEngine.loadTrackKeepState(active.copy(title = clean))
                }
                _events.tryEmit("Renamed track")
            }.onFailure {
                _events.tryEmit("Could not rename track.")
            }
        }
    }

    fun updateSectionLyrics(track: SongTrack, sectionIndex: Int, newLyrics: String) {
        if (track.id.isBlank()) return
        val updatedSections = track.sections.mapIndexed { idx, section ->
            if (idx == sectionIndex) {
                section.copy(lyrics = newLyrics.trim().take(SongTrack.MAX_LYRICS_LEN))
            } else {
                section
            }
        }
        viewModelScope.launch {
            val result = repository.updateSections(track.id, updatedSections)
            result.onSuccess {
                val active = playerState.value.activeTrack
                if (active?.id == track.id) {
                    synthEngine.loadTrackKeepState(active.copy(sections = updatedSections))
                }
                _events.tryEmit("Lyrics updated")
            }.onFailure {
                _events.tryEmit("Could not save lyrics changes.")
            }
        }
    }

    fun deleteTrack(track: SongTrack) {
        if (track.id.isBlank()) return
        viewModelScope.launch {
            val result = repository.deleteTrack(track.id)
            result.onSuccess {
                if (playerState.value.activeTrack?.id == track.id) {
                    synthEngine.stop()
                }
                _events.tryEmit("Deleted \"${track.title}\"")
            }.onFailure {
                _events.tryEmit("Failed to delete track.")
            }
        }
    }

    fun exportAndShareWav(context: Context, track: SongTrack) {
        if (_isExportingWav.value) return
        viewModelScope.launch {
            _isExportingWav.value = true
            val result = synthEngine.exportTrackToWav(context, track)
            _isExportingWav.value = false
            result.onSuccess { wavFile ->
                try {
                    val uri = FileProvider.getUriForFile(
                        context,
                        "${context.packageName}.fileprovider",
                        wavFile
                    )
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "audio/wav"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        putExtra(Intent.EXTRA_SUBJECT, track.title)
                        putExtra(
                            Intent.EXTRA_TEXT,
                            "Created with Wavecraft: ${track.title} (${track.genre} • ${track.bpm} BPM)"
                        )
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(Intent.createChooser(intent, "Share ${track.title}"))
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to share WAV", e)
                    _events.tryEmit("Could not open share sheet.")
                }
            }.onFailure {
                _events.tryEmit("Failed to render WAV audio file.")
            }
        }
    }

    fun shareLyricSheet(context: Context, track: SongTrack) {
        try {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_SUBJECT, track.title)
                putExtra(Intent.EXTRA_TEXT, track.toShareableLyricSheet())
            }
            context.startActivity(Intent.createChooser(intent, "Share Lyric Sheet"))
        } catch (e: Exception) {
            Log.e(TAG, "Failed to share lyrics", e)
            _events.tryEmit("Could not open share sheet.")
        }
    }

    fun stopPlaybackForSignOut() {
        synthEngine.stop()
    }

    override fun onCleared() {
        synthEngine.release()
        super.onCleared()
    }
}
