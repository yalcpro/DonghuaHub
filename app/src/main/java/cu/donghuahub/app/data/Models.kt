package cu.donghuahub.app.data

import androidx.room.Entity
import androidx.room.PrimaryKey
import java.text.Normalizer

enum class CatalogKind { EMISION, FINALIZADO, PELICULA, TODOS }

object SerieType {
    const val SERIE = "SERIE"
    const val PELICULA = "PELICULA"

    private val movieRe = Regex("""(?i)\b(movie|pel[ií]cula|film)\b""")
    fun fromTitle(t: String) = if (movieRe.containsMatchIn(t)) PELICULA else SERIE
}

object Status {
    const val EMISION = "EMISION"
    const val FINALIZADO = "FINALIZADO"
    const val UNKNOWN = "UNKNOWN"
}

object Dl {
    const val QUEUED = "QUEUED"
    const val RESOLVING = "RESOLVING"
    const val DOWNLOADING = "DOWNLOADING"
    const val MERGING = "MERGING"
    const val PAUSED = "PAUSED"
    const val DONE = "DONE"
    const val FAILED = "FAILED"
    const val WAITING_WIFI = "WAITING_WIFI"

    val ACTIVE = setOf(RESOLVING, DOWNLOADING, MERGING)
    val PENDING = setOf(QUEUED, WAITING_WIFI)
}

object FollowMode {
    const val ALERT = "ALERT"
    const val AUTO = "AUTO"
}

object Norm {
    private val marks = Regex("\\p{Mn}+")

    /** Clave para agrupar la misma serie entre fuentes: minúsculas, sin tildes ni símbolos. */
    fun of(title: String): String =
        Normalizer.normalize(title, Normalizer.Form.NFD)
            .replace(marks, "")
            .lowercase()
            .replace(Regex("[^a-z0-9]"), "")

    fun slugify(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD)
            .replace(marks, "")
            .lowercase()
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')

    fun prettySlug(slug: String): String =
        slug.split('-', '_').filter { it.isNotBlank() }
            .joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
}

// ---------- Entidades Room ----------

@Entity(tableName = "series")
data class SerieEntity(
    @PrimaryKey val key: String,          // "$sourceId:$slug"
    val sourceId: String,
    val slug: String,
    val title: String,
    val norm: String,
    val cover: String?,
    val url: String,
    val status: String = Status.UNKNOWN,
    val updatedAt: Long = 0L,
    val type: String = SerieType.SERIE,
)

@Entity(tableName = "details")
data class DetailEntity(
    @PrimaryKey val serieKey: String,
    val norm: String,
    val synopsis: String?,
    val status: String,
    val genres: String?,
    val cover: String?,
    val fetchedAt: Long,
)

@Entity(tableName = "episodes", primaryKeys = ["serieKey", "number"])
data class EpisodeEntity(
    val serieKey: String,
    val norm: String,
    val sourceId: String,
    val number: Int,
    val url: String,
    val dateMillis: Long,
    val limited: Boolean,
)

@Entity(tableName = "downloads")
data class DownloadEntity(
    @PrimaryKey val id: String,           // "$norm#$number"
    val norm: String,
    val serieTitle: String,
    val cover: String?,
    val number: Int,
    val urlsJson: String,                 // {"sourceId":"episodeUrl", ...}
    val status: String,
    val progress: Float = 0f,
    val bytesDone: Long = 0L,
    val bytesTotal: Long = 0L,
    val speed: Long = 0L,
    val error: String? = null,
    val outputUri: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val positionMs: Long = 0L,
)

@Entity(tableName = "follows")
data class FollowEntity(
    @PrimaryKey val norm: String,
    val title: String,
    val cover: String?,
    val mode: String = FollowMode.ALERT,
    val daysMask: Int = 0,                // bit0=Lun ... bit6=Dom; 0 = solo revisión periódica
    val hour: Int = 10,
    val minute: Int = 0,
    val retryEveryMin: Int = 30,
    val retryHours: Int = 6,
    val lastKnown: Int = 0,
    val lastCheck: Long = 0L,
    val enabled: Boolean = true,
)

@Entity(tableName = "watched", primaryKeys = ["norm", "number"])
data class WatchedEntity(val norm: String, val number: Int)

// ---------- Modelos de scraping ----------

data class ParsedSerie(val slug: String, val title: String, val cover: String?, val url: String)

data class ParsedEpisode(val number: Int, val url: String, val dateMillis: Long, val limited: Boolean)

data class ParsedDetail(
    val title: String,
    val cover: String?,
    val synopsis: String?,
    val status: String,
    val genres: List<String>,
    val episodes: List<ParsedEpisode>,
)

data class LatestEpisode(
    val sourceId: String,
    val slug: String,
    val serieTitle: String,
    val number: Int,
    val url: String,
    val dateMillis: Long,
    val cover: String?,
    val limited: Boolean,
)

// ---------- Modelos de UI ----------

data class SerieGroup(
    val norm: String,
    val title: String,
    val cover: String?,
    val status: String,
    val entries: List<SerieEntity>,
    val type: String = SerieType.SERIE,
)

data class EpisodeUi(
    val number: Int,
    val urls: Map<String, String>,
    val dateMillis: Long,
    val limited: Boolean,
    val download: DownloadEntity?,
    val watched: Boolean,
)
