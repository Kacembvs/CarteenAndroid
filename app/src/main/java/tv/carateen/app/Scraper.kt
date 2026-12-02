package tv.carateen.app

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Lecture des pages des sites via le navigateur invisible. Tout tourne sur le thread principal (WebView). */
object Scraper {
    private val adWords = listOf("/ads/", "/ad/", "advert", "banner", "preroll", "pre-roll", "promo", "doubleclick", "googlesyndication")
    private fun looksLikeAd(u: String) = u.lowercase().let { l -> adWords.any { l.contains(it) } }

    suspend fun cardsFromPage(ctx: Context, url: String, source: Source = Source.of(url), onProgress: (List<Card>) -> Unit = {}): List<Card> =
        withContext(Dispatchers.Default) {
            if (source == Source.ARABIC_TOONS) return@withContext ArabicToons.cards(url) {}
            val b = HiddenBrowser.open(ctx)
            try {
                b.load(url)
                Json.cards(b.collectCards(source, onProgress = onProgress)).distinctBy { it.href }
            } finally {
                b.close()
            }
        }

    /** Catalogue complet d'une source : une ou plusieurs pages (réglage), sans doublons. */
    suspend fun catalog(ctx: Context, s: Source, onStatus: (String) -> Unit = {}, onProgress: (List<Card>) -> Unit = {}): List<Card> =
        withContext(Dispatchers.Default) {
            val urls = s.catalogUrls
            when (s) {
                Source.NAKANIME -> Nakanime.fullCatalog(ctx, urls, onStatus)
                Source.ANISAMA -> urls.firstOrNull()?.let { Anisama.cards(ctx, it, onStatus) } ?: emptyList()
                Source.FRANIME -> urls.firstOrNull()?.let { Franime.cards(ctx, it, onStatus) } ?: emptyList()
                Source.ARABIC_TOONS -> urls.firstOrNull()?.let { ArabicToons.cards(it, onStatus) } ?: emptyList()
                else -> {
                    val out = mutableListOf<Card>()
                    val seen = mutableSetOf<String>()
                    for ((k, u) in urls.withIndex()) {
                        onStatus("${s.label} · page ${k + 1}/${urls.size}…")
                        cardsFromPage(ctx, u, s, onProgress).forEach { if (seen.add(it.href)) out.add(it) }
                    }
                    out
                }
            }
        }

    /** Épisodes d'une fiche ; pour une série regroupée (parties arabes), ceux de toutes les parties, marqués « Saison N ». */
    suspend fun episodes(ctx: Context, card: Card): List<Episode> {
        val parts = PartGroups.parts[card.href] ?: return episodesFrom(ctx, card.href)
        val out = mutableListOf<Episode>()
        for (p in parts) out += episodesFrom(ctx, p.href).map { it.copy(part = p.label) }
        return out
    }

    suspend fun episodesFrom(ctx: Context, url: String): List<Episode> = withContext(Dispatchers.Default) {
        val source = Source.of(url)
        if (source == Source.ARABIC_TOONS) return@withContext ArabicToons.episodes(url)
        if (source == Source.FRANIME) return@withContext Franime.episodes(url)
        if (source == Source.NAKANIME) return@withContext nakanimeEpisodes(ctx, url)
        val b = HiddenBrowser.open(ctx)
        try {
            b.load(url)
            val s = b.poll(source.episodesScript, if (source == Source.NAKANIME) 25_000 else 12_000) { Json.episodes(it).isNotEmpty() }
            if (source == Source.CARTOONY) {
                b.evalString("JSON.stringify(window.__csSuggest||[])")?.let { Suggestions.set(url, it) }
            }
            var arr = Json.episodes(s)
            if (!source.scriptOrdersEpisodes && arr.size > 1 && arr.all { it.number != null }) arr = arr.sortedBy { it.number }
            arr
        } finally {
            b.close()
        }
    }

    /** Nakanime : la fiche s'ouvre sans compte en superposition du catalogue, puis adresse directe. */
    private suspend fun nakanimeEpisodes(ctx: Context, url: String): List<Episode> {
        val routes = listOfNotNull(Nakanime.overlayUrl(url), url)
        val log = mutableListOf<String>()
        for (r in routes) {
            val b = HiddenBrowser.open(ctx)
            try {
                b.load(r)
                val s = b.poll(Source.NAKANIME.episodesScript, 25_000) { Json.episodes(it).isNotEmpty() }
                val text = b.evalString("(document.body&&document.body.innerText||'').slice(0,600)").orEmpty()
                val arr = Json.episodes(s)
                if (arr.isNotEmpty()) {
                    log.add("OK ${arr.size} épisodes via $r")
                    Nakanime.lastEpisodesLog = log
                    return arr
                }
                if (Nakanime.isChallenge(text)) { log.add("Vérification anti-robot Cloudflare via $r"); break }
                log.add((if (Nakanime.isLoginWall(text)) "Écran de connexion" else "0 épisode") + " via $r")
            } finally {
                b.close()
            }
        }
        Nakanime.lastEpisodesLog = log
        return emptyList()
    }

    /** Ouvre la page de l'épisode et attend que le lecteur du site demande le flux vidéo. */
    suspend fun stream(ctx: Context, href: String): Stream? = withContext(Dispatchers.Default) {
        val b = HiddenBrowser.open(ctx)
        try {
            val source = Source.of(href)
            b.load(href)
            b.startSniffer()
            val franime = source == Source.FRANIME
            val maxWait = if (franime) 55_000L else 30_000L
            val lang = Regex("[?&]lang=(\\w+)").find(href)?.groupValues?.get(1) ?: "vf"
            var waited = 0L
            var pick: Sniffed? = null
            while (waited < maxWait && pick == null) {
                delay(500)
                waited += 500
                if (franime && b.sniffed.isEmpty()) Franime.drive(b, waited, if (lang == "vf") "vf" else "vostfr")
                val fresh = b.sniffed.filter { !looksLikeAd(it.url) }
                pick = fresh.firstOrNull { it.url.contains(".m3u8", ignoreCase = true) }
                if (pick == null && waited >= 10_000) pick = fresh.firstOrNull()
            }
            pick ?: b.sniffed.firstOrNull()
        } finally {
            b.close()
        }
        }?.let { hit ->
            // le navigateur est fermé ici : les cookies restent dans le gestionnaire de la WebView
            Stream(hit.url, hit.referer.ifBlank { href }, android.webkit.CookieManager.getInstance().getCookie(hit.url))
        }
}
