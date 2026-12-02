package tv.carateen.app

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

enum class DLState { RESOLVING, DOWNLOADING, DONE, FAILED }

data class DLRecord(
    val id: String, val title: String, val show: String, val showHref: String, val poster: String?,
    val state: DLState, val progress: Float, val path: String?, val message: String?,
)

/** Téléchargements hors-ligne : MP4 direct, ou HLS assemblé en un seul fichier .ts (lisible partout). */
object Downloads {
    var records by mutableStateOf<List<DLRecord>>(emptyList()); private set
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + CrashLog.handler)
    private val jobs = mutableMapOf<String, Job>()
    private val gate = kotlinx.coroutines.sync.Semaphore(2)

    val dir: File get() = (Prefs.app.getExternalFilesDir("Downloads") ?: File(Prefs.app.filesDir, "Downloads")).apply { mkdirs() }

    fun load() {
        records = Json.parse(Prefs.str("dl.records", "[]")) { o ->
            DLRecord(o.optString("id"), o.optString("title"), o.optString("show"), o.optString("showHref"), o.optString("poster").ifBlank { null },
                runCatching { DLState.valueOf(o.optString("state")) }.getOrDefault(DLState.FAILED), o.optDouble("progress", 0.0).toFloat(),
                o.optString("path").ifBlank { null }, o.optString("message").ifBlank { null })
        }.map { r ->
            // téléchargement interrompu par la fermeture de l'appli
            if (r.state == DLState.RESOLVING || r.state == DLState.DOWNLOADING) r.copy(state = DLState.FAILED, message = "Interrompu · réessaie") else r
        }
    }

    @Synchronized private fun save() {
        val a = JSONArray()
        records.forEach { r ->
            a.put(JSONObject().put("id", r.id).put("title", r.title).put("show", r.show).put("showHref", r.showHref).put("poster", r.poster ?: "")
                .put("state", r.state.name).put("progress", r.progress.toDouble()).put("path", r.path ?: "").put("message", r.message ?: ""))
        }
        Prefs.put("dl.records", a.toString())
    }

    @Synchronized private fun upsert(id: String, f: (DLRecord) -> DLRecord) {
        records = records.map { if (it.id == id) f(it) else it }
        save()
    }

    fun record(id: String) = records.firstOrNull { it.id == id }
    fun localFile(id: String): File? = record(id)?.takeIf { it.state == DLState.DONE }?.path?.let { File(it) }?.takeIf { it.exists() }

    private fun safe(s: String) = s.replace(Regex("[\\\\/:*?\"<>|\\n\\r\\t]"), " ").replace(Regex("\\s+"), " ").trim().take(80).ifEmpty { "video" }

    fun enqueue(ctx: Context, ep: Episode, show: Card) {
        val cur = record(ep.href)
        if (cur != null && (cur.state == DLState.DONE || cur.state == DLState.DOWNLOADING || cur.state == DLState.RESOLVING)) return
        val r = DLRecord(ep.href, ep.plainTitle, show.title, show.href, show.poster, DLState.RESOLVING, 0f, null, "En attente…")
        synchronized(this) { records = listOf(r) + records.filter { it.id != ep.href }; save() }
        jobs[ep.href] = scope.launch {
            gate.acquire()
            try {
                upsert(ep.href) { it.copy(message = "Recherche du flux vidéo…") }
                val s = Scraper.stream(ctx, ep.href)
                if (s == null) { upsert(ep.href) { it.copy(state = DLState.FAILED, message = "Aucun flux vidéo trouvé") }; return@launch }
                val folder = File(dir, safe(show.title)).apply { mkdirs() }
                val headers = buildMap {
                    put("User-Agent", USER_AGENT)
                    s.referer?.let { put("Referer", it) }
                    s.cookie?.takeIf { it.isNotBlank() }?.let { put("Cookie", it) }
                }
                upsert(ep.href) { it.copy(state = DLState.DOWNLOADING, message = null) }
                val out = if (s.url.contains(".m3u8", true)) hls(ep.href, s.url, headers, File(folder, safe(ep.plainTitle) + ".ts"))
                else file(ep.href, s.url, headers, File(folder, safe(ep.plainTitle) + ".mp4"))
                upsert(ep.href) { it.copy(state = DLState.DONE, progress = 1f, path = out.absolutePath, message = "${out.length() / 1_048_576} Mo") }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                upsert(ep.href) { it.copy(state = DLState.FAILED, message = "Échec : ${e.message ?: e.javaClass.simpleName}") }
            } finally {
                gate.release()
                jobs.remove(ep.href)
            }
        }
    }

    fun delete(id: String) {
        jobs.remove(id)?.cancel()
        record(id)?.path?.let { p -> runCatching { File(p).delete(); File(p).parentFile?.takeIf { it.list().isNullOrEmpty() }?.delete() } }
        synchronized(this) { records = records.filter { it.id != id }; save() }
    }

    // ---------------------------------------------------------------- transport

    private fun open(url: String, headers: Map<String, String>): HttpURLConnection {
        var u = url
        repeat(6) {
            val c = URL(u).openConnection() as HttpURLConnection
            c.instanceFollowRedirects = false
            c.connectTimeout = 30_000; c.readTimeout = 60_000
            headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
            val code = c.responseCode
            if (code in 300..399) { u = URL(URL(u), c.getHeaderField("Location")).toString(); c.disconnect(); return@repeat }
            if (code !in 200..299) throw RuntimeException("HTTP $code")
            return c
        }
        throw RuntimeException("Trop de redirections")
    }

    private fun bytes(url: String, headers: Map<String, String>): ByteArray {
        var last: Exception? = null
        repeat(3) { try { return open(url, headers).inputStream.use { it.readBytes() } } catch (e: Exception) { last = e; Thread.sleep(1500) } }
        throw last ?: RuntimeException("échec")
    }

    private suspend fun file(id: String, url: String, headers: Map<String, String>, dest: File): File {
        val tmp = File(dest.path + ".part")
        val c = open(url, headers)
        val total = c.contentLengthLong
        var done = 0L
        var lastTick = 0L
        c.inputStream.use { inp ->
            FileOutputStream(tmp).use { out ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val n = inp.read(buf); if (n < 0) break
                    out.write(buf, 0, n); done += n
                    val now = System.currentTimeMillis()
                    if (now - lastTick > 700) {
                        lastTick = now
                        upsert(id) { it.copy(progress = if (total > 0) done.toFloat() / total else 0f, message = "${done / 1_048_576} Mo" + if (total > 0) " / ${total / 1_048_576} Mo" else "") }
                    }
                }
            }
        }
        dest.delete(); tmp.renameTo(dest)
        return dest
    }

    private fun text(url: String, headers: Map<String, String>) = String(bytes(url, headers), Charsets.UTF_8)
    private fun abs(base: String, rel: String) = URL(URL(base), rel.trim()).toString()

    private suspend fun hls(id: String, url0: String, headers: Map<String, String>, dest: File): File {
        var url = url0
        var pl = text(url, headers)
        // liste maîtresse : on prend la meilleure qualité
        if (pl.contains("#EXT-X-STREAM-INF")) {
            val lines = pl.lines()
            var best = -1L; var pick: String? = null
            lines.forEachIndexed { i, l ->
                if (l.startsWith("#EXT-X-STREAM-INF")) {
                    val bw = Regex("BANDWIDTH=(\\d+)").find(l)?.groupValues?.get(1)?.toLongOrNull() ?: 0
                    val next = lines.drop(i + 1).firstOrNull { it.isNotBlank() && !it.startsWith("#") }
                    if (next != null && bw >= best) { best = bw; pick = next }
                }
            }
            url = abs(url, pick ?: throw RuntimeException("liste HLS vide"))
            pl = text(url, headers)
        }
        data class Seg(val uri: String, val key: String?, val iv: ByteArray?, val seq: Long)
        val segs = mutableListOf<Seg>()
        var key: String? = null; var iv: ByteArray? = null
        var seq = Regex("#EXT-X-MEDIA-SEQUENCE:(\\d+)").find(pl)?.groupValues?.get(1)?.toLongOrNull() ?: 0L
        for (l in pl.lines()) {
            when {
                l.startsWith("#EXT-X-KEY") -> {
                    val method = Regex("METHOD=([A-Z0-9-]+)").find(l)?.groupValues?.get(1)
                    if (method == "NONE") { key = null; iv = null }
                    else if (method == "AES-128") {
                        key = Regex("URI=\"([^\"]+)\"").find(l)?.groupValues?.get(1)?.let { abs(url, it) }
                        iv = Regex("IV=0[xX]([0-9a-fA-F]+)").find(l)?.groupValues?.get(1)?.padStart(32, '0')?.chunked(2)?.map { it.toInt(16).toByte() }?.toByteArray()
                    } else throw RuntimeException("vidéo protégée ($method)")
                }
                l.startsWith("#EXT-X-MAP") -> throw RuntimeException("format fMP4 non pris en charge")
                l.isNotBlank() && !l.startsWith("#") -> { segs += Seg(abs(url, l), key, iv, seq); seq++ }
            }
        }
        if (segs.isEmpty()) throw RuntimeException("aucun segment")
        val keys = mutableMapOf<String, ByteArray>()
        val tmp = File(dest.path + ".part")
        FileOutputStream(tmp).use { out ->
            segs.forEachIndexed { i, s ->
                currentCoroutineContext().ensureActive()
                var data = bytes(s.uri, headers)
                if (s.key != null) {
                    val k = keys.getOrPut(s.key) { bytes(s.key, headers) }
                    val ivb = s.iv ?: ByteArray(16).also { b -> var v = s.seq; for (j in 15 downTo 8) { b[j] = (v and 0xFF).toByte(); v = v shr 8 } }
                    val c = Cipher.getInstance("AES/CBC/PKCS5Padding")
                    c.init(Cipher.DECRYPT_MODE, SecretKeySpec(k, "AES"), IvParameterSpec(ivb))
                    data = c.doFinal(data)
                }
                out.write(data)
                upsert(id) { it.copy(progress = (i + 1f) / segs.size, message = "Segment ${i + 1}/${segs.size} · ${tmp.length() / 1_048_576} Mo") }
            }
        }
        dest.delete(); tmp.renameTo(dest)
        return dest
    }
}
