package cu.donghuahub.app.source

import android.content.Context
import cu.donghuahub.app.data.Prefs
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import javax.inject.Inject
import javax.inject.Singleton

data class SourceInfo(val id: String, val name: String, val enabled: Boolean, val configJson: String)

@Singleton
class SourceRegistry @Inject constructor(
    @ApplicationContext private val ctx: Context,
    private val http: Http,
    private val prefs: Prefs,
) {
    private val defaults: List<JSONObject> by lazy {
        val txt = ctx.assets.open("sources.json").bufferedReader().use { it.readText() }
        val arr = JSONArray(txt)
        (0 until arr.length()).map { arr.getJSONObject(it) }
    }

    fun defaultJson(id: String): String =
        defaults.first { it.getString("id") == id }.toString(2)

    private fun build(cfg: SourceConfig): Source =
        if (cfg.id == "seriesdonghua") SeriesDonghuaSource(cfg, http) else MundoDonghuaSource(cfg, http)

    private fun configFor(base: JSONObject, override: String?): SourceConfig {
        if (override != null) {
            runCatching { return SourceConfig.fromJson(JSONObject(override)) }
        }
        return SourceConfig.fromJson(base)
    }

    suspend fun infos(): List<SourceInfo> = withContext(Dispatchers.IO) {
        val p = prefs.raw.first()
        defaults.map { d ->
            val id = d.getString("id")
            val override = prefs.sourceConfig(p, id)
            SourceInfo(
                id = id,
                name = d.optString("name", id),
                enabled = prefs.sourceEnabled(p, id),
                configJson = override ?: d.toString(2),
            )
        }
    }

    suspend fun all(): List<Source> = withContext(Dispatchers.IO) {
        val p = prefs.raw.first()
        defaults.map { d -> build(configFor(d, prefs.sourceConfig(p, d.getString("id")))) }
    }

    suspend fun enabled(): List<Source> = withContext(Dispatchers.IO) {
        val p = prefs.raw.first()
        defaults
            .filter { prefs.sourceEnabled(p, it.getString("id")) }
            .map { d -> build(configFor(d, prefs.sourceConfig(p, d.getString("id")))) }
    }

    suspend fun get(id: String): Source? = all().firstOrNull { it.id == id }

    /** Valida un JSON de configuración antes de guardarlo. Devuelve null si es válido. */
    fun validate(json: String): String? = try {
        val cfg = SourceConfig.fromJson(JSONObject(json))
        Regex(cfg.seriesHref); Regex(cfg.episodeHref); Regex(cfg.genreHref)
        null
    } catch (e: Exception) {
        e.message ?: "JSON inválido"
    }
}
