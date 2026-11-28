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
import com.example.model.OutputAudioFormat
import com.example.model.SongMetadataDraft
import kotlinx.coroutines.Dispatchers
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
 * Pure-Android SDK audio transcoder (MediaExtractor + MediaCodec + MediaMuxer)
 * capable of decoding FLAC, OGG Vorbis, Opus, MP3, WAV, AAC/M4A, etc. into
 * iPod-compatible AAC (.m4a 320/256 kbps), AIFF Lossless, or WAV Lossless,
 * then embedding full metadata & iPod-ready cover art.
 */
object AudioTranscoder {

    suspend fun transcodeToTempFile(
        context: Context,
        sourceUri: Uri,
        outputFormat: OutputAudioFormat,
        targetSampleRateHz: Int,
        metadata: SongMetadataDraft,
        onProgress: (Float, String) -> Unit
    ): File = withContext(Dispatchers.IO) {
        val cacheDir = File(context.cacheDir, "transcode_tmp").apply { mkdirs() }
        val tempPcm = File.createTempFile("pcm_", ".raw", cacheDir)
        val outFile = File.createTempFile("ipod_", ".${outputFormat.extension}", cacheDir)

        try {
            onProgress(0.03f, "Analizando pista de audio…")
            val decodedInfo = decodeToStereo16BitPcm(
                context = context,
                sourceUri = sourceUri,
                targetSampleRateHz = targetSampleRateHz,
                pcmOutFile = tempPcm,
                onDecodeProgress = { p ->
                    onProgress(0.04f + p * 0.48f, "Decodificando a PCM estéreo…")
                }
            )

            coroutineContext.ensureActive()

            when (outputFormat) {
                OutputAudioFormat.AAC_320, OutputAudioFormat.AAC_256 -> {
                    encodePcmToM4a(
                        pcmFile = tempPcm,
                        sampleRateHz = decodedInfo.sampleRateHz,
                        bitrateBps = outputFormat.bitrateBps,
                        outM4aFile = outFile,
                        onEncodeProgress = { p ->
                            onProgress(0.52f + p * 0.40f, "Codificando ${outputFormat.shortLabel}…")
                        }
                    )
                    onProgress(0.94f, "Incrustando carátula y etiquetas MP4…")
                    Mp4AtomTagger.writeTagsToM4a(outFile, metadata)
                }
                OutputAudioFormat.AIFF_LOSSLESS -> {
                    writePcmToAiff(
                        pcmFile = tempPcm,
                        sampleRateHz = decodedInfo.sampleRateHz,
                        outAiffFile = outFile,
                        onProgress = { p ->
                            onProgress(0.52f + p * 0.40f, "Generando AIFF sin pérdida…")
                        }
                    )
                    onProgress(0.94f, "Incrustando carátula y etiquetas ID3v2.3…")
                    Id3v23TagCodec.writeId3ChunkToRiffOrAiff(outFile, metadata, isAiff = true)
                }
                OutputAudioFormat.WAV_LOSSLESS -> {
                    writePcmToWav(
                        pcmFile = tempPcm,
                        sampleRateHz = decodedInfo.sampleRateHz,
                        outWavFile = outFile,
                        onProgress = { p ->
                            onProgress(0.52f + p * 0.40f, "Generando WAV sin pérdida…")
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
        } finally {
            tempPcm.delete()
        }
    }

    private data class DecodedPcmInfo(
        val sampleRateHz: Int,
        val totalStereoFrames: Long
    )

    private suspend fun decodeToStereo16BitPcm(
        context: Context,
        sourceUri: Uri,
        targetSampleRateHz: Int,
        pcmOutFile: File,
        onDecodeProgress: (Float) -> Unit
    ): DecodedPcmInfo {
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
            var totalStereoFrames = 0L
            val resampler = StereoLinearResampler()

            BufferedOutputStream(FileOutputStream(pcmOutFile), 64 * 1024).use { pcmOut ->
                while (!outputDone) {
                    coroutineContext.ensureActive()

                    if (!inputDone) {
                        val inIdx = decoder.dequeueInputBuffer(10_000)
                        if (inIdx >= 0) {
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
                                    onDecodeProgress((pts.toFloat() / durationUs).coerceIn(0f, 1f))
                                }
                            }
                        }
                    }

                    val outIdx = decoder.dequeueOutputBuffer(bufferInfo, 10_000)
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
                                val stereoChunk = convertToStereo16Bit(
                                    buf = outBuf,
                                    channels = srcChannels,
                                    pcmEncoding = pcmEncoding
                                )
                                val resampledBytes = resampler.process(
                                    stereoSamples = stereoChunk,
                                    srcRate = srcSampleRate,
                                    dstRate = targetSampleRateHz
                                )
                                if (resampledBytes.isNotEmpty()) {
                                    pcmOut.write(resampledBytes)
                                    totalStereoFrames += resampledBytes.size / 4L
                                }
                            }
                            decoder.releaseOutputBuffer(outIdx, false)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                outputDone = true
                            }
                        }
                    }
                }
            }
            return DecodedPcmInfo(targetSampleRateHz, totalStereoFrames)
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

    private suspend fun encodePcmToM4a(
        pcmFile: File,
        sampleRateHz: Int,
        bitrateBps: Int,
        outM4aFile: File,
        onEncodeProgress: (Float) -> Unit
    ) {
        val totalBytes = pcmFile.length().coerceAtLeast(1L)
        val aacMime = MediaFormat.MIMETYPE_AUDIO_AAC
        val format = MediaFormat.createAudioFormat(aacMime, sampleRateHz, 2).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrateBps)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 32 * 1024)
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
            val readBuf = ByteArray(8192)
            var bytesReadTotal = 0L
            var inputDone = false
            var outputDone = false

            pcmFile.inputStream().buffered(64 * 1024).use { pcmIn ->
                while (!outputDone) {
                    coroutineContext.ensureActive()

                    if (!inputDone) {
                        val inIdx = encoder.dequeueInputBuffer(10_000)
                        if (inIdx >= 0) {
                            val inBuf = encoder.getInputBuffer(inIdx)!!
                            inBuf.clear()
                            val maxRead = minOf(readBuf.size, inBuf.remaining())
                            val read = pcmIn.read(readBuf, 0, maxRead)
                            if (read <= 0) {
                                val ptsUs = (bytesReadTotal * 1_000_000L) / (sampleRateHz * 4L)
                                encoder.queueInputBuffer(
                                    inIdx,
                                    0,
                                    0,
                                    ptsUs,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                )
                                inputDone = true
                            } else {
                                val ptsUs = (bytesReadTotal * 1_000_000L) / (sampleRateHz * 4L)
                                inBuf.put(readBuf, 0, read)
                                encoder.queueInputBuffer(inIdx, 0, read, ptsUs, 0)
                                bytesReadTotal += read
                                onEncodeProgress((bytesReadTotal.toFloat() / totalBytes).coerceIn(0f, 1f))
                            }
                        }
                    }

                    val outIdx = encoder.dequeueOutputBuffer(bufferInfo, 10_000)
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
                    }
                }
            }
            if (muxerStarted) {
                muxer.stop()
            }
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

    private suspend fun writePcmToWav(
        pcmFile: File,
        sampleRateHz: Int,
        outWavFile: File,
        onProgress: (Float) -> Unit
    ) {
        val dataSize = pcmFile.length()
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(StandardCharsets.ISO_8859_1))
            putInt((36L + dataSize).toInt())
            put("WAVE".toByteArray(StandardCharsets.ISO_8859_1))
            put("fmt ".toByteArray(StandardCharsets.ISO_8859_1))
            putInt(16) // PCM fmt chunk size
            putShort(1) // PCM linear
            putShort(2) // Stereo
            putInt(sampleRateHz)
            putInt(sampleRateHz * 4) // byte rate
            putShort(4) // block align
            putShort(16) // bits per sample
            put("data".toByteArray(StandardCharsets.ISO_8859_1))
            putInt(dataSize.toInt())
        }.array()

        BufferedOutputStream(FileOutputStream(outWavFile), 64 * 1024).use { out ->
            out.write(header)
            val buf = ByteArray(64 * 1024)
            var copied = 0L
            val total = dataSize.coerceAtLeast(1L)
            pcmFile.inputStream().use { input ->
                while (true) {
                    coroutineContext.ensureActive()
                    val n = input.read(buf)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                    copied += n
                    onProgress((copied.toFloat() / total).coerceIn(0f, 1f))
                }
            }
        }
    }

    private suspend fun writePcmToAiff(
        pcmFile: File,
        sampleRateHz: Int,
        outAiffFile: File,
        onProgress: (Float) -> Unit
    ) {
        val pcmDataSize = pcmFile.length()
        val numSampleFrames = (pcmDataSize / 4L).toInt()
        val ssndChunkSize = 8 + pcmDataSize.toInt()
        val formPayloadSize = 4 + (8 + 18) + (8 + ssndChunkSize)

        val header = ByteBuffer.allocate(54).order(ByteOrder.BIG_ENDIAN).apply {
            put("FORM".toByteArray(StandardCharsets.ISO_8859_1))
            putInt(formPayloadSize)
            put("AIFF".toByteArray(StandardCharsets.ISO_8859_1))
            // COMM chunk
            put("COMM".toByteArray(StandardCharsets.ISO_8859_1))
            putInt(18)
            putShort(2) // channels
            putInt(numSampleFrames)
            putShort(16) // sampleSize bits
            put(encodeIeee80Extended(sampleRateHz.toDouble()))
            // SSND chunk
            put("SSND".toByteArray(StandardCharsets.ISO_8859_1))
            putInt(ssndChunkSize)
            putInt(0) // offset
            putInt(0) // blockSize
        }.array()

        BufferedOutputStream(FileOutputStream(outAiffFile), 64 * 1024).use { out ->
            out.write(header)
            val buf = ByteArray(64 * 1024)
            var copied = 0L
            val total = pcmDataSize.coerceAtLeast(1L)
            pcmFile.inputStream().use { input ->
                while (true) {
                    coroutineContext.ensureActive()
                    val n = input.read(buf)
                    if (n <= 0) break
                    // Swap LE 16-bit PCM to BE 16-bit PCM for AIFF
                    var i = 0
                    while (i + 1 < n) {
                        val b0 = buf[i]
                        buf[i] = buf[i + 1]
                        buf[i + 1] = b0
                        i += 2
                    }
                    out.write(buf, 0, n)
                    copied += n
                    onProgress((copied.toFloat() / total).coerceIn(0f, 1f))
                }
            }
        }
    }

    /**
     * Encodes an IEEE 754 80-bit extended precision float (big-endian) for AIFF COMM sampleRate.
     */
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
