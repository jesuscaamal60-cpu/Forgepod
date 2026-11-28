package com.ipof.app

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

// ---------- Modelo ----------
data class Cancion(
    val id: Long,
    val titulo: String,
    val artista: String,
    val album: String,
    val albumId: Long,
    val uri: Uri,
    val caratula: Uri,
    val mime: String
) {
    // El iPod classic solo lee MP3, AAC/M4A, WAV, AIFF, Apple Lossless
    val necesitaConversion: Boolean
        get() = mime != "audio/mp4" && mime != "audio/mpeg" && mime != "audio/x-m4a"
}

// ---------- Lectura de MediaStore ----------
fun leerCanciones(context: Context): List<Cancion> {
    val coleccion = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
    val columnas = arrayOf(
        MediaStore.Audio.Media._ID,
        MediaStore.Audio.Media.TITLE,
        MediaStore.Audio.Media.ARTIST,
        MediaStore.Audio.Media.ALBUM,
        MediaStore.Audio.Media.ALBUM_ID,
        MediaStore.Audio.Media.MIME_TYPE
    )
    val lista = mutableListOf<Cancion>()
    context.contentResolver.query(
        coleccion, columnas, "${MediaStore.Audio.Media.IS_MUSIC} != 0", null,
        "${MediaStore.Audio.Media.ARTIST} ASC, ${MediaStore.Audio.Media.ALBUM} ASC"
    )?.use { c ->
        while (c.moveToNext()) {
            val id = c.getLong(0)
            val albumId = c.getLong(4)
            lista += Cancion(
                id = id,
                titulo = c.getString(1) ?: "Sin título",
                artista = c.getString(2) ?: "Artista desconocido",
                album = c.getString(3) ?: "Álbum desconocido",
                albumId = albumId,
                uri = ContentUris.withAppendedId(coleccion, id),
                caratula = ContentUris.withAppendedId(
                    Uri.parse("content://media/external/audio/albumart"), albumId
                ),
                mime = c.getString(5) ?: ""
            )
        }
    }
    return lista
}

// ---------- ViewModel ----------
class BibliotecaViewModel : ViewModel() {
    private val _canciones = MutableStateFlow<List<Cancion>>(emptyList())
    val canciones: StateFlow<List<Cancion>> = _canciones

    fun cargar(context: Context) {
        _canciones.value = leerCanciones(context)
    }
}

// ---------- Pantalla ----------
@Composable
fun PantallaBiblioteca(vm: BibliotecaViewModel = viewModel()) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val canciones by vm.canciones.collectAsState()

    val permiso = if (Build.VERSION.SDK_INT >= 33)
        Manifest.permission.READ_MEDIA_AUDIO else Manifest.permission.READ_EXTERNAL_STORAGE

    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { concedido -> if (concedido) vm.cargar(context) }

    LaunchedEffect(Unit) { launcher.launch(permiso) }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp)) {
        items(canciones, key = { it.id }) { cancion ->
            Row(
                Modifier.fillMaxWidth().padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AsyncImage(
                    model = cancion.caratula,
                    contentDescription = cancion.album,
                    modifier = Modifier.size(56.dp)
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(cancion.titulo, style = MaterialTheme.typography.bodyLarge, maxLines = 1)
                    Text(
                        "${cancion.artista} · ${cancion.album}",
                        style = MaterialTheme.typography.bodySmall, maxLines = 1
                    )
                }
                if (cancion.necesitaConversion) {
                    AssistChip(onClick = {}, label = { Text("Convertir") })
                }
            }
        }
    }
}
