package com.example.ui

import android.app.Application
import android.content.IntentSender
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.audio.AudioMetadataProber
import com.example.audio.AudioTranscoder
import com.example.audio.ArtworkProcessor
import com.example.data.AudioPreviewPlayer
import com.example.data.MusicLibraryRepository
import com.example.data.PlaybackState
import com.example.data.PreferencesRepository
import com.example.data.TagWriteResult
import com.example.model.AlbumGroup
import com.example.model.ArtistGroup
import com.example.model.ArtworkResolution
import com.example.model.CompatibilityStatus
import com.example.model.ConversionJob
import com.example.model.IPodModel
import com.example.model.IPodPreferences
import com.example.model.JobStatus
import com.example.model.LibrarySortOption
import com.example.model.LibraryViewMode
import com.example.model.OutputAudioFormat
import com.example.model.SongItem
import com.example.model.SongMetadataDraft
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import android.os.SystemClock
import com.example.model.BatchConversionStats
import com.example.model.FolderScanSummary
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

sealed interface UiEvent {
    data class ShowMessage(val message: String) : UiEvent
    data class RequestWriteApproval(val intentSender: IntentSender) : UiEvent
    data object MetadataSaved : UiEvent
}

data class LibraryUiState(
    val isLoading: Boolean = false,
    val hasAudioPermission: Boolean = false,
    val allSongs: List<SongItem> = emptyList(),
    val visibleSongs: List<SongItem> = emptyList(),
    val filteredSongs: List<SongItem> = emptyList(),
    val artists: List<ArtistGroup> = emptyList(),
    val albums: List<AlbumGroup> = emptyList(),
    val searchQuery: String = "",
    val viewMode: LibraryViewMode = LibraryViewMode.SONGS,
    val sortOption: LibrarySortOption = LibrarySortOption.ARTIST,
    val activeArtistFilter: String? = null,
    val activeAlbumFilter: String? = null,
    val selectedSongIds: Set<Long> = emptySet(),
    val isBusySaving: Boolean = false,
    val hideConvertedFiles: Boolean = true,
    val hiddenConvertedCount: Int = 0
) {
    val compatibleCount: Int
        get() = visibleSongs.count { !it.isPendingOrMissingInfo }
    val ipodCompatibleCount: Int
        get() = visibleSongs.count { it.isIPodCompatibleAudio }
    val needsConversionCount: Int
        get() = visibleSongs.count { it.isUnconvertedPending }
    val missingInfoCount: Int
        get() = visibleSongs.count { it.hasMissingInfo }
    val pendingCount: Int
        get() = visibleSongs.count { it.isPendingOrMissingInfo }
    val needsOptimizationCount: Int
        get() = visibleSongs.count { it.compatibilityStatus == CompatibilityStatus.NEEDS_OPTIMIZATION }
}

class PodForgeViewModel(application: Application) : AndroidViewModel(application) {

    private val context = application.applicationContext
    private val libraryRepo = MusicLibraryRepository(context)
    private val prefsRepo = PreferencesRepository(context)
    private val player = AudioPreviewPlayer(context)

