package com.example.data

import android.app.RecoverableSecurityException
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.IntentSender
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import com.example.audio.AudioMetadataProber
import com.example.audio.Id3v23TagCodec
import com.example.audio.Mp4AtomTagger
import com.example.model.IPodModel
import com.example.model.OutputAudioFormat
import com.example.model.SongItem
import com.example.model.SongMetadataDraft
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

sealed interface TagWriteResult {
    data class Success(val updatedUri: Uri, val exportedCopy: Boolean) : TagWriteResult
    data class RequiresWriteApproval(val intentSender: IntentSender) : TagWriteResult
    data class Error(val message: String) : TagWriteResult
}

class MusicLibraryRepository(private val context: Context) {

    private val safImportedUris = linkedSetOf<Uri>()

    fun registerSafUri(uri: Uri) {
        safImportedUris.add(uri)
    }

    /**
     * Recursively walks a user-selected SAF folder tree [treeUri] and returns
     * the folder display name along with all probed audio [SongItem]s found inside.
     */
    suspend fun scanFolderTree(
        treeUri: Uri,
        model: IPodModel
    ): Pair<String, List<SongItem>> = withContext(Dispatchers.IO) {
        val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val rootDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, rootDocId)
        var folderName = treeUri.lastPathSegment?.substringAfterLast(':')?.substringAfterLast('/')
            ?: "Carpeta seleccionada"

        try {
            context.contentResolver.query(
                rootDocUri,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null,
                null,
                null
            )?.use { c ->
                if (c.moveToFirst()) {
                    folderName = c.getString(0) ?: folderName
                }
            }
        } catch (_: Exception) {
        }

        val discoveredUris = mutableListOf<Uri>()
        val audioExtensions = setOf(
            "mp3", "m4a", "mp4", "aac", "flac", "ogg", "opus", "wav", "aiff", "aif", "wma", "webm", "3gp", "alac"
        )
        val queue = ArrayDeque<String>()
        queue.addLast(rootDocId)
        val visitedDirs = hashSetOf<String>()

        while (queue.isNotEmpty()) {
            val currentDocId = queue.removeFirst()
            if (!visitedDirs.add(currentDocId)) continue
            val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, currentDocId)
            try {
                context.contentResolver.query(
                    childrenUri,
                    arrayOf(
                        DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                        DocumentsContract.Document.COLUMN_MIME_TYPE,
                        DocumentsContract.Document.COLUMN_DISPLAY_NAME
                    ),
                    null,
                    null,
                    null
                )?.use { cursor ->
                    val idIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                    val mimeIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_MIME_TYPE)
                    val nameIdx = cursor.getColumnIndexOrThrow(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                    while (cursor.moveToNext()) {
                        val docId = cursor.getString(idIdx) ?: continue
                        val mime = cursor.getString(mimeIdx) ?: ""
                        val name = cursor.getString(nameIdx) ?: ""
                        if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                            queue.addLast(docId)
                        } else {
                            val ext = name.substringAfterLast('.', "").lowercase()
                            if (mime.startsWith("audio/") || ext in audioExtensions) {
                                val fileUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                                discoveredUris += fileUri
                                safImportedUris.add(fileUri)
                            }
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }

        val probedSongs = discoveredUris.mapNotNull { uri -> loadSafSong(uri, model) }
        folderName to probedSongs
    }

    suspend fun loadLibrary(model: IPodModel): List<SongItem> = withContext(Dispatchers.IO) {
        val result = mutableListOf<SongItem>()
        val seenUris = hashSetOf<String>()

        // 1. Query MediaStore audio collection
        val collection = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        } else {
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        }

        val projection = mutableListOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.MIME_TYPE,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.SIZE,
            MediaStore.Audio.Media.DISPLAY_NAME
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            projection += MediaStore.Audio.Media.RELATIVE_PATH
        }

