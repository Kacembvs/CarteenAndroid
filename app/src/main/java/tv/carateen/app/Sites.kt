package tv.carateen.app

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URI

private const val XML_SCRIPT =
    "(function(){try{var s=new XMLSerializer().serializeToString(document);if(s.indexOf('<loc')>=0)return s;}catch(e){}return document.body?document.body.innerText:'';})()"

fun resolve(base: String, rel: String): String? = runCatching { URI(base).resolve(rel).toString() }.getOrNull()

fun rxAll(pattern: String, s: String, opts: Set<RegexOption> = setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)): List<List<String>> =
    Regex(pattern, opts).findAll(s).map { m -> m.groupValues }.toList()

fun htmlDecode(s: String) = s.replace("&amp;", "&").replace("&quot;", "\"").replace("&#039;", "'").replace("&lt;", "<").replace("&gt;", ">")

/**
 * Lit un fichier sitemap : d'abord en HTTP simple (aucun moteur web), le navigateur invisible seulement si le site l'exige.
 * Ouvrir ces gros fichiers XML dans la WebView faisait dépasser la mémoire du téléphone.
 */
private suspend fun sitemapText(u: String, browser: suspend () -> HiddenBrowser): String {
    val direct = Net.text(u, timeoutMs = 20_000)
    if (direct != null && direct.contains("<") && !Nakanime.isChallenge(direct.take(4000))) return direct
    val b = browser()
    if (b.dead) return ""
    b.load(u, 25_000)
    return b.evalString(XML_SCRIPT).orEmpty()
}

// ---------------------------------------------------------------- Nakanime

object Nakanime {
    var lastLog = mutableListOf<String>()
    var lastEpisodesLog = mutableListOf<String>()

    private val seriesRx = Regex("^/anime/(\\d+)(?:/([^/]+))?/?$")

    /** (id, slug) si l'adresse est une fiche d'anime (pas une saison ni un épisode). */
    fun seriesInfo(url: String): Pair<Int, String>? {
        val path = runCatching { URI(url).path }.getOrNull() ?: return null
        val m = seriesRx.find(path) ?: return null
        val slug = m.groupValues[2]
        if (slug == "season" || slug == "episode") return null
        return m.groupValues[1].toInt() to slug
    }