    val preferences: StateFlow<IPodPreferences> = prefsRepo.preferencesFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = IPodPreferences()
    )

    private val convertedKeys: StateFlow<Set<String>> = prefsRepo.convertedKeysFlow.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = emptySet()
    )

    val playbackState: StateFlow<PlaybackState> = player.state

    private val _allSongs = MutableStateFlow<List<SongItem>>(emptyList())
    private val _isLoading = MutableStateFlow(false)
    private val _hasPermission = MutableStateFlow(false)
    private val _searchQuery = MutableStateFlow("")
    private val _viewMode = MutableStateFlow(LibraryViewMode.SONGS)
    private val _sortOption = MutableStateFlow(LibrarySortOption.ARTIST)
    private val _activeArtistFilter = MutableStateFlow<String?>(null)
    private val _activeAlbumFilter = MutableStateFlow<String?>(null)
    private val _selectedSongIds = MutableStateFlow<Set<Long>>(emptySet())
    private val _isBusySaving = MutableStateFlow(false)
    private val _sessionConvertedKeys = MutableStateFlow<Set<String>>(emptySet())

    private val _jobs = MutableStateFlow<List<ConversionJob>>(emptyList())
    val conversionJobs: StateFlow<List<ConversionJob>> = _jobs.asStateFlow()

    private val _folderScanSummary = MutableStateFlow<FolderScanSummary?>(null)
    val folderScanSummary: StateFlow<FolderScanSummary?> = _folderScanSummary.asStateFlow()

    private val _batchStats = MutableStateFlow(BatchConversionStats())
    val batchConversionStats: StateFlow<BatchConversionStats> = _batchStats.asStateFlow()

    private val _batchPendingInfoCount = MutableStateFlow(0)
    val batchPendingInfoCount: StateFlow<Int> = _batchPendingInfoCount.asStateFlow()

    private val _events = MutableSharedFlow<UiEvent>()
    val events: SharedFlow<UiEvent> = _events.asSharedFlow()

    private var pendingRetryAction: (() -> Unit)? = null
    private var workerJob: Job? = null
    private var timerTickerJob: Job? = null
    private var batchStartTimeMs: Long = 0L

    private val filterParamsFlow = combine(
        _searchQuery,
        _viewMode,
        _sortOption,
        _activeArtistFilter,
        _activeAlbumFilter
    ) { query, mode, sort, artist, album ->
        FilterParams(query, mode, sort, artist, album)
    }

    private val statusParamsFlow = combine(
        _isLoading,
        _hasPermission,
        _selectedSongIds,
        _isBusySaving
    ) { loading, perm, selected, busy ->
        StatusParams(loading, perm, selected, busy)
    }

    private val mergedConvertedKeysFlow = combine(convertedKeys, _sessionConvertedKeys) { persisted, session ->
        persisted + session
    }

    val libraryState: StateFlow<LibraryUiState> = combine(
        _allSongs,
        filterParamsFlow,
        statusParamsFlow,
        preferences,
        mergedConvertedKeysFlow
    ) { rawSongs, filter, status, prefs, convKeys ->
        val songs = MusicLibraryRepository.enrichConvertedFlags(rawSongs, convKeys)
        val hiddenConvertedCount = songs.count { it.shouldHideWhenHidingConverted }
        val baseSongs = if (prefs.hideConvertedFiles) {
            songs.filterNot { it.shouldHideWhenHidingConverted }
        } else {
            songs
        }

        val searched = if (filter.query.isBlank()) {
            baseSongs
        } else {
            val q = filter.query.trim().lowercase()
            baseSongs.filter { s ->
                s.title.lowercase().contains(q) ||
                    s.artist.lowercase().contains(q) ||
                    s.album.lowercase().contains(q) ||
                    s.formatLabel.lowercase().contains(q)
            }
        }

        val modeFiltered = searched.filter { s ->
            val matchesMode = when (filter.mode) {
                LibraryViewMode.COMPATIBLE -> s.isIPodCompatibleAudio
                LibraryViewMode.NEEDS_ACTION -> s.isPendingOrMissingInfo
                LibraryViewMode.UNCONVERTED -> s.isUnconvertedPending
                LibraryViewMode.MISSING_INFO -> s.hasMissingInfo
                else -> true
            }
            val matchesArtist = filter.artist == null || s.artist.equals(filter.artist, ignoreCase = true)
            val matchesAlbum = filter.album == null || s.album.equals(filter.album, ignoreCase = true)
            matchesMode && matchesArtist && matchesAlbum
        }

        val sorted = when (filter.sort) {
            LibrarySortOption.ARTIST -> modeFiltered.sortedWith(
                compareBy<SongItem> { it.artist.lowercase() }
                    .thenBy { it.album.lowercase() }
                    .thenBy { it.trackNumber.substringBefore('/').toIntOrNull() ?: Int.MAX_VALUE }
                    .thenBy { it.title.lowercase() }
            )
            LibrarySortOption.TITLE -> modeFiltered.sortedBy { it.title.lowercase() }
            LibrarySortOption.ALBUM -> modeFiltered.sortedWith(
                compareBy<SongItem> { it.album.lowercase() }
                    .thenBy { it.trackNumber.substringBefore('/').toIntOrNull() ?: Int.MAX_VALUE }
            )
            LibrarySortOption.COMPATIBILITY -> modeFiltered.sortedByDescending { it.compatibilityStatus.ordinal }
            LibrarySortOption.BITRATE -> modeFiltered.sortedByDescending { it.bitrateKbps }
        }

        val artists = searched
            .groupBy { it.artist }
            .map { (artistName, list) ->
                val artSong = list.firstOrNull { it.hasEmbeddedArt && it.albumArtUri != null }
                    ?: list.firstOrNull { it.albumArtUri != null }
                ArtistGroup(
                    name = artistName,
                    songCount = list.size,
                    albumCount = list.map { it.album }.distinct().size,
                    artworkUri = artSong?.albumArtUri,
                    artworkCacheKey = artSong?.artworkCacheKey.orEmpty(),
                    incompatibleCount = list.count { it.isPendingOrMissingInfo }
                )
            }
            .sortedBy { it.name.lowercase() }

        val albums = searched
            .groupBy { it.album to (it.albumArtist.ifBlank { it.artist }) }
            .map { (key, list) ->
                val artSong = list.firstOrNull { it.hasEmbeddedArt && it.albumArtUri != null }
                    ?: list.firstOrNull { it.albumArtUri != null }
                val albumYear = list
                    .mapNotNull { it.year.trim().takeIf { y -> y.isNotBlank() } }
                    .groupingBy { it }
                    .eachCount()
                    .maxByOrNull { it.value }
                    ?.key
                    .orEmpty()
                val albumGenre = list
                    .mapNotNull { it.genre.trim().takeIf { g -> g.isNotBlank() } }
                    .groupingBy { it }
                    .eachCount()
                    .maxByOrNull { it.value }
                    ?.key
                    .orEmpty()
                AlbumGroup(
                    name = key.first,
                    artist = key.second,
                    songCount = list.size,
                    artworkUri = artSong?.albumArtUri,
                    artworkCacheKey = artSong?.artworkCacheKey.orEmpty(),
                    year = albumYear,
                    genre = albumGenre,
                    songIds = list.map { it.id },
                    incompatibleCount = list.count { it.isPendingOrMissingInfo }
                )
            }
            .sortedBy { it.name.lowercase() }

        LibraryUiState(
            isLoading = status.isLoading,
            hasAudioPermission = status.hasPermission,
            allSongs = songs,
            visibleSongs = baseSongs,
            filteredSongs = sorted,
            artists = artists,
            albums = albums,
            searchQuery = filter.query,
            viewMode = filter.mode,
            sortOption = filter.sort,
            activeArtistFilter = filter.artist,
            activeAlbumFilter = filter.album,
            selectedSongIds = status.selectedIds,
            isBusySaving = status.isBusySaving,
            hideConvertedFiles = prefs.hideConvertedFiles,
            hiddenConvertedCount = hiddenConvertedCount
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = LibraryUiState()
    )

    private data class FilterParams(
        val query: String,
        val mode: LibraryViewMode,
        val sort: LibrarySortOption,
        val artist: String?,
        val album: String?
    )

    private data class StatusParams(
        val isLoading: Boolean,
        val hasPermission: Boolean,
        val selectedIds: Set<Long>,
        val isBusySaving: Boolean
    )

    fun onPermissionResult(granted: Boolean) {
        _hasPermission.value = granted
        refreshLibrary()
    }

    fun refreshLibrary() {
        viewModelScope.launch {
            _isLoading.value = true
            try {
                val model = preferences.value.iPodModel
                val loaded = libraryRepo.loadLibrary(model)
                _allSongs.value = loaded
            } finally {
                _isLoading.value = false
            }
        }
    }

    fun onSafFilesImported(uris: List<Uri>) {
        if (uris.isEmpty()) return
        uris.forEach { uri ->
            try {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            } catch (_: Exception) {
                try {
                    context.contentResolver.takePersistableUriPermission(
                        uri,
                        android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                    )
                } catch (_: Exception) {
                }
            }
            libraryRepo.registerSafUri(uri)
        }
        refreshLibrary()
        viewModelScope.launch {
            _events.emit(UiEvent.ShowMessage("${uris.size} archivo(s) importado(s) a la biblioteca"))
        }
    }

    fun onFolderTreeSelected(treeUri: Uri) {
        try {
            context.contentResolver.takePersistableUriPermission(
                treeUri,
                android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
                    android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        } catch (_: Exception) {
            try {
                context.contentResolver.takePersistableUriPermission(
                    treeUri,
                    android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {
            }
        }
        viewModelScope.launch {
            _isLoading.value = true
            try {
                val model = preferences.value.iPodModel
                val (folderName, songs) = libraryRepo.scanFolderTree(treeUri, model)
                val loaded = libraryRepo.loadLibrary(model)
                _allSongs.value = loaded
                if (songs.isEmpty()) {
                    _events.emit(UiEvent.ShowMessage("No se encontraron archivos de audio en \"$folderName\""))
                } else {
                    _folderScanSummary.value = FolderScanSummary(folderName, songs)
                }
            } finally {
                _isLoading.value = false
            }
        }
    }

    fun dismissFolderScanSummary() {
        _folderScanSummary.value = null
    }

    fun convertFolderSongs(
        onlyIncompatible: Boolean,
        format: OutputAudioFormat = preferences.value.defaultOutputFormat,
        sampleRateHz: Int = preferences.value.targetSampleRateHz
    ) {
        val summary = _folderScanSummary.value ?: return
        _folderScanSummary.value = null
        val targets = if (onlyIncompatible) {
            summary.songs.filter { it.needsConversion }
        } else {
            summary.songs
        }
        if (targets.isEmpty()) {
            viewModelScope.launch {
                _events.emit(UiEvent.ShowMessage("Todas las pistas de \"${summary.folderName}\" ya son compatibles con iPod"))
            }
            return
        }
        enqueueBatchOptimization(targets, format, sampleRateHz)
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun setViewMode(mode: LibraryViewMode) {
        _viewMode.value = mode
        if (mode != LibraryViewMode.SONGS) {
            _activeArtistFilter.value = null
            _activeAlbumFilter.value = null
        }
        if (mode == LibraryViewMode.NEEDS_ACTION || mode == LibraryViewMode.MISSING_INFO) {
            _batchPendingInfoCount.value = 0
        }
    }

    fun openPendingMissingInfoCategory() {
        _viewMode.value = LibraryViewMode.NEEDS_ACTION
        _activeArtistFilter.value = null
        _activeAlbumFilter.value = null
        _batchPendingInfoCount.value = 0
    }

    fun setSortOption(option: LibrarySortOption) {
        _sortOption.value = option
    }

    fun filterByArtist(artistName: String) {
        _activeArtistFilter.value = artistName
        _activeAlbumFilter.value = null
        _viewMode.value = LibraryViewMode.SONGS
    }

    fun filterByAlbum(albumName: String) {
        _activeAlbumFilter.value = albumName
        _activeArtistFilter.value = null
        _viewMode.value = LibraryViewMode.SONGS
    }

    fun clearSubFilters() {
        _activeArtistFilter.value = null
        _activeAlbumFilter.value = null
    }

    fun toggleSongSelection(songId: Long) {
        _selectedSongIds.update { current ->
            if (songId in current) current - songId else current + songId
        }
    }

    fun selectSongs(ids: Collection<Long>) {
        _selectedSongIds.update { it + ids }
    }

    fun clearSelection() {
        _selectedSongIds.value = emptySet()
    }

    fun findSongById(songId: Long): SongItem? = _allSongs.value.firstOrNull { it.id == songId }

    suspend fun loadEmbeddedArtworkBytes(song: SongItem): ByteArray? = withContext(Dispatchers.IO) {
        AudioMetadataProber.extractEmbeddedArtBytes(context, song.contentUri)
    }

    suspend fun loadSongOwnArtworkBytes(song: SongItem): ByteArray? = withContext(Dispatchers.IO) {
        val targetPx = preferences.value.artworkResolution.pixels
        // 1. Embedded artwork directly inside this audio file
        AudioMetadataProber.extractEmbeddedArtBytes(context, song.contentUri)?.let { raw ->
            return@withContext ArtworkProcessor.processBytes(raw, targetPx) ?: raw
        }
        // 2. MediaStore album art URI if distinct from contentUri
        song.albumArtUri?.takeIf { it != song.contentUri }?.let { artUri ->
            ArtworkProcessor.processFromUri(context, artUri, targetPx)?.let { processed ->
                return@withContext processed
            }
        }
        // 3. System thumbnail loader (API 29+)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
            try {
                val bmp = context.contentResolver.loadThumbnail(
                    song.contentUri,
                    android.util.Size(targetPx, targetPx),
                    null
                )
                val out = java.io.ByteArrayOutputStream()
                bmp.compress(android.graphics.Bitmap.CompressFormat.JPEG, 92, out)
                bmp.recycle()
                ArtworkProcessor.processBytes(out.toByteArray(), targetPx)?.let { processed ->
                    return@withContext processed
                }
            } catch (_: Exception) {
            }
        }
        // 4. Another song from the same album in the library
        val albumName = song.album.trim()
        if (albumName.isNotBlank() && albumName != "Álbum desconocido") {
            val siblings = _allSongs.value.filter {
                it.id != song.id && it.album.equals(albumName, ignoreCase = true)
            }
            for (sibling in siblings) {
                AudioMetadataProber.extractEmbeddedArtBytes(context, sibling.contentUri)?.let { raw ->
                    return@withContext ArtworkProcessor.processBytes(raw, targetPx) ?: raw
                }
                sibling.albumArtUri?.takeIf { it != sibling.contentUri }?.let { artUri ->
                    ArtworkProcessor.processFromUri(context, artUri, targetPx)?.let { processed ->
                        return@withContext processed
                    }
                }
            }
        }
        null
    }

    suspend fun loadSelectionOwnArtworkBytes(songIds: Set<Long>): ByteArray? = withContext(Dispatchers.IO) {
        val targets = _allSongs.value.filter { it.id in songIds }
        for (song in targets) {
            loadSongOwnArtworkBytes(song)?.let { return@withContext it }
        }
        null
    }

    fun extractYearGenreFromSelection(songIds: Set<Long>): Pair<String, String> {
        val all = _allSongs.value
        val selected = all.filter { it.id in songIds }
        if (selected.isEmpty()) return "" to ""
        val directYear = selected
            .mapNotNull { it.year.trim().takeIf { y -> y.isNotBlank() } }
            .groupingBy { it }
            .eachCount()
            .maxByOrNull { it.value }
            ?.key
        val directGenre = selected
            .mapNotNull { it.genre.trim().takeIf { g -> g.isNotBlank() } }
            .groupingBy { it }
            .eachCount()
            .maxByOrNull { it.value }
            ?.key
        if (directYear != null && directGenre != null) {
            return directYear to directGenre
        }
        val albumNames = selected.mapNotNull {
            it.album.trim().takeIf { a -> a.isNotBlank() && !a.equals("Álbum desconocido", ignoreCase = true) }
        }.toSet()
        val siblings = if (albumNames.isNotEmpty()) {
            all.filter { s -> albumNames.any { a -> s.album.equals(a, ignoreCase = true) } }
        } else {
            emptyList()
        }
        val resolvedYear = directYear
            ?: siblings.firstNotNullOfOrNull { it.year.trim().takeIf { y -> y.isNotBlank() } }
            ?: ""
        val resolvedGenre = directGenre
            ?: siblings.firstNotNullOfOrNull { it.genre.trim().takeIf { g -> g.isNotBlank() } }
            ?: ""
        return resolvedYear to resolvedGenre
    }

    suspend fun processCoverImageUri(uri: Uri): ByteArray? = withContext(Dispatchers.IO) {
        ArtworkProcessor.processFromUri(context, uri, preferences.value.artworkResolution.pixels)
    }

    fun saveMetadataTags(
        song: SongItem,
        draft: SongMetadataDraft,
        exportCopy: Boolean
    ) {
        viewModelScope.launch {
            _isBusySaving.value = true
            try {
                val optimizedDraft = if (draft.coverArtJpeg != null && !draft.coverArtRemoved) {
                    val targetPx = preferences.value.artworkResolution.pixels
                    val processed = withContext(Dispatchers.IO) {
                        ArtworkProcessor.processBytes(draft.coverArtJpeg, targetPx) ?: draft.coverArtJpeg
                    }
                    draft.copy(coverArtJpeg = processed)
                } else {
                    draft
                }

                val organize = preferences.value.organizeByArtistAlbum
                when (val result = libraryRepo.writeMetadataTags(song, optimizedDraft, exportCopy, organize)) {
                    is TagWriteResult.Success -> {
                        refreshLibrary()
                        val msg = if (result.exportedCopy) {
                            if (organize) "Copia guardada en Music/PodForge/Artista/Álbum"
                            else "Copia optimizada guardada en Music/PodForge"
                        } else {
                            "Etiquetas y carátula actualizadas"
                        }
                        _events.emit(UiEvent.ShowMessage(msg))
                        _events.emit(UiEvent.MetadataSaved)
                    }
                    is TagWriteResult.RequiresWriteApproval -> {
                        pendingRetryAction = {
                            saveMetadataTags(song, optimizedDraft, exportCopy = false)
                        }
                        _events.emit(UiEvent.RequestWriteApproval(result.intentSender))
                    }
                    is TagWriteResult.Error -> {
                        _events.emit(UiEvent.ShowMessage(result.message))
                    }
                }
            } finally {
                _isBusySaving.value = false
            }
        }
    }

    fun onWriteApprovalResult(approved: Boolean) {
        val action = pendingRetryAction
        pendingRetryAction = null
        if (approved && action != null) {
            action.invoke()
        } else if (!approved) {
            viewModelScope.launch {
                _events.emit(UiEvent.ShowMessage("Permiso denegado. Puedes usar 'Exportar copia en PodForge'."))
            }
        }
    }

    fun applyBatchMetadata(
        songIds: Set<Long>,
        artist: String?,
        album: String?,
        albumArtist: String?,
        year: String?,
        genre: String?,
        coverArtJpeg: ByteArray?,
        conversionFormat: OutputAudioFormat? = null
    ) {
        val targets = _allSongs.value.filter { it.id in songIds }
        if (targets.isEmpty()) return

        viewModelScope.launch {
            _isBusySaving.value = true
            var updatedCount = 0
            var convertedCount = 0
            val approvalUris = mutableListOf<Uri>()
            var legacyIntentSender: IntentSender? = null
            try {
                val prefs = preferences.value
                val targetFormat = conversionFormat ?: prefs.defaultOutputFormat
                val processedArt = coverArtJpeg?.let { bytes ->
                    withContext(Dispatchers.IO) {
                        ArtworkProcessor.processBytes(bytes, prefs.artworkResolution.pixels) ?: bytes
                    }
                }
                for (song in targets) {
                    val existingArt = if (processedArt == null) {
                        loadEmbeddedArtworkBytes(song)
                    } else {
                        processedArt
                    }
                    val draft = SongMetadataDraft(
                        title = song.title,
                        artist = artist?.takeIf { it.isNotBlank() } ?: song.artist,
                        album = album?.takeIf { it.isNotBlank() } ?: song.album,
                        albumArtist = albumArtist?.takeIf { it.isNotBlank() } ?: song.albumArtist,
                        trackNumber = song.trackNumber,
                        year = year?.takeIf { it.isNotBlank() } ?: song.year,
                        genre = genre?.takeIf { it.isNotBlank() } ?: song.genre,
                        coverArtJpeg = existingArt,
                        coverArtModified = processedArt != null
                    )

                    if (song.needsConversion) {
                        enqueueConversionInternal(
                            song = song,
                            draft = draft,
                            format = targetFormat,
                            sampleRateHz = prefs.targetSampleRateHz
                        )
                        convertedCount++
                    } else {
                        val res = libraryRepo.writeMetadataTags(
                            song = song,
                            draft = draft,
                            exportCopy = false,
                            organizeByArtistAlbum = prefs.organizeByArtistAlbum
                        )
                        when (res) {
                            is TagWriteResult.Success -> updatedCount++
                            is TagWriteResult.RequiresWriteApproval -> {
                                approvalUris += song.contentUri
                                if (legacyIntentSender == null) {
                                    legacyIntentSender = res.intentSender
                                }
                            }
                            is TagWriteResult.Error -> Unit
                        }
                    }
                }

                if (approvalUris.isNotEmpty()) {
                    val batchSender = libraryRepo.createBatchWriteApproval(approvalUris)
                        ?: legacyIntentSender
                    if (batchSender != null) {
                        pendingRetryAction = {
                            applyBatchMetadata(
                                songIds, artist, album, albumArtist, year, genre, coverArtJpeg, conversionFormat
                            )
                        }
                        _events.emit(UiEvent.RequestWriteApproval(batchSender))
                        return@launch
                    }
                }

                clearSelection()
                refreshLibrary()
                val msg = buildString {
                    if (updatedCount > 0) append("$updatedCount pista(s) actualizadas sin duplicar. ")
                    if (convertedCount > 0) append("$convertedCount pista(s) enviadas a la cola (${targetFormat.shortLabel}).")
                }.trim().ifBlank { "Operación en lote completada" }
                _events.emit(UiEvent.ShowMessage(msg))
            } finally {
                _isBusySaving.value = false
            }
        }
    }

    fun enqueueConversion(
        song: SongItem,
        draft: SongMetadataDraft?,
        format: OutputAudioFormat,
        sampleRateHz: Int
    ) {
        viewModelScope.launch {
            val prefs = preferences.value
            val resolvedArt = when {
                draft?.coverArtRemoved == true -> null
                draft?.coverArtJpeg != null -> withContext(Dispatchers.IO) {
                    ArtworkProcessor.processBytes(draft.coverArtJpeg, prefs.artworkResolution.pixels)
                        ?: draft.coverArtJpeg
                }
                else -> loadEmbeddedArtworkBytes(song)?.let { raw ->
                    withContext(Dispatchers.IO) {
                        ArtworkProcessor.processBytes(raw, prefs.artworkResolution.pixels) ?: raw
                    }
                }
            }
            val finalDraft = (draft ?: SongMetadataDraft(
                title = song.title,
                artist = if (song.hasMissingArtist) "" else song.artist,
                album = if (song.hasMissingAlbum) "" else song.album,
                albumArtist = song.albumArtist,
                trackNumber = song.trackNumber,
                year = song.year,
                genre = song.genre,
                coverArtJpeg = resolvedArt
            )).copy(coverArtJpeg = resolvedArt)

            enqueueConversionInternal(song, finalDraft, format, sampleRateHz)
            _events.emit(UiEvent.ShowMessage("Agregado a la cola: ${finalDraft.title} (${format.shortLabel})"))
        }
    }

    fun enqueueBatchOptimization(
        songs: List<SongItem>,
        format: OutputAudioFormat = preferences.value.defaultOutputFormat,
        sampleRateHz: Int = preferences.value.targetSampleRateHz
    ) {
        if (songs.isEmpty()) return
        val prefs = preferences.value
        _batchPendingInfoCount.value = 0
        viewModelScope.launch {
            for (song in songs) {
                val art = loadEmbeddedArtworkBytes(song)?.let { raw ->
                    withContext(Dispatchers.IO) {
                        ArtworkProcessor.processBytes(raw, prefs.artworkResolution.pixels) ?: raw
                    }
                }
                val draft = SongMetadataDraft(
                    title = if (song.hasMissingTitle) "" else song.title,
                    artist = if (song.hasMissingArtist) "" else song.artist,
                    album = if (song.hasMissingAlbum) "" else song.album,
                    albumArtist = song.albumArtist,
                    trackNumber = song.trackNumber,
                    year = song.year,
                    genre = song.genre,
                    coverArtJpeg = art
                )
                enqueueConversionInternal(
                    song = song,
                    draft = draft,
                    format = format,
                    sampleRateHz = sampleRateHz
                )
            }
            clearSelection()
            _events.emit(UiEvent.ShowMessage("${songs.size} pista(s) enviadas a conversión (${format.shortLabel})"))
        }
    }

    private val jobDrafts = mutableMapOf<String, Pair<SongItem, SongMetadataDraft>>()

    private fun enqueueConversionInternal(
        song: SongItem,
        draft: SongMetadataDraft,
        format: OutputAudioFormat,
        sampleRateHz: Int
    ) {
        val jobId = UUID.randomUUID().toString()
        jobDrafts[jobId] = song to draft
        val job = ConversionJob(
            id = jobId,
            sourceSongId = song.id,
            title = draft.title.ifBlank { song.title },
            artist = draft.artist.ifBlank { song.artist },
            album = draft.album.ifBlank { song.album },
            sourceFormatLabel = song.formatLabel,
            targetFormat = format,
            targetSampleRateHz = sampleRateHz,
            progress = 0f,
            status = JobStatus.QUEUED
        )
        _jobs.update { listOf(job) + it }
        startWorkerIfNeeded()
    }

    private val jobClaimLock = Any()

    private fun claimNextQueuedJob(): ConversionJob? = synchronized(jobClaimLock) {
        val next = _jobs.value.lastOrNull { it.status == JobStatus.QUEUED } ?: return null
        val jobStartMs = SystemClock.elapsedRealtime()
        _jobs.update { list ->
            list.map {
                if (it.id == next.id) {
                    it.copy(
                        status = JobStatus.RUNNING,
                        progress = 0.02f,
                        stageLabel = "Preparando pista…",
                        startedAtMs = jobStartMs,
                        elapsedMs = 0L,
                        estimatedRemainingMs = null
                    )
                } else {
                    it
                }
            }
        }
        next.copy(startedAtMs = jobStartMs)
    }

    private fun startWorkerIfNeeded() {
        if (workerJob?.isActive == true) return
        if (batchStartTimeMs == 0L || _jobs.value.none { it.status == JobStatus.RUNNING }) {
            batchStartTimeMs = SystemClock.elapsedRealtime()
        }
        startBatchTimerIfNeeded()

        workerJob = viewModelScope.launch {
            val fastMode = preferences.value.fastConversionMode
            val concurrency = if (fastMode) {
                Runtime.getRuntime().availableProcessors().coerceIn(2, 3)
            } else {
                1
            }
            val completedOutputsWithMissingCheck = java.util.Collections.synchronizedList(mutableListOf<Pair<Uri, Boolean>>())
            val workers = (0 until concurrency).map {
                launch(Dispatchers.IO) {
                    while (isActive) {
                        val claimed = claimNextQueuedJob() ?: break
                        val payload = jobDrafts[claimed.id]
                        if (payload == null) {
                            updateJob(claimed.id) {
                                it.copy(status = JobStatus.FAILED, stageLabel = "Error", errorMessage = "Datos de pista no disponibles")
                            }
                            continue
                        }
                        val (song, draft) = payload
                        val jobStartMs = claimed.startedAtMs
                        refreshBatchStats()

                        try {
                            val tempOut = AudioTranscoder.transcodeToTempFile(
                                context = context,
                                sourceUri = song.contentUri,
                                outputFormat = claimed.targetFormat,
                                targetSampleRateHz = claimed.targetSampleRateHz,
                                metadata = draft,
                                allowFastPassthrough = preferences.value.fastConversionMode,
                                onProgress = { progress, stage ->
                                    val now = SystemClock.elapsedRealtime()
                                    val elapsed = (now - jobStartMs).coerceAtLeast(0L)
                                    val eta = if (progress >= 0.05f) {
                                        ((elapsed / progress) - elapsed).toLong().coerceAtLeast(0L)
                                    } else {
                                        null
                                    }
                                    updateJob(claimed.id) {
                                        it.copy(
                                            progress = progress,
                                            stageLabel = stage,
                                            elapsedMs = elapsed,
                                            estimatedRemainingMs = eta
                                        )
                                    }
                                }
                            )
                            try {
                                val (publishedUri, fileName) = libraryRepo.publishTranscodedFile(
                                    tempFile = tempOut,
                                    format = claimed.targetFormat,
                                    draft = draft,
                                    durationMs = song.durationMs,
                                    organizeByArtistAlbum = preferences.value.organizeByArtistAlbum,
                                    fallbackTitle = song.title.ifBlank { song.displayName.substringBeforeLast('.') }
                                )
                                val draftMissingInfo = draft.title.isBlank() ||
                                    song.hasMissingTitle ||
                                    draft.artist.isBlank() ||
                                    draft.artist.equals("Artista desconocido", ignoreCase = true) ||
                                    draft.album.isBlank() ||
                                    draft.album.equals("Álbum desconocido", ignoreCase = true) ||
                                    (draft.coverArtJpeg == null || draft.coverArtRemoved)
                                completedOutputsWithMissingCheck.add(publishedUri to draftMissingInfo)

                                val newKeys = buildList {
                                    add(song.contentUri.toString())
                                    song.conversionSignature()?.let { add(it) }
                                    val draftTitle = draft.title.trim().lowercase()
                                    val draftArtist = draft.artist.trim().lowercase()
                                    if (draftTitle.isNotBlank() && draftArtist.isNotBlank() && draftArtist != "artista desconocido") {
                                        add("$draftTitle||$draftArtist")
                                    }
                                }
                                _sessionConvertedKeys.update { it + newKeys }
                                prefsRepo.markSongsConverted(newKeys)

                                val doneMs = SystemClock.elapsedRealtime()
                                updateJob(claimed.id) {
                                    it.copy(
                                        status = JobStatus.COMPLETED,
                                        progress = 1f,
                                        stageLabel = "Completado",
                                        completedAtMs = doneMs,
                                        elapsedMs = (doneMs - jobStartMs).coerceAtLeast(0L),
                                        estimatedRemainingMs = 0L,
                                        outputUri = publishedUri,
                                        outputFileName = fileName
                                    )
                                }
                            } finally {
                                tempOut.delete()
                            }
                        } catch (e: Exception) {
                            val failMs = SystemClock.elapsedRealtime()
                            updateJob(claimed.id) {
                                it.copy(
                                    status = JobStatus.FAILED,
                                    stageLabel = "Error",
                                    completedAtMs = failMs,
                                    elapsedMs = (failMs - jobStartMs).coerceAtLeast(0L),
                                    estimatedRemainingMs = null,
                                    errorMessage = e.message ?: "Error al convertir el audio"
                                )
                            }
                        } finally {
                            jobDrafts.remove(claimed.id)
                            refreshBatchStats()
                        }
                    }
                }
            }
            workers.forEach { it.join() }
            timerTickerJob?.cancel()
            refreshBatchStats()

            _isLoading.value = true
            try {
                val model = preferences.value.iPodModel
                val loaded = libraryRepo.loadLibrary(model)
                _allSongs.value = loaded
                val completedUriSet = completedOutputsWithMissingCheck.map { it.first.toString() }.toSet()
                val loadedMissing = loaded.count {
                    it.contentUri.toString() in completedUriSet && it.hasMissingInfo
                }
                val batchMissingCount = maxOf(
                    loadedMissing,
                    completedOutputsWithMissingCheck.count { it.second }
                )
                if (batchMissingCount > 0) {
                    _batchPendingInfoCount.value = batchMissingCount
                    _viewMode.value = LibraryViewMode.NEEDS_ACTION
                    _activeArtistFilter.value = null
                    _activeAlbumFilter.value = null
                    _events.emit(
                        UiEvent.ShowMessage(
                            "Conversión lista · $batchMissingCount pista(s) con información faltante pasadas a Pendientes"
                        )
                    )
                }
            } finally {
                _isLoading.value = false
            }
        }
    }

    private fun startBatchTimerIfNeeded() {
        if (timerTickerJob?.isActive == true) return
        timerTickerJob = viewModelScope.launch {
            while (isActive) {
                val now = SystemClock.elapsedRealtime()
                _jobs.update { list ->
                    list.map { job ->
                        if (job.status == JobStatus.RUNNING && job.startedAtMs > 0L) {
                            val elapsed = (now - job.startedAtMs).coerceAtLeast(0L)
                            val eta = if (job.progress >= 0.05f) {
                                ((elapsed / job.progress) - elapsed).toLong().coerceAtLeast(0L)
                            } else {
                                job.estimatedRemainingMs
                            }
                            job.copy(elapsedMs = elapsed, estimatedRemainingMs = eta)
                        } else {
                            job
                        }
                    }
                }
                refreshBatchStats()
                delay(250L)
            }
        }
    }

    private fun refreshBatchStats() {
        val jobs = _jobs.value
        val activeJobs = jobs.filter { it.status == JobStatus.RUNNING || it.status == JobStatus.QUEUED }
        if (activeJobs.isEmpty()) {
            _batchStats.value = BatchConversionStats(isActive = false)
            batchStartTimeMs = 0L
            return
        }
        val runningJobs = jobs.filter { it.status == JobStatus.RUNNING }
        val relevantBatch = jobs.filter {
            it.status == JobStatus.RUNNING ||
                it.status == JobStatus.QUEUED ||
                (it.completedAtMs > 0L && it.completedAtMs >= batchStartTimeMs)
        }
        val totalCount = relevantBatch.size.coerceAtLeast(1)
        val doneCount = relevantBatch.count { it.status == JobStatus.COMPLETED || it.status == JobStatus.FAILED }
        val activeProgress = runningJobs.sumOf { it.progress.coerceIn(0f, 1f).toDouble() }.toFloat()
        val overallProgress = ((doneCount + activeProgress) / totalCount.toFloat()).coerceIn(0f, 1f)
        val totalElapsed = if (batchStartTimeMs > 0L) {
            (SystemClock.elapsedRealtime() - batchStartTimeMs).coerceAtLeast(0L)
        } else {
            0L
        }
        val batchEta = if (overallProgress >= 0.03f && overallProgress < 1f) {
            ((totalElapsed / overallProgress) - totalElapsed).toLong().coerceAtLeast(0L)
        } else {
            null
        }
        val primaryRunning = runningJobs.firstOrNull()
        val titleText = when {
            runningJobs.size > 1 -> "${primaryRunning?.title} (+${runningJobs.size - 1} en paralelo)"
            primaryRunning != null -> primaryRunning.title
            else -> activeJobs.first().title
        }
        _batchStats.value = BatchConversionStats(
            isActive = true,
            activeTitle = titleText,
            activeStage = primaryRunning?.stageLabel ?: "En cola…",
            completedCount = doneCount,
            totalCount = totalCount,
            overallProgress = overallProgress,
            totalElapsedMs = totalElapsed,
            estimatedRemainingMs = batchEta
        )
    }

    private fun updateJob(id: String, transform: (ConversionJob) -> ConversionJob) {
        _jobs.update { list ->
            list.map { if (it.id == id) transform(it) else it }
        }
    }

    fun clearCompletedJobs() {
        _jobs.update { list ->
            list.filter { it.status == JobStatus.QUEUED || it.status == JobStatus.RUNNING }
        }
        refreshBatchStats()
    }

    fun togglePlay(song: SongItem) {
        player.togglePlay(
            songId = song.id,
            uri = song.contentUri,
            title = song.title,
            artist = song.artist,
            artworkUri = song.albumArtUri
        )
    }

    fun toggleCurrentPlayPause() {
        val state = player.state.value
        if (state.isPlaying) player.pause() else player.resume()
    }

    fun seekPlayback(positionMs: Long) {
        player.seekTo(positionMs)
    }

    fun stopPlayback() {
        player.stop()
    }

    fun setIPodModel(model: IPodModel) {
        viewModelScope.launch {
            prefsRepo.setIPodModel(model)
            refreshLibrary()
        }
    }

    fun setDefaultOutputFormat(format: OutputAudioFormat) {
        viewModelScope.launch { prefsRepo.setDefaultOutputFormat(format) }
    }

    fun setSampleRateHz(sampleRateHz: Int) {
        viewModelScope.launch { prefsRepo.setSampleRateHz(sampleRateHz) }
    }

    fun setArtworkResolution(res: ArtworkResolution) {
        viewModelScope.launch { prefsRepo.setArtworkResolution(res) }
    }

    fun setOrganizeByArtistAlbum(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setOrganizeByArtistAlbum(enabled) }
    }

    fun setHideConvertedFiles(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setHideConvertedFiles(enabled) }
    }

    fun setFastConversionMode(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setFastConversionMode(enabled) }
    }

    fun setDarkTheme(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setDarkTheme(enabled) }
    }

    override fun onCleared() {
        super.onCleared()
        player.release()
    }
}
