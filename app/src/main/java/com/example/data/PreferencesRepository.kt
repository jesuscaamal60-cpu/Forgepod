package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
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
        val HIDE_CONVERTED_FILES = booleanPreferencesKey("hide_converted_files")
        val FAST_CONVERSION_MODE = booleanPreferencesKey("fast_conversion_mode")
        val CONVERTED_SOURCE_KEYS = stringSetPreferencesKey("converted_source_keys")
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
        val hideConvertedFiles = prefs[Keys.HIDE_CONVERTED_FILES] ?: true
        val fastConversionMode = prefs[Keys.FAST_CONVERSION_MODE] ?: true
        val darkTheme = prefs[Keys.DARK_THEME] ?: true

        IPodPreferences(
            iPodModel = model,
            defaultOutputFormat = format,
            targetSampleRateHz = sampleRate,
            artworkResolution = artworkRes,
            organizeByArtistAlbum = organizeByArtistAlbum,
            hideConvertedFiles = hideConvertedFiles,
            fastConversionMode = fastConversionMode,
            darkTheme = darkTheme
        )
    }

    val convertedKeysFlow: Flow<Set<String>> = context.podForgeDataStore.data.map { prefs ->
        prefs[Keys.CONVERTED_SOURCE_KEYS] ?: emptySet()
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

    suspend fun setHideConvertedFiles(enabled: Boolean) {
        context.podForgeDataStore.edit { it[Keys.HIDE_CONVERTED_FILES] = enabled }
    }

    suspend fun setFastConversionMode(enabled: Boolean) {
        context.podForgeDataStore.edit { it[Keys.FAST_CONVERSION_MODE] = enabled }
    }

    suspend fun markSongsConverted(keys: Collection<String>) {
        val valid = keys.filter { it.isNotBlank() }
        if (valid.isEmpty()) return
        context.podForgeDataStore.edit { prefs ->
            val current = prefs[Keys.CONVERTED_SOURCE_KEYS] ?: emptySet()
            prefs[Keys.CONVERTED_SOURCE_KEYS] = current + valid
        }
    }

    suspend fun setDarkTheme(enabled: Boolean) {
        context.podForgeDataStore.edit { it[Keys.DARK_THEME] = enabled }
    }
}