    fun titleFromSlug(slug: String): String =
        runCatching { java.net.URLDecoder.decode(slug, "UTF-8") }.getOrDefault(slug)
            .replace('-', ' ').replace('_', ' ').split(' ').filter { it.isNotEmpty() }
            .joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } }

    fun isGenericTitle(t: String): Boolean {
        val l = t.trim().lowercase()
        if (l.length < 2) return true
        return listOf("voir", "regarder", "lire", "watch", "détail", "detail", "fiche", "plus d", "en savoir").any { l.startsWith(it) }
    }

    fun isChallenge(text: String): Boolean {
        val l = text.lowercase()
        return l.contains("vérification de sécurité") || l.contains("un instant") || l.contains("checking your browser") ||
            l.contains("verify you are human") || l.contains("just a moment") || (l.contains("cloudflare") && l.contains("bot"))
    }

    fun isLoginWall(text: String): Boolean {
        val l = text.lowercase()
        return l.contains("se connecter") && (l.contains("mot de passe") || l.contains("créer un compte"))
    }

    /** Page de la fiche telle que le site l'affiche aux visiteurs sans compte : en superposition du catalogue. */
    fun overlayUrl(href: String): String? {
        val u = runCatching { URI(href) }.getOrNull() ?: return null
        if (seriesInfo(href) == null || u.host == null) return null
        return "${u.scheme ?: "https"}://${u.host}/catalog?overlay=" + java.net.URLEncoder.encode(u.path, "UTF-8")
    }

    private fun urlsIn(s: String) = rxAll("https?://[^\\s<>\"']+", s).map { it[0] }

    fun parseSitemap(text: String): Pair<List<Card>, List<String>> {
        val cards = mutableMapOf<Int, Card>()
        val blocks = rxAll("<url>([\\s\\S]*?)</url>", text).map { it[1] }
        val chunks = if (blocks.isEmpty()) urlsIn(text) else blocks
        for (chunk in chunks) {
            val us = urlsIn(chunk)
            val loc = us.firstOrNull { seriesInfo(it) != null } ?: continue
            val info = seriesInfo(loc) ?: continue
            val poster = us.firstOrNull { Regex("\\.(jpe?g|png|webp|avif)(\\?|$)", RegexOption.IGNORE_CASE).containsMatchIn(it) }
            val title = if (info.second.isEmpty()) "Anime ${info.first}" else titleFromSlug(info.second)
            if (cards[info.first] != null && info.second.isEmpty()) continue
            cards[info.first] = Card(title, loc, poster)
        }
        val maps = urlsIn(text).filter { it.lowercase().contains(".xml") && seriesInfo(it) == null && !it.contains("sitemaps.org") }
        return cards.values.toList() to maps
    }

    /** Parcourt une page de catalogue, puis les suivantes tant qu'elles apportent de nouvelles fiches. */
    private suspend fun crawl(ctx: Context, start: String, maxPages: Int = 150, onStatus: (String) -> Unit): List<Card> {
        var b = HiddenBrowser.open(ctx)
        try {
            var url: String? = start
            val visited = mutableSetOf<String>()
            val all = mutableListOf<Card>()
            val seen = mutableSetOf<String>()
            var emptyStreak = 0
            while (url != null && visited.size < maxPages && visited.add(url)) {
                // Un navigateur neuf toutes les 8 pages : la mémoire du moteur web est rendue au système
                if (visited.size % 8 == 0 || b.dead) {
                    b.close()
                    if (b.dead) kotlinx.coroutines.delay(3000)
                    b = HiddenBrowser.open(ctx)
                }
                b.load(url)
                val json = b.collectCards(Source.NAKANIME, maxMs = 40_000)
                val before = all.size
                Json.cards(json).forEach { if (seen.add(it.href)) all.add(it) }
                onStatus("Nakanime · page ${visited.size} · ${all.size} fiches")
                emptyStreak = if (all.size == before) emptyStreak + 1 else 0
                if (emptyStreak >= 2) break
                val next = b.evalString(Scripts.NEXT_PAGE).orEmpty()
                url = next.ifEmpty { null }
            }
            lastLog.add("Pages parcourues depuis $start : ${visited.size} → ${all.size} fiches")
            return all
        } finally {
            b.close()
        }
    }

    private suspend fun sitemapCards(ctx: Context, base: String, onStatus: (String) -> Unit): List<Card> {
        var b: HiddenBrowser? = null
        val browser: suspend () -> HiddenBrowser = { b ?: HiddenBrowser.open(ctx).also { b = it } }
        try {
            val queue = ArrayDeque<String>()
            fun add(s: String) { resolve(base, s)?.let { if (it !in queue) queue.add(it) } }
            resolve(base, "/robots.txt")?.let { r ->
                val txt = Net.text(r, timeoutMs = 15_000).orEmpty()
                txt.lines().filter { it.lowercase().startsWith("sitemap:") }.forEach { add(it.drop(8).trim()) }
            }
            listOf("/sitemap.xml", "/sitemap_index.xml", "/sitemap-index.xml", "/sitemaps/sitemap.xml",
                "/anime-sitemap.xml", "/sitemap-anime.xml", "/sitemap-animes.xml").forEach { add(it) }
            val visited = mutableSetOf<String>()
            val out = mutableMapOf<Int, Card>()
            var files = 0
            while (queue.isNotEmpty() && files < 60) {
                val u = queue.removeFirst()
                if (!visited.add(u)) continue
                files++
                val xml = sitemapText(u, browser)
                if (xml.isEmpty()) continue
                val parsed = parseSitemap(xml)
                parsed.first.forEach { c -> seriesInfo(c.href)?.let { out[it.first] = c } }
                parsed.second.forEach { add(it) }
                onStatus("Nakanime · sitemap $files · ${out.size} fiches")
            }
            lastLog.add("Sitemap : $files fichier(s) lu(s), ${out.size} fiches")
            return out.values.toList()
        } finally {
            b?.close()
        }
    }

    suspend fun fullCatalog(ctx: Context, urls: List<String>, onStatus: (String) -> Unit): List<Card> {
        lastLog = mutableListOf()
        val rich = mutableListOf<Card>()
        val seen = mutableSetOf<String>()
        for (u in urls) crawl(ctx, u, onStatus = onStatus).forEach { if (seen.add(it.href)) rich.add(it) }
        val first = urls.firstOrNull() ?: return rich
        val base = resolve(first, "/") ?: return rich
        val site = sitemapCards(ctx, base, onStatus)
        val byId = mutableMapOf<Int, Card>()
        site.forEach { c -> seriesInfo(c.href)?.let { byId[it.first] = c } }
        val out = mutableListOf<Card>()
        val used = mutableSetOf<Int>()
        for (c0 in rich) {
            var c = c0
            seriesInfo(c.href)?.let { info ->
                if (isGenericTitle(c.title)) c = c.copy(title = byId[info.first]?.title ?: titleFromSlug(info.second))
                if (c.poster == null) c = c.copy(poster = byId[info.first]?.poster)
                used.add(info.first)
            }
            if (!isGenericTitle(c.title)) out.add(c)
        }
        val rest = byId.filter { it.key !in used }.toList().sortedByDescending { it.first }.map { it.second }
        out += rest
        lastLog.add("Total : ${out.size} fiches (dont ${rest.size} issues du sitemap seul)")
        return out
    }
}

