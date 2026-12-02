package tv.carateen.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

const val USER_AGENT =
    "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"

object Net {
    /** Texte d'une page (null si le serveur ne répond pas 200). */
    suspend fun text(url: String, referer: String? = null, timeoutMs: Int = 25_000): String? = withContext(Dispatchers.IO) {
        try {
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = timeoutMs
            c.readTimeout = timeoutMs
            c.setRequestProperty("User-Agent", USER_AGENT)
            c.setRequestProperty("Accept-Language", "ar,fr;q=0.8,en;q=0.6")
            referer?.let { c.setRequestProperty("Referer", it) }
            if (c.responseCode != 200) return@withContext null
            c.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } catch (e: Exception) {
            null
        }
    }

    /** Télécharge dans un fichier (null en cas d'échec). */
    suspend fun file(url: String, dest: File, referer: String? = null, timeoutMs: Int = 60_000): Boolean = withContext(Dispatchers.IO) {
        try {
            val c = URL(url).openConnection() as HttpURLConnection
            c.connectTimeout = timeoutMs
            c.readTimeout = timeoutMs
            c.setRequestProperty("User-Agent", USER_AGENT)
            referer?.let { c.setRequestProperty("Referer", it) }
            if (c.responseCode != 200) return@withContext false
            c.inputStream.use { i -> dest.outputStream().use { o -> i.copyTo(o) } }
            true
        } catch (e: Exception) {
            false
        }
    }

    suspend fun postJson(url: String, body: String, timeoutMs: Int = 20_000): Pair<Int, String> = withContext(Dispatchers.IO) {
        try {
            val c = URL(url).openConnection() as HttpURLConnection
            c.requestMethod = "POST"
            c.connectTimeout = timeoutMs
            c.readTimeout = timeoutMs
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(body.toByteArray()) }
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else c.errorStream
            code to (stream?.bufferedReader()?.use { it.readText() } ?: "")
        } catch (e: Exception) {
            0 to (e.message ?: "")
        }
    }
}
