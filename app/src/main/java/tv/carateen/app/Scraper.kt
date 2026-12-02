package tv.carateen.app

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Lecture des pages de Carateen.tv via le navigateur invisible. Tout tourne sur le thread principal (WebView). */
object Scraper {
    const val BASE = "https://carateen.tv/"

    private val adWords = listOf("/ads/", "/ad/", "advert", "banner", "preroll", "pre-roll", "promo", "doubleclick", "googlesyndication")

    private fun looksLikeAd(u: String): Boolean {
        val l = u.lowercase()
        return adWords.any { l.contains(it) }
    }

    suspend fun cards(ctx: Context, onCount: (Int) -> Unit): List<Card> = withContext(Dispatchers.Main) {
        val b = HiddenBrowser(ctx)
        try {
            b.load(BASE)
            Json.cards(b.collectCards(onCount = onCount)).distinctBy { it.href }
        } finally {
            b.close()
        }
    }

    suspend fun episodes(ctx: Context, href: String): List<Episode> = withContext(Dispatchers.Main) {
        val b = HiddenBrowser(ctx)
        try {
            b.load(href)
            val s = b.poll(Scripts.EPISODES, 25_000) { Json.episodes(it).isNotEmpty() }
            Json.episodes(s).distinctBy { it.href }
        } finally {
            b.close()
        }
    }

    /** Ouvre la page de l'épisode et attend que le lecteur du site demande le flux vidéo. */
    suspend fun stream(ctx: Context, href: String): Stream? = withContext(Dispatchers.Main) {
        val b = HiddenBrowser(ctx)
        try {
            b.load(href)
            var waited = 0L
            var pick: Sniffed? = null
            while (waited < 30_000 && pick == null) {
                delay(500)
                waited += 500
                val fresh = b.sniffed.filter { !looksLikeAd(it.url) }
                pick = fresh.firstOrNull { it.url.contains(".m3u8", ignoreCase = true) }
                if (pick == null && waited >= 10_000) pick = fresh.firstOrNull()
            }
            pick?.let { Stream(it.url, it.referer.ifBlank { href }, b.cookieFor(it.url)) }
        } finally {
            b.close()
        }
    }
}
