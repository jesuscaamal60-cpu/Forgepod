package com.example.audio

import com.example.model.SongMetadataDraft
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

/**
 * Pure-Kotlin ID3v2.3.0 reader/writer compatible with iPod Classic, Nano, Shuffle, Touch, and iTunes.
 * Supports MP3 (prepended ID3v2.3 tag), AIFF ('ID3 ' chunk), and WAV ('ID3 ' + 'LIST/INFO' chunks).
 */
object Id3v23TagCodec {

    data class ParsedId3Tags(
        val title: String? = null,
        val artist: String? = null,
        val album: String? = null,
        val albumArtist: String? = null,
        val trackNumber: String? = null,
        val year: String? = null,
        val genre: String? = null,
        val coverArt: ByteArray? = null
    )

    fun buildId3v23Block(draft: SongMetadataDraft): ByteArray {
        val framesOut = ByteArrayOutputStream()

        fun writeTextFrame(id: String, value: String) {
            val trimmed = value.trim()
            if (trimmed.isEmpty()) return
            // UTF-16LE with BOM (0x01, 0xFF, 0xFE, ...) - maximum compatibility with iPod & Unicode
            val textBytes = trimmed.toByteArray(StandardCharsets.UTF_16LE)
            val payload = ByteArray(3 + textBytes.size)
            payload[0] = 0x01
            payload[1] = 0xFF.toByte()
            payload[2] = 0xFE.toByte()
            System.arraycopy(textBytes, 0, payload, 3, textBytes.size)
            writeFrame(framesOut, id, payload)
        }

        writeTextFrame("TIT2", draft.title)
        writeTextFrame("TPE1", draft.artist)
        writeTextFrame("TALB", draft.album)
        writeTextFrame("TPE2", draft.albumArtist)
        writeTextFrame("TRCK", draft.trackNumber)
        writeTextFrame("TYER", draft.year.take(4))
        writeTextFrame("TCON", draft.genre)

        val art = draft.coverArtJpeg
        if (art != null && art.isNotEmpty() && !draft.coverArtRemoved) {
            val apicOut = ByteArrayOutputStream()
            apicOut.write(0x00) // ISO-8859-1 encoding for mime + empty description
            val mimeBytes = "image/jpeg".toByteArray(StandardCharsets.ISO_8859_1)
            apicOut.write(mimeBytes)
            apicOut.write(0x00) // null terminator for MIME
            apicOut.write(0x03) // picture type: Front Cover
            apicOut.write(0x00) // empty description null terminator
            apicOut.write(art)
            writeFrame(framesOut, "APIC", apicOut.toByteArray())
        }

        val frameBytes = framesOut.toByteArray()
        val padding = ByteArray(128) // small padding for fast future edits
        val bodySize = frameBytes.size + padding.size

        val tagOut = ByteArrayOutputStream(10 + bodySize)
        tagOut.write('I'.code)
        tagOut.write('D'.code)
        tagOut.write('3'.code)
        tagOut.write(0x03) // ID3v2.3
        tagOut.write(0x00) // revision 0
        tagOut.write(0x00) // flags
        tagOut.write(encodeSyncSafe(bodySize))
        tagOut.write(frameBytes)
        tagOut.write(padding)
        return tagOut.toByteArray()
    }

    private fun writeFrame(out: ByteArrayOutputStream, id: String, payload: ByteArray) {
        val idBytes = id.toByteArray(StandardCharsets.ISO_8859_1)
        require(idBytes.size == 4)
        out.write(idBytes)
        // ID3v2.3 frame size is standard 32-bit big-endian (not syncsafe)
        out.write((payload.size ushr 24) and 0xFF)
        out.write((payload.size ushr 16) and 0xFF)
        out.write((payload.size ushr 8) and 0xFF)
        out.write(payload.size and 0xFF)
        out.write(0x00) // flags byte 1
        out.write(0x00) // flags byte 2
        out.write(payload)
    }

    private fun encodeSyncSafe(value: Int): ByteArray = byteArrayOf(
        ((value ushr 21) and 0x7F).toByte(),
        ((value ushr 14) and 0x7F).toByte(),
        ((value ushr 7) and 0x7F).toByte(),
        (value and 0x7F).toByte()
    )

    private fun decodeSyncSafe(b0: Int, b1: Int, b2: Int, b3: Int): Int {
        return ((b0 and 0x7F) shl 21) or
            ((b1 and 0x7F) shl 14) or
            ((b2 and 0x7F) shl 7) or
            (b3 and 0x7F)
    }

