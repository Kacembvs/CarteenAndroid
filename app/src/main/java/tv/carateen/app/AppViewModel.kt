package tv.carateen.app

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateListOf
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class Tab(val label: String, val glyph: String) {
    HOME("Accueil", "⌂"), LIST("Ma liste", "★"), DOWNLOADS("Hors-ligne", "⇩"), SETTINGS("Réglages", "⚙")
}

enum class TypeFilter(val label: String) { ALL("Tout"), SERIES("Séries"), FILMS("Films") }
enum class ShowFilter(val label: String) { ALL("Tout"), STARTED("Déjà commencés"), NOT_STARTED("Pas commencés"), IN_LIST("Dans ma liste") }
enum class SortMode(val label: String) { SITE("Ordre du site"), AZ("A → Z") }

sealed interface Screen {
    data class Show(val card: Card) : Screen
    data class Play(val card: Card, val episode: Episode, val list: List<Episode>) : Screen
}

sealed interface Loading {
    data object Idle : Loading
    data class Busy(val text: String) : Loading
    data class Failed(val text: String) : Loading
}

class AppViewModel(app: Application) : AndroidViewModel(app) {
    var tab by mutableStateOf(Tab.HOME)
    val stack = mutableStateListOf<Screen>()
    val screen: Screen? get() = stack.lastOrNull()

    // ---- catalogue
    private var raw by mutableStateOf<Map<Source, List<Card>>>(emptyMap())
    var catalog by mutableStateOf<List<Card>>(emptyList()); private set
    var loaded by mutableStateOf(false); private set
    var syncing by mutableStateOf<Set<Source>>(emptySet()); private set
    var status by mutableStateOf(""); private set
    var error by mutableStateOf<String?>(null); private set
    var report by mutableStateOf<Map<Source, String>>(emptyMap()); private set

    // ---- filtres de l'accueil
    var query by mutableStateOf("")
    var source by mutableStateOf<Source?>(null)
    var type by mutableStateOf(TypeFilter.ALL)
    var genre by mutableStateOf<String?>(null)
    var showFilter by mutableStateOf(ShowFilter.ALL)
    var sort by mutableStateOf(SortMode.SITE)

    // ---- fiche
    var episodes by mutableStateOf<List<Episode>>(emptyList()); private set
    var showState by mutableStateOf<Loading>(Loading.Idle); private set

    // ---- lecture
    var stream by mutableStateOf<Stream?>(null); private set
    var playState by mutableStateOf<Loading>(Loading.Idle); private set

    private var job: Job? = null
    private val ctx get() = getApplication<Application>()

    init {
        viewModelScope.launch(CrashLog.handler) {
            val m = withContext(Dispatchers.IO) { Source.values().associateWith { Cache.cards(it) } }
            raw = m
            rebuild()
            loaded = true
            // Au lancement : sources vides ou anciennes (> 12 h) rechargées l'une après l'autre
            syncList(syncOrder.filter { (raw[it]?.size ?: 0) < 60 || Cache.isStale(it) })
        }
    }

    /** Catalogue affiché : toutes sources, parties regroupées, doublons retirés, langue Anisama appliquée. */
    private var rebuildJob: Job? = null

    /** Calculé hors du thread principal (regroupement des parties, doublons) : avec des milliers de fiches, ça gelait l'écran. */
    fun rebuild() {
        val snapshot = raw
        rebuildJob?.cancel()
        rebuildJob = viewModelScope.launch(Dispatchers.Default + CrashLog.handler) {
            val all = Source.values().flatMap { s -> AnisamaPosters.visible(snapshot[s] ?: emptyList()) }
            val u = all.uniqued()
            withContext(Dispatchers.Main) { catalog = u }
        }
    }

    /** Nakanime (le plus lourd : des dizaines de pages) en dernier, pour que les autres sources soient enregistrées avant. */
    private val syncOrder = listOf(Source.CARATEEN, Source.CARTOONY, Source.ARABIC_TOONS, Source.FRANIME, Source.ANISAMA, Source.NAKANIME)

