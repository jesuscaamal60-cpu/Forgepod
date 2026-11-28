package com.example.audio

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

/**
 * Pure-Kotlin Apple Lossless (ALAC) encoder & Fast-Start ISO BMFF (.m4a) muxer.
 * Writes lossless 16-bit stereo ALAC frames (verbatim PCM escape mode per Apple ALAC spec)
 * with 'moov' placed before 'mdat' so iPods, iTunes, and Android read metadata/stco rapidly.
 */
class AlacMp4Writer(
    private val sampleRateHz: Int,
    tempDir: File
) {
    companion object {
        const val FRAME_LENGTH = 4096
        private const val CHANNELS = 2
        private const val BIT_DEPTH = 16
        private const val ID_CPE = 1
        private const val ID_END = 7
    }

    private val mdatPayloadFile = File.createTempFile("alac_mdat_", ".bin", tempDir)
    private val mdatOut = BufferedOutputStream(FileOutputStream(mdatPayloadFile), 128 * 1024)

    // Accumulates 16-bit LE stereo PCM frames (4 bytes per stereo frame) up to FRAME_LENGTH frames
    private val framePcmBuffer = ByteArray(FRAME_LENGTH * CHANNELS * 2)
    private var bufferedPcmBytes = 0

    // Preallocated ALAC packet scratch buffer:
    // header(23b) + optional size(32b) + PCM(4096*32b = 131072b) + ID_END(3b) <= 16392 bytes
    private val packetBuffer = ByteArray(FRAME_LENGTH * CHANNELS * 2 + 16)

    private val sampleSizes = ArrayList<Int>(1024)
    private var lastPacketFrameCount = FRAME_LENGTH
    private var totalPcmFrames = 0L
    private var totalPacketBytes = 0L
    private var maxPacketBytes = 0
    private var closed = false

    fun writePcmChunk(pcmLe16Stereo: ByteArray) {
        var offset = 0
        while (offset < pcmLe16Stereo.size) {
            val space = framePcmBuffer.size - bufferedPcmBytes
            val toCopy = minOf(space, pcmLe16Stereo.size - offset)
            System.arraycopy(pcmLe16Stereo, offset, framePcmBuffer, bufferedPcmBytes, toCopy)
            bufferedPcmBytes += toCopy
            offset += toCopy

            if (bufferedPcmBytes == framePcmBuffer.size) {
                flushPacket(frameCount = FRAME_LENGTH)
                bufferedPcmBytes = 0
            }
        }
    }

    fun finish(outM4aFile: File) {
        if (closed) return
        closed = true
        try {
            val remainingFrames = bufferedPcmBytes / (CHANNELS * 2)
            if (remainingFrames > 0) {
                flushPacket(frameCount = remainingFrames)
            }
            mdatOut.flush()
            mdatOut.close()

            if (sampleSizes.isEmpty() || totalPcmFrames == 0L) {
                throw IllegalStateException("No se pudo decodificar audio válido para ALAC.")
            }

            val mdatPayloadSize = mdatPayloadFile.length()
            val ftypBox = buildFtypBox()
            val preliminaryMoov = buildMoovBox(mdatDataStartOffset = 0L)
            val mdatDataStartOffset = ftypBox.size.toLong() + preliminaryMoov.size.toLong() + 8L
            val finalMoov = buildMoovBox(mdatDataStartOffset = mdatDataStartOffset)
            val mdatHeader = ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN).apply {
                putInt((8L + mdatPayloadSize).toInt())
                put("mdat".toByteArray(StandardCharsets.ISO_8859_1))
            }.array()

            BufferedOutputStream(FileOutputStream(outM4aFile), 128 * 1024).use { out ->
                out.write(ftypBox)
                out.write(finalMoov)
                out.write(mdatHeader)
                BufferedInputStream(FileInputStream(mdatPayloadFile), 128 * 1024).use { mdatIn ->
                    val copyBuf = ByteArray(128 * 1024)
                    while (true) {
                        val read = mdatIn.read(copyBuf)
                        if (read <= 0) break
                        out.write(copyBuf, 0, read)
                    }
                }
            }
        } finally {
            runCatching { mdatOut.close() }
            mdatPayloadFile.delete()
        }
    }

    fun abort() {
        if (closed) return
        closed = true
        runCatching { mdatOut.close() }
        mdatPayloadFile.delete()
    }

    private fun flushPacket(frameCount: Int) {
        val isFullFrame = (frameCount == FRAME_LENGTH)
        val writer = BitWriter(packetBuffer)
        writer.writeBits(ID_CPE, 3)            // tag = Channel Pair Element (stereo)
        writer.writeBits(0, 4)                 // element_instance_tag
        writer.writeBits(0, 12)                // unused
        writer.writeBits(if (isFullFrame) 0 else 1, 1) // partialFrame / hasSize
        writer.writeBits(0, 2)                 // bytesShifted = 0 (16-bit)
        writer.writeBits(1, 1)                 // escapeFlag / isNotCompressed = 1 (verbatim PCM)
        if (!isFullFrame) {
            writer.writeBits32(frameCount)
        }

        // Write interleaved stereo 16-bit Big-Endian PCM samples
        val byteCount = frameCount * CHANNELS * 2
        var idx = 0
        while (idx + 1 < byteCount) {
            val lo = framePcmBuffer[idx].toInt() and 0xFF
            val hi = framePcmBuffer[idx + 1].toInt() and 0xFF
            val be16 = (hi shl 8) or lo
            writer.writeBits(be16, 16)
            idx += 2
        }

        writer.writeBits(ID_END, 3)            // tag = End of ALAC packet
        val packetLen = writer.finishAndByteAlign()

        mdatOut.write(packetBuffer, 0, packetLen)
        sampleSizes.add(packetLen)
        lastPacketFrameCount = frameCount
        totalPcmFrames += frameCount.toLong()
        totalPacketBytes += packetLen.toLong()
        if (packetLen > maxPacketBytes) maxPacketBytes = packetLen
    }

    private class BitWriter(private val buf: ByteArray) {
        private var bytePos = 0
        private var bitAccum = 0
        private var bitsInAccum = 0

        fun writeBits(value: Int, count: Int) {
            bitAccum = (bitAccum shl count) or (value and ((1 shl count) - 1))
            bitsInAccum += count
            while (bitsInAccum >= 8) {
                bitsInAccum -= 8
                buf[bytePos++] = ((bitAccum ushr bitsInAccum) and 0xFF).toByte()
                bitAccum = bitAccum and ((1 shl bitsInAccum) - 1)
            }
        }

        fun writeBits32(value: Int) {
            writeBits((value ushr 16) and 0xFFFF, 16)
            writeBits(value and 0xFFFF, 16)
        }

        fun finishAndByteAlign(): Int {
            if (bitsInAccum > 0) {
                val padded = (bitAccum shl (8 - bitsInAccum)) and 0xFF
                buf[bytePos++] = padded.toByte()
                bitAccum = 0
                bitsInAccum = 0
            }
            return bytePos
        }
    }

    private fun buildFtypBox(): ByteArray {
        val payload = ByteArrayOutputStream().apply {
            write("M4A ".toByteArray(StandardCharsets.ISO_8859_1))
            write(intBe(0))
            write("M4A ".toByteArray(StandardCharsets.ISO_8859_1))
            write("mp42".toByteArray(StandardCharsets.ISO_8859_1))
            write("isom".toByteArray(StandardCharsets.ISO_8859_1))
        }.toByteArray()
        return box("ftyp", payload)
    }

    private fun buildMoovBox(mdatDataStartOffset: Long): ByteArray {
        val mvhd = buildMvhdBox()
        val trak = buildTrakBox(mdatDataStartOffset)
        return box("moov", mvhd + trak)
    }

    private fun buildMvhdBox(): ByteArray {
        val dur = totalPcmFrames.coerceAtMost(0xFFFFFFFFL).toInt()
        val bb = ByteBuffer.allocate(100).order(ByteOrder.BIG_ENDIAN).apply {
            putInt(0) // version + flags
            putInt(0) // creation_time
            putInt(0) // modification_time
            putInt(sampleRateHz) // timescale
            putInt(dur) // duration
            putInt(0x00010000) // rate 1.0
            putShort(0x0100.toShort()) // volume 1.0
            put(ByteArray(10)) // reserved
            putIdentityMatrix()
            put(ByteArray(24)) // pre_defined
            putInt(2) // next_track_ID
        }
        return box("mvhd", bb.array())
    }

    private fun buildTrakBox(mdatDataStartOffset: Long): ByteArray {
        val tkhd = buildTkhdBox()
        val mdia = buildMdiaBox(mdatDataStartOffset)
        return box("trak", tkhd + mdia)
    }

    private fun buildTkhdBox(): ByteArray {
        val dur = totalPcmFrames.coerceAtMost(0xFFFFFFFFL).toInt()
        val bb = ByteBuffer.allocate(84).order(ByteOrder.BIG_ENDIAN).apply {
            putInt(0x00000007) // version=0, flags=enabled|in_movie|in_preview
            putInt(0) // creation_time
            putInt(0) // modification_time
            putInt(1) // track_ID
            putInt(0) // reserved
            putInt(dur) // duration
            put(ByteArray(8)) // reserved
            putShort(0) // layer
            putShort(0) // alternate_group
            putShort(0x0100.toShort()) // volume 1.0
            putShort(0) // reserved
            putIdentityMatrix()
            putInt(0) // width
            putInt(0) // height
        }
        return box("tkhd", bb.array())
    }

    private fun buildMdiaBox(mdatDataStartOffset: Long): ByteArray {
        val mdhd = buildMdhdBox()
        val hdlr = buildSounHdlrBox()
        val minf = buildMinfBox(mdatDataStartOffset)
        return box("mdia", mdhd + hdlr + minf)
    }

    private fun buildMdhdBox(): ByteArray {
        val dur = totalPcmFrames.coerceAtMost(0xFFFFFFFFL).toInt()
        val bb = ByteBuffer.allocate(24).order(ByteOrder.BIG_ENDIAN).apply {
            putInt(0) // version + flags
            putInt(0) // creation_time
            putInt(0) // modification_time
            putInt(sampleRateHz) // timescale
            putInt(dur) // duration
            putShort(0x55C4.toShort()) // language = 'und'
            putShort(0) // pre_defined
        }
        return box("mdhd", bb.array())
    }

    private fun buildSounHdlrBox(): ByteArray {
        val nameBytes = "SoundHandler\u0000".toByteArray(StandardCharsets.ISO_8859_1)
        val bb = ByteBuffer.allocate(24 + nameBytes.size).order(ByteOrder.BIG_ENDIAN).apply {
            putInt(0) // version + flags
            putInt(0) // pre_defined
            put("soun".toByteArray(StandardCharsets.ISO_8859_1))
            putInt(0) // reserved[0]
            putInt(0) // reserved[1]
            putInt(0) // reserved[2]
            put(nameBytes)
        }
        return box("hdlr", bb.array())
    }

    private fun buildMinfBox(mdatDataStartOffset: Long): ByteArray {
        val smhd = box("smhd", ByteArray(8))
        val urlBox = box("url ", intBe(0x00000001)) // self-contained
        val drefPayload = ByteBuffer.allocate(8 + urlBox.size).order(ByteOrder.BIG_ENDIAN).apply {
            putInt(0) // version + flags
            putInt(1) // entry_count
            put(urlBox)
        }.array()
        val dinf = box("dinf", box("dref", drefPayload))
        val stbl = buildStblBox(mdatDataStartOffset)
        return box("minf", smhd + dinf + stbl)
    }

    private fun buildStblBox(mdatDataStartOffset: Long): ByteArray {
        val stsd = buildStsdBox()
        val stts = buildSttsBox()
        val stsc = buildStscBox()
        val stsz = buildStszBox()
        val stco = buildStcoBox(mdatDataStartOffset)
        return box("stbl", stsd + stts + stsc + stsz + stco)
    }

    private fun buildStsdBox(): ByteArray {
        val avgBitRate = if (totalPcmFrames > 0L) {
            ((totalPacketBytes * 8L * sampleRateHz.toLong()) / totalPcmFrames).toInt()
        } else {
            sampleRateHz * CHANNELS * BIT_DEPTH
        }

        // Inner 'alac' FullBox (36 bytes total: 8 box header + 4 version/flags + 24 ALACSpecificConfig)
        val alacConfigPayload = ByteBuffer.allocate(28).order(ByteOrder.BIG_ENDIAN).apply {
            putInt(0) // version + flags
            putInt(FRAME_LENGTH) // frameLength (4096)
            put(0.toByte()) // compatibleVersion
            put(BIT_DEPTH.toByte()) // bitDepth (16)
            put(40.toByte()) // pb (Rice history mult)
            put(10.toByte()) // mb (initial history)
            put(14.toByte()) // kb (k limit)
            put(CHANNELS.toByte()) // numChannels (2)
            putShort(255.toShort()) // maxRun
            putInt(maxPacketBytes) // maxFrameBytes
            putInt(avgBitRate) // avgBitRate
            putInt(sampleRateHz) // sampleRate
        }.array()
        val innerAlacBox = box("alac", alacConfigPayload)

        // AudioSampleEntry 'alac'
        val sampleEntryPayload = ByteBuffer.allocate(28 + innerAlacBox.size).order(ByteOrder.BIG_ENDIAN).apply {
            put(ByteArray(6)) // reserved
            putShort(1) // data_reference_index
            putShort(0) // version
            putShort(0) // revision_level
            putInt(0) // vendor
            putShort(CHANNELS.toShort()) // channelcount
            putShort(BIT_DEPTH.toShort()) // samplesize
            putShort(0) // pre_defined
            putShort(0) // reserved
            putInt(sampleRateHz shl 16) // 16.16 fixed-point samplerate
            put(innerAlacBox)
        }.array()
        val alacSampleEntry = box("alac", sampleEntryPayload)

        val stsdPayload = ByteBuffer.allocate(8 + alacSampleEntry.size).order(ByteOrder.BIG_ENDIAN).apply {
            putInt(0) // version + flags
            putInt(1) // entry_count
            put(alacSampleEntry)
        }.array()
        return box("stsd", stsdPayload)
    }

    private fun buildSttsBox(): ByteArray {
        val count = sampleSizes.size
        val hasPartialLast = count > 1 && lastPacketFrameCount != FRAME_LENGTH
        val bb = if (hasPartialLast) {
            ByteBuffer.allocate(8 + 16).order(ByteOrder.BIG_ENDIAN).apply {
                putInt(0) // version + flags
                putInt(2) // entry_count
                putInt(count - 1)
                putInt(FRAME_LENGTH)
                putInt(1)
                putInt(lastPacketFrameCount)
            }
        } else {
            ByteBuffer.allocate(8 + 8).order(ByteOrder.BIG_ENDIAN).apply {
                putInt(0) // version + flags
                putInt(1) // entry_count
                putInt(count)
                putInt(if (count == 1) lastPacketFrameCount else FRAME_LENGTH)
            }
        }
        return box("stts", bb.array())
    }

    private fun buildStscBox(): ByteArray {
        val bb = ByteBuffer.allocate(8 + 12).order(ByteOrder.BIG_ENDIAN).apply {
            putInt(0) // version + flags
            putInt(1) // entry_count
            putInt(1) // first_chunk
            putInt(1) // samples_per_chunk (1 ALAC packet per chunk)
            putInt(1) // sample_description_index
        }
        return box("stsc", bb.array())
    }

    private fun buildStszBox(): ByteArray {
        val bb = ByteBuffer.allocate(12 + sampleSizes.size * 4).order(ByteOrder.BIG_ENDIAN).apply {
            putInt(0) // version + flags
            putInt(0) // sample_size = 0 (variable)
            putInt(sampleSizes.size) // sample_count
            for (s in sampleSizes) {
                putInt(s)
            }
        }
        return box("stsz", bb.array())
    }

    private fun buildStcoBox(mdatDataStartOffset: Long): ByteArray {
        val bb = ByteBuffer.allocate(8 + sampleSizes.size * 4).order(ByteOrder.BIG_ENDIAN).apply {
            putInt(0) // version + flags
            putInt(sampleSizes.size) // entry_count
            var offset = mdatDataStartOffset
            for (s in sampleSizes) {
                putInt(offset.toInt())
                offset += s.toLong()
            }
        }
        return box("stco", bb.array())
    }

    private fun ByteBuffer.putIdentityMatrix() {
        putInt(0x00010000); putInt(0); putInt(0)
        putInt(0); putInt(0x00010000); putInt(0)
        putInt(0); putInt(0); putInt(0x40000000)
    }

    private fun box(type: String, payload: ByteArray): ByteArray {
        val typeBytes = type.toByteArray(StandardCharsets.ISO_8859_1)
        require(typeBytes.size == 4)
        return ByteBuffer.allocate(8 + payload.size).order(ByteOrder.BIG_ENDIAN).apply {
            putInt(8 + payload.size)
            put(typeBytes)
            put(payload)
        }.array()
    }

    private fun intBe(value: Int): ByteArray =
        ByteBuffer.allocate(4).order(ByteOrder.BIG_ENDIAN).putInt(value).array()
}
