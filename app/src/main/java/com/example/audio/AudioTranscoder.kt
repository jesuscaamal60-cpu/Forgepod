package com.example.audio

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import com.example.model.OutputAudioFormat
import com.example.model.SongMetadataDraft
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets
import kotlin.coroutines.coroutineContext

/**
 * High-speed pure-Android SDK audio transcoder using concurrent streaming decode->encode
 * pipelines (zero intermediate raw PCM disk files), bulk PCM fast-paths, and throttled progress.
 */
object AudioTranscoder {

    suspend fun transcodeToTempFile(
        context: Context,
        sourceUri: Uri,
        outputFormat: OutputAudioFormat,
        targetSampleRateHz: Int,
        metadata: SongMetadataDraft,
        allowFastPassthrough: Boolean = true,
        onProgress: (Float, String) -> Unit
    ): File = withContext(Dispatchers.IO) {
        val cacheDir = File(context.cacheDir, "transcode_tmp").apply { mkdirs() }
        val outFile = File.createTempFile("ipod_", ".${outputFormat.extension}", cacheDir)

        try {
            onProgress(0.03f, "Analizando pista de audio…")

            // Fast-path: if source is already AAC M4A or ALAC M4A at compatible sample rate,
            // skip full decode/re-encode and copy + re-tag directly in < 0.3s.
            if (allowFastPassthrough &&
                (outputFormat == OutputAudioFormat.AAC_320 || outputFormat == OutputAudioFormat.AAC_256) &&
                tryFastCopyCompatibleM4a(context, sourceUri, targetSampleRateHz, outputFormat.bitrateBps, outFile)
            ) {
                onProgress(0.85f, "Incrustando carátula y etiquetas MP4…")
                Mp4AtomTagger.writeTagsToM4a(outFile, metadata)
                onProgress(0.99f, "Guardando en Music/PodForge…")
                return@withContext outFile
            }
            if (allowFastPassthrough &&
                outputFormat == OutputAudioFormat.ALAC_LOSSLESS &&
                tryFastCopyCompatibleAlacM4a(context, sourceUri, targetSampleRateHz, outFile)
            ) {
                onProgress(0.85f, "Incrustando carátula y etiquetas MP4…")
                Mp4AtomTagger.writeTagsToM4a(outFile, metadata)
                onProgress(0.99f, "Guardando en Music/PodForge…")
                return@withContext outFile
            }

            when (outputFormat) {
                OutputAudioFormat.AAC_320, OutputAudioFormat.AAC_256 -> {
                    transcodeStreamingToM4a(
                        context = context,
                        sourceUri = sourceUri,
                        targetSampleRateHz = targetSampleRateHz,
                        bitrateBps = outputFormat.bitrateBps,
                        outM4aFile = outFile,
                        onProgress = { p ->
                            onProgress(0.05f + p * 0.87f, "Convirtiendo a ${outputFormat.shortLabel}…")
                        }
                    )
                    onProgress(0.94f, "Incrustando carátula y etiquetas MP4…")
                    Mp4AtomTagger.writeTagsToM4a(outFile, metadata)
                }
                OutputAudioFormat.ALAC_LOSSLESS -> {
                    streamDecodedPcmToAlacM4a(
                        context = context,
                        sourceUri = sourceUri,
                        targetSampleRateHz = targetSampleRateHz,
                        cacheDir = cacheDir,
                        outM4aFile = outFile,
                        onProgress = { p ->
                            onProgress(0.05f + p * 0.87f, "Generando M4A (ALAC) sin pérdida…")
                        }
                    )
                    onProgress(0.94f, "Incrustando carátula y etiquetas MP4…")
                    Mp4AtomTagger.writeTagsToM4a(outFile, metadata)
                }
                OutputAudioFormat.AIFF_LOSSLESS -> {
                    streamDecodedPcmToAiff(
                        context = context,
                        sourceUri = sourceUri,
                        targetSampleRateHz = targetSampleRateHz,
                        outAiffFile = outFile,
                        onProgress = { p ->
                            onProgress(0.05f + p * 0.87f, "Generando AIFF sin pérdida…")
                        }
                    )
                    onProgress(0.94f, "Incrustando carátula y etiquetas ID3v2.3…")
                    Id3v23TagCodec.writeId3ChunkToRiffOrAiff(outFile, metadata, isAiff = true)
                }
                OutputAudioFormat.WAV_LOSSLESS -> {
                    streamDecodedPcmToWav(
                        context = context,
                        sourceUri = sourceUri,
                        targetSampleRateHz = targetSampleRateHz,
                        outWavFile = outFile,
                        onProgress = { p ->
                            onProgress(0.05f + p * 0.87f, "Generando WAV sin pérdida…")
                        }
                    )
                    onProgress(0.94f, "Incrustando carátula y etiquetas ID3v2.3…")
                    Id3v23TagCodec.writeId3ChunkToRiffOrAiff(outFile, metadata, isAiff = false)
                }
            }

            onProgress(0.99f, "Guardando en Music/PodForge…")
            outFile
        } catch (t: Throwable) {
            outFile.delete()
            throw t
        }
    }