    private suspend fun syncList(list: List<Source>) {
        if (list.isEmpty() || Work.sync.active) return
        Work.sync.begin("Synchronisation des catalogues", list.size)
        try {
            list.forEachIndexed { i, s ->
                Work.sync.startStep(i, "${s.label} (${i + 1}/${list.size})…")
                sync(s)
                System.gc()
                Work.sync.sub(1f, "${s.label} : ${(raw[s] ?: emptyList()).size} programmes")
            }
        } finally { Work.sync.end() }
    }

    suspend fun sync(s: Source) {
        if (s in syncing) return
        syncing = syncing + s
        error = null
        status = "${s.label} · chargement…"
        val solo = !Work.sync.active
        if (solo) Work.sync.begin("Synchronisation · ${s.label}", 1)
        val t0 = System.currentTimeMillis()
        var lastPartial = 0L
        try {
            val old = raw[s] ?: emptyList()
            val found = Scraper.catalog(ctx, s, { msg ->
                status = msg
                val m = Regex("(\\d+)/(\\d+)").find(msg)
                if (m != null) Work.sync.sub(m.groupValues[1].toFloat() / m.groupValues[2].toFloat().coerceAtLeast(1f), msg) else Work.sync.sub(0f, msg)
            }) { part ->
                Work.sync.sub(part.size.toFloat() / maxOf(old.size, part.size + 200).toFloat(), "${s.label} · ${part.size} programmes")
                val now = System.currentTimeMillis()
                if (old.isEmpty() && now - lastPartial > 2500) {
                    lastPartial = now
                    raw = raw + (s to part.distinctBy { it.href })
                    rebuild()
                    status = "${s.label} · ${part.size} programmes"
                }
            }
            if (found.isNotEmpty()) {
                val merged = Cache.reconcile(old, found)
                withContext(Dispatchers.IO) { Cache.save(merged, s) }
                raw = raw + (s to merged)
                rebuild()
                GenreStore.start(catalog)
                report = report + (s to "${merged.size} programmes (${(System.currentTimeMillis() - t0) / 1000} s)")
            } else {
                report = report + (s to "0 programme trouvé (${(System.currentTimeMillis() - t0) / 1000} s)" + if (old.isNotEmpty()) " · ${old.size} gardés en cache" else "")
                if (old.isEmpty()) error = "${s.label} : catalogue introuvable. Vérifie la connexion puis réessaie."
            }
        } catch (e: Exception) {
            report = report + (s to "Erreur : ${e.javaClass.simpleName} ${e.message ?: ""}")
            if (raw[s].isNullOrEmpty()) error = "${s.label} : ${e.message ?: "erreur"}"
        } finally {
            syncing = syncing - s
            if (syncing.isEmpty()) status = ""
            if (solo) Work.sync.end()
        }
    }

    fun cachedCount(s: Source) = raw[s]?.size ?: 0

    fun syncAll(): Boolean {
        if (Work.sync.active) return false
        viewModelScope.launch(CrashLog.handler) { syncList(syncOrder) }
        return true
    }
    fun reload(s: Source) { viewModelScope.launch(CrashLog.handler) { sync(s) } }

    fun clearCaches() {
        viewModelScope.launch(Dispatchers.IO + CrashLog.handler) {
            java.io.File(Prefs.app.filesDir, "Episodes2").deleteRecursively()
        }
    }

    // ---- navigation
    fun openShow(card: Card) {
        stack.add(Screen.Show(card))
        loadEpisodes(card, force = false)
    }

    fun loadEpisodes(card: Card, force: Boolean) {
        job?.cancel()
        val cached = Cache.episodes(card.href)
        episodes = cached
        val age = Cache.episodesAge(card.href)
        // Série regroupée (saisons) mais liste enregistrée d'avant le regroupement : on la relit
        val staleParts = PartGroups.parts[card.href]?.let { p -> cached.mapNotNull { it.part }.toSet().size < p.size } ?: false
        if (!force && !staleParts && cached.isNotEmpty() && age != null && age < 6) { showState = Loading.Idle; return }
        showState = Loading.Busy(if (cached.isEmpty()) "Chargement des épisodes…" else "Mise à jour…")
        job = viewModelScope.launch(CrashLog.handler) {
            Work.eps.begin("Lecture des épisodes", 1)
            Work.eps.sub(0.1f, "Ouverture de la page ${card.source.label}…")
            val list = try { Scraper.episodes(ctx, card) } catch (e: Exception) { emptyList() } finally { Work.eps.end() }
            if (list.isNotEmpty()) {
                episodes = list
                withContext(Dispatchers.IO) { Cache.saveEpisodes(list, card.href) }
                showState = Loading.Idle
            } else {
                showState = if (episodes.isEmpty()) Loading.Failed("Aucun épisode trouvé.") else Loading.Idle
            }
        }
    }

