package tv.carateen.app

import kotlinx.coroutines.CoroutineExceptionHandler
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Garde la trace du dernier plantage (et des erreurs interceptées) pour l'afficher dans Réglages → Diagnostic. */
object CrashLog {
    private val file get() = File(Prefs.app.filesDir, "crash.txt")

    fun install() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            write("PLANTAGE sur le fil « ${t.name} »", e)
            previous?.uncaughtException(t, e)
        }
    }

    /** Pour les coroutines : l'erreur est notée au lieu de fermer l'appli. */
    val handler = CoroutineExceptionHandler { _, e -> write("Erreur interceptée", e) }

    fun write(title: String, e: Throwable) {
        runCatching {
            val d = SimpleDateFormat("dd/MM HH:mm:ss", Locale.FRANCE).format(Date())
            val trace = e.stackTraceToString().lines().take(18).joinToString("\n")
            file.writeText("$d · $title\n$trace")
        }
    }

    fun last(): String? = runCatching { file.takeIf { it.exists() }?.readText() }.getOrNull()
    fun clear() { runCatching { file.delete() } }
}
