package com.example.ui.screens

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.HighQuality
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Transform
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.audio.ArtworkProcessor
import com.example.data.PlaybackState
import com.example.model.IPodPreferences
import com.example.model.OutputAudioFormat
import com.example.model.SongItem
import com.example.model.SongMetadataDraft
import com.example.ui.components.AlbumArtThumbnail
import com.example.ui.components.CompatibilityBadge
import com.example.ui.components.formatDuration
import com.example.ui.components.formatFileSize
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TrackEditorScreen(
    song: SongItem?,
    preferences: IPodPreferences,
    playbackState: PlaybackState,
    isBusySaving: Boolean,
    onLoadEmbeddedArt: suspend (SongItem) -> ByteArray?,
    onLoadSongOwnArtwork: suspend (SongItem) -> ByteArray?,
    onProcessCoverUri: suspend (android.net.Uri) -> ByteArray?,
    onBack: () -> Unit,
    onTogglePlay: (SongItem) -> Unit,
    onSaveTags: (SongItem, SongMetadataDraft, exportCopy: Boolean) -> Unit,
    onConvertForIPod: (SongItem, SongMetadataDraft, OutputAudioFormat, sampleRateHz: Int) -> Unit
) {
    if (song == null) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("Editor de pista") },
                    navigationIcon = {
                        IconButton(onClick = onBack, modifier = Modifier.minimumInteractiveComponentSize()) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back))
                        }
                    }
                )
            }
        ) { padding ->
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentAlignment = Alignment.Center
            ) {
                Text("No se encontró la canción seleccionada.")
            }
        }
        return
    }

    val scope = rememberCoroutineScope()
    var title by remember(song.id) { mutableStateOf(song.title) }
    var artist by remember(song.id) { mutableStateOf(song.artist) }
    var album by remember(song.id) { mutableStateOf(song.album) }
    var albumArtist by remember(song.id) { mutableStateOf(song.albumArtist.ifBlank { song.artist }) }
    var trackNumber by remember(song.id) { mutableStateOf(song.trackNumber) }
    var year by remember(song.id) { mutableStateOf(song.year) }
    var genre by remember(song.id) { mutableStateOf(song.genre) }

    var coverArtBytes by remember(song.id) { mutableStateOf<ByteArray?>(null) }
    var coverModified by remember(song.id) { mutableStateOf(false) }
    var coverRemoved by remember(song.id) { mutableStateOf(false) }
    var coverNotice by remember(song.id) { mutableStateOf<String?>(null) }

    var selectedFormat by remember(song.id) { mutableStateOf(preferences.defaultOutputFormat) }
    var selectedSampleRate by remember(song.id) { mutableIntStateOf(preferences.targetSampleRateHz) }

    LaunchedEffect(song.id) {
        coverArtBytes = onLoadEmbeddedArt(song)
    }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val processed = onProcessCoverUri(uri)
                if (processed != null) {
                    coverArtBytes = processed
                    coverModified = true
                    coverRemoved = false
                }
            }
        }
    }

    fun buildDraft(): SongMetadataDraft = SongMetadataDraft(
        title = title,
        artist = artist,
        album = album,
        albumArtist = albumArtist,
        trackNumber = trackNumber,
        year = year,
        genre = genre,
        coverArtJpeg = coverArtBytes,
        coverArtModified = coverModified,
        coverArtRemoved = coverRemoved
    )

    val supportsDirectTagging = song.formatLabel.uppercase() in setOf("MP3", "M4A", "ALAC", "AIFF", "WAV")
    val isPlayingThis = playbackState.songId == song.id && playbackState.isPlaying

    Scaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                ),
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("editor_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.cd_back)
                        )
                    }
                },
                title = {
                    Column {
                        Text(
                            text = "Editor de Pista",
                            style = MaterialTheme.typography.titleLarge,
                            maxLines = 1
                        )
                        Text(
                            text = song.displayName,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                },
                actions = {
                    IconButton(
                        onClick = { onTogglePlay(song) },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("editor_play_button")
                    ) {
                        Icon(
                            imageVector = if (isPlayingThis) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = stringResource(R.string.cd_play_pause),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 760.dp)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // 1. iPod Compatibility & Technical Telemetry Card
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Diagnóstico ${preferences.iPodModel.displayName.substringBefore(" (")}",
                                style = MaterialTheme.typography.titleMedium
                            )
                            CompatibilityBadge(status = song.compatibilityStatus)
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            TechChip("FORMATO", song.formatLabel, Modifier.weight(1f))
                            TechChip(
                                "BITRATE",
                                if (song.bitrateKbps > 0) "${song.bitrateKbps} kbps" else "—",
                                Modifier.weight(1f)
                            )
                            TechChip(
                                "MUESTREO",
                                if (song.sampleRateHz > 0) "${song.sampleRateHz / 1000.0} kHz" else "—",
                                Modifier.weight(1f)
                            )
                            TechChip(
                                "PESO",
                                formatFileSize(song.sizeBytes),
                                Modifier.weight(1f)
                            )
                        }

                        Text(
                            text = "Duración: ${formatDuration(song.durationMs)} · Canales: ${if (song.channelCount == 1) "Mono" else "${song.channelCount} ch (Estéreo)"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        if (song.compatibilityReasons.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                song.compatibilityReasons.forEach { reason ->
                                    Row(
                                        verticalAlignment = Alignment.Top,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Filled.WarningAmber,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier
                                                .padding(top = 2.dp)
                                                .size(14.dp)
                                        )
                                        Text(
                                            text = reason,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        } else {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.CheckCircle,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.tertiary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "Formato, frecuencia, carátula y etiquetas óptimas para sincronizar con iPod.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                // 2. Cover Art Studio
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "Carátula del Álbum",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            val previewBmp = remember(coverArtBytes) {
                                coverArtBytes?.let {
                                    BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap()
                                }
                            }
                            val dims = remember(coverArtBytes) {
                                ArtworkProcessor.inspectDimensions(coverArtBytes)
                            }

                            Box(
                                modifier = Modifier
                                    .size(116.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                                    .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(14.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                when {
                                    previewBmp != null && !coverRemoved -> {
                                        Image(
                                            bitmap = previewBmp,
                                            contentDescription = stringResource(R.string.cd_album_art),
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                    song.albumArtUri != null && !coverRemoved && !coverModified -> {
                                        AlbumArtThumbnail(
                                            artworkUri = song.albumArtUri,
                                            contentDescription = stringResource(R.string.cd_album_art),
                                            size = 116.dp,
                                            cornerRadius = 14.dp,
                                            cacheKey = song.artworkCacheKey
                                        )
                                    }
                                    else -> {
                                        Icon(
                                            imageVector = Icons.Filled.Image,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(36.dp)
                                        )
                                    }
                                }
                            }

                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                val artInfo = when {
                                    coverRemoved -> "Sin carátula (se eliminará)"
                                    dims != null -> "JPEG · ${dims.width}×${dims.height} px"
                                    else -> "Sin carátula incrustada"
                                }
                                Text(
                                    text = artInfo,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Se ajusta a JPEG Baseline (${preferences.artworkResolution.pixels}px) para lectura rápida en iPod.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = {
                                            coverNotice = null
                                            photoPicker.launch(
                                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                            )
                                        },
                                        modifier = Modifier.testTag("pick_cover_button")
                                    ) {
                                        Icon(Icons.Filled.Image, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Galería")
                                    }
                                    if (coverArtBytes != null && !coverRemoved) {
                                        IconButton(
                                            onClick = {
                                                coverNotice = null
                                                coverRemoved = true
                                                coverModified = true
                                                coverArtBytes = null
                                            },
                                            modifier = Modifier
                                                .minimumInteractiveComponentSize()
                                                .testTag("remove_cover_button")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Filled.DeleteOutline,
                                                contentDescription = "Quitar carátula",
                                                tint = MaterialTheme.colorScheme.error
                                            )
                                        }
                                    }
                                }
                                OutlinedButton(
                                    onClick = {
                                        scope.launch {
                                            val ownArt = onLoadSongOwnArtwork(song)
                                            if (ownArt != null) {
                                                coverArtBytes = ownArt
                                                coverModified = true
                                                coverRemoved = false
                                                coverNotice = "Imagen del álbum de la canción aplicada."
                                            } else {
                                                coverNotice = "Esta canción o su álbum no tienen imagen guardada."
                                            }
                                        }
                                    },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("pick_song_own_cover_button")
                                ) {
                                    Icon(Icons.Filled.Album, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Imagen de la canción", maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                coverNotice?.let { notice ->
                                    Text(
                                        text = notice,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            }
                        }
                    }
                }

                // 3. Metadata Tag Form
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Metadatos ID3 / MP4",
                            style = MaterialTheme.typography.titleMedium
                        )
                        OutlinedTextField(
                            value = title,
                            onValueChange = { title = it },
                            label = { Text("Nombre de la canción") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("edit_title_input")
                        )
                        OutlinedTextField(
                            value = artist,
                            onValueChange = { artist = it },
                            label = { Text("Artista") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("edit_artist_input")
                        )
                        OutlinedTextField(
                            value = album,
                            onValueChange = { album = it },
                            label = { Text("Álbum") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("edit_album_input")
                        )
                        OutlinedTextField(
                            value = albumArtist,
                            onValueChange = { albumArtist = it },
                            label = { Text("Artista del álbum (ordenamiento iPod)") },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("edit_album_artist_input")
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = trackNumber,
                                onValueChange = { trackNumber = it },
                                label = { Text("Pista") },
                                singleLine = true,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("edit_track_input")
                            )
                            OutlinedTextField(
                                value = year,
                                onValueChange = { year = it.filter { ch -> ch.isDigit() }.take(4) },
                                label = { Text("Año") },
                                singleLine = true,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("edit_year_input")
                            )
                            OutlinedTextField(
                                value = genre,
                                onValueChange = { genre = it },
                                label = { Text("Género") },
                                singleLine = true,
                                modifier = Modifier
                                    .weight(1.5f)
                                    .testTag("edit_genre_input")
                            )
                        }

                        Spacer(Modifier.height(4.dp))

                        if (supportsDirectTagging) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { onSaveTags(song, buildDraft(), true) },
                                    enabled = !isBusySaving,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("export_tags_copy_button")
                                ) {
                                    Text("Copia PodForge", maxLines = 1)
                                }
                                Button(
                                    onClick = { onSaveTags(song, buildDraft(), false) },
                                    enabled = !isBusySaving,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("save_tags_inplace_button")
                                ) {
                                    if (isBusySaving) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.onPrimary
                                        )
                                    } else {
                                        Icon(Icons.Filled.Save, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Guardar tags", maxLines = 1)
                                    }
                                }
                            }
                        } else {
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text(
                                    text = "Este archivo es ${song.formatLabel} (no nativo en iPod). Usa la sección de conversión abajo para crear la versión iPod con estas etiquetas y carátula.",
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(12.dp)
                                )
                            }
                        }
                    }
                }

                // 4. Transcode / Convert to High-Quality iPod Format
                Card(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f))
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.HighQuality,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "Convertir a Formato iPod Máxima Calidad",
                                style = MaterialTheme.typography.titleMedium
                            )
                        }

                        OutputAudioFormat.entries.forEach { fmt ->
                            val selected = selectedFormat == fmt
                            Surface(
                                onClick = { selectedFormat = fmt },
                                shape = RoundedCornerShape(12.dp),
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                                } else {
                                    MaterialTheme.colorScheme.surfaceContainerLow
                                },
                                border = BorderStroke(
                                    1.dp,
                                    if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                                ),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("format_option_${fmt.name.lowercase()}")
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    RadioButton(
                                        selected = selected,
                                        onClick = { selectedFormat = fmt }
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = fmt.displayName,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = fmt.description,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }

                        Text(
                            text = "Frecuencia de muestreo de salida",
                            style = MaterialTheme.typography.titleSmall
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            listOf(44_100 to "44.1 kHz (CD iPod)", 48_000 to "48 kHz (Máximo iPod)").forEach { (rate, label) ->
                                FilterChip(
                                    selected = selectedSampleRate == rate,
                                    onClick = { selectedSampleRate = rate },
                                    label = { Text(label) },
                                    modifier = Modifier.testTag("sample_rate_$rate")
                                )
                            }
                        }

                        Button(
                            onClick = {
                                onConvertForIPod(song, buildDraft(), selectedFormat, selectedSampleRate)
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                                .testTag("convert_for_ipod_button")
                        ) {
                            Icon(Icons.Filled.Transform, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Convertir a ${selectedFormat.shortLabel} para iPod")
                        }
                    }
                }

                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun TechChip(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainer,
        shape = RoundedCornerShape(10.dp),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 8.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
