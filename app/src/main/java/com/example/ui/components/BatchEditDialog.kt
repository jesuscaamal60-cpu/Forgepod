package com.example.ui.components

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Image
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.FilterChip
import com.example.model.OutputAudioFormat

@Composable
fun BatchEditDialog(
    selectedCount: Int,
    needsConversionCount: Int = 0,
    defaultOutputFormat: OutputAudioFormat = OutputAudioFormat.AAC_320,
    initialArtist: String = "",
    initialAlbum: String = "",
    initialAlbumArtist: String = "",
    initialYear: String = "",
    initialGenre: String = "",
    onProcessCoverUri: suspend (android.net.Uri) -> ByteArray?,
    onLoadAlbumCoverFromSelection: (suspend () -> ByteArray?)? = null,
    onLoadYearGenreFromSelection: (() -> Pair<String, String>)? = null,
    onDismiss: () -> Unit,
    onApply: (
        artist: String?,
        album: String?,
        albumArtist: String?,
        year: String?,
        genre: String?,
        coverArtJpeg: ByteArray?,
        conversionFormat: OutputAudioFormat?
    ) -> Unit
) {
    val scope = rememberCoroutineScope()
    var artist by remember { mutableStateOf(initialArtist) }
    var album by remember { mutableStateOf(initialAlbum) }
    var albumArtist by remember { mutableStateOf(initialAlbumArtist) }
    var year by remember { mutableStateOf(initialYear) }
    var genre by remember { mutableStateOf(initialGenre) }
    var coverBytes by remember { mutableStateOf<ByteArray?>(null) }
    var coverStatusMsg by remember { mutableStateOf<String?>(null) }
    var yearGenreStatusMsg by remember { mutableStateOf<String?>(null) }
    var selectedFormat by remember(defaultOutputFormat) { mutableStateOf(defaultOutputFormat) }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                coverBytes = onProcessCoverUri(uri)
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Edición en lote ($selectedCount pistas)",
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = "Deja vacío cualquier campo que no quieras modificar. Se actualizará con carátula optimizada para iPod sin duplicar archivos.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        val bmp = remember(coverBytes) {
                            coverBytes?.let { BitmapFactory.decodeByteArray(it, 0, it.size)?.asImageBitmap() }
                        }
                        if (bmp != null) {
                            Image(
                                bitmap = bmp,
                                contentDescription = "Nueva carátula",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.matchParentSize()
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Filled.Image,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        OutlinedButton(
                            onClick = {
                                coverStatusMsg = null
                                photoPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("batch_pick_cover_button")
                        ) {
                            Text(if (coverBytes == null) "Elegir de galería" else "Cambiar carátula")
                        }
                        if (onLoadAlbumCoverFromSelection != null) {
                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        val loaded = onLoadAlbumCoverFromSelection()
                                        if (loaded != null) {
                                            coverBytes = loaded
                                            coverStatusMsg = "Carátula tomada de la canción."
                                        } else {
                                            coverStatusMsg = "No hay imagen guardada en la selección."
                                        }
                                        if (onLoadYearGenreFromSelection != null && (year.isBlank() || genre.isBlank())) {
                                            val (songYear, songGenre) = onLoadYearGenreFromSelection()
                                            if (year.isBlank() && songYear.isNotBlank()) year = songYear
                                            if (genre.isBlank() && songGenre.isNotBlank()) genre = songGenre
                                        }
                                    }
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("batch_pick_song_cover_button")
                            ) {
                                Icon(Icons.Filled.Album, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Imagen de la canción")
                            }
                        }
                        coverStatusMsg?.let { msg ->
                            Text(
                                text = msg,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = artist,
                    onValueChange = { artist = it },
                    label = { Text("Artista") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("batch_artist_input")
                )
                OutlinedTextField(
                    value = album,
                    onValueChange = { album = it },
                    label = { Text("Álbum") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("batch_album_input")
                )
                OutlinedTextField(
                    value = albumArtist,
                    onValueChange = { albumArtist = it },
                    label = { Text("Artista del álbum (agrupación iPod)") },
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("batch_album_artist_input")
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = year,
                        onValueChange = { year = it.filter { ch -> ch.isDigit() }.take(4) },
                        label = { Text("Año") },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("batch_year_input")
                    )
                    OutlinedTextField(
                        value = genre,
                        onValueChange = { genre = it },
                        label = { Text("Género") },
                        singleLine = true,
                        modifier = Modifier
                            .weight(1.4f)
                            .testTag("batch_genre_input")
                    )
                }

                if (onLoadYearGenreFromSelection != null) {
                    OutlinedButton(
                        onClick = {
                            val (songYear, songGenre) = onLoadYearGenreFromSelection()
                            var updated = false
                            if (songYear.isNotBlank()) {
                                year = songYear
                                updated = true
                            }
                            if (songGenre.isNotBlank()) {
                                genre = songGenre
                                updated = true
                            }
                            yearGenreStatusMsg = if (updated) {
                                "Año y género tomados de la canción."
                            } else {
                                "Las canciones seleccionadas no tienen año ni género guardado."
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("batch_pick_song_year_genre_button")
                    ) {
                        Icon(Icons.Filled.Album, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Año y género de la canción")
                    }
                    yearGenreStatusMsg?.let { msg ->
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                if (needsConversionCount > 0) {
                    Text(
                        text = "Formato de conversión ($needsConversionCount por convertir)",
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
                                selected = selectedFormat == fmt,
                                onClick = { selectedFormat = fmt },
                                label = { Text(fmt.shortLabel) },
                                modifier = Modifier.testTag("batch_edit_format_${fmt.name.lowercase()}")
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onApply(
                        artist.takeIf { it.isNotBlank() },
                        album.takeIf { it.isNotBlank() },
                        albumArtist.takeIf { it.isNotBlank() },
                        year.takeIf { it.isNotBlank() },
                        genre.takeIf { it.isNotBlank() },
                        coverBytes,
                        selectedFormat.takeIf { needsConversionCount > 0 }
                    )
                },
                modifier = Modifier.testTag("batch_apply_button")
            ) {
                Text("Aplicar")
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("batch_cancel_button")
            ) {
                Text("Cancelar")
            }
        }
    )
}
