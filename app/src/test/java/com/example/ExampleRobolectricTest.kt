package com.example

import android.content.Context
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.example.data.MusicLibraryRepository
import com.example.model.CompatibilityStatus
import com.example.model.SongItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("PodForge", appName)
  }

  @Test
  fun `enrichConvertedFlags marks original matching podforge export and persisted uri`() {
    val originalFlac = SongItem(
      id = 1L,
      contentUri = Uri.parse("content://media/external/audio/media/1"),
      displayName = "track.flac",
      title = "Oye Mi Amor",
      artist = "Maná",
      album = "¿Dónde Jugarán Los Niños?",
      formatLabel = "FLAC",
      hasEmbeddedArt = true,
      isPodForgeExport = false,
      compatibilityStatus = CompatibilityStatus.NEEDS_CONVERSION
    )
    val convertedM4a = SongItem(
      id = 2L,
      contentUri = Uri.parse("content://media/external/audio/media/2"),
      displayName = "01 - Oye Mi Amor.m4a",
      title = "Oye Mi Amor",
      artist = "Maná",
      album = "¿Dónde Jugarán Los Niños?",
      formatLabel = "M4A",
      hasEmbeddedArt = true,
      isPodForgeExport = true,
      compatibilityStatus = CompatibilityStatus.COMPATIBLE
    )
    val unconvertedOgg = SongItem(
      id = 3L,
      contentUri = Uri.parse("content://media/external/audio/media/3"),
      displayName = "pending.ogg",
      title = "Rayando el Sol",
      artist = "Maná",
      album = "Falta Amor",
      formatLabel = "OGG",
      hasEmbeddedArt = true,
      isPodForgeExport = false,
      compatibilityStatus = CompatibilityStatus.NEEDS_CONVERSION
    )
    val missingInfoMp3 = SongItem(
      id = 4L,
      contentUri = Uri.parse("content://media/external/audio/media/4"),
      displayName = "unknown.mp3",
      title = "unknown",
      artist = "Artista desconocido",
      album = "Sencillos",
      formatLabel = "MP3",
      hasEmbeddedArt = false,
      hasMissingTitle = true,
      compatibilityStatus = CompatibilityStatus.NEEDS_OPTIMIZATION
    )

    val enriched = MusicLibraryRepository.enrichConvertedFlags(
      songs = listOf(originalFlac, convertedM4a, unconvertedOgg, missingInfoMp3),
      persistedKeys = emptySet()
    )

    assertTrue(enriched[0].isConvertedSource)
    assertTrue(enriched[0].isConvertedOrExport)
    assertFalse(enriched[0].isIPodCompatibleAudio)
    assertTrue(enriched[0].shouldHideWhenHidingConverted)
    assertFalse(enriched[0].isUnconvertedPending)

    assertTrue(enriched[1].isPodForgeExport)
    assertTrue(enriched[1].isConvertedOrExport)
    assertTrue(enriched[1].isIPodCompatibleAudio)
    assertFalse(enriched[1].shouldHideWhenHidingConverted)

    assertFalse(enriched[2].isConvertedOrExport)
    assertFalse(enriched[2].isIPodCompatibleAudio)
    assertFalse(enriched[2].shouldHideWhenHidingConverted)
    assertTrue(enriched[2].isUnconvertedPending)
    assertTrue(enriched[2].isPendingOrMissingInfo)

    assertFalse(enriched[3].isConvertedOrExport)
    assertTrue(enriched[3].isIPodCompatibleAudio)
    assertFalse(enriched[3].shouldHideWhenHidingConverted)
    assertFalse(enriched[3].isUnconvertedPending)
    assertTrue(enriched[3].hasMissingInfo)
    assertTrue(enriched[3].isPendingOrMissingInfo)
  }

  @Test
  fun `converted podforge track missing album or art stays visible and enters Pendientes`() {
    val convertedMissingArt = SongItem(
      id = 10L,
      contentUri = Uri.parse("content://media/external/audio/media/10"),
      displayName = "Pista.m4a",
      title = "Pista",
      artist = "Artista desconocido",
      album = "Álbum desconocido",
      formatLabel = "ALAC",
      hasEmbeddedArt = false,
      isPodForgeExport = true,
      compatibilityStatus = CompatibilityStatus.NEEDS_OPTIMIZATION
    )

    assertTrue(convertedMissingArt.isIPodCompatibleAudio)
    assertFalse(convertedMissingArt.shouldHideWhenHidingConverted)
    assertTrue(convertedMissingArt.hasMissingArtist)
    assertTrue(convertedMissingArt.hasMissingAlbum)
    assertTrue(convertedMissingArt.hasMissingInfo)
    assertTrue(convertedMissingArt.isPendingOrMissingInfo)
    assertEquals(listOf("artista", "álbum", "carátula"), convertedMissingArt.missingInfoLabels)
  }
}
