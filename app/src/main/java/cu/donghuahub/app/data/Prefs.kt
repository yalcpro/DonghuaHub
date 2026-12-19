package cu.donghuahub.app.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

private val Context.dataStore by preferencesDataStore(name = "settings")

data class Settings(
    val wifiOnly: Boolean = true,
    val quality: Int = 720,
    val maxParallel: Int = 2,
    val defaultHour: Int = 10,
    val defaultMinute: Int = 0,
    val extraBlocked: String = "",
    val theme: String = "SYSTEM", // SYSTEM | LIGHT | DARK
    val dynamicColor: Boolean = false,
    val downloadTree: String = "",       // URI de carpeta elegida (vacío = Download/DonghuaHub)
    val seriesFolders: Boolean = true,   // una carpeta por serie
    val notifyNew: Boolean = true,       // avisar de capítulos nuevos de las series seguidas
)

@Singleton
class Prefs @Inject constructor(@ApplicationContext private val ctx: Context) {
    private val kWifi = booleanPreferencesKey("wifi_only")
    private val kQuality = intPreferencesKey("quality")
    private val kParallel = intPreferencesKey("max_parallel")
    private val kHour = intPreferencesKey("default_hour")
    private val kMinute = intPreferencesKey("default_minute")
    private val kBlocked = stringPreferencesKey("extra_blocked")
    private val kTheme = stringPreferencesKey("theme")
    private val kDynamic = booleanPreferencesKey("dynamic_color")
    private val kTree = stringPreferencesKey("download_tree")
    private val kSeriesFolders = booleanPreferencesKey("series_folders")
    private val kNotify = booleanPreferencesKey("notify_new")

    val settings: Flow<Settings> = ctx.dataStore.data.map { p ->
        Settings(
            wifiOnly = p[kWifi] ?: true,
            quality = p[kQuality] ?: 720,
            maxParallel = p[kParallel] ?: 2,
            defaultHour = p[kHour] ?: 10,
            defaultMinute = p[kMinute] ?: 0,
            extraBlocked = p[kBlocked] ?: "",
            theme = p[kTheme] ?: "SYSTEM",
            dynamicColor = p[kDynamic] ?: false,
            downloadTree = p[kTree] ?: "",
            seriesFolders = p[kSeriesFolders] ?: true,
            notifyNew = p[kNotify] ?: true,
        )
    }

    suspend fun current(): Settings = settings.first()

    suspend fun setWifiOnly(v: Boolean) = ctx.dataStore.edit { it[kWifi] = v }
    suspend fun setQuality(v: Int) = ctx.dataStore.edit { it[kQuality] = v }
    suspend fun setMaxParallel(v: Int) = ctx.dataStore.edit { it[kParallel] = v.coerceIn(1, 4) }
    suspend fun setDefaultTime(h: Int, m: Int) = ctx.dataStore.edit { it[kHour] = h; it[kMinute] = m }
    suspend fun setExtraBlocked(v: String) = ctx.dataStore.edit { it[kBlocked] = v }
    suspend fun setTheme(v: String) = ctx.dataStore.edit { it[kTheme] = v }
    suspend fun setDynamicColor(v: Boolean) = ctx.dataStore.edit { it[kDynamic] = v }
    suspend fun setDownloadTree(v: String) = ctx.dataStore.edit { it[kTree] = v }
    suspend fun setSeriesFolders(v: Boolean) = ctx.dataStore.edit { it[kSeriesFolders] = v }
    suspend fun setNotifyNew(v: Boolean) = ctx.dataStore.edit { it[kNotify] = v }

    // --- Fuentes: activar/desactivar y configuración editable ---
    private val kCustom = stringPreferencesKey("custom_sources")
    fun customSources(p: Preferences): String = p[kCustom] ?: "[]"
    suspend fun setCustomSources(json: String) = ctx.dataStore.edit { it[kCustom] = json }

    private fun enKey(id: String) = booleanPreferencesKey("src_en_$id")
    private fun cfgKey(id: String) = stringPreferencesKey("src_cfg_$id")

    val raw: Flow<Preferences> = ctx.dataStore.data

    fun sourceEnabled(p: Preferences, id: String): Boolean = p[enKey(id)] ?: true
    fun sourceConfig(p: Preferences, id: String): String? = p[cfgKey(id)]

    suspend fun setSourceEnabled(id: String, v: Boolean) = ctx.dataStore.edit { it[enKey(id)] = v }
    suspend fun setSourceConfig(id: String, json: String?) = ctx.dataStore.edit {
        if (json == null) it.remove(cfgKey(id)) else it[cfgKey(id)] = json
    }
}