    fun readTagsFromMp3(file: File): ParsedId3Tags? {
        if (!file.exists() || file.length() < 10) return null
        RandomAccessFile(file, "r").use { raf ->
            val header = ByteArray(10)
            if (raf.read(header) != 10) return null
            if (header[0] != 'I'.code.toByte() || header[1] != 'D'.code.toByte() || header[2] != '3'.code.toByte()) {
                return null
            }
            val majorVersion = header[3].toInt() and 0xFF
            val tagSize = decodeSyncSafe(
                header[6].toInt(), header[7].toInt(), header[8].toInt(), header[9].toInt()
            ).coerceAtMost(16 * 1024 * 1024)
            if (tagSize <= 0 || 10L + tagSize > raf.length()) return null
            val body = ByteArray(tagSize)
            raf.readFully(body)
            return parseId3Body(body, majorVersion)
        }
    }

    private fun parseId3Body(body: ByteArray, majorVersion: Int): ParsedId3Tags {
        var offset = 0
        var title: String? = null
        var artist: String? = null
        var album: String? = null
        var albumArtist: String? = null
        var track: String? = null
        var year: String? = null
        var genre: String? = null
        var coverArt: ByteArray? = null

        while (offset + 10 <= body.size) {
            val frameIdBytes = body.copyOfRange(offset, offset + 4)
            if (frameIdBytes[0] == 0.toByte()) break
            val frameId = String(frameIdBytes, StandardCharsets.ISO_8859_1)
            val frameSize = if (majorVersion >= 4) {
                decodeSyncSafe(
                    body[offset + 4].toInt(),
                    body[offset + 5].toInt(),
                    body[offset + 6].toInt(),
                    body[offset + 7].toInt()
                )
            } else {
                ((body[offset + 4].toInt() and 0xFF) shl 24) or
                    ((body[offset + 5].toInt() and 0xFF) shl 16) or
                    ((body[offset + 6].toInt() and 0xFF) shl 8) or
                    (body[offset + 7].toInt() and 0xFF)
            }
            offset += 10
            if (frameSize <= 0 || offset + frameSize > body.size) break
            val payload = body.copyOfRange(offset, offset + frameSize)
            offset += frameSize

            when (frameId) {
                "TIT2" -> title = decodeTextPayload(payload)
                "TPE1" -> artist = decodeTextPayload(payload)
                "TALB" -> album = decodeTextPayload(payload)
                "TPE2" -> albumArtist = decodeTextPayload(payload)
                "TRCK" -> track = decodeTextPayload(payload)
                "TYER", "TDRC" -> if (year == null) year = decodeTextPayload(payload).take(4)
                "TCON" -> genre = decodeTextPayload(payload)
                "APIC" -> coverArt = decodeApicPayload(payload)
            }
        }
        return ParsedId3Tags(title, artist, album, albumArtist, track, year, genre, coverArt)
    }

    private fun decodeTextPayload(payload: ByteArray): String {
        if (payload.isEmpty()) return ""
        val encoding = payload[0].toInt() and 0xFF
        val data = payload.copyOfRange(1, payload.size)
        val raw = when (encoding) {
            0 -> String(data, StandardCharsets.ISO_8859_1)
            1 -> String(data, StandardCharsets.UTF_16)
            2 -> String(data, StandardCharsets.UTF_16BE)
            3 -> String(data, StandardCharsets.UTF_8)
            else -> String(data, StandardCharsets.UTF_8)
        }
        return raw.trim('\u0000', ' ')
    }

    private fun decodeApicPayload(payload: ByteArray): ByteArray? {
        if (payload.size < 4) return null
        val encoding = payload[0].toInt() and 0xFF
        var idx = 1
        while (idx < payload.size && payload[idx] != 0.toByte()) idx++
        idx++ // skip mime null
        if (idx >= payload.size) return null
        idx++ // skip picture type
        if (encoding == 1 || encoding == 2) {
            while (idx + 1 < payload.size && !(payload[idx] == 0.toByte() && payload[idx + 1] == 0.toByte())) {
                idx += 2
            }
            idx += 2
        } else {
            while (idx < payload.size && payload[idx] != 0.toByte()) idx++
            idx++
        }
        if (idx >= payload.size) return null
        return payload.copyOfRange(idx, payload.size)
    }