    private fun tryFastCopyCompatibleM4a(
        context: Context,
        sourceUri: Uri,
        targetSampleRateHz: Int,
        targetBitrateBps: Int,
        outFile: File
    ): Boolean {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(context, sourceUri, null)
            if (extractor.trackCount != 1) return false
            val fmt = extractor.getTrackFormat(0)
            val mime = fmt.getString(MediaFormat.KEY_MIME)?.lowercase() ?: return false
            if (mime != MediaFormat.MIMETYPE_AUDIO_AAC) return false

            val sampleRate = if (fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else {
                0
            }
            val channels = if (fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else {
                2
            }
            val bitrate = if (fmt.containsKey(MediaFormat.KEY_BIT_RATE)) {
                fmt.getInteger(MediaFormat.KEY_BIT_RATE)
            } else {
                0
            }

            val nameHint = context.contentResolver.getType(sourceUri)?.lowercase() ?: ""
            val isM4aContainer = nameHint.contains("mp4") || nameHint.contains("m4a") ||
                sourceUri.toString().lowercase().contains(".m4a")
            if (!isM4aContainer) return false
            if (sampleRate != targetSampleRateHz || channels > 2) return false
            if (bitrate in 1 until (targetBitrateBps - 16_000)) return false

            context.contentResolver.openInputStream(sourceUri)?.use { input ->
                FileOutputStream(outFile).use { output ->
                    input.copyTo(output, 64 * 1024)
                }
            } ?: return false
            outFile.length() > 0L
        } catch (_: Exception) {
            false
        } finally {
            try {
                extractor.release()
            } catch (_: Exception) {
            }
        }
    }

    private fun tryFastCopyCompatibleAlacM4a(
        context: Context,
        sourceUri: Uri,
        targetSampleRateHz: Int,
        outFile: File
    ): Boolean {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(context, sourceUri, null)
            if (extractor.trackCount != 1) return false
            val fmt = extractor.getTrackFormat(0)
            val mime = fmt.getString(MediaFormat.KEY_MIME)?.lowercase() ?: return false
            if (!mime.contains("alac")) return false

            val sampleRate = if (fmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else {
                0
            }
            val channels = if (fmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else {
                2
            }
            if (sampleRate != targetSampleRateHz || channels > 2) return false

            context.contentResolver.openInputStream(sourceUri)?.use { input ->
                FileOutputStream(outFile).use { output ->
                    input.copyTo(output, 64 * 1024)
                }
            } ?: return false
            outFile.length() > 0L
        } catch (_: Exception) {
            false
        } finally {
            try {
                extractor.release()
            } catch (_: Exception) {
            }
        }
    }

    private class ProgressThrottler(private val onProgress: (Float) -> Unit) {
        private var lastProgress = -1f
        private var lastEmitMs = 0L

        fun emit(progress: Float) {
            val clamped = progress.coerceIn(0f, 1f)
            val now = SystemClock.elapsedRealtime()
            if (lastProgress < 0f ||
                clamped >= 0.999f ||
                (clamped - lastProgress >= 0.015f && now - lastEmitMs >= 100L)
            ) {
                lastProgress = clamped
                lastEmitMs = now
                onProgress(clamped)
            }
        }
    }

    /**
     * Concurrent streaming decode -> resample -> encode pipeline:
     * Decoder and AAC encoder run simultaneously over an in-memory bounded channel,
     * eliminating ~45 MB of temporary PCM disk writes and reads per song.
     */
    private suspend fun transcodeStreamingToM4a(
        context: Context,
        sourceUri: Uri,
        targetSampleRateHz: Int,
        bitrateBps: Int,
        outM4aFile: File,
        onProgress: (Float) -> Unit
    ) = coroutineScope {
        val throttler = ProgressThrottler(onProgress)
        val pcmChannel = Channel<ByteArray>(capacity = 24)

        val decodeJob = async(Dispatchers.IO) {
            try {
                streamDecodePcm(
                    context = context,
                    sourceUri = sourceUri,
                    targetSampleRateHz = targetSampleRateHz,
                    onChunk = { chunk, progress ->
                        pcmChannel.send(chunk)
                        throttler.emit(progress * 0.92f)
                    }
                )
            } finally {
                pcmChannel.close()
            }
        }

        val encodeJob = async(Dispatchers.IO) {
            encodeChannelToM4a(
                pcmChannel = pcmChannel,
                sampleRateHz = targetSampleRateHz,
                bitrateBps = bitrateBps,
                outM4aFile = outM4aFile
            )
        }

        decodeJob.await()
        encodeJob.await()
        throttler.emit(1f)
    }

    private suspend fun streamDecodePcm(
        context: Context,
        sourceUri: Uri,
        targetSampleRateHz: Int,
        onChunk: suspend (ByteArray, Float) -> Unit
    ) {
        val extractor = MediaExtractor()
        var decoder: MediaCodec? = null
        try {
            extractor.setDataSource(context, sourceUri, null)
            var audioTrackIndex = -1
            var inputFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    inputFormat = fmt
                    break
                }
            }
            if (audioTrackIndex < 0 || inputFormat == null) {
                throw IllegalStateException("No se encontró pista de audio válida en el archivo.")
            }

            extractor.selectTrack(audioTrackIndex)
            val mime = inputFormat.getString(MediaFormat.KEY_MIME)
                ?: throw IllegalStateException("MIME de audio desconocido.")
            val durationUs = if (inputFormat.containsKey(MediaFormat.KEY_DURATION)) {
                inputFormat.getLong(MediaFormat.KEY_DURATION).coerceAtLeast(1L)
            } else {
                1L
            }

            var srcSampleRate = if (inputFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else {
                targetSampleRateHz
            }
            var srcChannels = if (inputFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else {
                2
            }
            var pcmEncoding = AudioFormat.ENCODING_PCM_16BIT
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
                inputFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)
            ) {
                pcmEncoding = inputFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
            }

            decoder = MediaCodec.createDecoderByType(mime)
            decoder.configure(inputFormat, null, null, 0)
            decoder.start()

            val bufferInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var latestProgress = 0f
            val resampler = StereoLinearResampler()

            while (!outputDone) {
                coroutineContext.ensureActive()
                var madeProgress = false

                // Feed up to 2 input buffers per cycle while available
                var feeds = 0
                while (!inputDone && feeds < 2) {
                    val inIdx = decoder.dequeueInputBuffer(0)
                    if (inIdx < 0) break
                    madeProgress = true
                    feeds++
                    val inBuf = decoder.getInputBuffer(inIdx)!!
                    val sampleSize = extractor.readSampleData(inBuf, 0)
                    if (sampleSize < 0) {
                        decoder.queueInputBuffer(
                            inIdx,
                            0,
                            0,
                            0L,
                            MediaCodec.BUFFER_FLAG_END_OF_STREAM
                        )
                        inputDone = true
                    } else {
                        val pts = extractor.sampleTime
                        decoder.queueInputBuffer(inIdx, 0, sampleSize, pts, 0)
                        extractor.advance()
                        if (durationUs > 1L) {
                            latestProgress = (pts.toFloat() / durationUs).coerceIn(0f, 1f)
                        }
                    }
                }

                // Drain all immediately available decoded output buffers
                var waitUs = if (madeProgress) 0L else 1_500L
                while (!outputDone) {
                    val outIdx = decoder.dequeueOutputBuffer(bufferInfo, waitUs)
                    waitUs = 0L
                    when {
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val outFmt = decoder.outputFormat
                            if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                                srcSampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            }
                            if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                                srcChannels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            }
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
                                outFmt.containsKey(MediaFormat.KEY_PCM_ENCODING)
                            ) {
                                pcmEncoding = outFmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
                            }
                        }
                        outIdx >= 0 -> {
                            val outBuf = decoder.getOutputBuffer(outIdx)
                            if (outBuf != null && bufferInfo.size > 0) {
                                outBuf.position(bufferInfo.offset)
                                outBuf.limit(bufferInfo.offset + bufferInfo.size)
                                val chunkBytes = if (
                                    pcmEncoding == AudioFormat.ENCODING_PCM_16BIT &&
                                    srcChannels == 2 &&
                                    srcSampleRate == targetSampleRateHz
                                ) {
                                    // Fast-path: bulk copy raw stereo 16-bit PCM directly
                                    ByteArray(bufferInfo.size).also { outBuf.get(it) }
                                } else {
                                    val stereoChunk = convertToStereo16Bit(
                                        buf = outBuf,
                                        channels = srcChannels,
                                        pcmEncoding = pcmEncoding
                                    )
                                    resampler.process(
                                        stereoSamples = stereoChunk,
                                        srcRate = srcSampleRate,
                                        dstRate = targetSampleRateHz
                                    )
                                }
                                if (chunkBytes.isNotEmpty()) {
                                    onChunk(chunkBytes, latestProgress)
                                }
                            }
                            decoder.releaseOutputBuffer(outIdx, false)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                outputDone = true
                            }
                        }
                        else -> break
                    }
                }
            }
        } finally {
            try {
                decoder?.stop()
            } catch (_: Exception) {
            }
            try {
                decoder?.release()
            } catch (_: Exception) {
            }
            try {
                extractor.release()
            } catch (_: Exception) {
            }
        }
    }

    private suspend fun encodeChannelToM4a(
        pcmChannel: Channel<ByteArray>,
        sampleRateHz: Int,
        bitrateBps: Int,
        outM4aFile: File
    ) {
        val aacMime = MediaFormat.MIMETYPE_AUDIO_AAC
        val format = MediaFormat.createAudioFormat(aacMime, sampleRateHz, 2).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrateBps)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 64 * 1024)
        }

        val encoder = MediaCodec.createEncoderByType(aacMime)
        var muxer: MediaMuxer? = null
        try {
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()

            muxer = MediaMuxer(outM4aFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var muxerTrackIndex = -1
            var muxerStarted = false

            val bufferInfo = MediaCodec.BufferInfo()
            var pendingChunk: ByteArray? = null
            var pendingOffset = 0
            var bytesFedTotal = 0L
            var inputDone = false
            var outputDone = false

            while (!outputDone) {
                coroutineContext.ensureActive()
                var madeProgress = false

                // Feed encoder input buffers until none are immediately ready or EOS reached
                while (!inputDone) {
                    if (pendingChunk == null || pendingOffset >= pendingChunk.size) {
                        val next = pcmChannel.receiveCatching().getOrNull()
                        if (next == null) {
                            val inIdx = encoder.dequeueInputBuffer(1_500)
                            if (inIdx >= 0) {
                                val ptsUs = (bytesFedTotal * 1_000_000L) / (sampleRateHz * 4L)
                                encoder.queueInputBuffer(
                                    inIdx,
                                    0,
                                    0,
                                    ptsUs,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                )
                                inputDone = true
                                madeProgress = true
                            }
                            break
                        } else {
                            pendingChunk = next
                            pendingOffset = 0
                        }
                    }

                    val inIdx = encoder.dequeueInputBuffer(0)
                    if (inIdx < 0) break
                    madeProgress = true
                    val inBuf = encoder.getInputBuffer(inIdx)!!
                    inBuf.clear()
                    val chunk = pendingChunk!!
                    val toWrite = minOf(chunk.size - pendingOffset, inBuf.remaining())
                    val ptsUs = (bytesFedTotal * 1_000_000L) / (sampleRateHz * 4L)
                    inBuf.put(chunk, pendingOffset, toWrite)
                    encoder.queueInputBuffer(inIdx, 0, toWrite, ptsUs, 0)
                    pendingOffset += toWrite
                    bytesFedTotal += toWrite
                }

                // Drain all available AAC frames from encoder into MediaMuxer
                var waitUs = if (madeProgress) 0L else 1_500L
                while (!outputDone) {
                    val outIdx = encoder.dequeueOutputBuffer(bufferInfo, waitUs)
                    waitUs = 0L
                    when {
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            muxerTrackIndex = muxer.addTrack(encoder.outputFormat)
                            muxer.start()
                            muxerStarted = true
                        }
                        outIdx >= 0 -> {
                            val outBuf = encoder.getOutputBuffer(outIdx)
                            if (outBuf != null && bufferInfo.size > 0 &&
                                (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 &&
                                muxerStarted
                            ) {
                                outBuf.position(bufferInfo.offset)
                                outBuf.limit(bufferInfo.offset + bufferInfo.size)
                                muxer.writeSampleData(muxerTrackIndex, outBuf, bufferInfo)
                            }
                            encoder.releaseOutputBuffer(outIdx, false)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                outputDone = true
                            }
                        }
                        else -> break
                    }
                }
            }

            if (!muxerStarted || bytesFedTotal == 0L) {
                throw IllegalStateException("No se pudo decodificar audio válido de este archivo.")
            }
            muxer.stop()
        } finally {
            try {
                encoder.stop()
            } catch (_: Exception) {
            }
            try {
                encoder.release()
            } catch (_: Exception) {
            }
            try {
                muxer?.release()
            } catch (_: Exception) {
            }
        }
    }

    private suspend fun streamDecodedPcmToAlacM4a(
        context: Context,
        sourceUri: Uri,
        targetSampleRateHz: Int,
        cacheDir: File,
        outM4aFile: File,
        onProgress: (Float) -> Unit
    ) {
        val throttler = ProgressThrottler(onProgress)
        val writer = AlacMp4Writer(sampleRateHz = targetSampleRateHz, tempDir = cacheDir)
        try {
            streamDecodePcm(
                context = context,
                sourceUri = sourceUri,
                targetSampleRateHz = targetSampleRateHz,
                onChunk = { chunk, progress ->
                    writer.writePcmChunk(chunk)
                    throttler.emit(progress * 0.94f)
                }
            )
            writer.finish(outM4aFile)
            throttler.emit(1f)
        } catch (t: Throwable) {
            writer.abort()
            throw t
        }
    }

    private suspend fun streamDecodedPcmToWav(
        context: Context,
        sourceUri: Uri,
        targetSampleRateHz: Int,
        outWavFile: File,
        onProgress: (Float) -> Unit
    ) {
        val throttler = ProgressThrottler(onProgress)
        var dataSize = 0L
        BufferedOutputStream(FileOutputStream(outWavFile), 128 * 1024).use { out ->
            out.write(ByteArray(44)) // placeholder header
            streamDecodePcm(
                context = context,
                sourceUri = sourceUri,
                targetSampleRateHz = targetSampleRateHz,
                onChunk = { chunk, progress ->
                    out.write(chunk)
                    dataSize += chunk.size
                    throttler.emit(progress)
                }
            )
        }
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(StandardCharsets.ISO_8859_1))
            putInt((36L + dataSize).toInt())
            put("WAVE".toByteArray(StandardCharsets.ISO_8859_1))
            put("fmt ".toByteArray(StandardCharsets.ISO_8859_1))
            putInt(16)
            putShort(1)
            putShort(2)
            putInt(targetSampleRateHz)
            putInt(targetSampleRateHz * 4)
            putShort(4)
            putShort(16)
            put("data".toByteArray(StandardCharsets.ISO_8859_1))
            putInt(dataSize.toInt())
        }.array()
        RandomAccessFile(outWavFile, "rw").use { raf ->
            raf.seek(0L)
            raf.write(header)
        }
        throttler.emit(1f)
    }

    private suspend fun streamDecodedPcmToAiff(
        context: Context,
        sourceUri: Uri,
        targetSampleRateHz: Int,
        outAiffFile: File,
        onProgress: (Float) -> Unit
    ) {
        val throttler = ProgressThrottler(onProgress)
        var pcmDataSize = 0L
        BufferedOutputStream(FileOutputStream(outAiffFile), 128 * 1024).use { out ->
            out.write(ByteArray(54)) // placeholder header
            streamDecodePcm(
                context = context,
                sourceUri = sourceUri,
                targetSampleRateHz = targetSampleRateHz,
                onChunk = { chunk, progress ->
                    // Swap LE 16-bit PCM to BE 16-bit PCM in-place
                    var i = 0
                    while (i + 1 < chunk.size) {
                        val b0 = chunk[i]
                        chunk[i] = chunk[i + 1]
                        chunk[i + 1] = b0
                        i += 2
                    }
                    out.write(chunk)
                    pcmDataSize += chunk.size
                    throttler.emit(progress)
                }
            )
        }
        val numSampleFrames = (pcmDataSize / 4L).toInt()
        val ssndChunkSize = 8 + pcmDataSize.toInt()
        val formPayloadSize = 4 + (8 + 18) + (8 + ssndChunkSize)
        val header = ByteBuffer.allocate(54).order(ByteOrder.BIG_ENDIAN).apply {
            put("FORM".toByteArray(StandardCharsets.ISO_8859_1))
            putInt(formPayloadSize)
            put("AIFF".toByteArray(StandardCharsets.ISO_8859_1))
            put("COMM".toByteArray(StandardCharsets.ISO_8859_1))
            putInt(18)
            putShort(2)
            putInt(numSampleFrames)
            putShort(16)
            put(encodeIeee80Extended(targetSampleRateHz.toDouble()))
            put("SSND".toByteArray(StandardCharsets.ISO_8859_1))
            putInt(ssndChunkSize)
            putInt(0)
            putInt(0)
        }.array()
        RandomAccessFile(outAiffFile, "rw").use { raf ->
            raf.seek(0L)
            raf.write(header)
        }
        throttler.emit(1f)
    }

    private fun convertToStereo16Bit(
        buf: ByteBuffer,
        channels: Int,
        pcmEncoding: Int
    ): ShortArray {
        val ch = channels.coerceAtLeast(1)
        val ordered = buf.order(ByteOrder.LITTLE_ENDIAN)
        return when (pcmEncoding) {
            AudioFormat.ENCODING_PCM_FLOAT -> {
                val floatBuf = ordered.asFloatBuffer()
                val totalSamples = floatBuf.remaining()
                val frameCount = totalSamples / ch
                val out = ShortArray(frameCount * 2)
                for (f in 0 until frameCount) {
                    val base = f * ch
                    val left = (floatBuf.get(base).coerceIn(-1f, 1f) * 32767f).toInt().toShort()
                    val right = if (ch > 1) {
                        (floatBuf.get(base + 1).coerceIn(-1f, 1f) * 32767f).toInt().toShort()
                    } else {
                        left
                    }
                    out[f * 2] = left
                    out[f * 2 + 1] = right
                }
                out
            }
            AudioFormat.ENCODING_PCM_8BIT -> {
                val totalBytes = ordered.remaining()
                val frameCount = totalBytes / ch
                val out = ShortArray(frameCount * 2)
                for (f in 0 until frameCount) {
                    val l = (((ordered.get().toInt() and 0xFF) - 128) shl 8).toShort()
                    var r = l
                    for (c in 1 until ch) {
                        val s = (((ordered.get().toInt() and 0xFF) - 128) shl 8).toShort()
                        if (c == 1) r = s
                    }
                    out[f * 2] = l
                    out[f * 2 + 1] = r
                }
                out
            }
            else -> {
                val shortBuf = ordered.asShortBuffer()
                val totalShorts = shortBuf.remaining()
                val frameCount = totalShorts / ch
                val out = ShortArray(frameCount * 2)
                if (ch == 2) {
                    shortBuf.get(out, 0, frameCount * 2)
                } else {
                    for (f in 0 until frameCount) {
                        val base = f * ch
                        val left = shortBuf.get(base)
                        val right = if (ch > 1) shortBuf.get(base + 1) else left
                        out[f * 2] = left
                        out[f * 2 + 1] = right
                    }
                }
                out
            }
        }
    }

    private class StereoLinearResampler {
        private var phase = 0.0
        private var prevLeft = 0
        private var prevRight = 0
        private var hasPrev = false

        fun process(stereoSamples: ShortArray, srcRate: Int, dstRate: Int): ByteArray {
            val frameCount = stereoSamples.size / 2
            if (frameCount == 0) return ByteArray(0)

            if (srcRate == dstRate) {
                val bb = ByteBuffer.allocate(frameCount * 4).order(ByteOrder.LITTLE_ENDIAN)
                for (i in 0 until frameCount * 2) {
                    bb.putShort(stereoSamples[i])
                }
                return bb.array()
            }

            val step = srcRate.toDouble() / dstRate.toDouble()
            val estimatedOutFrames = ((frameCount / step).toInt() + 8).coerceAtLeast(1)
            val bb = ByteBuffer.allocate(estimatedOutFrames * 4).order(ByteOrder.LITTLE_ENDIAN)

            if (!hasPrev) {
                prevLeft = stereoSamples[0].toInt()
                prevRight = stereoSamples[1].toInt()
                hasPrev = true
            }

            while (phase < frameCount) {
                val idx = phase.toInt()
                val frac = phase - idx
                val l0: Int
                val r0: Int
                val l1: Int
                val r1: Int
                if (idx <= 0) {
                    l0 = prevLeft
                    r0 = prevRight
                    l1 = stereoSamples[0].toInt()
                    r1 = stereoSamples[1].toInt()
                } else {
                    l0 = stereoSamples[(idx - 1) * 2].toInt()
                    r0 = stereoSamples[(idx - 1) * 2 + 1].toInt()
                    l1 = stereoSamples[idx * 2].toInt()
                    r1 = stereoSamples[idx * 2 + 1].toInt()
                }
                val outL = (l0 + (l1 - l0) * frac).toInt().coerceIn(-32768, 32767).toShort()
                val outR = (r0 + (r1 - r0) * frac).toInt().coerceIn(-32768, 32767).toShort()
                if (bb.remaining() < 4) break
                bb.putShort(outL)
                bb.putShort(outR)
                phase += step
            }
            phase -= frameCount
            prevLeft = stereoSamples[(frameCount - 1) * 2].toInt()
            prevRight = stereoSamples[(frameCount - 1) * 2 + 1].toInt()

            val written = bb.position()
            return bb.array().copyOf(written)
        }
    }

    private fun encodeIeee80Extended(value: Double): ByteArray {
        val bytes = ByteArray(10)
        if (value == 0.0) return bytes
        val bits = java.lang.Double.doubleToRawLongBits(value)
        val sign = ((bits ushr 63) and 1L).toInt()
        val exp11 = ((bits ushr 52) and 0x7FFL).toInt()
        val mantissa52 = bits and 0xFFFFFFFFFFFFFL
        val exp15 = exp11 - 1023 + 16383
        val mantissa64 = (1L shl 63) or (mantissa52 shl 11)

        bytes[0] = ((sign shl 7) or ((exp15 ushr 8) and 0x7F)).toByte()
        bytes[1] = (exp15 and 0xFF).toByte()
        for (i in 0 until 8) {
            bytes[2 + i] = ((mantissa64 ushr ((7 - i) * 8)) and 0xFFL).toByte()
        }
        return bytes
    }
}