        val sortOrder = "${MediaStore.Audio.Media.ARTIST} ASC, ${MediaStore.Audio.Media.ALBUM} ASC"
        try {
            context.contentResolver.query(
                collection,
                projection.toTypedArray(),
                "${MediaStore.Audio.Media.IS_MUSIC} != 0",
                null,
                sortOrder
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                val titleCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                val artistCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                val albumCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                val albumIdCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
                val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.MIME_TYPE)
                val durCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                val sizeCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.SIZE)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
                val relPathCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    cursor.getColumnIndex(MediaStore.Audio.Media.RELATIVE_PATH)
                } else {
                    -1
                }

                while (cursor.moveToNext()) {
                    val id = cursor.getLong(idCol)
                    val uri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
                    seenUris.add(uri.toString())

                    val displayName = cursor.getString(nameCol) ?: "audio_$id"
                    val fallbackMime = cursor.getString(mimeCol) ?: ""
                    val albumId = cursor.getLong(albumIdCol)
                    val albumArtUri = ContentUris.withAppendedId(
                        Uri.parse("content://media/external/audio/albumart"),
                        albumId
                    )
                    val relPath = if (relPathCol >= 0) cursor.getString(relPathCol) ?: "" else ""
                    val isPodForgeExport = relPath.contains("PodForge", ignoreCase = true)

                    val probed = AudioMetadataProber.probeUri(context, uri, fallbackMime, displayName)
                    val title = probed.title?.takeIf { it.isNotBlank() }
                        ?: cursor.getString(titleCol)?.takeIf { it.isNotBlank() }
                        ?: displayName.substringBeforeLast('.')
                    val artist = probed.artist?.takeIf { it.isNotBlank() }
                        ?: cursor.getString(artistCol)?.takeIf { it.isNotBlank() && it != "<unknown>" }
                        ?: "Artista desconocido"
                    val album = probed.album?.takeIf { it.isNotBlank() }
                        ?: cursor.getString(albumCol)?.takeIf { it.isNotBlank() && it != "<unknown>" }
                        ?: "Álbum desconocido"

                    val baseSong = SongItem(
                        id = id,
                        contentUri = uri,
                        displayName = displayName,
                        title = title,
                        artist = artist,
                        album = album,
                        albumArtist = probed.albumArtist ?: "",
                        trackNumber = probed.trackNumber ?: "",
                        year = probed.year ?: "",
                        genre = probed.genre ?: "",
                        durationMs = probed.durationMs.takeIf { it > 0 } ?: cursor.getLong(durCol),
                        sizeBytes = cursor.getLong(sizeCol),
                        mimeType = probed.codecMime.ifBlank { fallbackMime },
                        formatLabel = probed.formatLabel,
                        sampleRateHz = probed.sampleRateHz,
                        bitrateKbps = probed.bitrateKbps,
                        channelCount = probed.channelCount,
                        albumArtUri = if (probed.embeddedArt != null) uri else albumArtUri,
                        hasEmbeddedArt = probed.embeddedArt != null,
                        artWidthPx = probed.artWidthPx,
                        artHeightPx = probed.artHeightPx,
                        isSafImported = false,
                        isPodForgeExport = isPodForgeExport,
                        hasMissingTitle = probed.title.isNullOrBlank()
                    )
                    val (status, reasons) = AudioMetadataProber.evaluateCompatibility(baseSong, model)
                    result += baseSong.copy(compatibilityStatus = status, compatibilityReasons = reasons)
                }
            }
        } catch (_: SecurityException) {
            // Permission not granted yet; SAF imported files can still be loaded below
        }

        // 2. Include SAF-imported URIs (skipping duplicates already indexed by MediaStore)
        val mediaStoreSignatures = result
            .filter { it.sizeBytes > 0L }
            .map { "${it.displayName.lowercase()}||${it.sizeBytes}" }
            .toHashSet()
        val iterator = safImportedUris.iterator()
        while (iterator.hasNext()) {
            val uri = iterator.next()
            if (seenUris.contains(uri.toString())) continue
            val safItem = loadSafSong(uri, model)
            if (safItem != null) {
                val dupKey = "${safItem.displayName.lowercase()}||${safItem.sizeBytes}"
                if (safItem.sizeBytes > 0L && dupKey in mediaStoreSignatures) continue
                result += safItem
            } else {
                iterator.remove()
            }
        }

        result
    }

    private fun loadSafSong(uri: Uri, model: IPodModel): SongItem? {
        return try {
            var displayName = uri.lastPathSegment?.substringAfterLast('/') ?: "pista.audio"
            var sizeBytes = 0L
            context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val nameIdx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = c.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0) displayName = c.getString(nameIdx) ?: displayName
                    if (sizeIdx >= 0) sizeBytes = c.getLong(sizeIdx)
                }
            }
            val mime = context.contentResolver.getType(uri) ?: ""
            val probed = AudioMetadataProber.probeUri(context, uri, mime, displayName)
            val id = -(uri.toString().hashCode().toLong() and 0x7FFFFFFFL).coerceAtLeast(1L)
            val baseSong = SongItem(
                id = id,
                contentUri = uri,
                displayName = displayName,
                title = probed.title?.takeIf { it.isNotBlank() } ?: displayName.substringBeforeLast('.'),
                artist = probed.artist?.takeIf { it.isNotBlank() } ?: "Artista desconocido",
                album = probed.album?.takeIf { it.isNotBlank() } ?: "Álbum desconocido",
                albumArtist = probed.albumArtist ?: "",
                trackNumber = probed.trackNumber ?: "",
                year = probed.year ?: "",
                genre = probed.genre ?: "",
                durationMs = probed.durationMs,
                sizeBytes = sizeBytes,
                mimeType = probed.codecMime.ifBlank { mime },
                formatLabel = probed.formatLabel,
                sampleRateHz = probed.sampleRateHz,
                bitrateKbps = probed.bitrateKbps,
                channelCount = probed.channelCount,
                albumArtUri = if (probed.embeddedArt != null) uri else null,
                hasEmbeddedArt = probed.embeddedArt != null,
                artWidthPx = probed.artWidthPx,
                artHeightPx = probed.artHeightPx,
                isSafImported = true,
                isPodForgeExport = false,
                hasMissingTitle = probed.title.isNullOrBlank()
            )
            val (status, reasons) = AudioMetadataProber.evaluateCompatibility(baseSong, model)
            baseSong.copy(compatibilityStatus = status, compatibilityReasons = reasons)
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Rewrites embedded tags & cover art for MP3, M4A, AIFF, or WAV files.
     * When [exportCopy] is false, writes back to [song.contentUri] (requesting Scoped Storage
     * user confirmation via [TagWriteResult.RequiresWriteApproval] if needed on Android 10+).
     * When [exportCopy] is true, exports a tagged file into Music/PodForge/.
     */
    suspend fun writeMetadataTags(
        song: SongItem,
        draft: SongMetadataDraft,
        exportCopy: Boolean,
        organizeByArtistAlbum: Boolean = true
    ): TagWriteResult = withContext(Dispatchers.IO) {
        val ext = song.displayName.substringAfterLast('.', "").lowercase()
        val fmt = song.formatLabel.uppercase()
        val cacheDir = File(context.cacheDir, "tag_tmp").apply { mkdirs() }
        val tempFile = File.createTempFile("tag_", ".$ext", cacheDir)

        try {
            context.contentResolver.openInputStream(song.contentUri)?.use { input ->
                FileOutputStream(tempFile).use { output ->
                    input.copyTo(output)
                }
            } ?: return@withContext TagWriteResult.Error("No se pudo leer el archivo original.")

            when {
                fmt == "MP3" || ext == "mp3" -> Id3v23TagCodec.writeTagsToMp3(tempFile, draft)
                fmt == "M4A" || fmt == "ALAC" || ext == "m4a" || ext == "mp4" ->
                    Mp4AtomTagger.writeTagsToM4a(tempFile, draft)
                fmt == "AIFF" || ext == "aiff" || ext == "aif" ->
                    Id3v23TagCodec.writeId3ChunkToRiffOrAiff(tempFile, draft, isAiff = true)
                fmt == "WAV" || ext == "wav" ->
                    Id3v23TagCodec.writeId3ChunkToRiffOrAiff(tempFile, draft, isAiff = false)
                else -> {
                    return@withContext TagWriteResult.Error(
                        "El formato $fmt requiere conversión a M4A, AIFF o WAV para incrustar etiquetas compatibles con iPod."
                    )
                }
            }

            if (exportCopy) {
                val targetExt = ext.ifBlank { fmt.lowercase() }
                val mime = resolveAudioMime(targetExt, song.mimeType)
                val dest = buildOrganizedDestination(draft, targetExt, organizeByArtistAlbum)
                val (outUri, _) = publishFileToMusicPodForge(
                    sourceFile = tempFile,
                    subFolderPath = dest.subFolderPath,
                    desiredFileName = dest.fileName,
                    mimeType = mime,
                    draft = draft,
                    durationMs = song.durationMs
                )
                return@withContext TagWriteResult.Success(outUri, exportedCopy = true)
            }

            // Attempt in-place overwrite on MediaStore or writable SAF URI (prevents duplicating in the folder)
            try {
                val outStream = try {
                    context.contentResolver.openOutputStream(song.contentUri, "wt")
                } catch (_: Exception) {
                    context.contentResolver.openOutputStream(song.contentUri, "w")
                }
                outStream?.use { out ->
                    tempFile.inputStream().use { it.copyTo(out) }
                } ?: return@withContext TagWriteResult.Error("No se pudo abrir el archivo para escritura.")

                if (!song.isSafImported) {
                    updateMediaStoreRow(song.contentUri, draft)
                }
                TagWriteResult.Success(song.contentUri, exportedCopy = false)
            } catch (sec: SecurityException) {
                if (song.isSafImported) {
                    val targetExt = ext.ifBlank { fmt.lowercase() }
                    val mime = resolveAudioMime(targetExt, song.mimeType)
                    val dest = buildOrganizedDestination(draft, targetExt, organizeByArtistAlbum)
                    val (outUri, _) = publishFileToMusicPodForge(
                        sourceFile = tempFile,
                        subFolderPath = dest.subFolderPath,
                        desiredFileName = dest.fileName,
                        mimeType = mime,
                        draft = draft,
                        durationMs = song.durationMs
                    )
                    TagWriteResult.Success(outUri, exportedCopy = true)
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val pi = MediaStore.createWriteRequest(
                        context.contentResolver,
                        listOf(song.contentUri)
                    )
                    TagWriteResult.RequiresWriteApproval(pi.intentSender)
                } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
                    sec is RecoverableSecurityException
                ) {
                    TagWriteResult.RequiresWriteApproval(sec.userAction.actionIntent.intentSender)
                } else {
                    TagWriteResult.Error("Sin permiso para sobrescribir. Usa 'Copia PodForge'.")
                }
            }
        } catch (e: Exception) {
            TagWriteResult.Error(e.message ?: "Error al guardar metadatos.")
        } finally {
            tempFile.delete()
        }
    }

    fun createBatchWriteApproval(uris: List<Uri>): IntentSender? {
        if (uris.isEmpty() || Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return null
        return MediaStore.createWriteRequest(context.contentResolver, uris).intentSender
    }

    private fun resolveAudioMime(ext: String, fallbackMime: String): String = when (ext.lowercase()) {
        "mp3" -> "audio/mpeg"
        "m4a", "mp4" -> "audio/mp4"
        "aiff", "aif" -> "audio/aiff"
        "wav" -> "audio/wav"
        else -> fallbackMime.ifBlank { "audio/mp4" }
    }

    private fun updateMediaStoreRow(uri: Uri, draft: SongMetadataDraft) {
        try {
            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.TITLE, draft.title.trim())
                put(MediaStore.Audio.Media.ARTIST, draft.artist.trim())
                put(MediaStore.Audio.Media.ALBUM, draft.album.trim())
                if (draft.year.isNotBlank()) {
                    draft.year.trim().take(4).toIntOrNull()?.let {
                        put(MediaStore.Audio.Media.YEAR, it)
                    }
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    put(MediaStore.Audio.Media.ALBUM_ARTIST, draft.albumArtist.trim())
                    put(MediaStore.Audio.Media.GENRE, draft.genre.trim())
                }
            }
            context.contentResolver.update(uri, values, null, null)
        } catch (_: Exception) {
        }
    }

    suspend fun publishTranscodedFile(
        tempFile: File,
        format: OutputAudioFormat,
        draft: SongMetadataDraft,
        durationMs: Long,
        organizeByArtistAlbum: Boolean = true,
        fallbackTitle: String? = null
    ): Pair<Uri, String> = withContext(Dispatchers.IO) {
        val dest = buildOrganizedDestination(draft, format.extension, organizeByArtistAlbum, fallbackTitle)
        publishFileToMusicPodForge(
            sourceFile = tempFile,
            subFolderPath = dest.subFolderPath,
            desiredFileName = dest.fileName,
            mimeType = format.mimeType,
            draft = draft,
            durationMs = durationMs
        )
    }

    private fun publishFileToMusicPodForge(
        sourceFile: File,
        subFolderPath: String,
        desiredFileName: String,
        mimeType: String,
        draft: SongMetadataDraft,
        durationMs: Long
    ): Pair<Uri, String> {
        val displayRelativePath = "$subFolderPath/$desiredFileName"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
            val relativeDirWithSlash = "${Environment.DIRECTORY_MUSIC}/$subFolderPath/"
            val relativeDirNoSlash = "${Environment.DIRECTORY_MUSIC}/$subFolderPath"

            // Check if a file with this exact path + filename already exists in MediaStore
            // so we overwrite/update it in-place instead of creating "Track (1).m4a" duplicates.
            val existingUri = findExistingMediaStoreEntry(
                collection = collection,
                desiredFileName = desiredFileName,
                relativeDirWithSlash = relativeDirWithSlash,
                relativeDirNoSlash = relativeDirNoSlash
            )
            if (existingUri != null) {
                val overwritten = try {
                    context.contentResolver.openOutputStream(existingUri, "wt")?.use { out ->
                        sourceFile.inputStream().use { it.copyTo(out) }
                    } != null
                } catch (_: SecurityException) {
                    false
                } catch (_: Exception) {
                    false
                }
                if (overwritten) {
                    val updateValues = ContentValues().apply {
                        put(MediaStore.Audio.Media.MIME_TYPE, mimeType)
                        put(MediaStore.Audio.Media.TITLE, draft.title.trim())
                        put(MediaStore.Audio.Media.ARTIST, draft.artist.trim())
                        put(MediaStore.Audio.Media.ALBUM, draft.album.trim())
                        if (durationMs > 0) put(MediaStore.Audio.Media.DURATION, durationMs)
                        put(MediaStore.Audio.Media.IS_PENDING, 0)
                    }
                    runCatching { context.contentResolver.update(existingUri, updateValues, null, null) }
                    return existingUri to displayRelativePath
                } else {
                    // Attempt removing stale entry if permitted so the new insert keeps the exact name
                    runCatching { context.contentResolver.delete(existingUri, null, null) }
                }
            }

            val values = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, desiredFileName)
                put(MediaStore.Audio.Media.MIME_TYPE, mimeType)
                put(MediaStore.Audio.Media.RELATIVE_PATH, relativeDirNoSlash)
                put(MediaStore.Audio.Media.IS_MUSIC, 1)
                put(MediaStore.Audio.Media.TITLE, draft.title.trim())
                put(MediaStore.Audio.Media.ARTIST, draft.artist.trim())
                put(MediaStore.Audio.Media.ALBUM, draft.album.trim())
                if (durationMs > 0) put(MediaStore.Audio.Media.DURATION, durationMs)
                put(MediaStore.Audio.Media.IS_PENDING, 1)
            }
            val uri = context.contentResolver.insert(collection, values)
                ?: throw IllegalStateException("No se pudo crear el archivo en Music/$subFolderPath.")
            context.contentResolver.openOutputStream(uri)?.use { out ->
                sourceFile.inputStream().use { it.copyTo(out) }
            } ?: throw IllegalStateException("No se pudo escribir en el archivo de destino.")

            val doneValues = ContentValues().apply {
                put(MediaStore.Audio.Media.IS_PENDING, 0)
            }
            context.contentResolver.update(uri, doneValues, null, null)
            return uri to displayRelativePath
        } else {
            @Suppress("DEPRECATION")
            val musicDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)
            val targetDir = File(musicDir, subFolderPath).apply { mkdirs() }
            val destFile = File(targetDir, desiredFileName)
            sourceFile.copyTo(destFile, overwrite = true)
            MediaScannerConnection.scanFile(
                context,
                arrayOf(destFile.absolutePath),
                arrayOf(mimeType),
                null
            )
            return Uri.fromFile(destFile) to "$subFolderPath/${destFile.name}"
        }
    }

    private fun findExistingMediaStoreEntry(
        collection: Uri,
        desiredFileName: String,
        relativeDirWithSlash: String,
        relativeDirNoSlash: String
    ): Uri? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        val selection = "${MediaStore.Audio.Media.DISPLAY_NAME} = ? AND (" +
            "${MediaStore.Audio.Media.RELATIVE_PATH} = ? OR ${MediaStore.Audio.Media.RELATIVE_PATH} = ?)"
        val args = arrayOf(desiredFileName, relativeDirWithSlash, relativeDirNoSlash)
        return try {
            context.contentResolver.query(
                collection,
                arrayOf(MediaStore.Audio.Media._ID),
                selection,
                args,
                null
            )?.use { c ->
                if (c.moveToFirst()) {
                    val id = c.getLong(c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID))
                    ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id)
                } else {
                    null
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        data class OrganizedDestination(
            val subFolderPath: String,
            val fileName: String
        )

        fun buildOrganizedDestination(
            draft: SongMetadataDraft,
            extension: String,
            organizeByArtistAlbum: Boolean,
            fallbackTitle: String? = null
        ): OrganizedDestination {
            val cleanExt = extension.lowercase().trimStart('.')
            val titlePart = sanitizeSegment(
                draft.title.ifBlank { fallbackTitle ?: "" },
                fallback = "Pista"
            )
            val trackNum = draft.trackNumber.trim().substringBefore('/').toIntOrNull()
            val trackPrefix = if (trackNum != null && trackNum > 0) {
                String.format(java.util.Locale.US, "%02d - ", trackNum)
            } else {
                ""
            }

            if (!organizeByArtistAlbum) {
                val artistPrefix = sanitizeSegment(draft.artist, fallback = "")
                    .takeIf { it.isNotBlank() && it != "Artista desconocido" }
                    ?.let { "$it - " } ?: ""
                return OrganizedDestination(
                    subFolderPath = "PodForge",
                    fileName = "$artistPrefix$titlePart.$cleanExt"
                )
            }

            val rawArtist = draft.albumArtist.trim().ifBlank { draft.artist.trim() }
            val artistFolder = sanitizeSegment(
                rawArtist.takeIf { it.isNotBlank() && it != "<unknown>" } ?: "Artista desconocido",
                fallback = "Artista desconocido"
            )
            val albumFolder = sanitizeSegment(
                draft.album.trim().takeIf { it.isNotBlank() && it != "<unknown>" } ?: "Álbum desconocido",
                fallback = "Álbum desconocido"
            )
            return OrganizedDestination(
                subFolderPath = "PodForge/$artistFolder/$albumFolder",
                fileName = "$trackPrefix$titlePart.$cleanExt"
            )
        }

        fun sanitizeSegment(raw: String, fallback: String): String {
            val cleaned = raw
                .replace(Regex("[\\\\/:*?\"<>|]"), "_")
                .replace(Regex("\\s+"), " ")
                .trim()
                .trim('.')
                .trim()
                .take(70)
            return cleaned.ifBlank { fallback }
        }

        fun enrichConvertedFlags(
            songs: List<SongItem>,
            persistedKeys: Set<String>
        ): List<SongItem> {
            val exportSignatures = songs
                .asSequence()
                .filter { it.isPodForgeExport }
                .mapNotNull { it.conversionSignature() }
                .toSet()

            return songs.map { song ->
                if (song.isPodForgeExport) {
                    song
                } else {
                    val uriMatch = song.contentUri.toString() in persistedKeys
                    val sig = song.conversionSignature()
                    val sigMatch = sig != null && (sig in persistedKeys || sig in exportSignatures)
                    if (uriMatch || sigMatch) {
                        song.copy(isConvertedSource = true)
                    } else {
                        song
                    }
                }
            }
        }
    }
}
