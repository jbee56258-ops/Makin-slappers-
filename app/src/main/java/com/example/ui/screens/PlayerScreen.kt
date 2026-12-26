package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.audio.PlayerState
import com.example.data.SongTrack
import com.example.data.StudioPresets
import com.example.data.TrackSection
import com.example.ui.GenerationUiState
import com.example.ui.components.GeneratingWaveformCard
import com.example.ui.components.LiveSpectrumVisualizer
import com.example.ui.components.MonoBadge
import com.example.ui.components.TrackVinylArt
import com.example.ui.components.formatTimecode
import com.example.ui.components.genreColorsFor
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PlayerScreen(
    playerState: PlayerState,
    generationState: GenerationUiState,
    isExportingWav: Boolean,
    onTogglePlayPause: () -> Unit,
    onSeek: (Float) -> Unit,
    onStepSection: (Int) -> Unit,
    onJumpToSection: (Int) -> Unit,
    onToggleLoopSection: () -> Unit,
    onToggleStem: (String) -> Unit,
    onSetBpmScale: (Float) -> Unit,
    onToggleFavorite: (SongTrack) -> Unit,
    onRenameTrack: (SongTrack, String) -> Unit,
    onUpdateLyrics: (SongTrack, Int, String) -> Unit,
    onRemixTrack: (String) -> Unit,
    onExportWav: (android.content.Context, SongTrack) -> Unit,
    onShareLyrics: (android.content.Context, SongTrack) -> Unit,
    onDeleteTrack: (SongTrack) -> Unit,
    onGoToStudio: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val track = playerState.activeTrack

    if (track == null) {
        EmptyDeckPlaceholder(onGoToStudio = onGoToStudio, modifier = modifier)
        return
    }

    val colors = genreColorsFor(track.genre)
    var inspectorTab by rememberSaveable { mutableIntStateOf(0) }
    var menuExpanded by remember { mutableStateOf(false) }
    var showRemixSheet by remember { mutableStateOf(false) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var editingSectionIdx by remember { mutableStateOf<Int?>(null) }

    val effectiveBpm = (track.bpm * playerState.bpmScale).roundToInt()

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 110.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Header Row
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 680.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MonoBadge(
                        text = if (track.mode == SongTrack.MODE_IDEA) "IDEA" else "FULL SONG",
                        accent = colors.primary
                    )
                    if (playerState.currentChord.isNotBlank()) {
                        MonoBadge(
                            text = "CHORD: ${playerState.currentChord}",
                            accent = colors.secondary
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (track.id.isNotBlank()) {
                        IconButton(
                            onClick = { onToggleFavorite(track) },
                            modifier = Modifier.testTag("player_favorite_button")
                        ) {
                            Icon(
                                imageVector = if (track.favorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                contentDescription = if (track.favorite) "Remove from favorites" else "Save to favorites",
                                tint = if (track.favorite) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Box {
                        IconButton(
                            onClick = { menuExpanded = true },
                            modifier = Modifier.testTag("player_more_menu")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MoreVert,
                                contentDescription = "Track options",
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        DropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.action_share_audio)) },
                                leadingIcon = { Icon(Icons.Rounded.AudioFile, contentDescription = null) },
                                onClick = {
                                    menuExpanded = false
                                    onExportWav(context, track)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(stringResource(R.string.action_share_lyrics)) },
                                leadingIcon = { Icon(Icons.Rounded.Share, contentDescription = null) },
                                onClick = {
                                    menuExpanded = false
                                    onShareLyrics(context, track)
                                }
                            )
                            if (track.id.isNotBlank()) {
                                DropdownMenuItem(
                                    text = { Text("Rename Track") },
                                    leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
                                    onClick = {
                                        menuExpanded = false
                                        showRenameDialog = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(R.string.action_delete_track)) },
                                    leadingIcon = {
                                        Icon(
                                            Icons.Rounded.DeleteOutline,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.error
                                        )
                                    },
                                    onClick = {
                                        menuExpanded = false
                                        showDeleteConfirm = true
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }

        // Remixing indicator
        item {
            AnimatedVisibility(visible = generationState is GenerationUiState.Generating) {
                if (generationState is GenerationUiState.Generating) {
                    GeneratingWaveformCard(
                        phaseLabel = generationState.phase,
                        charsReceived = generationState.charsReceived,
                        modifier = Modifier.widthIn(max = 680.dp)
                    )
                }
            }
        }

        // Vinyl Turntable + Track Title + Live Visualizer Deck
        item {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 680.dp)
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    TrackVinylArt(
                        genre = track.genre,
                        isPlaying = playerState.isPlaying,
                        size = 168.dp
                    )

                    Text(
                        text = track.title,
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        textAlign = TextAlign.Center
                    )

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        MonoBadge(track.genre, colors.primary)
                        MonoBadge(track.mood, colors.secondary)
                        MonoBadge("$effectiveBpm BPM", MaterialTheme.colorScheme.tertiary)
                        MonoBadge("KEY ${track.musicalKey}", MaterialTheme.colorScheme.onSurfaceVariant)
                    }

                    LiveSpectrumVisualizer(
                        bars = playerState.visualizerBars,
                        genre = track.genre,
                        isPlaying = playerState.isPlaying
                    )

                    // Scrubber & Timecodes
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Slider(
                            value = playerState.progressFraction.coerceIn(0f, 1f),
                            onValueChange = onSeek,
                            colors = SliderDefaults.colors(
                                thumbColor = colors.primary,
                                activeTrackColor = colors.primary,
                                inactiveTrackColor = MaterialTheme.colorScheme.outlineVariant
                            ),
                            modifier = Modifier.testTag("player_seek_slider")
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = formatTimecode(playerState.elapsedSeconds),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = track.sections.getOrNull(playerState.currentSectionIndex)?.name.orEmpty(),
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.primary
                            )
                            Text(
                                text = formatTimecode(playerState.totalSeconds),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    // Transport Row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Tempo Cycle Button
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .height(48.dp)
                                .clickable {
                                    val next = when {
                                        playerState.bpmScale < 0.9f -> 1.0f
                                        playerState.bpmScale < 1.15f -> 1.25f
                                        else -> 0.75f
                                    }
                                    onSetBpmScale(next)
                                }
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier.padding(horizontal = 12.dp)
                            ) {
                                Text(
                                    text = "${playerState.bpmScale}x",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.secondary
                                )
                            }
                        }

                        IconButton(onClick = { onStepSection(-1) }) {
                            Icon(
                                imageVector = Icons.Rounded.SkipPrevious,
                                contentDescription = "Previous section",
                                modifier = Modifier.size(30.dp)
                            )
                        }

                        Surface(
                            shape = CircleShape,
                            color = colors.primary,
                            modifier = Modifier
                                .size(64.dp)
                                .clickable(onClick = onTogglePlayPause)
                                .testTag("player_play_pause_button")
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = if (playerState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = if (playerState.isPlaying) "Pause" else "Play",
                                    tint = Color(0xFF0B0E14),
                                    modifier = Modifier.size(34.dp)
                                )
                            }
                        }

                        IconButton(onClick = { onStepSection(1) }) {
                            Icon(
                                imageVector = Icons.Rounded.SkipNext,
                                contentDescription = "Next section",
                                modifier = Modifier.size(30.dp)
                            )
                        }

                        IconButton(
                            onClick = onToggleLoopSection,
                            modifier = Modifier.testTag("player_loop_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.RepeatOne,
                                contentDescription = "Loop current section",
                                tint = if (playerState.loopSection) colors.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    // Action Buttons Row: AI Remix & Export WAV
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = { showRemixSheet = true },
                            enabled = generationState !is GenerationUiState.Generating,
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("player_remix_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.AutoAwesome,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.action_remix))
                        }

                        OutlinedButton(
                            onClick = { onExportWav(context, track) },
                            enabled = !isExportingWav,
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("player_export_wav_button")
                        ) {
                            if (isExportingWav) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.AudioFile,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("Export WAV")
                            }
                        }
                    }
                }
            }
        }

        // 4-Channel Live Stem Mixer Strip
        item {
            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 680.dp)
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "LIVE STEM MIXER",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        StemPad("Drums", playerState.stems.drums, colors.primary, { onToggleStem("drums") }, Modifier.weight(1f))
                        StemPad("Bass", playerState.stems.bass, colors.secondary, { onToggleStem("bass") }, Modifier.weight(1f))
                        StemPad("Chords", playerState.stems.chords, MaterialTheme.colorScheme.tertiary, { onToggleStem("chords") }, Modifier.weight(1f))
                        StemPad("Melody", playerState.stems.melody, colors.primary, { onToggleStem("melody") }, Modifier.weight(1f))
                    }
                }
            }
        }

        // Inspector Tabs: Lyrics vs Structure
        item {
            TabRow(
                selectedTabIndex = inspectorTab,
                containerColor = MaterialTheme.colorScheme.surfaceContainer,
                contentColor = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 680.dp)
                    .clip(RoundedCornerShape(14.dp))
            ) {
                Tab(
                    selected = inspectorTab == 0,
                    onClick = { inspectorTab = 0 },
                    text = { Text("Lyrics & Cues") }
                )
                Tab(
                    selected = inspectorTab == 1,
                    onClick = { inspectorTab = 1 },
                    text = { Text("Chords & Mix") }
                )
            }
        }

        if (inspectorTab == 0) {
            itemsIndexed(track.sections) { idx, section ->
                val isCurrent = idx == playerState.currentSectionIndex
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = if (isCurrent) {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    } else {
                        MaterialTheme.colorScheme.surfaceContainer
                    },
                    border = BorderStroke(
                        width = if (isCurrent) 1.5.dp else 1.dp,
                        color = if (isCurrent) colors.primary.copy(alpha = 0.7f) else MaterialTheme.colorScheme.outlineVariant
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 680.dp)
                        .clickable { onJumpToSection(idx) }
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (isCurrent && playerState.isPlaying) {
                                    Icon(
                                        imageVector = Icons.Rounded.GraphicEq,
                                        contentDescription = "Playing",
                                        tint = colors.primary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                                Text(
                                    text = section.name.uppercase(),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (isCurrent) colors.primary else MaterialTheme.colorScheme.secondary
                                )
                            }
                            if (track.id.isNotBlank() && !track.instrumental) {
                                IconButton(
                                    onClick = { editingSectionIdx = idx }
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Edit,
                                        contentDescription = "Edit lyrics for ${section.name}",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }

                        if (section.chords.isNotEmpty()) {
                            Text(
                                text = section.chords.joinToString("   •   "),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Text(
                            text = if (section.lyrics.isNotBlank()) {
                                section.lyrics
                            } else {
                                "Instrumental passage — tap to play from here"
                            },
                            style = MaterialTheme.typography.bodyLarge.copy(
                                fontWeight = if (isCurrent) FontWeight.Medium else FontWeight.Normal
                            ),
                            color = if (section.lyrics.isNotBlank()) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            }
                        )
                    }
                }
            }
        } else {
            item {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 680.dp)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Producer Notes",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (track.summary.isNotBlank()) {
                            Text(
                                text = track.summary,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = "Prompt: \"${track.prompt}\"",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                        )
                        if (track.instruments.isNotEmpty()) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                track.instruments.forEach { inst ->
                                    MonoBadge(inst, colors.secondary)
                                }
                            }
                        }
                        Text(
                            text = "Drums: ${track.drumStyle} • Lead: ${track.leadTimbre} • Bass: ${track.bassStyle}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            itemsIndexed(track.sections) { idx, section ->
                SectionEnergyCard(
                    section = section,
                    isActive = idx == playerState.currentSectionIndex,
                    accent = colors.primary,
                    onClick = { onJumpToSection(idx) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .widthIn(max = 680.dp)
                )
            }
        }
    }

    if (showRemixSheet) {
        RemixBottomSheet(
            trackTitle = track.title,
            onDismiss = { showRemixSheet = false },
            onSubmit = { instruction ->
                showRemixSheet = false
                onRemixTrack(instruction)
            }
        )
    }

    if (showRenameDialog) {
        var titleDraft by remember { mutableStateOf(track.title) }
        AlertDialog(
            onDismissRequest = { showRenameDialog = false },
            title = { Text("Rename Track") },
            text = {
                OutlinedTextField(
                    value = titleDraft,
                    onValueChange = { if (it.length <= SongTrack.MAX_TITLE_LEN) titleDraft = it },
                    singleLine = true,
                    label = { Text("Track Title") }
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onRenameTrack(track, titleDraft)
                        showRenameDialog = false
                    },
                    enabled = titleDraft.isNotBlank()
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { showRenameDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete \"${track.title}\"?") },
            text = { Text("This removes the track permanently from your cloud library.") },
            confirmButton = {
                Button(
                    onClick = {
                        showDeleteConfirm = false
                        onDeleteTrack(track)
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") }
            }
        )
    }

    editingSectionIdx?.let { sIdx ->
        val section = track.sections.getOrNull(sIdx)
        if (section != null) {
            var draft by remember(sIdx) { mutableStateOf(section.lyrics) }
            AlertDialog(
                onDismissRequest = { editingSectionIdx = null },
                title = { Text("Edit ${section.name}") },
                text = {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = { if (it.length <= SongTrack.MAX_LYRICS_LEN) draft = it },
                        minLines = 5,
                        maxLines = 9,
                        label = { Text("Lyrics") }
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            onUpdateLyrics(track, sIdx, draft)
                            editingSectionIdx = null
                        }
                    ) {
                        Text("Save Lyrics")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { editingSectionIdx = null }) { Text("Cancel") }
                }
            )
        }
    }
}