// ---------------------------------------------------------------- Anisama

object Anisama {
    fun slug(href: String): String? {
        val parts = runCatching { URI(href).path }.getOrNull()?.split('/')?.filter { it.isNotEmpty() } ?: return null
        return if (parts.size == 2 && parts[0] == "catalogue") parts[1] else null
    }

    /** L'affiche d'une série suit toujours le même schéma : /uploads/covers/<série>.webp */
    fun withPoster(c: Card): Card {
        if (c.poster != null) return c
        val s = slug(c.href) ?: return c
        val h = runCatching { URI(c.href).host }.getOrNull() ?: return c
        return c.copy(poster = "https://$h/uploads/covers/$s.webp")
    }

    fun parseSitemap(xml: String): Pair<List<Card>, List<String>> {
        val cards = mutableListOf<Card>()
        val maps = mutableListOf<String>()
        for (m in Regex("<loc>\\s*([^<\\s]+)\\s*</loc>").findAll(xml)) {
            val loc = m.groupValues[1]
            if (loc.lowercase().endsWith(".xml") || loc.lowercase().contains("sitemap")) { maps.add(loc); continue }
            slug(loc)?.let { cards.add(withPoster(Card(Nakanime.titleFromSlug(it), if (loc.endsWith("/")) loc else "$loc/"))) }
        }
        return cards to maps
    }

    suspend fun cards(ctx: Context, base: String, onStatus: (String) -> Unit): List<Card> {
        val root = resolve(base, "/") ?: return emptyList()
        var b: HiddenBrowser? = null
        val browser: suspend () -> HiddenBrowser = { b ?: HiddenBrowser.open(ctx).also { b = it } }
        val out = mutableListOf<Card>()
        val seen = mutableSetOf<String>()
        try {
            val queue = ArrayDeque<String>().apply { add(resolve(root, "/sitemap.xml")!!) }
            val visited = mutableSetOf<String>()
            var files = 0
            while (queue.isNotEmpty() && files < 40) {
                val u = queue.removeFirst()
                if (!visited.add(u)) continue
                files++
                val xml = sitemapText(u, browser)
                val p = parseSitemap(xml)
                p.first.forEach { if (seen.add(it.href)) out.add(it) }
                p.second.forEach { if (it !in visited) queue.add(it) }
                onStatus("Anisama · sitemap $files · ${out.size} séries")
            }
        } finally {
            b?.close()
        }
        if (out.isEmpty()) {
            val page = resolve(root, "/catalogue/")!!
            Scraper.cardsFromPage(ctx, page, Source.ANISAMA).filter { slug(it.href) != null }.forEach { if (seen.add(it.href)) out.add(it) }
        }
        return out
    }
}

