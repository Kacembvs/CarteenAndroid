package tv.carateen.app

import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.material3.Text
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay

@Composable
fun PlayerScreen(vm: AppViewModel, s: Screen.Play) {
    val stream = vm.stream
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (stream != null) {
            VideoPlayer(vm, s, stream)
        } else {
            Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(s.episode.title, color = Color.White, fontSize = 18.sp, textAlign = TextAlign.Center)
                Spacer(Modifier.height(12.dp))
                if (vm.playState is Loading.Busy) ElapsedLoading("Recherche du flux vidéo", if (s.episode.href.contains("franime")) 55 else 30)
                Status(vm.playState) { vm.play(s.card, s.episode, s.list) }
                Spacer(Modifier.height(8.dp))
                SecondaryButton("‹ Retour") { vm.back() }
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
fun VideoPlayer(vm: AppViewModel, s: Screen.Play, stream: Stream) {
    val ctx = LocalContext.current
    val ep = s.episode
    val card = s.card
    var error by remember(stream) { mutableStateOf<String?>(null) }
    var pos by remember(stream) { mutableStateOf(0.0) }
    var dur by remember(stream) { mutableStateOf(0.0) }
    val next = remember(s) { vm.nextAfter(s) }
    val autoNext = Prefs.bool("autonext", true)
    val nextCard = Prefs.bool("nextcard", true)
    val skip = Prefs.str("skipintro", "0").toIntOrNull() ?: 0

    val player = remember(stream) {
        val headers = mutableMapOf<String, String>()
        stream.referer?.let { headers["Referer"] = it }
        stream.cookie?.takeIf { it.isNotBlank() }?.let { headers["Cookie"] = it }
        val factory = DefaultHttpDataSource.Factory().setUserAgent(USER_AGENT).setAllowCrossProtocolRedirects(true).setDefaultRequestProperties(headers)
        val start = Library.progress(ep.href)?.takeIf { it.dur > 0 && it.pos > 5 }?.pos ?: 0.0
        ExoPlayer.Builder(ctx).setMediaSourceFactory(DefaultMediaSourceFactory(androidx.media3.datasource.DefaultDataSource.Factory(ctx, factory))).build().apply {
            setMediaItem(MediaItem.fromUri(stream.url))
            if (start > 0) seekTo((start * 1000).toLong())
            prepare()
            playWhenReady = true
        }
    }

    fun save() {
        val d = player.duration.takeIf { it > 0 }?.div(1000.0) ?: return
        Library.update(ep.href, ep.plainTitle, card.title, card.href, card.poster, player.currentPosition / 1000.0, d)
    }

    DisposableEffect(player) {
        val l = object : Player.Listener {
            override fun onPlayerError(e: PlaybackException) { error = "Lecture impossible (${e.errorCodeName})" }
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) {
                    Library.markWatched(ep.href)
                    Library.removeHistory(ep.href)
                    if (autoNext && next != null) vm.play(card, next, s.list)
                }
            }
        }
        player.addListener(l)
        onDispose {
            save()
            player.removeListener(l)
            player.release()
        }
    }

    LaunchedEffect(player) {
        while (true) {
            delay(1000)
            pos = player.currentPosition / 1000.0
            dur = (player.duration.takeIf { it > 0 } ?: 0L) / 1000.0
            if (player.isPlaying) Library.addWatchTime(1.0)
            if (pos.toInt() % 5 == 0) save()
        }
    }

    Box(Modifier.fillMaxSize()) {
        AndroidView(
            factory = { c ->
                PlayerView(c).apply {
                    this.player = player
                    useController = true
                    isFocusable = true
                    isFocusableInTouchMode = true
                    post { requestFocus() }
                }
            },
            update = { it.player = player },
            modifier = Modifier.fillMaxSize(),
        )
        Text(ep.plainTitle, color = Color.White, fontSize = 13.sp, modifier = Modifier.align(Alignment.TopStart).padding(12.dp).background(Color(0x66000000)).padding(6.dp))
        error?.let {
            Text(it, color = Color(0xFFFF8A80), modifier = Modifier.align(Alignment.TopCenter).padding(16.dp).background(Color(0xCC000000)).padding(8.dp))
        }
        Column(Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 90.dp), horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (skip > 0 && pos < 240) SecondaryButton("Passer l'intro  +$skip s") { player.seekTo(player.currentPosition + skip * 1000L) }
            if (nextCard && next != null && dur > 60 && dur - pos < 30) PrimaryButton("Épisode suivant ›") { vm.play(card, next, s.list) }
        }
    }
}
