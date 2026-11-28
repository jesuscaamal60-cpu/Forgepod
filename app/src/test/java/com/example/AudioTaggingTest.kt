package com.example

import com.example.audio.Id3v23TagCodec
import com.example.audio.Mp4AtomTagger
import com.example.model.SongMetadataDraft
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

class AudioTaggingTest {

    @Test
    fun id3v23RoundTrip_preservesSpanishTagsAndArtworkAndAudioFrames() {
        val tempMp3 = File.createTempFile("test_", ".mp3")
        try {
            val fakeMpegAudio = byteArrayOf(0xFF.toByte(), 0xFB.toByte(), 0x90.toByte(), 0x64, 0x11, 0x22, 0x33)
            tempMp3.writeBytes(fakeMpegAudio)

            val fakeJpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x00, 0x10)
            val draft = SongMetadataDraft(
                title = "Canción de Otoño",
                artist = "Café Tacvba",
                album = "Reves / Yo Soy",
                albumArtist = "Café Tacvba",
                trackNumber = "3/12",
                year = "1999",
                genre = "Rock Alternativo",
                coverArtJpeg = fakeJpeg
            )

            Id3v23TagCodec.writeTagsToMp3(tempMp3, draft)
            val parsed = Id3v23TagCodec.readTagsFromMp3(tempMp3)

            assertNotNull(parsed)
            assertEquals("Canción de Otoño", parsed!!.title)
            assertEquals("Café Tacvba", parsed.artist)
            assertEquals("Reves / Yo Soy", parsed.album)
            assertEquals("Café Tacvba", parsed.albumArtist)
            assertEquals("3/12", parsed.trackNumber)
            assertEquals("1999", parsed.year)
            assertEquals("Rock Alternativo", parsed.genre)
            assertArrayEquals(fakeJpeg, parsed.coverArt)

            // Verify MPEG audio bytes are intact at the end of the file
            val allBytes = tempMp3.readBytes()
            val tail = allBytes.copyOfRange(allBytes.size - fakeMpegAudio.size, allBytes.size)
            assertArrayEquals(fakeMpegAudio, tail)
        } finally {
            tempMp3.delete()
        }
    }

    @Test
    fun mp4AtomTagger_shiftsStcoOffsetsWhenMoovPrecedesMdat() {
        val tempM4a = File.createTempFile("test_", ".m4a")
        try {
            // Minimal MP4: ftyp + moov (containing trak -> mdia -> minf -> stbl -> stco pointing to mdat) + mdat
            fun box(type: String, payload: ByteArray): ByteArray {
                val bb = ByteBuffer.allocate(8 + payload.size).order(ByteOrder.BIG_ENDIAN)
                bb.putInt(8 + payload.size)
                bb.put(type.toByteArray(StandardCharsets.ISO_8859_1))
                bb.put(payload)
                return bb.array()
            }

            val ftyp = box("ftyp", ByteArray(8))
            val initialStcoOffset = 80 // placeholder
            val stcoPayload = ByteBuffer.allocate(12).order(ByteOrder.BIG_ENDIAN).apply {
                putInt(0) // version + flags
                putInt(1) // entry count
                putInt(initialStcoOffset)
            }.array()
            val stco = box("stco", stcoPayload)
            val stbl = box("stbl", stco)
            val minf = box("minf", stbl)
            val mdia = box("mdia", minf)
            val trak = box("trak", mdia)
            val moov = box("moov", trak)
            val mdatStartBefore = ftyp.size + moov.size
            // Patch stco with exact mdat data offset (mdatStartBefore + 8)
            val realMdatDataOffsetBefore = mdatStartBefore + 8
            val patchedStcoPayload = ByteBuffer.allocate(12).order(ByteOrder.BIG_ENDIAN).apply {
                putInt(0)
                putInt(1)
                putInt(realMdatDataOffsetBefore)
            }.array()
            val moovPatched = box("moov", box("trak", box("mdia", box("minf", box("stbl", box("stco", patchedStcoPayload))))))
            val mdat = box("mdat", byteArrayOf(0x01, 0x02, 0x03, 0x04))

            tempM4a.writeBytes(ftyp + moovPatched + mdat)

            val draft = SongMetadataDraft(
                title = "Música Maestra",
                artist = "Artista iPod",
                album = "Álbum HD",
                albumArtist = "Artista iPod",
                trackNumber = "1",
                year = "2026",
                genre = "Electrónica",
                coverArtJpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte())
            )
            Mp4AtomTagger.writeTagsToM4a(tempM4a, draft)

            val resultBytes = tempM4a.readBytes()
            val resultStr = String(resultBytes, StandardCharsets.ISO_8859_1)
            assertTrue(resultStr.contains("covr"))
            assertTrue(resultStr.contains("aART"))

            // Locate new mdat position and verify stco points to mdat + 8
            val mdatIdx = resultStr.indexOf("mdat") - 4
            assertTrue(mdatIdx > ftyp.size)
            val expectedNewDataOffset = mdatIdx + 8

            val stcoIdx = resultStr.indexOf("stco") - 4
            assertTrue(stcoIdx > 0)
            val newStcoValue = ByteBuffer.wrap(resultBytes, stcoIdx + 16, 4).order(ByteOrder.BIG_ENDIAN).int
            assertEquals(expectedNewDataOffset, newStcoValue)
        } finally {
            tempM4a.delete()
        }
    }

    @Test
    fun buildOrganizedDestination_createsArtistAndAlbumFolders() {
        val draft = SongMetadataDraft(
            title = "Canción: Especial?",
            artist = "Soda Stereo",
            album = "Signos / Remaster.",
            albumArtist = "Soda Stereo",
            trackNumber = "4/8",
            year = "1986",
            genre = "Rock",
            coverArtJpeg = null
        )

        val organized = com.example.data.MusicLibraryRepository.buildOrganizedDestination(
            draft = draft,
            extension = "m4a",
            organizeByArtistAlbum = true
        )

        assertEquals("PodForge/Soda Stereo/Signos _ Remaster", organized.subFolderPath)
        assertEquals("04 - Canción_ Especial_.m4a", organized.fileName)
    }

    @Test
    fun alacMp4Writer_encodesValidAlacAtomsAndSurvivesTagging() {
        val tempDir = java.nio.file.Files.createTempDirectory("alac_test_").toFile()
        val outM4a = File(tempDir, "test_alac.m4a")
        try {
            val totalFrames = 4096 + 404 // 1 full ALAC packet + 1 partial packet
            val pcm = ByteBuffer.allocate(totalFrames * 4).order(ByteOrder.LITTLE_ENDIAN)
            for (f in 0 until totalFrames) {
                val left = ((f * 17) % 30000 - 15000).toShort()
                val right = ((f * 31) % 30000 - 15000).toShort()
                pcm.putShort(left)
                pcm.putShort(right)
            }
            val pcmBytes = pcm.array()

            val writer = com.example.audio.AlacMp4Writer(sampleRateHz = 44_100, tempDir = tempDir)
            writer.writePcmChunk(pcmBytes.copyOfRange(0, 8192))
            writer.writePcmChunk(pcmBytes.copyOfRange(8192, pcmBytes.size))
            writer.finish(outM4a)

            assertTrue(outM4a.exists() && outM4a.length() > 18_000)

            // Tag with Mp4AtomTagger (inserts udta + cover art, shifts stco offsets)
            val draft = SongMetadataDraft(
                title = "Prueba ALAC",
                artist = "Café Tacvba",
                album = "Sin Pérdida",
                albumArtist = "Café Tacvba",
                trackNumber = "2/10",
                year = "2026",
                genre = "Rock",
                coverArtJpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte())
            )
            Mp4AtomTagger.writeTagsToM4a(outM4a, draft)

            val m4aBytes = outM4a.readBytes()
            val latin1 = String(m4aBytes, StandardCharsets.ISO_8859_1)
            assertTrue(latin1.startsWith("\u0000\u0000\u0000\u001cftypM4A ") || latin1.contains("ftypM4A "))
            assertTrue(latin1.contains("alac"))
            assertTrue(latin1.contains("covr"))
            assertTrue(latin1.contains("Prueba ALAC"))

            // Verify stco has 2 chunk offsets and first chunk offset starts with ALAC ID_CPE + escapeFlag=1
            val stcoPos = latin1.indexOf("stco") - 4
            assertTrue(stcoPos > 0)
            val entryCount = ByteBuffer.wrap(m4aBytes, stcoPos + 12, 4).order(ByteOrder.BIG_ENDIAN).int
            assertEquals(2, entryCount)

            val firstPacketOffset = ByteBuffer.wrap(m4aBytes, stcoPos + 16, 4).order(ByteOrder.BIG_ENDIAN).int
            val secondPacketOffset = ByteBuffer.wrap(m4aBytes, stcoPos + 20, 4).order(ByteOrder.BIG_ENDIAN).int
            assertTrue(firstPacketOffset > stcoPos)
            assertEquals(16_388, secondPacketOffset - firstPacketOffset)

            // Decode first 2 samples of packet 0 directly from ALAC bitstream:
            // Bit layout: tag(3)=001, inst(4)=0000, unused(12)=0, hasSize(1)=0, shift(2)=0, isNotCompressed(1)=1 -> 23 bits
            var bitCursor = firstPacketOffset * 8
            fun readBits(count: Int): Int {
                var acc = 0
                for (k in 0 until count) {
                    val b = m4aBytes[bitCursor ushr 3].toInt() and 0xFF
                    val bit = (b ushr (7 - (bitCursor and 7))) and 1
                    acc = (acc shl 1) or bit
                    bitCursor++
                }
                return acc
            }
            assertEquals(1, readBits(3)) // ID_CPE
            assertEquals(0, readBits(4)) // instance
            assertEquals(0, readBits(12)) // unused
            assertEquals(0, readBits(1)) // hasSize = 0 (4096 frames)
            assertEquals(0, readBits(2)) // bytesShifted = 0
            assertEquals(1, readBits(1)) // isNotCompressed = 1

            val decodedL0 = readBits(16).toShort()
            val decodedR0 = readBits(16).toShort()
            assertEquals((-15000).toShort(), decodedL0)
            assertEquals((-15000).toShort(), decodedR0)
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
