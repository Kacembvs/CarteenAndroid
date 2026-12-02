package tv.carateen.app

import android.annotation.SuppressLint
import android.content.Context
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONTokener
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.coroutines.resume

const val USER_AGENT =
    "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"

/** Flux vidéo vu passer dans le trafic de la page. */
data class Sniffed(val url: String, val referer: String)

/**
 * Navigateur invisible (WebView hors écran) qui charge les pages de Carateen.tv.
 * À créer et utiliser sur le thread principal.
 */
@SuppressLint("SetJavaScriptEnabled")
class HiddenBrowser(ctx: Context) {
    val web = WebView(ctx.applicationContext)
    val sniffed = CopyOnWriteArrayList<Sniffed>()

    private var loaded: CompletableDeferred<Unit>? = null
    private var currentPage = ""
    private val mediaRx = Regex("""\.(m3u8|mp4|webm|mkv|mov)(\?|#|$)|videoplayback""", RegexOption.IGNORE_CASE)

    init {
        with(web.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            userAgentString = USER_AGENT
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            loadsImagesAutomatically = true
        }
        // Le site ne rend ses cartes que si la page a une taille : on lui en donne une, sans l'afficher
        web.visibility = View.INVISIBLE
        web.measure(
            View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY),
        )
        web.layout(0, 0, 1080, 1920)
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)

        web.webChromeClient = WebChromeClient()
        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                val u = request.url.toString()
                if (mediaRx.containsMatchIn(u) && sniffed.none { it.url == u }) {
                    val ref = request.requestHeaders?.get("Referer") ?: currentPage
                    sniffed.add(Sniffed(u, ref))
                }
                return null
            }

            override fun onPageFinished(view: WebView, url: String?) {
                url?.let { currentPage = it }
                view.evaluateJavascript(Scripts.AUTOPLAY, null)
                loaded?.complete(Unit)
            }
        }
    }

    suspend fun load(url: String, timeoutMs: Long = 20_000) {
        val d = CompletableDeferred<Unit>()
        loaded = d
        currentPage = url
        web.loadUrl(url)
        withTimeoutOrNull(timeoutMs) { d.await() }
    }

    suspend fun eval(script: String): String? = suspendCancellableCoroutine { c ->
        web.evaluateJavascript(script) { c.resume(it) }
    }

    /** Le résultat d'evaluateJavascript est du JSON : une chaîne JS arrive entre guillemets et échappée. */
    suspend fun evalString(script: String): String? {
        val raw = eval(script) ?: return null
        if (raw == "null") return null
        return try {
            JSONTokener(raw).nextValue() as? String
        } catch (e: Exception) {
            null
        }
    }

    suspend fun evalBool(script: String): Boolean = eval(script) == "true"

    /** Exécute le script jusqu'à ce que le résultat soit stable et valide (les pages sont rendues en JavaScript). */
    suspend fun poll(script: String, maxMs: Long, ok: (String) -> Boolean): String {
        var last = "[]"
        var stable = 0
        var waited = 0L
        while (waited < maxMs) {
            eval("window.scrollTo(0, document.body.scrollHeight)")
            val s = evalString(script)
            if (s != null) {
                if (ok(s) && s == last) {
                    stable++
                    if (stable >= 2) return s
                } else {
                    stable = 0
                }
                last = s
            }
            delay(1000)
            waited += 1000
        }
        return last
    }

    /** Clique « tout afficher », puis défile par petits pas pour déclencher le rendu paresseux, en cumulant les cartes. */
    suspend fun collectCards(maxMs: Long = 180_000, onCount: (Int) -> Unit): String {
        for (i in 0 until 20) {
            if (evalBool(Scripts.READY)) break
            delay(500)
        }
        var last = "[]"
        var lastCount = -1
        var idle = 0
        var waited = 0L
        while (waited < maxMs) {
            eval(Scripts.LOAD_ALL)
            eval("window.scrollBy(0, Math.max(300, window.innerHeight * 0.7))")
            delay(450)
            waited += 450
            evalString(Scripts.CARDS)?.let { last = it }
            val count = Json.cards(last).size
            onCount(count)
            val atBottom = evalBool("window.scrollY + window.innerHeight >= document.documentElement.scrollHeight - 8")
            idle = if (atBottom && count == lastCount) idle + 1 else 0
            lastCount = count
            if (idle >= 4) break
        }
        return last
    }

    fun cookieFor(url: String): String? = CookieManager.getInstance().getCookie(url)

    fun close() {
        try {
            web.stopLoading()
            web.loadUrl("about:blank")
            web.destroy()
        } catch (e: Exception) {
        }
    }
}
