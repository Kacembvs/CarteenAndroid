package tv.carateen.app

import org.json.JSONArray
import org.json.JSONObject

data class Card(
    val title: String,
    val href: String,
    val poster: String,
    val category: String,
    val episodeCount: Int,
)

data class Episode(val title: String, val href: String)

/** Flux repéré dans la page : le lecteur doit envoyer le même Referer et les mêmes cookies. */
data class Stream(val url: String, val referer: String, val cookie: String?)

object Json {
    fun cards(text: String): List<Card> = parse(text) { o ->
        Card(
            title = o.optString("title"),
            href = o.optString("href"),
            poster = o.optString("poster"),
            category = o.optString("category"),
            episodeCount = o.optInt("episodeCount"),
        )
    }.filter { it.title.isNotBlank() && it.href.isNotBlank() }

    fun episodes(text: String): List<Episode> = parse(text) { o ->
        Episode(o.optString("title"), o.optString("href"))
    }.filter { it.href.isNotBlank() }

    fun cardsToJson(list: List<Card>): String {
        val a = JSONArray()
        list.forEach {
            a.put(
                JSONObject()
                    .put("title", it.title).put("href", it.href).put("poster", it.poster)
                    .put("category", it.category).put("episodeCount", it.episodeCount)
            )
        }
        return a.toString()
    }

    fun episodesToJson(list: List<Episode>): String {
        val a = JSONArray()
        list.forEach { a.put(JSONObject().put("title", it.title).put("href", it.href)) }
        return a.toString()
    }

    private fun <T> parse(text: String, f: (JSONObject) -> T): List<T> = try {
        val a = JSONArray(text)
        (0 until a.length()).map { f(a.getJSONObject(it)) }
    } catch (e: Exception) {
        emptyList()
    }
}