/** Affiches et langues (VF / VOSTFR) de Anisama, lues sur chaque fiche en tâche de fond. */
object AnisamaPosters {
    private val posters = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val langs = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val inFlight = mutableSetOf<String>()
    private val gate = Semaphore(4)
    private val file get() = File(Prefs.app.filesDir, "anisama.posters.json")
    private val langFile get() = File(Prefs.app.filesDir, "anisama.langs.json")

    fun load() {
        runCatching { JSONObject(file.readText()).let { o -> o.keys().forEach { posters[it] = o.getString(it) } } }
        runCatching { JSONObject(langFile.readText()).let { o -> o.keys().forEach { langs[it] = o.getString(it) } } }
    }

    /** « VF d'abord » : masque les séries connues uniquement dans l'autre langue (les inconnues restent visibles). */
    fun visible(cards: List<Card>): List<Card> {
        val mode = Prefs.str("anisama.lang", "vf")
        if (mode == "all") return cards
        val hidden = if (mode == "vf") "vostfr" else "vf"
        return cards.filter { !(it.source == Source.ANISAMA && langs[it.href] == hidden) }
    }

    fun posterFor(c: Card): String? = if (c.source == Source.ANISAMA) posters[c.href] ?: c.poster else c.poster

    private fun langsIn(html: String): String? {
        val low = html.lowercase()
        val vf = low.contains("/vf/") || low.contains("/vf\"")
        val vo = low.contains("/vostfr/")
        return when { vf && vo -> "both"; vf -> "vf"; vo -> "vostfr"; else -> null }
    }

    private fun candidates(html: String, base: String): List<String> {
        val raw = mutableListOf<String>()
        fun all(p: String) = Regex(p, RegexOption.IGNORE_CASE).findAll(html).map { it.groupValues[1] }.toList()
        raw += all("(?:src|data-src|data-lazy-src|href|content)=[\"']([^\"']*/uploads/covers/[^\"']+)[\"']")
        raw += all("srcset=[\"']([^\"' ,]*/uploads/covers/[^\"' ,]+)")
        raw += all("<meta[^>]+(?:property|name)=[\"'](?:og|twitter):image(?::src)?[\"'][^>]+content=[\"']([^\"']+)[\"']")
        val seen = mutableSetOf<String>()
        val out = mutableListOf<String>()
        for (r0 in raw) {
            var r = r0.trim().replace("&amp;", "&")
            if (r.startsWith("//")) r = "https:$r"
            val u = resolve(base, r.replace(" ", "%20").replace("[", "%5B").replace("]", "%5D")) ?: continue
            val low = u.lowercase()
            if (low.contains("logo") || low.contains("favicon") || low.contains("default")) continue
            if (seen.add(u)) out.add(u)
        }
        return out
    }

    suspend fun ensure(c: Card) {
        if (c.source != Source.ANISAMA) return
        if (posters[c.href] != null && langs[c.href] != null) return
        synchronized(inFlight) { if (!inFlight.add(c.href)) return }
        try {
            gate.withPermit {
                val html = Net.text(c.href, timeoutMs = 15_000)?.take(400_000) ?: return@withPermit
                if (langs[c.href] == null) langsIn(html)?.let { langs[c.href] = it }
                if (posters[c.href] == null) candidates(html, c.href).firstOrNull()?.let { posters[c.href] = it }
                withContext(Dispatchers.IO) {
                    runCatching {
                        file.writeText(JSONObject(posters as Map<*, *>).toString())
                        langFile.writeText(JSONObject(langs as Map<*, *>).toString())
                    }
                }
            }
        } finally {
            synchronized(inFlight) { inFlight.remove(c.href) }
        }
    }
}

// ---------------------------------------------------------------- Arabic Toons

object ArabicToons {
    private fun attr(name: String, tag: String): String? {
        val m = rxAll("(?:^|\\s)$name\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')", tag).firstOrNull() ?: return null
        return m[1].ifEmpty { m[2] }
    }

    private fun clean(html: String): String =
        htmlDecode(html.replace(Regex("<[^>]*>"), " ")).replace(Regex("\\s+"), " ").trim()

