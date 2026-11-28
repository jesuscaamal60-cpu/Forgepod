package com.example.audio

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.example.model.CompatibilityStatus
import com.example.model.IPodModel
import com.example.model.SongItem

object AudioMetadataProber {

    data class ProbedSpecs(
        val title: String?,
        val artist: String?,
        val album: String?,
        val albumArtist: String?,
        val trackNumber: String?,
        val year: String?,
        val genre: String?,
        val durationMs: Long,
        val codecMime: String,
        val formatLabel: String,
        val sampleRateHz: Int,
        val bitrateKbps: Int,
        val channelCount: Int,
        val embeddedArt: ByteArray?,
        val artWidthPx: Int,
        val artHeightPx: Int
    )

    fun extractEmbeddedArtBytes(context: Context, uri: Uri): ByteArray? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            retriever.embeddedPicture
        } catch (_: Exception) {
            null
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
            }
        }
    }

    fun probeUri(context: Context, uri: Uri, fallbackMime: String, displayName: String): ProbedSpecs {
        var title: String? = null
        var artist: String? = null
        var album: String? = null
        var albumArtist: String? = null
        var trackNumber: String? = null
        var year: String? = null
        var genre: String? = null
        var durationMs = 0L
        var retrieverBitrateBps = 0
        var embeddedArt: ByteArray? = null

        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(context, uri)
            title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)?.trim()
            artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)?.trim()
            album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)?.trim()
            albumArtist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)?.trim()
            trackNumber = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER)?.trim()
            val rawYear = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_YEAR)
                ?.trim()?.takeIf { it.isNotBlank() }
                ?: retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE)
                    ?.trim()?.takeIf { it.isNotBlank() }
            year = rawYear?.let { Regex("\\d{4}").find(it)?.value } ?: rawYear?.take(4)
            genre = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE)
                ?.trim()?.takeIf { it.isNotBlank() }
            durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull() ?: 0L
            retrieverBitrateBps = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)
                ?.toIntOrNull() ?: 0
            embeddedArt = retriever.embeddedPicture
        } catch (_: Exception) {
        } finally {
            try {
                retriever.release()
            } catch (_: Exception) {
            }
        }

        var codecMime = fallbackMime
        var sampleRateHz = 0
        var channelCount = 2
        var extractorBitrateBps = 0

        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    codecMime = mime
                    if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                        sampleRateHz = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    }
                    if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                        channelCount = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    }
                    if (format.containsKey(MediaFormat.KEY_BIT_RATE)) {
                        extractorBitrateBps = format.getInteger(MediaFormat.KEY_BIT_RATE)
                    }
                    if (durationMs == 0L && format.containsKey(MediaFormat.KEY_DURATION)) {
                        durationMs = format.getLong(MediaFormat.KEY_DURATION) / 1000L
                    }
                    break
                }
            }
        } catch (_: Exception) {
        } finally {
            try {
                extractor.release()
            } catch (_: Exception) {
            }
        }

        val bitrateKbps = when {
            extractorBitrateBps > 0 -> extractorBitrateBps / 1000
            retrieverBitrateBps > 0 -> retrieverBitrateBps / 1000
            else -> 0
        }

        val artDims = ArtworkProcessor.inspectDimensions(embeddedArt)
        val resolvedMime = if (
            displayName.endsWith(".m4a", ignoreCase = true) &&
            !codecMime.contains("alac", ignoreCase = true) &&
            !codecMime.contains("mp4a", ignoreCase = true) &&
            !codecMime.contains("aac", ignoreCase = true) &&
            containsAlacBoxSignature(context, uri)
        ) {
            "audio/alac"
        } else {
            codecMime
        }
        val formatLabel = resolveFormatLabel(resolvedMime, fallbackMime, displayName)

        return ProbedSpecs(
            title = title,
            artist = artist,
            album = album,
            albumArtist = albumArtist,
            trackNumber = trackNumber,
            year = year,
            genre = genre,
            durationMs = durationMs,
            codecMime = resolvedMime,
            formatLabel = formatLabel,
            sampleRateHz = sampleRateHz,
            bitrateKbps = bitrateKbps,
            channelCount = channelCount,
            embeddedArt = embeddedArt,
            artWidthPx = artDims?.width ?: 0,
            artHeightPx = artDims?.height ?: 0
        )
    }

    fun resolveFormatLabel(codecMime: String, containerMime: String, fileName: String): String {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        val combined = "$codecMime $containerMime $ext".lowercase()
        return when {
            "alac" in combined -> "ALAC"
            "flac" in combined -> "FLAC"
            "opus" in combined -> "OPUS"
            "vorbis" in combined || "ogg" in combined -> "OGG"
            "aiff" in combined || ext == "aif" || ext == "aiff" -> "AIFF"
            "wav" in combined || "raw" in combined || ext == "wav" -> "WAV"
            "mpeg" in combined || ext == "mp3" -> "MP3"
            "mp4a" in combined || "aac" in combined || ext == "m4a" || ext == "aac" -> "M4A"
            "wma" in combined || ext == "wma" -> "WMA"
            "webm" in combined || ext == "webm" -> "WEBM"
            else -> ext.uppercase().ifBlank { "AUDIO" }
        }
    }

    fun evaluateCompatibility(
        song: SongItem,
        model: IPodModel
    ): Pair<CompatibilityStatus, List<String>> {
        val reasons = mutableListOf<String>()
        val ext = song.displayName.substringAfterLast('.', "").lowercase()
        val fmt = song.formatLabel.uppercase()
        val mime = song.mimeType.lowercase()

        val isNativeFormat = fmt in setOf("MP3", "M4A", "ALAC", "WAV", "AIFF") ||
            mime in setOf(
                "audio/mpeg",
                "audio/mp4",
                "audio/x-m4a",
                "audio/mp4a-latm",
                "audio/wav",
                "audio/x-wav",
                "audio/aiff",
                "audio/x-aiff"
            ) || ext in setOf("mp3", "m4a", "wav", "aiff", "aif")

        var needsConversion = false
        var needsOptimization = false

        if (!isNativeFormat) {
            needsConversion = true
            reasons += "Formato $fmt no soportado por iPod (requiere M4A/MP3/AIFF/WAV)"
        }

        if (song.sampleRateHz > model.maxSampleRateHz) {
            needsConversion = true
            reasons += "Frecuencia ${song.sampleRateHz / 1000.0} kHz excede el límite de ${model.maxSampleRateHz / 1000} kHz del iPod"
        }

        if (song.channelCount > 2) {
            needsConversion = true
            reasons += "Audio multicanal (${song.channelCount} ch): convertir a estéreo para iPod"
        }

        if (!song.hasEmbeddedArt && model != IPodModel.SHUFFLE) {
            needsOptimization = true
            reasons += "Sin carátula incrustada dentro del archivo"
        } else if (song.artWidthPx > 1400 || song.artHeightPx > 1400) {
            needsOptimization = true
            reasons += "Carátula muy grande (${song.artWidthPx}×${song.artHeightPx}): conviene optimizarla"
        }

        if (song.hasMissingTitle) {
            needsOptimization = true
            reasons += "Falta título en etiquetas"
        }

        if (song.artist.isBlank() || song.artist == "Artista desconocido" ||
            song.album.isBlank() || song.album == "Álbum desconocido"
        ) {
            needsOptimization = true
            reasons += "Metadatos incompletos (artista o álbum faltante)"
        }

        if (isNativeFormat && fmt in setOf("MP3", "M4A") && song.bitrateKbps in 1..191) {
            needsOptimization = true
            reasons += "Bitrate bajo (${song.bitrateKbps} kbps)"
        }

        val status = when {
            needsConversion -> CompatibilityStatus.NEEDS_CONVERSION
            needsOptimization -> CompatibilityStatus.NEEDS_OPTIMIZATION
            else -> CompatibilityStatus.COMPATIBLE
        }

        return status to reasons
    }

    private fun containsAlacBoxSignature(context: Context, uri: Uri): Boolean {
        return try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                val header = ByteArray(32 * 1024)
                val read = input.read(header)
                if (read <= 8) return false
                val marker = byteArrayOf('a'.code.toByte(), 'l'.code.toByte(), 'a'.code.toByte(), 'c'.code.toByte())
                for (i in 0..(read - 4)) {
                    if (header[i] == marker[0] &&
                        header[i + 1] == marker[1] &&
                        header[i + 2] == marker[2] &&
                        header[i + 3] == marker[3]
                    ) {
                        return true
                    }
                }
                false
            } ?: false
        } catch (_: Exception) {
            false
        }
    }
}
