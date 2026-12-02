package tv.carateen.app

import android.content.Context
import java.io.File
import java.security.MessageDigest

/** Petit cache disque (fichiers JSON dans le stockage privé de l'app). */
class Store(ctx: Context) {
    private val dir = File(ctx.filesDir, "cache").apply { mkdirs() }

    private fun file(name: String) = File(dir, name)

    fun readCards(): List<Card> = file("cards.json").takeIf { it.exists() }?.let { Json.cards(it.readText()) } ?: emptyList()

    fun writeCards(list: List<Card>) = file("cards.json").writeText(Json.cardsToJson(list))

    fun readEpisodes(href: String): List<Episode> =
        file("ep_${hash(href)}.json").takeIf { it.exists() }?.let { Json.episodes(it.readText()) } ?: emptyList()

    fun writeEpisodes(href: String, list: List<Episode>) = file("ep_${hash(href)}.json").writeText(Json.episodesToJson(list))

    private fun hash(s: String): String =
        MessageDigest.getInstance("MD5").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
}
