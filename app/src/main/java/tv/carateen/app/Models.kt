package tv.carateen.app

import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer

data class Card(
    val title: String,
    val href: String,
    val poster: String? = null,
    val category: String? = null,
    val episodeCount: Int? = null,
) {
    val source: Source get() = Source.of(href)

    /** Film si la catégorie ou le titre le dit (فيلم / أفلام / movie / film). */
    val isMovie: Boolean
        get() {
            val hay = ((category ?: "") + " " + title).lowercase()
            return hay.contains("فيلم") || hay.contains("أفلام") || hay.contains("افلام") ||
                hay.contains("movie") || hay.contains("film")
        }

    fun toJson(): JSONObject = JSONObject().put("title", title).put("href", href)
        .put("poster", poster ?: "").put("category", category ?: "").put("episodeCount", episodeCount ?: 0)

    companion object {
        fun from(o: JSONObject): Card = Card(
            title = o.optString("title"),
            href = o.optString("href"),
            poster = o.optString("poster").ifBlank { null },
            category = o.optString("category").ifBlank { null },
            episodeCount = o.optInt("episodeCount").takeIf { it > 0 },
        )
    }
}

data class Episode(val title: String, val href: String, val part: String? = null) {
    /** Premier nombre du titre (« الحلقة 12: … » → 12), chiffres arabes inclus. */
    val number: Int?
        get() {
            val s = title.map { ch ->
                when (ch.code) {
                    in 0x0660..0x0669 -> ('0'.code + (ch.code - 0x0660)).toChar()
                    in 0x06F0..0x06F9 -> ('0'.code + (ch.code - 0x06F0)).toChar()
                    else -> ch
                }
            }.joinToString("")
            return Regex("\\d+").find(s)?.value?.toIntOrNull()
        }

    /** Saison déduite de l'adresse (ou de la partie pour les séries regroupées). */
    val season: Pair<String, String>?
        get() {
            part?.let { return "part:$it" to it }
            if (href.contains("franime.fr")) {
                Regex("[?&]s=(\\d+)").find(href)?.let { return "s${it.groupValues[1]}" to "Saison ${it.groupValues[1]}" }
            }
            Regex("/season/(\\d+)/").find(href)?.let { return "s${it.groupValues[1]}" to "Saison ${it.groupValues[1]}" }
            Regex("/catalogue/[^/]+/([^/]+)/episode-\\d+/").find(href)?.let { m ->
                val seg = m.groupValues[1]
                if (seg.startsWith("saison-")) return seg to "Saison " + seg.removePrefix("saison-")
                if (seg in listOf("oav", "ova", "oad")) return seg to seg.uppercase()
                val t = seg.replace(Regex("-episode-\\d+-a-\\d+$"), "").replace("-", " ")
                return seg to t.replaceFirstChar { it.uppercase() }
            }
            return null
        }

    /** Titre sans le suffixe « · Saison N » : la saison est déjà choisie dans le sélecteur de la fiche. */
    val plainTitle: String
        get() {
            if (season == null) return title
            return title.replace(Regex("^(Épisode \\d+) · .+?( \\((?:VOSTFR|VF)\\))?$"), "$1$2")
        }

    fun toJson(): JSONObject = JSONObject().put("title", title).put("href", href).put("part", part ?: "")

    companion object {
        fun from(o: JSONObject) = Episode(o.optString("title"), o.optString("href"), o.optString("part").ifBlank { null })
    }
}

/** Flux repéré dans la page : le lecteur doit envoyer le même Referer et les mêmes cookies. */
data class Stream(val url: String, val referer: String?, val cookie: String?)

data class HistoryItem(
    val key: String, val title: String, val show: String, val showHref: String,
    val poster: String?, val pos: Double, val dur: Double, val date: Long,
)

data class SavedEntry(
    val key: String, val title: String, val show: String, val showHref: String,
    val poster: String?, val isEpisode: Boolean,
) {
    val card: Card get() = Card(if (isEpisode) show else title, showHref, poster)
    val episode: Episode get() = Episode(title, key)

    companion object {
        fun of(e: Episode, show: Card) = SavedEntry(e.href, e.title, show.title, show.href, show.poster, true)
        fun of(c: Card) = SavedEntry(c.href, c.title, c.title, c.href, c.poster, false)
    }
}

data class UserList(val id: String, val name: String, val items: List<SavedEntry>)

object Json {
    fun cards(text: String): List<Card> = parse(text) { Card.from(it) }.filter { it.title.isNotBlank() && it.href.isNotBlank() }
    fun episodes(text: String): List<Episode> = parse(text) { Episode.from(it) }.filter { it.href.isNotBlank() }
    fun cardsToJson(l: List<Card>): String = JSONArray().also { a -> l.forEach { a.put(it.toJson()) } }.toString()
    fun episodesToJson(l: List<Episode>): String = JSONArray().also { a -> l.forEach { a.put(it.toJson()) } }.toString()

    fun <T> parse(text: String, f: (JSONObject) -> T): List<T> = try {
        val a = JSONArray(text)
        (0 until a.length()).map { f(a.getJSONObject(it)) }
    } catch (e: Exception) {
        emptyList()
    }
}

fun String.foldAccents(): String =
    Normalizer.normalize(this, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")

/** Recherche tolérante : tous les mots se retrouvent dans le titre (à une faute près pour les mots de 4 lettres et plus). */
object Fuzzy {
    private fun norm(s: String) = s.foldAccents().lowercase().map { if (it.isLetterOrDigit()) it else ' ' }.joinToString("")

    private fun distance(a: String, b: String): Int {
        if (a.isEmpty()) return b.length
        if (b.isEmpty()) return a.length
        var prev = IntArray(b.length + 1) { it }
        for (i in 1..a.length) {
            val cur = IntArray(b.length + 1)
            cur[0] = i
            for (j in 1..b.length) cur[j] = minOf(prev[j] + 1, cur[j - 1] + 1, prev[j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            prev = cur
        }
        return prev[b.length]
    }

    fun matches(query: String, title: String): Boolean {
        val q = norm(query).split(' ').filter { it.isNotEmpty() }
        if (q.isEmpty()) return true
        val t = norm(title)
        val words = t.split(' ').filter { it.isNotEmpty() }
        return q.all { w ->
            t.contains(w) || (w.length >= 4 && words.any { distance(w, it) <= 1 })
        }
    }
}