    fun parseCards(html: String, base: String): List<Card> {
        val out = mutableListOf<Card>()
        val seen = mutableSetOf<String>()
        for (m in rxAll("<a\\b([^>]*)>([\\s\\S]*?)</a>", html)) {
            val tag = m[1]
            val inner = m[2]
            val href = attr("href", tag) ?: continue
            if (!(href.contains("anime-streaming.html") || href.contains("movies-streaming.html"))) continue
            val abs = resolve(base, href) ?: continue
            if (!seen.add(abs)) continue
            val isMovie = href.contains("movies-streaming.html")
            val img = rxAll("<img\\b([^>]*)>", inner).firstOrNull()?.get(1).orEmpty()
            var title = htmlDecode(attr("title", tag).orEmpty()).trim()
            if (title.isEmpty()) title = htmlDecode(attr("alt", img).orEmpty()).trim()
            if (title.isEmpty()) title = clean(inner)
            if (title.isEmpty()) continue
            var poster: String? = null
            for (k in listOf("data-src", "data-lazy-src", "src")) {
                val v = attr(k, img)
                if (!v.isNullOrEmpty() && !v.startsWith("data:")) { poster = resolve(base, v); break }
            }
            if (poster == null && !isMovie) {
                rxAll("-(\\d{9,11})-anime-streaming\\.html", href).firstOrNull()?.get(1)?.let {
                    poster = "https://www.arabic-toons.com/images/anime/cat_$it.jpg"
                }
            }
            out.add(Card(title, abs, poster, if (isMovie) "أفلام" else null))
        }
        return out
    }

    suspend fun cards(base: String, onStatus: (String) -> Unit): List<Card> {
        val all = mutableListOf<Card>()
        val seen = mutableSetOf<String>()
        for (page in listOf("cartoon.php", "movies.php")) {
            val first = resolve(base, page) ?: continue
            val html = Net.text(first) ?: continue
            val cards = parseCards(html, first).toMutableList()
            val maxPage = rxAll("next=(\\d+)", html).mapNotNull { it[1].toIntOrNull() }.maxOrNull() ?: 1
            var p = 2
            while (p <= maxPage) {
                onStatus("Arabic Toons · ${page.removeSuffix(".php")} page $p/$maxPage…")
                val batch = (p until minOf(p + 6, maxPage + 1)).toList()
                val results = coroutineScope {
                    batch.map { n ->
                        async {
                            val u = resolve(base, "$page?next=$n") ?: return@async n to emptyList<Card>()
                            val h = Net.text(u) ?: return@async n to emptyList()
                            n to parseCards(h, u)
                        }
                    }.awaitAll()
                }
                results.sortedBy { it.first }.forEach { cards += it.second }
                p += 6
            }
            cards.forEach { if (seen.add(it.href)) all.add(it) }
        }
        return all
    }

    suspend fun episodes(url: String): List<Episode> {
        val s = url.substringBefore('#')
        if (s.contains("movies-streaming.html")) return listOf(Episode("مشاهدة الفيلم", s))
        val html = Net.text(url) ?: return emptyList()
        val last = s.substringBefore('?').substringAfterLast('/')
        val prefix = rxAll("^(.*?-\\d{9,11}-)", last).firstOrNull()?.get(1) ?: return emptyList()
        val eps = mutableListOf<Episode>()
        val seen = mutableSetOf<String>()
        for (m in rxAll("<a\\b([^>]*)>([\\s\\S]*?)</a>", html)) {
            val href = attr("href", m[1]) ?: continue
            val abs = resolve(url, href)?.substringBefore('#') ?: continue
            val name = abs.substringBefore('?').substringAfterLast('/')
            if (!name.startsWith(prefix) || !name.endsWith(".html") || name.contains("anime-streaming")) continue
            if (!Regex("^\\d+\\.html$").matches(name.drop(prefix.length))) continue
            if (!seen.add(abs)) continue
            val text = clean(m[2])
            val title = rxAll("(الحلقة\\s*\\d+)", text).firstOrNull()?.get(1) ?: htmlDecode(attr("title", m[1]) ?: text)
            eps.add(Episode(title, abs))
        }
        if (eps.size > 1 && eps.all { it.number != null }) return eps.sortedBy { it.number }
        return eps
    }
}

