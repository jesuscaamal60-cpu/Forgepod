package com.example.model

import android.net.Uri

enum class CompatibilityStatus {
    COMPATIBLE,
    NEEDS_OPTIMIZATION,
    NEEDS_CONVERSION
}

enum class IPodModel(
    val displayName: String,
    val subtitle: String,
    val maxSampleRateHz: Int,
    val recommendedBitrateBps: Int,
    val supportsAlacAndAiff: Boolean
) {
    CLASSIC_5G_7G(
        displayName = "iPod Classic / Video (5G–7G)",
        subtitle = "AAC/ALAC (.m4a) · MP3 · AIFF · WAV · 44.1/48 kHz",
        maxSampleRateHz = 48_000,
        recommendedBitrateBps = 320_000,
        supportsAlacAndAiff = true
    ),
    NANO(
        displayName = "iPod Nano (1G–7G)",
        subtitle = "AAC/M4A 256–320 kbps · MP3 · WAV · AIFF · Carátula JPEG",
        maxSampleRateHz = 48_000,
        recommendedBitrateBps = 320_000,
        supportsAlacAndAiff = true
    ),
    SHUFFLE(
        displayName = "iPod Shuffle (1G–4G)",
        subtitle = "AAC/M4A · MP3 · WAV · AIFF (sin pantalla de carátulas)",
        maxSampleRateHz = 48_000,
        recommendedBitrateBps = 256_000,
        supportsAlacAndAiff = true
    ),
    TOUCH(
        displayName = "iPod Touch",
        subtitle = "AAC/M4A 320 kbps · MP3 · AIFF · WAV · Carátula HD",
        maxSampleRateHz = 48_000,
        recommendedBitrateBps = 320_000,
        supportsAlacAndAiff = true
    )
}

enum class OutputAudioFormat(
    val displayName: String,
    val shortLabel: String,
    val extension: String,
    val mimeType: String,
    val bitrateBps: Int,
    val description: String
) {
    AAC_320(
        displayName = "AAC (.m4a) · 320 kbps",
        shortLabel = "M4A 320k",
        extension = "m4a",
        mimeType = "audio/mp4",
        bitrateBps = 320_000,
        description = "Máxima calidad comprimida compatible con todo iPod y etiquetas MP4/carátula."
    ),
    AAC_256(
        displayName = "AAC (.m4a) · 256 kbps (iTunes Plus)",
        shortLabel = "M4A 256k",
        extension = "m4a",
        mimeType = "audio/mp4",
        bitrateBps = 256_000,
        description = "Estándar iTunes Plus: audio transparente y menor tamaño para más canciones."
    ),
    ALAC_LOSSLESS(
        displayName = "ALAC (.m4a) · Sin pérdida (Apple Lossless)",
        shortLabel = "M4A ALAC",
        extension = "m4a",
        mimeType = "audio/mp4",
        bitrateBps = 1_411_200,
        description = "Apple Lossless sin pérdida en .m4a compatible con iPod Classic/Nano/Touch, etiquetas MP4 y carátula."
    ),
    AIFF_LOSSLESS(
        displayName = "AIFF (.aiff) · Sin pérdida",
        shortLabel = "AIFF PCM",
        extension = "aiff",
        mimeType = "audio/aiff",
        bitrateBps = 1_411_200,
        description = "PCM sin compresión nativo de Apple con etiquetas ID3v2.3 y carátula incrustada."
    ),
    WAV_LOSSLESS(
        displayName = "WAV (.wav) · Sin pérdida",
        shortLabel = "WAV PCM",
        extension = "wav",
        mimeType = "audio/wav",
        bitrateBps = 1_411_200,
        description = "Audio PCM sin pérdida universal con etiquetas ID3 y RIFF INFO."
    )
}

enum class ArtworkResolution(val pixels: Int, val label: String) {
    PX_600(600, "600 × 600 px (Clásico ligero)"),
    PX_800(800, "800 × 800 px (Equilibrado iPod)"),
    PX_1000(1000, "1000 × 1000 px (Máxima nitidez)")
}

data class IPodPreferences(
    val iPodModel: IPodModel = IPodModel.CLASSIC_5G_7G,
    val defaultOutputFormat: OutputAudioFormat = OutputAudioFormat.AAC_320,
    val targetSampleRateHz: Int = 44_100,
    val artworkResolution: ArtworkResolution = ArtworkResolution.PX_800,
    val organizeByArtistAlbum: Boolean = true,
    val hideConvertedFiles: Boolean = true,
    val fastConversionMode: Boolean = true,
    val darkTheme: Boolean = true
)

enum class LibraryViewMode(val label: String) {
    SONGS("Canciones"),
    COMPATIBLE("Compatibles iPod"),
    NEEDS_ACTION("Pendientes"),
    UNCONVERTED("No convertidos"),
    MISSING_INFO("Info faltante"),
    ARTISTS("Artistas"),
    ALBUMS("Álbumes")
}

enum class LibrarySortOption(val label: String) {
    ARTIST("Artista"),
    TITLE("Título"),
    ALBUM("Álbum"),
    COMPATIBILITY("Compatibilidad"),
    BITRATE("Bitrate")
}

