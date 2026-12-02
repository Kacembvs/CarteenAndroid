package tv.carateen.app

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Sources aux titres arabes : une même série y apparaît en plusieurs fiches (« … الجزء الأول »…). Regroupées en saisons. */
object PartGroups {
    data class Part(val label: String, val href: String)

    @Volatile var parts: Map<String, List<Part>> = emptyMap()
    private var memoKey = ""
    private var memo: List<Card> = emptyList()

    private val ordinals = mapOf("اول" to 1, "ثاني" to 2, "ثالث" to 3, "رابع" to 4, "خامس" to 5, "سادس" to 6, "سابع" to 7, "ثامن" to 8, "تاسع" to 9, "عاشر" to 10)
    private val rx = Regex("(الجزء|جزء|الموسم|موسم)\\s*(?:ال)?(اول|ثاني|ثالث|رابع|خامس|سادس|سابع|ثامن|تاسع|عاشر|\\d+)")

    private fun normalize(s: String) = s.map { ch ->
        when (ch) {
            'أ', 'إ', 'آ' -> 'ا'
            'ى' -> 'ي'
            else -> when (ch.code) {
                in 0x0660..0x0669 -> ('0'.code + (ch.code - 0x0660)).toChar()
                in 0x06F0..0x06F9 -> ('0'.code + (ch.code - 0x06F0)).toChar()
                else -> ch
            }
        }
    }.joinToString("")

    private fun isFilmTitle(t: String) = t.lowercase().let { it.contains("فيلم") || it.contains("movie") }

    private fun isArabicSource(s: Source) = s == Source.CARATEEN || s == Source.CARTOONY || s == Source.ARABIC_TOONS

    fun split(title: String): Pair<String, Int>? {
        val n = normalize(title)
        val m = rx.find(n) ?: return null
        val word = m.groupValues[2]
        val num = word.toIntOrNull() ?: ordinals[word] ?: return null
        if (n.length != title.length) return null
        var base = title.removeRange(m.range)
        base = base.replace(Regex("\\s{2,}"), " ").trim(' ', '-', '–', '—', ':', '|', '•')
        return if (base.isEmpty()) null else base to num
    }

    /** Noms des saisons ; deux fiches avec le même numéro sont distinguées par le reste de leur titre (ex. « مدبلج »), sinon par une lettre. */
    fun labels(list: List<Pair<Card, Int>>, base: String): List<Part> {
        val counts = list.groupingBy { it.second }.eachCount()
        val seen = mutableMapOf<Int, Int>()
        val used = mutableSetOf<String>()
        return list.map { (card, number) ->
            val label = "Saison $number"
            if ((counts[number] ?: 0) <= 1) { used += label; return@map Part(label, card.href) }
            val k = (seen[number] ?: 0) + 1
            seen[number] = k
            val rest = normalize(card.title.replace(base, "")).replace(rx, "").trim(' ', '-', '–', '—', ':', '|', '•', '(', ')')
            val letter = ('A' + (k - 1).coerceAtMost(25)).toString()
            var l = if (rest.isEmpty()) "$label $letter" else "$label · $rest"
            if (l in used) l += " $letter"
            used += l
            Part(l, card.href)
        }
    }

    private data class Member(val card: Card, val number: Int, val marked: Boolean)

    /** Une fiche par série ; les autres parties sont retrouvées par `parts`. */
    @Synchronized
    fun group(cards: List<Card>): List<Card> {
        val key = "${cards.size}|${cards.firstOrNull()?.href}|${cards.lastOrNull()?.href}"
        if (key == memoKey) return memo
        val members = linkedMapOf<String, MutableList<Member>>()
        val slot = mutableMapOf<String, Int>()
        val out = mutableListOf<MutableList<Card>>()
        for (c in cards) {
            if (!isArabicSource(c.source) || isFilmTitle(c.title)) { out.add(mutableListOf(c)); continue }
            val sp = split(c.title)
            val base = sp?.first ?: c.title
            val k = c.source.key + "|" + normalize(base).lowercase()
            if (k !in members) { members[k] = mutableListOf(); slot[k] = out.size; out.add(mutableListOf()) }
            members[k]!!.add(Member(c, sp?.second ?: 1, sp != null))
        }
        val newParts = mutableMapOf<String, List<Part>>()
        for ((k, list0) in members) {
            val pos = slot[k] ?: continue
            val list = list0.sortedWith(compareBy({ it.number }, { if (it.marked) 1 else 0 }))
            // Pas de regroupement sans mention de saison/partie, ni quand plusieurs fiches SANS mention portent le même titre
            // (doublon du catalogue). Des numéros en double (« الموسم 1 » + fiche sans mention…) ne bloquent plus le regroupement.
            if (list.size <= 1 || list.none { it.marked } || list.count { !it.marked } > 1) {
                out[pos] = list.map { it.card }.toMutableList()
                continue
            }
            val head = list[0].card.let { it.copy(title = split(it.title)?.first ?: it.title) }
            out[pos] = mutableListOf(head)
            newParts[head.href] = labels(list.map { it.card to it.number }, head.title)
        }
        // Fusion : un appel sur une partie du catalogue ne doit pas effacer les autres séries
        parts = parts + newParts
        memoKey = key
        memo = out.flatten()
        return memo
    }
}

fun List<Card>.uniqued(): List<Card> {
    val seen = mutableSetOf<String>()
    return PartGroups.group(filter { c ->
        val key = if (c.source == Source.NAKANIME) Nakanime.seriesInfo(c.href)?.first?.let { "naka:$it" } ?: c.href else c.href
        seen.add(key)
    })
}

/** Séries similaires proposées par la page d'une série (Cartoony). */
object Suggestions {
    private val file get() = File(Prefs.app.filesDir, "suggestions.json")
    private val store: MutableMap<String, List<Card>> by lazy {
        val m = mutableMapOf<String, List<Card>>()
        runCatching {
            val o = JSONObject(file.readText())
            o.keys().forEach { k -> m[k] = Json.parse(o.getJSONArray(k).toString()) { Card.from(it) } }
        }
        m
    }

    fun get(href: String): List<Card> = store[href] ?: emptyList()

    fun resolved(href: String): List<Card> {
        val raw = get(href)
        if (raw.isEmpty()) return emptyList()
        fun key(h: String) = h.trimEnd('/')
        val known = Cache.cards(Source.CARTOONY).associateBy { key(it.href) }
        return raw.map { c ->
            known[key(c.href)]?.let { k -> return@map if (k.poster == null) k.copy(poster = c.poster) else k }
            val t = c.title.replace(Regex("\\d+\\s*حلقة|فيلم|مسلسل|مدبلج|مترجم|•|\\b(19|20)\\d{2}\\b"), " ")
                .replace(Regex("\\s{2,}"), " ").trim()
            c.copy(title = t.ifEmpty { "Série" })
        }
    }

    fun set(href: String, json: String) {
        val arr = runCatching { JSONArray(json) }.getOrNull() ?: return
        val cards = (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val h = o.optString("href")
            if (h.isEmpty() || h == href) null else Card(o.optString("title").ifEmpty { "Série" }, h, o.optString("poster").ifEmpty { null })
        }
        if (cards.isEmpty()) return
        store[href] = cards
        runCatching {
            val o = JSONObject()
            store.forEach { (k, v) -> o.put(k, JSONArray(Json.cardsToJson(v))) }
            file.writeText(o.toString())
        }
    }
}