// ---------------------------------------------------------------- Franime

object Franime {
    val themes = mutableMapOf<String, List<String>>()
    val hosts = listOf("sibnet", "vidmoly", "filemoon", "uqload")

    private val apiFile get() = File(Prefs.app.cacheDir, "franime.animes.json")

    fun slug(href: String): String? {
        val parts = runCatching { URI(href).path }.getOrNull()?.split('/')?.filter { it.isNotEmpty() } ?: return null
        return if (parts.size == 2 && parts[0] == "anime") parts[1] else null
    }

    fun slugify(t: String): String =
        t.lowercase().replace(Regex("[’'`]"), "").foldAccents().replace(Regex("[^a-z0-9]+"), "-").trim('-')

    private fun titleOf(d: JSONObject): String? {
        val keys = d.keys().asSequence().toList().sortedBy { k ->
            val l = k.lowercase()
            when { l == "title" -> 0; l.contains("title") -> 1; l == "titre" || l == "name" || l == "nom" -> 2; else -> 9 }
        }
        for (k in keys) {
            val l = k.lowercase()
            if (!(l.contains("title") || l.contains("titre") || l == "name" || l == "nom")) continue
            val v = d.opt(k)
            if (v is String && v.isNotEmpty()) return v
            if (v is JSONObject) {
                for (kk in listOf("en", "english", "romaji", "fr", "jp")) v.optString(kk).takeIf { it.isNotEmpty() }?.let { return it }
                v.keys().forEach { kk -> (v.opt(kk) as? String)?.takeIf { it.isNotEmpty() }?.let { return it } }
            }
        }
        return null
    }

    private fun posterOf(d: JSONObject): String? {
        for (k in d.keys()) {
            if (listOf("poster", "image", "cover", "affiche", "img", "thumbnail").none { k.lowercase().contains(it) }) continue
            val v = d.opt(k)
            if (v is String && v.startsWith("http")) return v
            if (v is JSONObject) v.keys().forEach { kk -> (v.opt(kk) as? String)?.takeIf { it.startsWith("http") }?.let { return it } }
        }
        return null
    }

    /** Liste complète de l'API (disque, rafraîchie après 12 h). */
    suspend fun loadApi(force: Boolean = false): JSONArray? = withContext(Dispatchers.IO) {
        var text: String? = null
        val f = apiFile
        val fresh = f.exists() && System.currentTimeMillis() - f.lastModified() < 12 * 3_600_000
        if (!force && fresh) text = runCatching { f.readText() }.getOrNull()
        if (text == null) {
            text = Net.text("https://api.franime.fr/api/animes", "https://franime.fr/", 60_000)
            if (text != null) runCatching { f.writeText(text) }
        }
        if (text == null && f.exists()) text = runCatching { f.readText() }.getOrNull()
        runCatching { JSONArray(text) }.getOrNull()
    }

    fun harvest(arr: JSONArray, root: String): List<Card> {
        val out = mutableListOf<Card>()
        for (i in 0 until arr.length()) {
            val d = arr.optJSONObject(i) ?: continue
            var t = titleOf(d) ?: continue
            val japanese = t.any { it.code >= 0x2E80 } || slugify(t).isEmpty()
            if (japanese) {
                val tt = d.optJSONObject("titles")
                val alt = tt?.optString("en_us")?.takeIf { it.isNotEmpty() } ?: tt?.optString("en_jp")?.takeIf { it.isNotEmpty() }
                if (alt != null && slugify(alt).isNotEmpty()) t = alt
            }
            val sl = (d.optString("slug").ifEmpty { d.optString("uid") }).takeIf { it.isNotEmpty() && !it.contains(' ') }
            val slug = sl?.removePrefix("/") ?: slugify(t)
            val id = d.opt("id")?.toString() ?: d.opt("anime_id")?.toString()
            val path = if (slug.startsWith("anime/")) "/$slug" else "/anime/$slug"
            val href = (resolve(root, path) ?: continue) + (id?.let { "?anime_id=$it" } ?: "")
            out.add(Card(t, href, posterOf(d)))
            d.optJSONArray("themes")?.let { th ->
                val l = (0 until th.length()).map { th.getString(it) }
                if (l.isNotEmpty()) themes[href] = l.map { GenreStore.french[it] ?: it }
            }
        }
        return out
    }

