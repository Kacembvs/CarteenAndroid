package tv.carateen.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Ma liste, favoris, plus tard, J'aime, listes perso, vus et historique (reprise de lecture). */
object Library {
    var favorites by mutableStateOf<List<Card>>(emptyList()); private set
    var myList by mutableStateOf<List<Card>>(emptyList()); private set
    var later by mutableStateOf<List<SavedEntry>>(emptyList()); private set
    var liked by mutableStateOf<List<SavedEntry>>(emptyList()); private set
    var lists by mutableStateOf<List<UserList>>(emptyList()); private set
    var history by mutableStateOf<List<HistoryItem>>(emptyList()); private set
    var watched by mutableStateOf<Set<String>>(emptySet()); private set
    var watchSeconds by mutableStateOf(0.0); private set

    // ---- (dé)sérialisation
    private fun cardJ(c: Card) = c.toJson()
    private fun entryJ(e: SavedEntry) = JSONObject().put("key", e.key).put("title", e.title).put("show", e.show)
        .put("showHref", e.showHref).put("poster", e.poster ?: "").put("isEpisode", e.isEpisode)
    private fun entryOf(o: JSONObject) = SavedEntry(o.optString("key"), o.optString("title"), o.optString("show"), o.optString("showHref"),
        o.optString("poster").ifBlank { null }, o.optBoolean("isEpisode"))
    private fun histJ(h: HistoryItem) = JSONObject().put("key", h.key).put("title", h.title).put("show", h.show).put("showHref", h.showHref)
        .put("poster", h.poster ?: "").put("pos", h.pos).put("dur", h.dur).put("date", h.date)
    private fun histOf(o: JSONObject) = HistoryItem(o.optString("key"), o.optString("title"), o.optString("show"), o.optString("showHref"),
        o.optString("poster").ifBlank { null }, o.optDouble("pos"), o.optDouble("dur"), o.optLong("date"))

    private fun <T> arr(items: List<T>, f: (T) -> JSONObject) = JSONArray().also { a -> items.forEach { a.put(f(it)) } }.toString()

    fun load() {
        favorites = Json.parse(Prefs.str("lib.fav", "[]")) { Card.from(it) }
        myList = Json.parse(Prefs.str("lib.mylist", "[]")) { Card.from(it) }
        later = Json.parse(Prefs.str("lib.later", "[]")) { entryOf(it) }
        liked = Json.parse(Prefs.str("lib.liked", "[]")) { entryOf(it) }
        history = Json.parse(Prefs.str("lib.hist", "[]")) { histOf(it) }
        lists = Json.parse(Prefs.str("lib.lists", "[]")) { o ->
            UserList(o.optString("id"), o.optString("name"), Json.parse(o.optJSONArray("items")?.toString() ?: "[]") { entryOf(it) })
        }
        watched = Prefs.str("lib.watched", "").split('\n').filter { it.isNotEmpty() }.toSet()
        watchSeconds = Prefs.float("stats.seconds", 0f).toDouble()
    }

    private fun saveLists() = Prefs.put("lib.lists", arr(lists) { l ->
        JSONObject().put("id", l.id).put("name", l.name).put("items", JSONArray(arr(l.items) { entryJ(it) }))
    })

    // ---- favoris et Ma liste (séries)
    fun isFavorite(c: Card) = favorites.any { it.href == c.href }
    fun toggleFavorite(c: Card) {
        favorites = if (isFavorite(c)) favorites.filter { it.href != c.href } else listOf(c) + favorites
        Prefs.put("lib.fav", arr(favorites) { cardJ(it) })
    }

    fun inMyList(c: Card) = myList.any { it.href == c.href }
    fun toggleMyList(c: Card) {
        myList = if (inMyList(c)) myList.filter { it.href != c.href } else listOf(c) + myList
        Prefs.put("lib.mylist", arr(myList) { cardJ(it) })
    }

    // ---- épisodes : plus tard, j'aime, vu
    fun isLater(k: String) = later.any { it.key == k }
    fun toggleLater(e: SavedEntry) {
        later = if (isLater(e.key)) later.filter { it.key != e.key } else listOf(e) + later
        Prefs.put("lib.later", arr(later) { entryJ(it) })
    }

    fun isLiked(k: String) = liked.any { it.key == k }
    fun toggleLike(e: SavedEntry) {
        liked = if (isLiked(e.key)) liked.filter { it.key != e.key } else listOf(e) + liked
        Prefs.put("lib.liked", arr(liked) { entryJ(it) })
    }

    private fun saveWatched() = Prefs.put("lib.watched", watched.joinToString("\n"))
    fun isWatched(k: String) = k in watched
    fun toggleWatched(k: String) { watched = if (k in watched) watched - k else watched + k; saveWatched() }
    fun markWatched(k: String) { watched = watched + k; saveWatched() }
    fun markAllWatched(keys: List<String>) { watched = watched + keys; saveWatched() }

    // ---- listes personnalisées
    fun createList(name: String): String? {
        val n = name.trim()
        if (n.isEmpty()) return null
        val l = UserList(UUID.randomUUID().toString(), n, emptyList())
        lists = lists + l
        saveLists()
        return l.id
    }

    fun deleteList(id: String) { lists = lists.filter { it.id != id }; saveLists() }
    fun contains(e: SavedEntry, id: String) = lists.firstOrNull { it.id == id }?.items?.any { it.key == e.key } ?: false
    fun toggle(e: SavedEntry, id: String) {
        lists = lists.map { l ->
            if (l.id != id) l else l.copy(items = if (l.items.any { it.key == e.key }) l.items.filter { it.key != e.key } else listOf(e) + l.items)
        }
        saveLists()
    }

    fun remove(key: String, from: String) {
        lists = lists.map { if (it.id == from) it.copy(items = it.items.filter { e -> e.key != key }) else it }
        saveLists()
    }

    // ---- progression
    fun progress(k: String): HistoryItem? = history.firstOrNull { it.key == k }

    private fun saveHistory() = Prefs.put("lib.hist", arr(history) { histJ(it) })

    fun removeHistory(key: String) { history = history.filter { it.key != key }; saveHistory() }

    fun addWatchTime(s: Double) {
        if (s > 1 && s < 4 * 3600) {
            watchSeconds += s
            Prefs.put("stats.seconds", watchSeconds.toFloat())
        }
    }

    /** Épisode ouvert dans le lecteur du site (pas de position lisible) : sert à « Reprendre » sur la fiche. */
    fun noteWebEpisode(key: String, title: String, show: String, showHref: String, poster: String?) {
        history = (listOf(HistoryItem(key, title, show, showHref, poster, 1.0, 1.0, System.currentTimeMillis())) +
            history.filter { it.key != key }).take(40)
        saveHistory()
    }

    fun update(key: String, title: String, show: String, showHref: String, poster: String?, pos: Double, dur: Double) {
        if (dur <= 0 || pos <= 1) return
        val finished = dur - pos < 30
        if (finished || pos / dur > 0.92) markWatched(key)
        history = (listOf(HistoryItem(key, title, show, showHref, poster, if (finished) 0.0 else pos, dur, System.currentTimeMillis())) +
            history.filter { it.key != key }).take(40)
        saveHistory()
    }
}
