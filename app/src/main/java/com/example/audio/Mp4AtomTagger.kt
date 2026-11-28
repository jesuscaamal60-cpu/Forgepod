package com.example.audio

import com.example.model.SongMetadataDraft
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

/**
 * Pure-Kotlin ISO BMFF (.m4a / .mp4) atom parser & writer for iTunes/iPod metadata
 * ('©nam', '©ART', '©alb', 'aART', '©day', '©gen', 'trkn', and 'covr' artwork).
 * Automatically updates 'stco'/'co64' chunk offset tables if 'moov' precedes 'mdat' and changes size.
 */
object Mp4AtomTagger {

    private data class BoxRef(
        val type: String,
        val start: Long,
        val size: Long,
        val headerSize: Int
    )

    private val CONTAINER_BOXES = setOf("moov", "trak", "mdia", "minf", "stbl", "udta")

    fun writeTagsToM4a(m4aFile: File, draft: SongMetadataDraft) {
        if (!m4aFile.exists() || m4aFile.length() < 16) return
        val topBoxes = readTopLevelBoxes(m4aFile)
        val moovRef = topBoxes.firstOrNull { it.type == "moov" } ?: return
        val mdatRef = topBoxes.firstOrNull { it.type == "mdat" }

        val originalMoovBytes = ByteArray(moovRef.size.toInt())
        RandomAccessFile(m4aFile, "r").use { raf ->
            raf.seek(moovRef.start)
            raf.readFully(originalMoovBytes)
        }

        val newUdtaBox = buildUdtaBox(draft)
        val moovChildrenWithoutUdta = rebuildMoovChildrenWithoutUdta(originalMoovBytes)

        val preliminaryMoovContent = moovChildrenWithoutUdta + newUdtaBox
        val preliminaryMoovSize = 8 + preliminaryMoovContent.size
        val sizeDelta = preliminaryMoovSize.toLong() - moovRef.size

        // If 'moov' comes before 'mdat', shift stco / co64 chunk offsets by sizeDelta
        val shiftedMoovContent = if (mdatRef != null && moovRef.start < mdatRef.start && sizeDelta != 0L) {
            shiftChunkOffsetsInBoxList(preliminaryMoovContent, sizeDelta)
        } else {
            preliminaryMoovContent
        }

        val finalMoovBox = wrapBox("moov", shiftedMoovContent)
        val tempFile = File(m4aFile.parentFile, "${m4aFile.name}.tmp_mp4")
        try {
            RandomAccessFile(m4aFile, "r").use { raf ->
                tempFile.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    for (box in topBoxes) {
                        if (box.type == "moov") {
                            out.write(finalMoovBox)
                        } else {
                            raf.seek(box.start)
                            var remaining = box.size
                            while (remaining > 0) {
                                val n = raf.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
                                if (n <= 0) break
                                out.write(buf, 0, n)
                                remaining -= n
                            }
                        }
                    }
                }
            }
            if (!tempFile.renameTo(m4aFile)) {
                tempFile.copyTo(m4aFile, overwrite = true)
                tempFile.delete()
            }
        } finally {
            if (tempFile.exists()) tempFile.delete()
        }
    }

    private fun readTopLevelBoxes(file: File): List<BoxRef> {
        val boxes = mutableListOf<BoxRef>()
        RandomAccessFile(file, "r").use { raf ->
            val len = raf.length()
            var pos = 0L
            val header = ByteArray(16)
            while (pos + 8 <= len) {
                raf.seek(pos)
                raf.readFully(header, 0, 8)
                val size32 = ByteBuffer.wrap(header, 0, 4).order(ByteOrder.BIG_ENDIAN).int.toLong() and 0xFFFFFFFFL
                val type = String(header, 4, 4, StandardCharsets.ISO_8859_1)
                val (boxSize, headerSize) = when (size32) {
                    0L -> (len - pos) to 8
                    1L -> {
                        if (pos + 16 > len) return boxes
                        raf.readFully(header, 8, 8)
                        val size64 = ByteBuffer.wrap(header, 8, 8).order(ByteOrder.BIG_ENDIAN).long
                        size64 to 16
                    }
                    else -> size32 to 8
                }
                if (boxSize < 8) break
                boxes += BoxRef(type, pos, boxSize, headerSize)
                pos += boxSize
            }
        }
        return boxes
    }

    private fun rebuildMoovChildrenWithoutUdta(moovBoxBytes: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        var pos = 8
        while (pos + 8 <= moovBoxBytes.size) {
            val size = ByteBuffer.wrap(moovBoxBytes, pos, 4).order(ByteOrder.BIG_ENDIAN).int
            val type = String(moovBoxBytes, pos + 4, 4, StandardCharsets.ISO_8859_1)
            if (size < 8 || pos + size > moovBoxBytes.size) break
            if (type != "udta") {
                out.write(moovBoxBytes, pos, size)
            }
            pos += size
        }
        return out.toByteArray()
    }

    private fun shiftChunkOffsetsInBoxList(bytes: ByteArray, delta: Long): ByteArray {
        val mutable = bytes.copyOf()
        shiftRecursive(mutable, 0, mutable.size, delta)
        return mutable
    }

    private fun shiftRecursive(data: ByteArray, start: Int, end: Int, delta: Long) {
        var pos = start
        while (pos + 8 <= end) {
            val size = ByteBuffer.wrap(data, pos, 4).order(ByteOrder.BIG_ENDIAN).int
            val type = String(data, pos + 4, 4, StandardCharsets.ISO_8859_1)
            if (size < 8 || pos + size > end) break
            when (type) {
                "stco" -> {
                    if (size >= 16) {
                        val count = ByteBuffer.wrap(data, pos + 12, 4).order(ByteOrder.BIG_ENDIAN).int
                        val buf = ByteBuffer.wrap(data, pos + 16, (size - 16).coerceAtLeast(0))
                            .slice()
                            .order(ByteOrder.BIG_ENDIAN)
                        for (i in 0 until count) {
                            val idx = i * 4
                            if (idx + 4 <= buf.capacity()) {
                                val oldOffset = buf.getInt(idx).toLong() and 0xFFFFFFFFL
                                buf.putInt(idx, (oldOffset + delta).toInt())
                            }
                        }
                    }
                }
                "co64" -> {
                    if (size >= 16) {
                        val count = ByteBuffer.wrap(data, pos + 12, 4).order(ByteOrder.BIG_ENDIAN).int
                        val buf = ByteBuffer.wrap(data, pos + 16, (size - 16).coerceAtLeast(0))
                            .slice()
                            .order(ByteOrder.BIG_ENDIAN)
                        for (i in 0 until count) {
                            val idx = i * 8
                            if (idx + 8 <= buf.capacity()) {
                                val oldOffset = buf.getLong(idx)
                                buf.putLong(idx, oldOffset + delta)
                            }
                        }
                    }
                }
                in CONTAINER_BOXES -> {
                    shiftRecursive(data, pos + 8, pos + size, delta)
                }
            }
            pos += size
        }
    }

    private fun buildUdtaBox(draft: SongMetadataDraft): ByteArray {
        val ilstOut = ByteArrayOutputStream()

        fun writeUtf8Atom(atomCode: ByteArray, value: String) {
            val trimmed = value.trim()
            if (trimmed.isEmpty()) return
            val textBytes = trimmed.toByteArray(StandardCharsets.UTF_8)
            val dataPayload = ByteArrayOutputStream(8 + textBytes.size)
            dataPayload.write(byteArrayOf(0, 0, 0, 1)) // UTF-8 data type indicator = 1
            dataPayload.write(byteArrayOf(0, 0, 0, 0)) // locale
            dataPayload.write(textBytes)
            val dataBox = wrapBox("data", dataPayload.toByteArray())
            ilstOut.write(wrapBoxBytes(atomCode, dataBox))
        }

        // Apple ISO-8859-1 © prefix is 0xA9
        val copyChar = 0xA9.toByte()
        writeUtf8Atom(byteArrayOf(copyChar, 'n'.code.toByte(), 'a'.code.toByte(), 'm'.code.toByte()), draft.title)
        writeUtf8Atom(byteArrayOf(copyChar, 'A'.code.toByte(), 'R'.code.toByte(), 'T'.code.toByte()), draft.artist)
        writeUtf8Atom(byteArrayOf(copyChar, 'a'.code.toByte(), 'l'.code.toByte(), 'b'.code.toByte()), draft.album)
        writeUtf8Atom("aART".toByteArray(StandardCharsets.ISO_8859_1), draft.albumArtist)
        writeUtf8Atom(byteArrayOf(copyChar, 'd'.code.toByte(), 'a'.code.toByte(), 'y'.code.toByte()), draft.year.take(4))
        writeUtf8Atom(byteArrayOf(copyChar, 'g'.code.toByte(), 'e'.code.toByte(), 'n'.code.toByte()), draft.genre)

        // Track number (trkn)
        val trackInt = draft.trackNumber.trim().substringBefore('/').toIntOrNull()
        val totalTracksInt = draft.trackNumber.trim().substringAfter('/', "").toIntOrNull() ?: 0
        if (trackInt != null && trackInt > 0) {
            val trknPayload = ByteBuffer.allocate(16).order(ByteOrder.BIG_ENDIAN).apply {
                putInt(0) // binary data type = 0
                putInt(0) // locale
                putShort(0)
                putShort(trackInt.toShort())
                putShort(totalTracksInt.toShort())
                putShort(0)
            }.array()
            val dataBox = wrapBox("data", trknPayload)
            ilstOut.write(wrapBox("trkn", dataBox))
        }

        // Embedded artwork (covr)
        val art = draft.coverArtJpeg
        if (art != null && art.isNotEmpty() && !draft.coverArtRemoved) {
            val isPng = art.size >= 4 &&
                art[0] == 0x89.toByte() && art[1] == 0x50.toByte() &&
                art[2] == 0x4E.toByte() && art[3] == 0x47.toByte()
            val imageType = if (isPng) 14 else 13 // 13 = JPEG, 14 = PNG
            val covrPayload = ByteArrayOutputStream(8 + art.size)
            covrPayload.write(byteArrayOf(0, 0, 0, imageType.toByte()))
            covrPayload.write(byteArrayOf(0, 0, 0, 0))
            covrPayload.write(art)
            val dataBox = wrapBox("data", covrPayload.toByteArray())
            ilstOut.write(wrapBox("covr", dataBox))
        }

        val ilstBox = wrapBox("ilst", ilstOut.toByteArray())

        // hdlr box inside meta ('mdirappl')
        val hdlrPayload = ByteBuffer.allocate(26).order(ByteOrder.BIG_ENDIAN).apply {
            putInt(0) // version + flags
            putInt(0) // pre_defined
            put("mdir".toByteArray(StandardCharsets.ISO_8859_1))
            put("appl".toByteArray(StandardCharsets.ISO_8859_1))
            putInt(0)
            putInt(0)
            putShort(0)
        }.array()
        val hdlrBox = wrapBox("hdlr", hdlrPayload)

        val metaPayload = ByteArrayOutputStream()
        metaPayload.write(byteArrayOf(0, 0, 0, 0)) // FullBox version + flags
        metaPayload.write(hdlrBox)
        metaPayload.write(ilstBox)
        val metaBox = wrapBox("meta", metaPayload.toByteArray())

        return wrapBox("udta", metaBox)
    }

    private fun wrapBox(type: String, payload: ByteArray): ByteArray =
        wrapBoxBytes(type.toByteArray(StandardCharsets.ISO_8859_1), payload)

    private fun wrapBoxBytes(typeBytes: ByteArray, payload: ByteArray): ByteArray {
        require(typeBytes.size == 4)
        val totalSize = 8 + payload.size
        return ByteBuffer.allocate(totalSize).order(ByteOrder.BIG_ENDIAN).apply {
            putInt(totalSize)
            put(typeBytes)
            put(payload)
        }.array()
    }
}