    fun play(card: Card, episode: Episode, list: List<Episode> = episodes) {
        if (episode.href.let { Source.of(it).playsInBrowser }) {
            // Nakanime : lecteur externe, la page s'ouvre dans le navigateur
            Library.noteWebEpisode(episode.href, episode.title, card.title, card.href, card.poster)
            runCatching {
                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(episode.href)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            return
        }
        if (screen is Screen.Play) stack.removeAt(stack.lastIndex)
        stack.add(Screen.Play(card, episode, list))
        Downloads.localFile(episode.href)?.let { f ->
            job?.cancel()
            stream = Stream(android.net.Uri.fromFile(f).toString(), null, null)
            playState = Loading.Idle
            return
        }
        stream = null
        playState = Loading.Busy("Recherche du flux vidéo…")
        job?.cancel()
        job = viewModelScope.launch(CrashLog.handler) {
            val s = try { Scraper.stream(ctx, episode.href) } catch (e: Exception) { null }
            if (s != null) { stream = s; playState = Loading.Idle }
            else playState = Loading.Failed("Aucun flux vidéo trouvé pour cet épisode.")
        }
    }

    fun playOffline(r: DLRecord) {
        val card = catalog.firstOrNull { it.href == r.showHref } ?: Card(r.show, r.showHref, r.poster)
        val eps = Downloads.records.filter { it.showHref == r.showHref && it.state == DLState.DONE }.map { Episode(it.title, it.id) }.reversed()
        play(card, Episode(r.title, r.id), eps)
    }

    fun nextAfter(p: Screen.Play): Episode? {
        val i = p.list.indexOfFirst { it.href == p.episode.href }
        return if (i >= 0) p.list.getOrNull(i + 1) else null
    }

    fun back(): Boolean {
        if (stack.isEmpty()) return false
        val top = stack.removeAt(stack.lastIndex)
        if (top is Screen.Play) { job?.cancel(); stream = null }
        if (top is Screen.Show) job?.cancel()
        return true
    }

    // ---- accueil : filtrage
    private fun started(c: Card) = Library.history.any { it.showHref == c.href }

    fun filtered(): List<Card> {
        var l = catalog
        source?.let { s -> l = l.filter { it.source == s } }
        when (type) {
            TypeFilter.SERIES -> l = l.filter { !it.isMovie }
            TypeFilter.FILMS -> l = l.filter { it.isMovie }
            TypeFilter.ALL -> {}
        }
        genre?.let { g -> l = l.filter { GenreStore.has(it, g) } }
        when (showFilter) {
            ShowFilter.STARTED -> l = l.filter { started(it) }
            ShowFilter.NOT_STARTED -> l = l.filter { !started(it) }
            ShowFilter.IN_LIST -> l = l.filter { Library.inMyList(it) }
            ShowFilter.ALL -> {}
        }
        if (query.isNotBlank()) l = l.filter { Fuzzy.matches(query, it.title) }
        if (sort == SortMode.AZ) l = l.sortedBy { it.title.foldAccents().lowercase() }
        return l
    }

    val hasActiveFilter: Boolean
        get() = query.isNotBlank() || source != null || type != TypeFilter.ALL || genre != null || showFilter != ShowFilter.ALL || sort != SortMode.SITE

    fun resetFilters() { query = ""; source = null; type = TypeFilter.ALL; genre = null; showFilter = ShowFilter.ALL; sort = SortMode.SITE }

    fun openByHref(href: String) {
        catalog.firstOrNull { it.href == href }?.let { openShow(it) }
    }
}
