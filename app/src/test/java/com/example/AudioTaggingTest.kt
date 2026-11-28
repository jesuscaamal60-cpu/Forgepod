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
}
