package tv.carateen.app

import android.annotation.SuppressLint
import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.webkit.RenderProcessGoneDetail
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONTokener
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.coroutines.resume

/**
 * Conteneur où les navigateurs invisibles sont accrochés (derrière l'interface, entièrement recouverts) :
 * une WebView détachée de la fenêtre ne dessine rien, et les sites qui chargent leurs cartes au défilement n'en rendent que 20.
 */
object BrowserHost {
    @Volatile var container: ViewGroup? = null
    /** Dernier relevé de lecture de catalogue par source, affiché dans Réglages → Diagnostic. */
    val collectLog = java.util.concurrent.ConcurrentHashMap<String, String>()
}

/** Flux vidéo vu passer dans le trafic de la page. */
data class Sniffed(val url: String, val referer: String)

/**
 * Navigateur invisible (WebView hors écran) qui charge les pages des sites.
 * Créé par [open] ; ses méthodes peuvent être appelées depuis n'importe quel thread (elles passent par le thread principal),
 * ce qui laisse l'analyse lourde des catalogues hors du thread de l'interface.
 */
@SuppressLint("SetJavaScriptEnabled")
class HiddenBrowser(ctx: Context) {
    val web = WebView(ctx.applicationContext)
    companion object {
        suspend fun open(ctx: Context): HiddenBrowser = withContext(Dispatchers.Main) { HiddenBrowser(ctx) }
    }

    val sniffed = CopyOnWriteArrayList<Sniffed>()
    val frames = CopyOnWriteArrayList<String>()

    @Volatile private var loaded: CompletableDeferred<Unit>? = null
    @Volatile private var currentPage = ""
    @Volatile var dead = false
    private var attached = false
    private val heavyRx = Regex("""\.(jpe?g|png|gif|webp|avif|svg|ico|woff2?|ttf|otf)(\?|#|$)""", RegexOption.IGNORE_CASE)
    private val mediaRx = Regex("""\.(m3u8|mp4|webm|mkv|mov)(\?|#|$)|videoplayback""", RegexOption.IGNORE_CASE)

    private inner class Bridge {
        @JavascriptInterface
        fun sniff(url: String, page: String, kind: String) {
            if (kind == "frame") {
                if (!frames.contains(url)) frames.add(url)
                return
            }
            if (sniffed.none { it.url == url }) sniffed.add(Sniffed(url, page))
        }
    }

    init {
        with(web.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            mediaPlaybackRequiresUserGesture = false
            userAgentString = USER_AGENT
            mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            // Les catalogues contiennent des milliers d'affiches : on ne les télécharge pas ici (les adresses restent lisibles dans la page).
            // Charger toutes ces images faisait dépasser la mémoire du moteur web, qui était alors tué par Android.
            loadsImagesAutomatically = false
            blockNetworkImage = true
        }
        val host = BrowserHost.container
        if (host != null) {
            // Accrochée derrière l'interface (index 0) : la page est dessinée et défile pour de vrai, mais on ne la voit pas
            host.addView(web, 0, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            attached = true
        } else {
            web.visibility = View.INVISIBLE
            web.measure(
                View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY),
            )
            web.layout(0, 0, 1080, 1920)
        }
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)
        web.addJavascriptInterface(Bridge(), "CSNative")

        web.webChromeClient = WebChromeClient()
        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
                val u = request.url.toString()
                if (heavyRx.containsMatchIn(u) && !mediaRx.containsMatchIn(u)) {
                    return WebResourceResponse("text/plain", "utf-8", java.io.ByteArrayInputStream(ByteArray(0)))
                }
                if (mediaRx.containsMatchIn(u) && sniffed.none { it.url == u }) {
                    val ref = request.requestHeaders?.get("Referer") ?: currentPage
                    sniffed.add(Sniffed(u, ref))
                }
                return null
            }

            /** Le processus de rendu a été tué (mémoire) : sans cette réponse, Android ferme toute l'appli. */
            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                dead = true
                CrashLog.write("Rendu WebView arrêté (${if (detail.didCrash()) "plantage" else "mémoire insuffisante"})", RuntimeException("onRenderProcessGone"))
                loaded?.complete(Unit)
                return true
            }

            override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                view.evaluateJavascript(Scripts.MUTE_MEDIA, null)
            }

            override fun onPageFinished(view: WebView, url: String?) {
                url?.let { currentPage = it }
                loaded?.complete(Unit)
            }
        }
    }

    suspend fun load(url: String, timeoutMs: Long = 20_000) {
        val d = CompletableDeferred<Unit>()
        loaded = d
        currentPage = url
        withContext(Dispatchers.Main) { try { web.loadUrl(url) } catch (e: Exception) {} }
        withTimeoutOrNull(timeoutMs) { d.await() }
    }

    /** Lance le script « sniffer » (clics de lecture, détection des flux) sur la page de l'épisode. */
    fun startSniffer() {
        web.post { web.evaluateJavascript(Scripts.SNIFFER, null) }
    }

    suspend fun eval(script: String): String? = if (dead) null else withContext(Dispatchers.Main) {
        suspendCancellableCoroutine<String?> { c ->
            try { web.evaluateJavascript(script) { if (c.isActive) c.resume(it) } } catch (e: Exception) { if (c.isActive) c.resume(null) }
        }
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
        while (waited < maxMs && !dead) {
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

    /** Attend la grille, clique « tout afficher », puis défile par petits pas (rendu paresseux) en cumulant les cartes. */
    suspend fun collectCards(source: Source, maxMs: Long = 300_000, onProgress: (List<Card>) -> Unit = {}): String {
        for (i in 0 until 20) {
            if (evalBool(source.readyScript)) break
            delay(500)
        }
        var last = "[]"
        var lastCount = -1
        var idle = 0
        var waited = 0L
        var steps = 0
        var clicks = 0
        val t0 = System.currentTimeMillis()
        val ready = evalBool(source.readyScript)
        while (waited < maxMs && !dead) {
            steps++
            if (eval(source.loadAllScript) == "1") clicks++
            eval("window.scrollBy(0, Math.max(300, window.innerHeight * 0.7))")
            delay(350)
            waited += 350
            evalString(source.cardsScript)?.let { last = it }
            val found = Json.cards(last)
            onProgress(found)
            val atBottom = evalBool("window.scrollY + window.innerHeight >= document.documentElement.scrollHeight - 8")
            idle = if (atBottom && found.size == lastCount) idle + 1 else 0
            lastCount = found.size
            if (idle >= source.idleLimit) break
        }
        val h = eval("document.documentElement.scrollHeight + 'x' + window.innerHeight")
        BrowserHost.collectLog[source.key] = "${Json.cards(last).size} cartes · prête=$ready · $steps défilements · bouton « tout » cliqué $clicks fois · page $h · " +
            "${(System.currentTimeMillis() - t0) / 1000} s" + if (dead) " · moteur web tué" else ""
        return last
    }

    fun cookieFor(url: String): String? = CookieManager.getInstance().getCookie(url)

    fun close() {
        Handler(Looper.getMainLooper()).post {
            try {
                web.stopLoading()
                if (attached) (web.parent as? ViewGroup)?.removeView(web)
                web.loadUrl("about:blank")
                web.destroy()
            } catch (e: Exception) {
            }
        }
    }
}