data class SongItem(
    val id: Long,
    val contentUri: Uri,
    val displayName: String,
    val title: String,
    val artist: String,
    val album: String,
    val albumArtist: String = "",
    val trackNumber: String = "",
    val year: String = "",
    val genre: String = "",
    val durationMs: Long = 0L,
    val sizeBytes: Long = 0L,
    val mimeType: String = "",
    val formatLabel: String = "AUDIO",
    val sampleRateHz: Int = 0,
    val bitrateKbps: Int = 0,
    val channelCount: Int = 2,
    val albumArtUri: Uri? = null,
    val hasEmbeddedArt: Boolean = false,
    val artWidthPx: Int = 0,
    val artHeightPx: Int = 0,
    val isSafImported: Boolean = false,
    val isPodForgeExport: Boolean = false,
    val isConvertedSource: Boolean = false,
    val hasMissingTitle: Boolean = false,
    val compatibilityStatus: CompatibilityStatus = CompatibilityStatus.COMPATIBLE,
    val compatibilityReasons: List<String> = emptyList()
) {
    val needsConversion: Boolean
        get() = compatibilityStatus == CompatibilityStatus.NEEDS_CONVERSION

    val needsAnyAttention: Boolean
        get() = compatibilityStatus != CompatibilityStatus.COMPATIBLE

    val isConvertedOrExport: Boolean
        get() = isPodForgeExport || isConvertedSource

    val isIPodCompatibleAudio: Boolean
        get() = compatibilityStatus != CompatibilityStatus.NEEDS_CONVERSION

    val isM4aFile: Boolean
        get() = formatLabel.equals("M4A", ignoreCase = true) ||
            displayName.substringAfterLast('.', "").equals("m4a", ignoreCase = true)

    val shouldHideWhenHidingConverted: Boolean
        get() = isConvertedSource && !isPodForgeExport

    val hasMissingArtist: Boolean
        get() = artist.isBlank() ||
            artist.equals("Artista desconocido", ignoreCase = true) ||
            artist.equals("<unknown>", ignoreCase = true) ||
            artist.equals("unknown", ignoreCase = true) ||
            artist.equals("unknown artist", ignoreCase = true)

    val hasMissingAlbum: Boolean
        get() = album.isBlank() ||
            album.equals("Álbum desconocido", ignoreCase = true) ||
            album.equals("<unknown>", ignoreCase = true) ||
            album.equals("unknown", ignoreCase = true) ||
            album.equals("unknown album", ignoreCase = true)

    val missingInfoLabels: List<String>
        get() = buildList {
            if (hasMissingTitle) add("título")
            if (hasMissingArtist) add("artista")
            if (hasMissingAlbum) add("álbum")
            if (!hasEmbeddedArt) add("carátula")
        }

    val hasMissingInfo: Boolean
        get() = hasMissingTitle || hasMissingArtist || hasMissingAlbum || !hasEmbeddedArt

    val isUnconvertedPending: Boolean
        get() = !isConvertedOrExport && needsConversion

    val isPendingOrMissingInfo: Boolean
        get() = if (isConvertedOrExport) {
            hasMissingInfo
        } else {
            needsConversion || hasMissingInfo || needsAnyAttention
        }

    fun conversionSignature(): String? {
        val cleanTitle = title.trim().lowercase()
        val cleanArtist = artist.trim().lowercase()
        if (cleanTitle.isBlank() || cleanArtist.isBlank() || cleanArtist == "artista desconocido") {
            return null
        }
        return "$cleanTitle||$cleanArtist"
    }

    val artworkCacheKey: String
        get() = "${contentUri}_${sizeBytes}_${artWidthPx}_${artHeightPx}"
}

data class ArtistGroup(
    val name: String,
    val songCount: Int,
    val albumCount: Int,
    val artworkUri: Uri?,
    val artworkCacheKey: String = "",
    val incompatibleCount: Int
)

data class AlbumGroup(
    val name: String,
    val artist: String,
    val songCount: Int,
    val artworkUri: Uri?,
    val artworkCacheKey: String = "",
    val year: String = "",
    val genre: String = "",
    val songIds: List<Long>,
    val incompatibleCount: Int
)

enum class JobStatus {
    QUEUED,
    RUNNING,
    COMPLETED,
    FAILED
}

data class ConversionJob(
    val id: String,
    val sourceSongId: Long,
    val title: String,
    val artist: String,
    val album: String,
    val sourceFormatLabel: String,
    val targetFormat: OutputAudioFormat,
    val targetSampleRateHz: Int,
    val progress: Float = 0f,
    val stageLabel: String = "En cola",
    val startedAtMs: Long = 0L,
    val completedAtMs: Long = 0L,
    val elapsedMs: Long = 0L,
    val estimatedRemainingMs: Long? = null,
    val status: JobStatus = JobStatus.QUEUED,
    val outputUri: Uri? = null,
    val outputFileName: String? = null,
    val errorMessage: String? = null
)

data class FolderScanSummary(
    val folderName: String,
    val songs: List<SongItem>
) {
    val totalCount: Int get() = songs.size
    val incompatibleCount: Int get() = songs.count { it.needsConversion }
}

data class BatchConversionStats(
    val isActive: Boolean = false,
    val activeTitle: String = "",
    val activeStage: String = "",
    val completedCount: Int = 0,
    val totalCount: Int = 0,
    val overallProgress: Float = 0f,
    val totalElapsedMs: Long = 0L,
    val estimatedRemainingMs: Long? = null
)

data class SongMetadataDraft(
    val title: String,
    val artist: String,
    val album: String,
    val albumArtist: String,
    val trackNumber: String,
    val year: String,
    val genre: String,
    val coverArtJpeg: ByteArray?,
    val coverArtModified: Boolean = false,
    val coverArtRemoved: Boolean = false
)
