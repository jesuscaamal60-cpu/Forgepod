package com.example.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Transform
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.PlaybackState
import com.example.model.AlbumGroup
import com.example.model.ArtistGroup
import com.example.model.FolderScanSummary
import com.example.model.IPodPreferences
import com.example.model.LibrarySortOption
import com.example.model.LibraryViewMode
import com.example.model.OutputAudioFormat
import com.example.model.SongItem
import com.example.ui.LibraryUiState
import com.example.ui.components.AlbumArtThumbnail
import com.example.ui.components.BatchConvertFormatDialog
import com.example.ui.components.BatchEditDialog
import com.example.ui.components.CompatibilityBadge
import com.example.ui.components.PermissionEmptyState
import com.example.ui.components.formatDuration
import com.example.ui.theme.VerifiedEmerald
import com.example.ui.theme.WarnAmber

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    state: LibraryUiState,
    preferences: IPodPreferences,
    playbackState: PlaybackState,
    folderScanSummary: FolderScanSummary?,
    isWideScreen: Boolean,
    onRequestPermission: () -> Unit,
    onImportAudioFiles: () -> Unit,
    onImportFolder: () -> Unit,
    onDismissFolderScan: () -> Unit,
    onConvertFolderSongs: (onlyIncompatible: Boolean, format: OutputAudioFormat, sampleRateHz: Int) -> Unit,
    onRefresh: () -> Unit,
    onSearchChange: (String) -> Unit,
    onViewModeChange: (LibraryViewMode) -> Unit,
    onSortChange: (LibrarySortOption) -> Unit,
    onFilterArtist: (String) -> Unit,
    onFilterAlbum: (String) -> Unit,
    onClearSubFilters: () -> Unit,
    onToggleSelectSong: (Long) -> Unit,
    onSelectSongs: (Collection<Long>) -> Unit,
    onClearSelection: () -> Unit,
    onSongClick: (SongItem) -> Unit,
    onTogglePlaySong: (SongItem) -> Unit,
    onProcessCoverUri: suspend (android.net.Uri) -> ByteArray?,
    onLoadSelectionOwnArtwork: suspend (Set<Long>) -> ByteArray?,
    onExtractSelectionYearGenre: (Set<Long>) -> Pair<String, String>,
    onApplyBatchMetadata: (
        songIds: Set<Long>,
        artist: String?,
        album: String?,
        albumArtist: String?,
        year: String?,
        genre: String?,
        coverArtJpeg: ByteArray?,
        conversionFormat: OutputAudioFormat?
    ) -> Unit,
    onEnqueueBatchOptimize: (List<SongItem>, OutputAudioFormat, Int) -> Unit,
    onToggleHideConverted: (Boolean) -> Unit
) {
    var showSortMenu by remember { mutableStateOf(false) }
    var showBatchEditDialog by remember { mutableStateOf(false) }
    var batchDialogAlbumHint by remember { mutableStateOf<AlbumGroup?>(null) }
    var songsPendingFormatChoice by remember { mutableStateOf<List<SongItem>?>(null) }

    val selectionMode = state.selectedSongIds.isNotEmpty()

    Column(modifier = Modifier.fillMaxSize()) {
        if (selectionMode) {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    titleContentColor = MaterialTheme.colorScheme.onPrimaryContainer
                ),
                navigationIcon = {
                    IconButton(
                        onClick = onClearSelection,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("clear_selection_button")
                    ) {
                        Icon(Icons.Filled.Close, contentDescription = "Cancelar selección")
                    }
                },
                title = {
                    Text(
                        text = "${state.selectedSongIds.size} seleccionada(s)",
                        style = MaterialTheme.typography.titleMedium
                    )
                },
                actions = {
                    IconButton(
                        onClick = { onSelectSongs(state.filteredSongs.map { it.id }) },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("select_all_button")
                    ) {
                        Icon(Icons.Filled.DoneAll, contentDescription = "Seleccionar visibles")
                    }
                    IconButton(
                        onClick = {
                            batchDialogAlbumHint = null
                            showBatchEditDialog = true
                        },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("batch_edit_button")
                    ) {
                        Icon(Icons.Filled.Edit, contentDescription = "Editar metadatos en lote")
                    }
                    IconButton(
                        onClick = {
                            val chosen = state.visibleSongs.filter { it.id in state.selectedSongIds }
                            if (chosen.isNotEmpty()) {
                                songsPendingFormatChoice = chosen
                            }
                        },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("batch_convert_button")
                    ) {
                        Icon(Icons.Filled.Transform, contentDescription = "Convertir lote para iPod")
                    }
                }
            )
        } else {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                ),
                title = {
                    Column {
                        Text(
                            text = "PodForge",
                            style = MaterialTheme.typography.headlineMedium
                        )
                        Text(
                            text = preferences.iPodModel.displayName,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = onImportFolder,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("import_folder_topbar_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CreateNewFolder,
                            contentDescription = "Seleccionar carpeta completa"
                        )
                    }
                    IconButton(
                        onClick = onImportAudioFiles,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("import_audio_topbar_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Add,
                            contentDescription = stringResource(R.string.cd_import_audio)
                        )
                    }
                    IconButton(
                        onClick = onRefresh,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("refresh_library_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = "Reescanear biblioteca"
                        )
                    }
                    Box {
                        IconButton(
                            onClick = { showSortMenu = true },
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .testTag("sort_library_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Sort,
                                contentDescription = "Ordenar canciones"
                            )
                        }
                        DropdownMenu(
                            expanded = showSortMenu,
                            onDismissRequest = { showSortMenu = false }
                        ) {
                            LibrarySortOption.entries.forEach { option ->
                                DropdownMenuItem(
                                    text = { Text("Ordenar por ${option.label}") },
                                    leadingIcon = if (state.sortOption == option) {
                                        { Icon(Icons.Filled.Check, contentDescription = null) }
                                    } else {
                                        null
                                    },
                                    onClick = {
                                        onSortChange(option)
                                        showSortMenu = false
                                    }
                                )
                            }
                        }
                    }
                }
            )
        }

        Box(
            modifier = Modifier
                .fillMaxSize(),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 920.dp)
                    .fillMaxSize()
            ) {
                if (state.allSongs.isEmpty() && !state.isLoading) {
                    PermissionEmptyState(
                        hasPermission = state.hasAudioPermission,
                        onRequestPermission = onRequestPermission,
                        onImportSafFiles = onImportAudioFiles,
                        onImportFolder = onImportFolder,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    // Telemetry summary bar
                    LibraryTelemetryStrip(
                        total = state.visibleSongs.size,
                        compatible = state.ipodCompatibleCount,
                        pending = state.pendingCount,
                        hasUnconverted = state.needsConversionCount > 0,
                        onFilterCompatible = { onViewModeChange(LibraryViewMode.COMPATIBLE) },
                        onFilterNeedsAction = { onViewModeChange(LibraryViewMode.NEEDS_ACTION) }
                    )

                    // Search bar
                    OutlinedTextField(
                        value = state.searchQuery,
                        onValueChange = onSearchChange,
                        placeholder = { Text("Buscar canción, artista, álbum o formato…") },
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                        trailingIcon = {
                            if (state.searchQuery.isNotEmpty()) {
                                IconButton(onClick = { onSearchChange("") }) {
                                    Icon(Icons.Filled.Close, contentDescription = "Limpiar búsqueda")
                                }
                            }
                        },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.surface,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surface
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 6.dp)
                            .testTag("library_search_input")
                    )

                    // View mode filter chips + Hide converted toggle
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = state.hideConvertedFiles,
                            onClick = { onToggleHideConverted(!state.hideConvertedFiles) },
                            leadingIcon = {
                                Icon(
                                    imageVector = if (state.hideConvertedFiles) {
                                        Icons.Filled.VisibilityOff
                                    } else {
                                        Icons.Filled.Visibility
                                    },
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            label = {
                                val countPart = if (state.hiddenConvertedCount > 0) {
                                    " (${state.hiddenConvertedCount})"
                                } else {
                                    ""
                                }
                                Text("Ocultar convertidos$countPart")
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer
                            ),
                            modifier = Modifier.testTag("toggle_hide_converted_chip")
                        )

                        LibraryViewMode.entries.forEach { mode ->
                            val badgeCount = when (mode) {
                                LibraryViewMode.COMPATIBLE -> state.ipodCompatibleCount
                                LibraryViewMode.NEEDS_ACTION -> state.pendingCount
                                LibraryViewMode.UNCONVERTED -> state.needsConversionCount
                                LibraryViewMode.MISSING_INFO -> state.missingInfoCount
                                else -> null
                            }
                            val label = if (badgeCount != null && badgeCount > 0) {
                                "${mode.label} ($badgeCount)"
                            } else {
                                mode.label
                            }
                            FilterChip(
                                selected = state.viewMode == mode,
                                onClick = { onViewModeChange(mode) },
                                label = { Text(label) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                    selectedLabelColor = MaterialTheme.colorScheme.primary
                                ),
                                modifier = Modifier.testTag("view_mode_${mode.name.lowercase()}")
                            )
                        }
                    }

                    // Active Artist / Album drilldown indicator
                    AnimatedVisibility(visible = state.activeArtistFilter != null || state.activeAlbumFilter != null) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            state.activeArtistFilter?.let { artist ->
                                InputChip(
                                    selected = true,
                                    onClick = onClearSubFilters,
                                    label = { Text("Artista: $artist") },
                                    trailingIcon = { Icon(Icons.Filled.Close, contentDescription = "Quitar filtro", modifier = Modifier.size(16.dp)) }
                                )
                            }
                            state.activeAlbumFilter?.let { album ->
                                InputChip(
                                    selected = true,
                                    onClick = onClearSubFilters,
                                    label = { Text("Álbum: $album") },
                                    trailingIcon = { Icon(Icons.Filled.Close, contentDescription = "Quitar filtro", modifier = Modifier.size(16.dp)) }
                                )
                            }
                        }
                    }

                    if (state.isLoading || state.isBusySaving) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.5.dp)
                                Text(
                                    text = if (state.isBusySaving) "Guardando metadatos…" else "Analizando biblioteca…",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    when (state.viewMode) {
                        LibraryViewMode.ARTISTS -> {
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                items(state.artists, key = { it.name }) { group ->
                                    ArtistRowCard(
                                        group = group,
                                        onClick = { onFilterArtist(group.name) }
                                    )
                                }
                            }
                        }
                        LibraryViewMode.ALBUMS -> {
                            LazyVerticalGrid(
                                columns = GridCells.Adaptive(minSize = if (isWideScreen) 180.dp else 156.dp),
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                items(state.albums, key = { "${it.name}::${it.artist}" }) { album ->
                                    AlbumGridCard(
                                        album = album,
                                        onOpenAlbum = { onFilterAlbum(album.name) },
                                        onEditAlbum = {
                                            onSelectSongs(album.songIds)
                                            batchDialogAlbumHint = album
                                            showBatchEditDialog = true
                                        }
                                    )
                                }
                            }
                        }
                        LibraryViewMode.SONGS,
                        LibraryViewMode.COMPATIBLE,
                        LibraryViewMode.NEEDS_ACTION,
                        LibraryViewMode.UNCONVERTED,
                        LibraryViewMode.MISSING_INFO -> {
                            val needsConversionList = state.filteredSongs.filter { it.isUnconvertedPending }
                            val showBatchBanner = (state.viewMode == LibraryViewMode.NEEDS_ACTION ||
                                state.viewMode == LibraryViewMode.UNCONVERTED) && needsConversionList.isNotEmpty()
                            LazyColumn(
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(
                                    start = 16.dp,
                                    end = 16.dp,
                                    top = 8.dp,
                                    bottom = 92.dp
                                ),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                if (showBatchBanner) {
                                    item(key = "batch_optimize_banner") {
                                        Surface(
                                            color = MaterialTheme.colorScheme.primaryContainer,
                                            shape = RoundedCornerShape(16.dp),
                                            modifier = Modifier.fillMaxWidth()
                                        ) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(14.dp),
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Filled.AutoFixHigh,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary
                                                )
                                                Spacer(Modifier.width(12.dp))
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text(
                                                        text = "${needsConversionList.size} pista(s) por convertir para iPod",
                                                        style = MaterialTheme.typography.titleSmall
                                                    )
                                                    Text(
                                                        text = "Convierte a ${preferences.defaultOutputFormat.shortLabel} conservando carátulas y etiquetas.",
                                                        style = MaterialTheme.typography.bodySmall,
                                                        color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                                                    )
                                                }
                                                Spacer(Modifier.width(8.dp))
                                                Button(
                                                    onClick = { songsPendingFormatChoice = needsConversionList },
                                                    colors = ButtonDefaults.buttonColors(
                                                        containerColor = MaterialTheme.colorScheme.primary
                                                    ),
                                                    modifier = Modifier.testTag("optimize_all_button")
                                                ) {
                                                    Text("Convertir")
                                                }
                                            }
                                        }
                                    }
                                }

                                if (state.filteredSongs.isEmpty()) {
                                    item(key = "empty_filter_state") {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(vertical = 40.dp, horizontal = 16.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.Album,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.size(44.dp)
                                            )
                                            Spacer(Modifier.height(10.dp))
                                            val emptyMsg = when {
                                                state.hideConvertedFiles && state.visibleSongs.isEmpty() && state.hiddenConvertedCount > 0 ->
                                                    "Las pistas originales ya convertidas están ocultas (${state.hiddenConvertedCount})."
                                                state.viewMode == LibraryViewMode.COMPATIBLE ->
                                                    "No hay pistas compatibles con tu iPod en este filtro."
                                                state.viewMode == LibraryViewMode.UNCONVERTED ->
                                                    "No hay archivos pendientes por convertir."
                                                state.viewMode == LibraryViewMode.MISSING_INFO ->
                                                    "Todas las canciones visibles tienen título, artista, álbum y carátula."
                                                state.viewMode == LibraryViewMode.NEEDS_ACTION ->
                                                    "¡No hay canciones pendientes ni con información faltante!"
                                                else ->
                                                    "No hay canciones que coincidan con el filtro."
                                            }
                                            Text(
                                                text = emptyMsg,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            if (state.hideConvertedFiles && state.hiddenConvertedCount > 0 && state.visibleSongs.isEmpty()) {
                                                Spacer(Modifier.height(10.dp))
                                                OutlinedButton(
                                                    onClick = { onToggleHideConverted(false) },
                                                    modifier = Modifier.testTag("show_hidden_converted_button")
                                                ) {
                                                    Text("Mostrar convertidos")
                                                }
                                            }
                                        }
                                    }
                                } else {
                                    items(state.filteredSongs, key = { it.id }) { song ->
                                        SongRowCard(
                                            song = song,
                                            isSelected = song.id in state.selectedSongIds,
                                            selectionMode = selectionMode,
                                            isPlayingThis = playbackState.songId == song.id && playbackState.isPlaying,
                                            onClick = {
                                                if (selectionMode) {
                                                    onToggleSelectSong(song.id)
                                                } else {
                                                    onSongClick(song)
                                                }
                                            },
                                            onLongClick = { onToggleSelectSong(song.id) },
                                            onTogglePlay = { onTogglePlaySong(song) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showBatchEditDialog) {
        val dialogSongIds = remember(state.selectedSongIds, batchDialogAlbumHint) {
            if (state.selectedSongIds.isNotEmpty()) state.selectedSongIds
            else batchDialogAlbumHint?.songIds?.toSet().orEmpty()
        }
        val selectedNeedsConv = state.visibleSongs.count {
            it.id in dialogSongIds && it.needsConversion
        }
        val (selYear, selGenre) = remember(dialogSongIds, batchDialogAlbumHint) {
            onExtractSelectionYearGenre(dialogSongIds)
        }
        BatchEditDialog(
            selectedCount = dialogSongIds.size,
            needsConversionCount = selectedNeedsConv,
            defaultOutputFormat = preferences.defaultOutputFormat,
            initialArtist = batchDialogAlbumHint?.artist ?: "",
            initialAlbum = batchDialogAlbumHint?.name ?: "",
            initialAlbumArtist = batchDialogAlbumHint?.artist ?: "",
            initialYear = batchDialogAlbumHint?.year?.takeIf { it.isNotBlank() } ?: selYear,
            initialGenre = batchDialogAlbumHint?.genre?.takeIf { it.isNotBlank() } ?: selGenre,
            onProcessCoverUri = onProcessCoverUri,
            onLoadAlbumCoverFromSelection = { onLoadSelectionOwnArtwork(dialogSongIds) },
            onLoadYearGenreFromSelection = { onExtractSelectionYearGenre(dialogSongIds) },
            onDismiss = {
                showBatchEditDialog = false
                batchDialogAlbumHint = null
            },
            onApply = { artist, album, albumArtist, year, genre, coverBytes, conversionFormat ->
                showBatchEditDialog = false
                batchDialogAlbumHint = null
                onApplyBatchMetadata(
                    dialogSongIds,
                    artist,
                    album,
                    albumArtist,
                    year,
                    genre,
                    coverBytes,
                    conversionFormat
                )
            }
        )
    }

    songsPendingFormatChoice?.let { batchSongs ->
        BatchConvertFormatDialog(
            songs = batchSongs,
            preferences = preferences,
            onDismiss = { songsPendingFormatChoice = null },
            onConfirm = { chosenFormat, chosenSampleRate ->
                songsPendingFormatChoice = null
                onEnqueueBatchOptimize(batchSongs, chosenFormat, chosenSampleRate)
            }
        )
    }

    if (folderScanSummary != null) {
        var folderFormat by remember(folderScanSummary.folderName) {
            mutableStateOf(preferences.defaultOutputFormat)
        }
        var folderSampleRate by remember(folderScanSummary.folderName) {
            mutableIntStateOf(preferences.targetSampleRateHz)
        }
        AlertDialog(
            onDismissRequest = onDismissFolderScan,
            title = {
                Text(
                    text = "Carpeta: ${folderScanSummary.folderName}",
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Se encontraron ${folderScanSummary.totalCount} archivo(s) de música (${folderScanSummary.incompatibleCount} incompatibles con iPod). Las pistas sin artista, álbum o carátula pasarán a Pendientes al terminar.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        text = "Formato de destino",
                        style = MaterialTheme.typography.titleSmall
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutputAudioFormat.entries.forEach { fmt ->
                            FilterChip(
                                selected = folderFormat == fmt,
                                onClick = { folderFormat = fmt },
                                label = { Text(fmt.shortLabel) },
                                modifier = Modifier.testTag("folder_format_${fmt.name.lowercase()}")
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(44_100 to "44.1 kHz", 48_000 to "48 kHz").forEach { (rate, label) ->
                            FilterChip(
                                selected = folderSampleRate == rate,
                                onClick = { folderSampleRate = rate },
                                label = { Text(label) }
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Button(
                        onClick = { onConvertFolderSongs(false, folderFormat, folderSampleRate) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("convert_entire_folder_button")
                    ) {
                        Icon(Icons.Filled.Transform, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Convertir todos a ${folderFormat.shortLabel} (${folderScanSummary.totalCount})")
                    }
                    if (folderScanSummary.incompatibleCount in 1 until folderScanSummary.totalCount) {
                        OutlinedButton(
                            onClick = { onConvertFolderSongs(true, folderFormat, folderSampleRate) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("convert_folder_incompatible_button")
                        ) {
                            Text("Solo incompatibles (${folderScanSummary.incompatibleCount})")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = onDismissFolderScan,
                    modifier = Modifier.testTag("folder_scan_keep_only_button")
                ) {
                    Text("Solo dejar en biblioteca")
                }
            }
        )
    }
}

@Composable
private fun LibraryTelemetryStrip(
    total: Int,
    compatible: Int,
    pending: Int,
    hasUnconverted: Boolean,
    onFilterCompatible: () -> Unit,
    onFilterNeedsAction: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        TelemetryStatCard(
            value = total.toString(),
            label = "Pistas",
            accent = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        TelemetryStatCard(
            value = compatible.toString(),
            label = "Compatibles",
            accent = VerifiedEmerald,
            onClick = onFilterCompatible,
            modifier = Modifier.weight(1f)
        )
        TelemetryStatCard(
            value = pending.toString(),
            label = "Pendientes",
            accent = if (hasUnconverted) MaterialTheme.colorScheme.primary else WarnAmber,
            onClick = onFilterNeedsAction,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun TelemetryStatCard(
    value: String,
    label: String,
    accent: androidx.compose.ui.graphics.Color,
    onClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick ?: {},
        enabled = onClick != null,
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                color = accent,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SongRowCard(
    song: SongItem,
    isSelected: Boolean,
    selectionMode: Boolean,
    isPlayingThis: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onTogglePlay: () -> Unit
) {
    val borderColor = if (isSelected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }
    val bgColor = if (isSelected) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.25f)
    } else {
        MaterialTheme.colorScheme.surface
    }

    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = bgColor),
        border = BorderStroke(1.dp, borderColor),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .testTag("song_card_${song.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(contentAlignment = Alignment.Center) {
                AlbumArtThumbnail(
                    artworkUri = song.albumArtUri,
                    contentDescription = song.album,
                    size = 58.dp,
                    cornerRadius = 10.dp,
                    cacheKey = song.artworkCacheKey
                )
                if (isSelected) {
                    Box(
                        modifier = Modifier
                            .size(58.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.72f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = "Seleccionada",
                            tint = MaterialTheme.colorScheme.onPrimary
                        )
                    }
                }
            }

            Spacer(Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = song.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val subtitle = buildString {
                    append(song.artist)
                    append(" · ")
                    append(song.album)
                    if (song.year.isNotBlank()) append(" · ${song.year}")
                    if (song.genre.isNotBlank()) append(" · ${song.genre}")
                }
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(5.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        val specs = buildString {
                            append(song.formatLabel)
                            if (song.bitrateKbps > 0) append(" · ${song.bitrateKbps}k")
                            if (song.sampleRateHz > 0) {
                                val khz = if (song.sampleRateHz % 1000 == 0) {
                                    "${song.sampleRateHz / 1000}kHz"
                                } else {
                                    String.format(java.util.Locale.US, "%.1fkHz", song.sampleRateHz / 1000.0)
                                }
                                append(" · $khz")
                            }
                        }
                        Text(
                            text = specs,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                            maxLines = 1
                        )
                    }
                    CompatibilityBadge(status = song.compatibilityStatus, compact = true)
                    if (song.isConvertedOrExport) {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = RoundedCornerShape(6.dp)
                        ) {
                            Text(
                                text = if (song.isPodForgeExport) "PodForge" else "Convertida",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 3.dp),
                                maxLines = 1
                            )
                        }
                    }
                }
                if (song.hasMissingInfo) {
                    Spacer(Modifier.height(3.dp))
                    Text(
                        text = "Falta info: ${song.missingInfoLabels.joinToString(", ")}",
                        style = MaterialTheme.typography.labelSmall,
                        color = WarnAmber,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Spacer(Modifier.width(4.dp))

            if (!selectionMode) {
                Column(horizontalAlignment = Alignment.End) {
                    IconButton(
                        onClick = onTogglePlay,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("play_song_${song.id}")
                    ) {
                        Icon(
                            imageVector = if (isPlayingThis) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = stringResource(R.string.cd_play_pause),
                            tint = if (isPlayingThis) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (song.durationMs > 0) {
                        Text(
                            text = formatDuration(song.durationMs),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ArtistRowCard(
    group: ArtistGroup,
    onClick: () -> Unit
) {
    Card(
        onClick = onClick,
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("artist_card_${group.name}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                contentAlignment = Alignment.Center
            ) {
                if (group.artworkUri != null) {
                    AlbumArtThumbnail(
                        artworkUri = group.artworkUri,
                        contentDescription = group.name,
                        size = 52.dp,
                        cornerRadius = 26.dp,
                        cacheKey = group.artworkCacheKey
                    )
                } else {
                    Icon(
                        imageVector = Icons.Filled.Person,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = group.name,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${group.songCount} pista(s) · ${group.albumCount} álbum(es)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (group.incompatibleCount > 0) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    shape = RoundedCornerShape(8.dp)
                ) {
                    Text(
                        text = "${group.incompatibleCount} por optimizar",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun AlbumGridCard(
    album: AlbumGroup,
    onOpenAlbum: () -> Unit,
    onEditAlbum: () -> Unit
) {
    Card(
        onClick = onOpenAlbum,
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("album_card_${album.name}")
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.TopEnd
            ) {
                AlbumArtThumbnail(
                    artworkUri = album.artworkUri,
                    contentDescription = album.name,
                    cornerRadius = 12.dp,
                    cacheKey = album.artworkCacheKey,
                    fillWidth = true
                )
                FilledTonalIconButton(
                    onClick = onEditAlbum,
                    modifier = Modifier
                        .padding(6.dp)
                        .size(36.dp)
                        .testTag("edit_album_${album.name}")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Edit,
                        contentDescription = "Editar álbum en lote",
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = album.name,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = album.artist,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val albumMeta = listOfNotNull(
                album.year.takeIf { it.isNotBlank() },
                album.genre.takeIf { it.isNotBlank() }
            ).joinToString(" · ")
            if (albumMeta.isNotEmpty()) {
                Text(
                    text = albumMeta,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = "${album.songCount} pista(s)",
                style = MaterialTheme.typography.labelSmall,
                color = if (album.incompatibleCount > 0) MaterialTheme.colorScheme.primary else VerifiedEmerald
            )
        }
    }
}