    /**
     * Rewrites an MP3 file in-place (via temp file swap) with a fresh ID3v2.3 header
     * while preserving all MPEG audio frames intact.
     */
    fun writeTagsToMp3(mp3File: File, draft: SongMetadataDraft) {
        val id3Block = buildId3v23Block(draft)
        val tempFile = File(mp3File.parentFile, "${mp3File.name}.tmp_tag")
        try {
            RandomAccessFile(mp3File, "r").use { raf ->
                var audioStart = 0L
                if (raf.length() >= 10) {
                    val header = ByteArray(10)
                    raf.readFully(header)
                    if (header[0] == 'I'.code.toByte() &&
                        header[1] == 'D'.code.toByte() &&
                        header[2] == '3'.code.toByte()
                    ) {
                        val existingSize = decodeSyncSafe(
                            header[6].toInt(),
                            header[7].toInt(),
                            header[8].toInt(),
                            header[9].toInt()
                        )
                        val hasFooter = (header[5].toInt() and 0x10) != 0
                        audioStart = (10L + existingSize + if (hasFooter) 10L else 0L)
                            .coerceAtMost(raf.length())
                    }
                }

                // Also strip trailing ID3v1 (128 bytes starting with "TAG") so old v1 tags don't override
                var audioEnd = raf.length()
                if (audioEnd - audioStart >= 128) {
                    raf.seek(audioEnd - 128)
                    val tagMagic = ByteArray(3)
                    raf.readFully(tagMagic)
                    if (tagMagic[0] == 'T'.code.toByte() &&
                        tagMagic[1] == 'A'.code.toByte() &&
                        tagMagic[2] == 'G'.code.toByte()
                    ) {
                        audioEnd -= 128
                    }
                }

                raf.seek(audioStart)
                tempFile.outputStream().use { out ->
                    out.write(id3Block)
                    val buf = ByteArray(64 * 1024)
                    var remaining = audioEnd - audioStart
                    while (remaining > 0) {
                        val toRead = minOf(buf.size.toLong(), remaining).toInt()
                        val read = raf.read(buf, 0, toRead)
                        if (read <= 0) break
                        out.write(buf, 0, read)
                        remaining -= read
                    }
                }
            }
            if (!tempFile.renameTo(mp3File)) {
                tempFile.copyTo(mp3File, overwrite = true)
                tempFile.delete()
            }
        } finally {
            if (tempFile.exists()) tempFile.delete()
        }
    }

    /**
     * Appends or replaces the 'ID3 ' chunk in an AIFF or WAV file, updating container size.
     */
    fun writeId3ChunkToRiffOrAiff(file: File, draft: SongMetadataDraft, isAiff: Boolean) {
        val id3Block = buildId3v23Block(draft)
        val byteOrder = if (isAiff) ByteOrder.BIG_ENDIAN else ByteOrder.LITTLE_ENDIAN
        val tempFile = File(file.parentFile, "${file.name}.tmp_iff")
        try {
            RandomAccessFile(file, "r").use { raf ->
                if (raf.length() < 12) return
                val rootHeader = ByteArray(12)
                raf.readFully(rootHeader)
                val outChunks = tempFile.outputStream()
                outChunks.use { out ->
                    out.write(rootHeader) // placeholder header, size updated later
                    var pos = 12L
                    val fileLen = raf.length()
                    val chunkHeader = ByteArray(8)
                    val buf = ByteArray(64 * 1024)
                    while (pos + 8 <= fileLen) {
                        raf.seek(pos)
                        raf.readFully(chunkHeader)
                        val chunkId = String(chunkHeader, 0, 4, StandardCharsets.ISO_8859_1)
                        val chunkSize = ByteBuffer.wrap(chunkHeader, 4, 4).order(byteOrder).int.toLong() and 0xFFFFFFFFL
                        val paddedSize = chunkSize + (chunkSize and 1L)
                        val nextPos = (pos + 8L + paddedSize).coerceAtMost(fileLen)
                        if (chunkId != "ID3 " && chunkId != "id3 ") {
                            out.write(chunkHeader)
                            var rem = nextPos - (pos + 8L)
                            while (rem > 0) {
                                val n = raf.read(buf, 0, minOf(buf.size.toLong(), rem).toInt())
                                if (n <= 0) break
                                out.write(buf, 0, n)
                                rem -= n
                            }
                        }
                        pos = nextPos
                    }
                    // Write new 'ID3 ' chunk
                    val id3Header = ByteBuffer.allocate(8).order(byteOrder)
                    id3Header.put("ID3 ".toByteArray(StandardCharsets.ISO_8859_1))
                    id3Header.putInt(id3Block.size)
                    out.write(id3Header.array())
                    out.write(id3Block)
                    if (id3Block.size % 2 != 0) {
                        out.write(0x00) // IFF word-alignment pad byte
                    }
                }
            }
            // Update root FORM/RIFF size field at offset 4
            RandomAccessFile(tempFile, "rw").use { outRaf ->
                val payloadSize = (outRaf.length() - 8L).toInt()
                val sizeBytes = ByteBuffer.allocate(4).order(byteOrder).putInt(payloadSize).array()
                outRaf.seek(4)
                outRaf.write(sizeBytes)
            }
            if (!tempFile.renameTo(file)) {
                tempFile.copyTo(file, overwrite = true)
                tempFile.delete()
            }
        } finally {
            if (tempFile.exists()) tempFile.delete()
        }
    }
}
