package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.ArtworkResolution
import com.example.model.IPodModel
import com.example.model.IPodPreferences
import com.example.model.OutputAudioFormat
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.podForgeDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "podforge_preferences"
)

class PreferencesRepository(private val context: Context) {

    private object Keys {
        val IPOD_MODEL = stringPreferencesKey("ipod_model")
        val OUTPUT_FORMAT = stringPreferencesKey("output_format")
        val SAMPLE_RATE_HZ = intPreferencesKey("sample_rate_hz")
        val ARTWORK_RES = stringPreferencesKey("artwork_resolution")
        val ORGANIZE_BY_ARTIST_ALBUM = booleanPreferencesKey("organize_by_artist_album")
        val DARK_THEME = booleanPreferencesKey("dark_theme")
    }

    val preferencesFlow: Flow<IPodPreferences> = context.podForgeDataStore.data.map { prefs ->
        val model = prefs[Keys.IPOD_MODEL]?.let { name ->
            IPodModel.entries.firstOrNull { it.name == name }
        } ?: IPodModel.CLASSIC_5G_7G

        val format = prefs[Keys.OUTPUT_FORMAT]?.let { name ->
            OutputAudioFormat.entries.firstOrNull { it.name == name }
        } ?: OutputAudioFormat.AAC_320

        val sampleRate = prefs[Keys.SAMPLE_RATE_HZ] ?: 44_100
        val artworkRes = prefs[Keys.ARTWORK_RES]?.let { name ->
            ArtworkResolution.entries.firstOrNull { it.name == name }
        } ?: ArtworkResolution.PX_800
        val organizeByArtistAlbum = prefs[Keys.ORGANIZE_BY_ARTIST_ALBUM] ?: true
        val darkTheme = prefs[Keys.DARK_THEME] ?: true

        IPodPreferences(
            iPodModel = model,
            defaultOutputFormat = format,
            targetSampleRateHz = sampleRate,
            artworkResolution = artworkRes,
            organizeByArtistAlbum = organizeByArtistAlbum,
            darkTheme = darkTheme
        )
    }

    suspend fun setIPodModel(model: IPodModel) {
        context.podForgeDataStore.edit { it[Keys.IPOD_MODEL] = model.name }
    }

    suspend fun setDefaultOutputFormat(format: OutputAudioFormat) {
        context.podForgeDataStore.edit { it[Keys.OUTPUT_FORMAT] = format.name }
    }

    suspend fun setSampleRateHz(sampleRateHz: Int) {
        context.podForgeDataStore.edit { it[Keys.SAMPLE_RATE_HZ] = sampleRateHz }
    }

    suspend fun setArtworkResolution(resolution: ArtworkResolution) {
        context.podForgeDataStore.edit { it[Keys.ARTWORK_RES] = resolution.name }
    }

    suspend fun setOrganizeByArtistAlbum(enabled: Boolean) {
        context.podForgeDataStore.edit { it[Keys.ORGANIZE_BY_ARTIST_ALBUM] = enabled }
    }

    suspend fun setDarkTheme(enabled: Boolean) {
        context.podForgeDataStore.edit { it[Keys.DARK_THEME] = enabled }
    }
}
