package tv.carateen.app

/** Sources de contenu. La source d'un programme ou d'un épisode se déduit du NOM D'HÔTE de son URL. */
enum class Source(val label: String, val defaultUrl: String, val urlKey: String, val cacheKey: String) {
    CARATEEN("Carateen", "https://carateen.tv/", "baseURL", "cards.cache"),
    CARTOONY("Cartoony", "https://cartoony.net/", "baseURL.cartoony", "cards.cache.cartoony"),
    ARABIC_TOONS("Arabic Toons", "https://arabic-toons.com/", "baseURL.arabictoons", "cards.cache.arabictoons"),
    NAKANIME("Nakanime", "https://nakanime.tv/", "baseURL.nakanime", "cards.cache.nakanime"),
    ANISAMA("Anisama", "https://anisama.fr/catalogue/", "baseURL.anisama", "cards.cache.anisama"),
    FRANIME("Franime", "https://franime.fr/", "baseURL.franime", "cards.cache.franime");

    val key: String get() = name.lowercase()

    val baseUrl: String get() = Prefs.str(urlKey).ifBlank { defaultUrl }

    /** Pages de catalogue : une ou plusieurs adresses séparées par un espace, une virgule ou un retour à la ligne. */
    val catalogUrls: List<String> get() = baseUrl.split(' ', ',', ';', '\n', '\t').filter { it.isNotBlank() }

    /** Nakanime : lecteur externe (Vidmoly), la page s'ouvre dans le navigateur intégré. */
    val playsInBrowser: Boolean get() = this == NAKANIME
    val supportsDownload: Boolean get() = !playsInBrowser
    val scriptOrdersEpisodes: Boolean get() = this == NAKANIME || this == ANISAMA || this == FRANIME

    val readyScript: String
        get() = when (this) {
            CARATEEN -> "!!document.getElementById('allShowsGrid')"
            NAKANIME -> "document.querySelectorAll('a[href*=\"/anime/\"]').length > 2"
            ANISAMA -> "document.querySelectorAll('a[href*=\"/catalogue/\"]').length > 2"
            FRANIME -> "document.querySelectorAll('a[href*=\"/anime/\"]').length > 2"
            CARTOONY, ARABIC_TOONS -> "document.querySelectorAll('a img').length > 3"
        }

    val loadAllScript: String get() = if (this == CARATEEN) Scripts.LOAD_ALL else Scripts.CARTOONY_LOAD_ALL

    val cardsScript: String
        get() = when (this) {
            CARATEEN -> Scripts.CARDS
            NAKANIME -> Scripts.NAKANIME_CARDS
            else -> Scripts.CARTOONY_CARDS
        }

    val episodesScript: String
        get() = when (this) {
            CARATEEN -> Scripts.EPISODES
            NAKANIME -> Scripts.NAKANIME_EPISODES
            ANISAMA -> "window.__anisLang='${langPref()}';" + Scripts.ANISAMA_EPISODES
            FRANIME -> "window.__frLang='${langPref()}';" + Scripts.FRANIME_EPISODES
            CARTOONY, ARABIC_TOONS -> Scripts.CARTOONY_EPISODES
        }

    val idleLimit: Int
        get() = when (this) {
            CARATEEN -> 4
            NAKANIME -> 10
            else -> 16
        }

    companion object {
        fun langPref(): String = if (Prefs.str("anisama.lang", "vf") == "vostfr") "vostfr" else "vf"

        fun of(href: String): Source {
            val host = (runCatching { java.net.URI(href).host }.getOrNull() ?: href).lowercase()
            return when {
                host.contains("arabic-toons") -> ARABIC_TOONS
                host.contains("nakanime") -> NAKANIME
                host.contains("anisama") -> ANISAMA
                host.contains("franime") -> FRANIME
                host.contains("cartoony") -> CARTOONY
                else -> CARATEEN
            }
        }

        fun fromKey(k: String?): Source? = values().firstOrNull { it.key == k }
    }
}