    suspend fun cards(ctx: Context, base: String, onStatus: (String) -> Unit): List<Card> {
        val root = resolve(base, "/") ?: return emptyList()
        themes.clear()
        onStatus("Franime · lecture de l'API…")
        val api = loadApi(force = true)?.let { harvest(it, root) } ?: emptyList()
        if (api.size > 500) {
            val seen = mutableSetOf<String>()
            val list = api.filter { seen.add(it.href) }.sortedBy { it.title.lowercase() }
            GenreStore.merge(themes)
            return list
        }
        // Repli : liens /anime/<série> de l'accueil
        val out = mutableMapOf<String, Card>()
        for (path in listOf("/", "/anime", "/animes", "/catalogue")) {
            val u = resolve(root, path) ?: continue
            Scraper.cardsFromPage(ctx, u, Source.FRANIME).forEach { c -> slug(c.href)?.let { out.putIfAbsent(it, c) } }
        }
        return out.values.sortedBy { it.title.lowercase() }
    }

    suspend fun episodes(url: String): List<Episode> {
        val wantId = Regex("[?&]anime_id=([^&]+)").find(url)?.groupValues?.get(1)
        val sl = slug(url.substringBefore('?'))
        val all = loadApi() ?: return emptyList()
        var found: JSONObject? = null
        for (i in 0 until all.length()) {
            val d = all.optJSONObject(i) ?: continue
            val ok = if (wantId != null) d.opt("id")?.toString() == wantId else titleOf(d)?.let { slugify(it) } == sl
            if (ok) { found = d; break }
        }
        val a = found ?: return emptyList()
        val seasons = a.optJSONArray("saisons") ?: return emptyList()
        val pref = if (Source.langPref() == "vostfr") "vo" else "vf"
        val base = "https://franime.fr/anime/${sl ?: slugify(titleOf(a).orEmpty())}"
        val out = mutableListOf<Episode>()
        for (si in 0 until seasons.length()) {
            val eps = seasons.optJSONObject(si)?.optJSONArray("episodes") ?: continue
            for (ei in 0 until eps.length()) {
                val lang = eps.optJSONObject(ei)?.optJSONObject("lang")
                fun has(k: String) = (lang?.optJSONObject(k)?.optJSONArray("lecteurs")?.length() ?: 0) > 0
                val other = if (pref == "vf") "vo" else "vf"
                val l = if (has(pref)) pref else if (has(other)) other else pref
                val href = "$base?s=${si + 1}&ep=${ei + 1}&lang=$l&anime_id=${a.opt("id")}"
                out.add(Episode("Épisode ${ei + 1}" + if (l == "vo") " (VOSTFR)" else " (VF)", href))
            }
        }
        return out
    }

    fun hostOrder(): List<String> {
        val pref = Prefs.str("franime.host", "auto")
        return if (pref == "auto") hosts else listOf(pref) + hosts.filter { it != pref }
    }

    /** Pilote la page cachée : clic sur « Regarder l'épisode », puis changement d'hébergeur toutes les ~12 s. */
    suspend fun drive(b: HiddenBrowser, waitedMs: Long, lang: String) {
        val step = (waitedMs / 500).toInt()
        if (step % 4 == 0) {
            val label = if (lang == "vf") "VF" else "VOSTFR"
            b.eval("(${Scripts.PICK_HOST})('$label')")
            b.eval(Scripts.CLICK_PLAY)
        }
        val n = (waitedMs / 12000).toInt()
        if (waitedMs % 12000 == 0L && n >= 1) {
            val order = hostOrder()
            b.eval("(${Scripts.PICK_HOST})('${order[(n - 1) % order.size]}')")
        } else if (waitedMs == 500L) {
            val first = Prefs.str("franime.host", "auto")
            if (first != "auto") b.eval("(${Scripts.PICK_HOST})('$first')")
        }
    }
}
