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

    /** Android garde la raison de la dernière fermeture du processus : mémoire, plantage natif, blocage… même sans exception Java. */
    fun checkExit(ctx: android.content.Context) {
        if (android.os.Build.VERSION.SDK_INT < 30) return
        runCatching {
            val am = ctx.getSystemService(android.content.Context.ACTIVITY_SERVICE) as android.app.ActivityManager
            val info = am.getHistoricalProcessExitReasons(ctx.packageName, 0, 15).firstOrNull { it.processName == ctx.packageName } ?: return
            if (info.timestamp <= Prefs.long("exit.seen", 0L)) return
            Prefs.put("exit.seen", info.timestamp)
            val name = when (info.reason) {
                android.app.ApplicationExitInfo.REASON_LOW_MEMORY -> "mémoire insuffisante (tué par Android)"
                android.app.ApplicationExitInfo.REASON_CRASH -> "plantage Java"
                android.app.ApplicationExitInfo.REASON_CRASH_NATIVE -> "plantage natif (WebView ?)"
                android.app.ApplicationExitInfo.REASON_ANR -> "application ne répond pas"
                android.app.ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "ressources excessives"
                android.app.ApplicationExitInfo.REASON_SIGNALED -> "signal système"
                android.app.ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "échec d'initialisation"
                android.app.ApplicationExitInfo.REASON_USER_REQUESTED, android.app.ApplicationExitInfo.REASON_EXIT_SELF -> return
                else -> "raison ${info.reason}"
            }
            val d = SimpleDateFormat("dd/MM HH:mm:ss", Locale.FRANCE).format(Date(info.timestamp))
            val prev = last()
            file.writeText("$d · Fermeture précédente : $name\n${info.description ?: ""}\nmémoire : ${info.rss / 1024 / 1024} Mo" + (prev?.let { "\n\n$it" } ?: ""))
        }
    }

    fun last(): String? = runCatching { file.takeIf { it.exists() }?.readText() }.getOrNull()
    fun clear() { runCatching { file.delete() } }
}
