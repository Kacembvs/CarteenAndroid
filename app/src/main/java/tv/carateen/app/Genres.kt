package tv.carateen.app

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Genres des séries : donnés par Franime, sinon cherchés par titre dans AniList en tâche de fond. */
object GenreStore {
    val french = mapOf(
        "Action" to "Action", "Adventure" to "Aventure", "Comedy" to "Comédie", "Drama" to "Drame", "Fantasy" to "Fantastique",
        "Horror" to "Horreur", "Mahou Shoujo" to "Magical girl", "Mecha" to "Mecha", "Music" to "Musique", "Mystery" to "Mystère",
        "Psychological" to "Psychologique", "Romance" to "Romance", "Sci-Fi" to "Science-fiction", "Slice of Life" to "Tranche de vie",
        "Sports" to "Sport", "Supernatural" to "Surnaturel", "Thriller" to "Thriller",
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + CrashLog.handler)
    private val file get() = File(Prefs.app.filesDir, "genres.json")
    private val map = mutableMapOf<String, List<String>>()
    private var running = false

    var version by mutableStateOf(0)
    var scanned by mutableStateOf(0)
    var toScan by mutableStateOf(0)
    var lastError by mutableStateOf<String?>(null)

    fun load() {
        runCatching {
            val o = JSONObject(file.readText())
            o.keys().forEach { k -> val a = o.getJSONArray(k); map[k] = (0 until a.length()).map { a.getString(it) } }
        }
        version++
    }

    private fun save() {
        runCatching {
            val o = JSONObject()
            synchronized(map) { map.forEach { (k, v) -> o.put(k, JSONArray(v)) } }
            file.writeText(o.toString())
        }
    }

    fun merge(m: Map<String, List<String>>) {
        if (m.isEmpty()) return
        synchronized(map) { map.putAll(m) }
        save()
        version++
    }

    fun has(c: Card, g: String) = map[c.href]?.contains(g) ?: false

    /** Genres présents dans le catalogue, du plus fréquent au plus rare. */
    fun available(): List<String> {
        val count = mutableMapOf<String, Int>()
        synchronized(map) { map.values.flatten().forEach { count[it] = (count[it] ?: 0) + 1 } }
        return count.filter { it.value >= 3 }.entries.sortedByDescending { it.value }.map { it.key }
    }

    private fun searchTitle(t: String): String =
        t.replace(Regex("\\([^)]*\\)"), " ").replace(Regex("(?i)\\b(vostfr|vf)\\b"), " ")
            .replace(Regex("(?i)\\bsaison\\s*\\d+\\b"), " ").replace(Regex("\\s{2,}"), " ").trim()

    private fun hasArabic(s: String) = s.any { it.code in 0x0600..0x06FF }

    fun start(cards: List<Card>) {
        if (running) return
        lastError = null
        scope.launch { resolve(cards) }
    }

    private suspend fun resolve(cards: List<Card>) {
        if (running) return
        running = true
        try {
            val seen = mutableSetOf<String>()
            val todo = synchronized(map) { cards.filter { map[it.href] == null && seen.add(it.href) } }
            val searchable = todo.filter { !hasArabic(it.title) && searchTitle(it.title).isNotEmpty() }
            synchronized(map) { todo.filter { hasArabic(it.title) }.forEach { map[it.href] = emptyList() } }
            toScan = searchable.size
            scanned = 0
            var i = 0
            var batches = 0
            while (i < searchable.size) {
                val batch = searchable.subList(i, minOf(i + 25, searchable.size))
                val result = try {
                    query(batch.map { searchTitle(it.title) })
                } catch (e: Exception) {
                    lastError = e.message
                    break
                }
                synchronized(map) { batch.forEachIndexed { k, c -> map[c.href] = result[k].mapNotNull { french[it] } } }
                i += batch.size
                scanned = i
                batches++
                if (batches % 5 == 0) { save(); version++ }
                delay(700)
            }
            save()
            version++
            toScan = 0
        } finally {
            running = false
        }
    }

    private suspend fun query(titles: List<String>): List<List<String>> {
        val n = titles.size
        val decl = (0 until n).joinToString(",") { "\$t$it:String" }
        val body = (0 until n).joinToString(" ") { "m$it:Media(search:\$t$it,type:ANIME){genres}" }
        val vars = JSONObject().also { v -> titles.forEachIndexed { k, t -> v.put("t$k", t) } }
        val payload = JSONObject().put("query", "query($decl){$body}").put("variables", vars).toString()
        repeat(3) { attempt ->
            val (code, text) = Net.postJson("https://graphql.anilist.co", payload)
            if (code == 429) {
                if (attempt == 2) throw Exception("AniList limite le débit, réessaie plus tard")
                delay(60_000)
                return@repeat
            }
            val data = runCatching { JSONObject(text).getJSONObject("data") }.getOrNull()
                ?: throw Exception("réponse AniList inattendue (HTTP $code)")
            return (0 until n).map { k ->
                val g = data.optJSONObject("m$k")?.optJSONArray("genres")
                if (g == null) emptyList() else (0 until g.length()).map { g.getString(it) }
            }
        }
        throw Exception("échec réseau")
    }
}
