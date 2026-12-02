package tv.carateen.app

import java.io.File
import java.security.MessageDigest

/** Catalogues (par source) et listes d'épisodes, conservés entre deux lancements. */
object Cache {
    private val dir: File get() = File(Prefs.app.filesDir, "Episodes2").apply { mkdirs() }

    private fun file(href: String): File {
        val h = MessageDigest.getInstance("MD5").digest(href.toByteArray()).joinToString("") { "%02x".format(it) }
        return File(dir, "$h.json")
    }

    fun episodes(href: String): List<Episode> = file(href).takeIf { it.exists() }?.let { Json.episodes(it.readText()) } ?: emptyList()

    /** Âge (en heures) de la liste enregistrée, null si absente. */
    fun episodesAge(href: String): Double? = file(href).takeIf { it.exists() }?.let { (System.currentTimeMillis() - it.lastModified()) / 3_600_000.0 }

    fun saveEpisodes(eps: List<Episode>, href: String) {
        if (eps.isNotEmpty()) file(href).writeText(Json.episodesToJson(eps))
    }

    private fun cardsFile(s: Source) = File(Prefs.app.filesDir, "cards_${s.key}.json")

    fun cards(s: Source): List<Card> {
        val f = cardsFile(s)
        if (!f.exists()) return emptyList()
        val c = Json.cards(f.readText())
        return when (s) {
            Source.FRANIME -> c.filter { !it.href.contains("ep=") && it.title != "default_affiche" }
            Source.ANISAMA -> c.map { Anisama.withPoster(it) }
            else -> c
        }
    }

    fun save(c: List<Card>, s: Source) {
        cardsFile(s).writeText(Json.cardsToJson(c))
        Prefs.put(s.cacheKey + ".date", System.currentTimeMillis())
    }

    /** Une synchronisation nettement plus courte que le catalogue connu est partielle : on garde les anciennes fiches. */
    fun reconcile(old: List<Card>, new: List<Card>): List<Card> {
        if (old.isEmpty() || new.size >= old.size * 0.9) return new
        val hrefs = new.map { it.href }.toSet()
        return new + old.filter { it.href !in hrefs && !it.href.contains("franime.fr") }
    }

    fun isStale(s: Source, hours: Double = 12.0): Boolean {
        val d = Prefs.long(s.cacheKey + ".date", 0L)
        return d == 0L || System.currentTimeMillis() - d > hours * 3_600_000
    }
}
