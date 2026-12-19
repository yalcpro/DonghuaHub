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

data class SourceInfo(
    val id: String,
    val name: String,
    val enabled: Boolean,
    val configJson: String,
    val custom: Boolean = false,
)

@Singleton
class SourceRegistry @Inject constructor(
    @ApplicationContext private val ctx: Context,
    private val http: Http,
    private val prefs: Prefs,
) {
    private val builtin: List<JSONObject> by lazy {
        val txt = ctx.assets.open("sources.json").bufferedReader().use { it.readText() }
        val arr = JSONArray(txt)
        (0 until arr.length()).map { arr.getJSONObject(it) }
    }

    private fun customs(p: androidx.datastore.preferences.core.Preferences): List<JSONObject> = runCatching {
        val arr = JSONArray(prefs.customSources(p))
        (0 until arr.length()).map { arr.getJSONObject(it) }
    }.getOrDefault(emptyList())

    fun defaultJson(id: String): String =
        (builtin.firstOrNull { it.getString("id") == id } ?: builtin.first()).toString(2)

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
        val cus = customs(p)
        (builtin.map { it to false } + cus.map { it to true }).map { (d, custom) ->
            val id = d.getString("id")
            val override = prefs.sourceConfig(p, id)
            SourceInfo(
                id = id,
                name = d.optString("name", id),
                enabled = prefs.sourceEnabled(p, id),
                configJson = override ?: d.toString(2),
                custom = custom,
            )
        }
    }

    suspend fun all(): List<Source> = withContext(Dispatchers.IO) {
        val p = prefs.raw.first()
        (builtin + customs(p)).map { d -> build(configFor(d, prefs.sourceConfig(p, d.getString("id")))) }
    }

    suspend fun enabled(): List<Source> = withContext(Dispatchers.IO) {
        val p = prefs.raw.first()
        (builtin + customs(p))
            .filter { prefs.sourceEnabled(p, it.getString("id")) }
            .map { d -> build(configFor(d, prefs.sourceConfig(p, d.getString("id")))) }
    }

    suspend fun get(id: String): Source? = all().firstOrNull { it.id == id }

    /** Plantilla de fuente nueva a partir del nombre y la dirección del sitio. */
    fun template(name: String, baseUrl: String): String {
        val id = "custom_" + cu.donghuahub.app.data.Norm.slugify(name).replace('-', '_')
        return JSONObject()
            .put("id", id).put("name", name.trim()).put("baseUrl", baseUrl.trim().trimEnd('/'))
            .put("manual", true)
            .put("lists", JSONObject().put("EMISION", "/").put("FINALIZADO", "/").put("TODOS", "/"))
            .put("latest", "/").put("pageParam", "page")
            .put("seriesHref", "^/([a-z0-9][a-z0-9-]*)/?\$")
            .put("episodeHref", "^/([a-z0-9-]+)-episodio-(\\d+)/?\$")
            .put("episodeSlugGroup", 1).put("episodeNumGroup", 2)
            .put("detailPath", "/{slug}/")
            .put("genreHref", "^\$a").put("genreUrl", "").put("searchUrl", "")
            .put("coverSelectors", JSONArray().put("meta[property=og:image]"))
            .put("excludeSlugs", JSONArray())
            .toString(2)
    }

    /** Añade (o reemplaza) una fuente personalizada. Devuelve un error o null. */
    suspend fun addCustom(json: String): String? {
        validate(json)?.let { return it }
        val o = JSONObject(json)
        val id = o.getString("id")
        if (builtin.any { it.getString("id") == id }) return "Ese identificador ya existe"
        val p = prefs.raw.first()
        val list = customs(p).filter { it.getString("id") != id } + o
        prefs.setCustomSources(JSONArray(list).toString())
        prefs.setSourceEnabled(id, true)
        return null
    }

    suspend fun removeCustom(id: String) {
        val p = prefs.raw.first()
        prefs.setCustomSources(JSONArray(customs(p).filter { it.getString("id") != id }).toString())
    }

    /** Valida un JSON de configuración antes de guardarlo. Devuelve null si es válido. */
    fun validate(json: String): String? = try {
        val cfg = SourceConfig.fromJson(JSONObject(json))
        Regex(cfg.seriesHref); Regex(cfg.episodeHref); Regex(cfg.genreHref)
        require(cfg.baseUrl.startsWith("http")) { "La dirección debe empezar por http:// o https://" }
        null
    } catch (e: Exception) {
        e.message ?: "JSON inválido"
    }
}