@Composable
private fun StemPad(
    label: String,
    active: Boolean,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (active) accent.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, if (active) accent else MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
            .height(54.dp)
            .clickable(onClick = onClick)
            .testTag("stem_pad_${label.lowercase()}")
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(if (active) accent else MaterialTheme.colorScheme.outline)
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = label.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = if (active) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SectionEnergyCard(
    section: TrackSection,
    isActive: Boolean,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, if (isActive) accent else MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier.clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = section.name,
                    style = MaterialTheme.typography.titleSmall,
                    color = if (isActive) accent else MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = "${section.bars} BARS • ${(section.energy * 100).roundToInt()}% ENERGY",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            LinearProgressIndicator(
                progress = { section.energy.toFloat().coerceIn(0f, 1f) },
                color = accent,
                trackColor = MaterialTheme.colorScheme.outlineVariant,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(50))
            )
            if (section.chords.isNotEmpty()) {
                Text(
                    text = section.chords.joinToString("  →  "),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.secondary
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun RemixBottomSheet(
    trackTitle: String,
    onDismiss: () -> Unit,
    onSubmit: (String) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var instruction by remember { mutableStateOf("") }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "AI Remix \"$trackTitle\"",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
            OutlinedTextField(
                value = instruction,
                onValueChange = { instruction = it },
                placeholder = { Text("e.g. Speed it up into an upbeat house anthem with bright synths") },
                minLines = 2,
                maxLines = 4,
                modifier = Modifier.fillMaxWidth()
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StudioPresets.remixSuggestions.forEach { hint ->
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.clickable { instruction = hint }
                    ) {
                        Text(
                            text = hint,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }
            }
            Button(
                onClick = { onSubmit(instruction) },
                enabled = instruction.isNotBlank(),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
            ) {
                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Generate Remix")
            }
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
private fun EmptyDeckPlaceholder(
    onGoToStudio: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.Rounded.MusicNote,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(56.dp)
        )
        Spacer(Modifier.height(16.dp))
        Text(
            text = "No Track Loaded",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "Generate a new song in Studio or pick a track from your Library to start playing and mixing stems.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(20.dp))
        Button(
            onClick = onGoToStudio,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.height(50.dp)
        ) {
            Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.library_empty_cta))
        }
    }
}
