package tv.carateen.app

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers

sealed interface Screen {
    data object Home : Screen
    data class Show(val card: Card) : Screen
    data class Play(val card: Card, val episode: Episode) : Screen
}

sealed interface Loading {
    data object Idle : Loading
    data class Busy(val text: String) : Loading
    data class Failed(val text: String) : Loading
}

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val store = Store(app)

    var screen by mutableStateOf<Screen>(Screen.Home)
        private set

    var cards by mutableStateOf<List<Card>>(emptyList())
        private set
    var homeState by mutableStateOf<Loading>(Loading.Idle)
        private set

    var episodes by mutableStateOf<List<Episode>>(emptyList())
        private set
    var showState by mutableStateOf<Loading>(Loading.Idle)
        private set

    var stream by mutableStateOf<Stream?>(null)
        private set
    var playState by mutableStateOf<Loading>(Loading.Idle)
        private set

    private var job: Job? = null

    init {
        viewModelScope.launch {
            cards = withContext(Dispatchers.IO) { store.readCards() }
            if (cards.isEmpty()) refreshCards()
        }
    }

    fun refreshCards() {
        if (homeState is Loading.Busy) return
        homeState = Loading.Busy("Chargement du catalogue…")
        viewModelScope.launch {
            val list = try {
                Scraper.cards(getApplication()) { n -> homeState = Loading.Busy("Chargement du catalogue… $n programmes") }
            } catch (e: Exception) {
                emptyList()
            }
            if (list.isNotEmpty()) {
                cards = list
                withContext(Dispatchers.IO) { store.writeCards(list) }
                homeState = Loading.Idle
            } else {
                homeState = if (cards.isEmpty()) Loading.Failed("Catalogue introuvable. Vérifie la connexion puis réessaie.") else Loading.Idle
            }
        }
    }

    fun openShow(card: Card) {
        screen = Screen.Show(card)
        episodes = emptyList()
        job?.cancel()
        job = viewModelScope.launch {
            val cached = withContext(Dispatchers.IO) { store.readEpisodes(card.href) }
            episodes = cached
            showState = Loading.Busy(if (cached.isEmpty()) "Chargement des épisodes…" else "Mise à jour…")
            val list = try {
                Scraper.episodes(getApplication(), card.href)
            } catch (e: Exception) {
                emptyList()
            }
            if (list.isNotEmpty()) {
                episodes = list
                withContext(Dispatchers.IO) { store.writeEpisodes(card.href, list) }
                showState = Loading.Idle
            } else {
                showState = if (episodes.isEmpty()) Loading.Failed("Aucun épisode trouvé.") else Loading.Idle
            }
        }
    }

    fun play(card: Card, episode: Episode) {
        screen = Screen.Play(card, episode)
        stream = null
        playState = Loading.Busy("Recherche du flux vidéo…")
        job?.cancel()
        job = viewModelScope.launch {
            val s = try {
                Scraper.stream(getApplication(), episode.href)
            } catch (e: Exception) {
                null
            }
            if (s != null) {
                stream = s
                playState = Loading.Idle
            } else {
                playState = Loading.Failed("Aucun flux vidéo trouvé pour cet épisode.")
            }
        }
    }

    fun back(): Boolean {
        when (val s = screen) {
            is Screen.Play -> {
                job?.cancel()
                stream = null
                screen = Screen.Show(s.card)
            }
            is Screen.Show -> {
                job?.cancel()
                screen = Screen.Home
            }
            Screen.Home -> return false
        }
        return true
    }
}
