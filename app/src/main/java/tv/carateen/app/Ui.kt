package tv.carateen.app

import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage

val Gold = Color(0xFFF5B301)
val Bg = Color(0xFF0B0B10)
val Panel = Color(0xFF16161D)

@Composable
fun CarateenTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Gold, onPrimary = Bg, background = Bg, surface = Bg, onSurface = Color.White,
        ),
        content = content,
    )
}

/** Cadre doré autour de l'élément sélectionné à la télécommande (D-pad) ; à placer AVANT clickable. */
@Composable
fun Modifier.tvFocus(): Modifier {
    var focused by remember { mutableStateOf(false) }
    return this
        .onFocusChanged { focused = it.hasFocus }
        .border(
            width = if (focused) 3.dp else 0.dp,
            color = if (focused) Gold else Color.Transparent,
            shape = RoundedCornerShape(10.dp),
        )
}

@Composable
fun AppRoot(vm: AppViewModel) {
    Surface(modifier = Modifier.fillMaxSize(), color = Bg) {
        when (val s = vm.screen) {
            Screen.Home -> HomeScreen(vm)
            is Screen.Show -> ShowScreen(vm, s.card)
            is Screen.Play -> PlayerScreen(vm, s)
        }
    }
}

@Composable
private fun Status(state: Loading, onRetry: (() -> Unit)? = null) {
    when (state) {
        Loading.Idle -> {}
        is Loading.Busy -> Row(
            modifier = Modifier.padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = Gold)
            Spacer(Modifier.width(10.dp))
            Text(state.text, color = Color.LightGray, fontSize = 14.sp)
        }
        is Loading.Failed -> Column(modifier = Modifier.padding(vertical = 8.dp)) {
            Text(state.text, color = Color(0xFFFF8A80), fontSize = 14.sp)
            if (onRetry != null) {
                Spacer(Modifier.height(8.dp))
                Button(onClick = onRetry) { Text("Réessayer") }
            }
        }
    }
}

// ---------------------------------------------------------------- Accueil

@Composable
fun HomeScreen(vm: AppViewModel) {
    var query by remember { mutableStateOf("") }
    val list = remember(vm.cards, query) {
        if (query.isBlank()) vm.cards else vm.cards.filter { it.title.contains(query.trim(), ignoreCase = true) }
    }
    Column(modifier = Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 16.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("CARATEEN", color = Gold, fontWeight = FontWeight.Black, fontSize = 26.sp, letterSpacing = 3.sp)
            Spacer(Modifier.weight(1f))
            Button(onClick = { vm.refreshCards() }) { Text("Actualiser") }
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            placeholder = { Text("Rechercher un programme") },
        )
        Status(vm.homeState) { vm.refreshCards() }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(130.dp),
            contentPadding = PaddingValues(vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(list, key = { it.href }) { card ->
                PosterCard(card) { vm.openShow(card) }
            }
        }
    }
}

@Composable
private fun PosterCard(card: Card, onClick: () -> Unit) {
    Column(
        modifier = Modifier.tvFocus().clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick),
    ) {
        AsyncImage(
            model = card.poster.ifBlank { null },
            contentDescription = card.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(10.dp)).background(Panel),
        )
        Text(
            card.title,
            color = Color.White,
            fontSize = 13.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp, horizontal = 2.dp),
        )
    }
}

// ---------------------------------------------------------------- Fiche d'un programme

@Composable
fun ShowScreen(vm: AppViewModel, card: Card) {
    Column(modifier = Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 16.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            AsyncImage(
                model = card.poster.ifBlank { null },
                contentDescription = card.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.width(100.dp).aspectRatio(2f / 3f).clip(RoundedCornerShape(8.dp)).background(Panel),
            )
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(card.title, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 20.sp)
                if (card.category.isNotBlank()) {
                    Text(card.category, color = Color.Gray, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
                }
                Spacer(Modifier.height(10.dp))
                Button(onClick = { vm.back() }) { Text("← Retour") }
            }
        }
        Status(vm.showState) { vm.openShow(card) }
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(bottom = 16.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            items(vm.episodes, key = { it.href }) { ep ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .tvFocus()
                        .clip(RoundedCornerShape(10.dp))
                        .background(Panel)
                        .clickable { vm.play(card, ep) }
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(ep.title, color = Color.White, fontSize = 16.sp, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text("▶", color = Gold, fontSize = 18.sp)
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Lecture

@Composable
fun PlayerScreen(vm: AppViewModel, s: Screen.Play) {
    val stream = vm.stream
    Box(modifier = Modifier.fillMaxSize().background(Color.Black)) {
        if (stream != null) {
            VideoPlayer(stream)
        } else {
            Column(
                modifier = Modifier.align(Alignment.Center).padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(s.episode.title, color = Color.White, fontSize = 18.sp, textAlign = TextAlign.Center)
                Spacer(Modifier.height(12.dp))
                Status(vm.playState) { vm.play(s.card, s.episode) }
                Spacer(Modifier.height(8.dp))
                Button(onClick = { vm.back() }) { Text("← Retour") }
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
fun VideoPlayer(stream: Stream) {
    val ctx = LocalContext.current
    var error by remember(stream) { mutableStateOf<String?>(null) }

    val player = remember(stream) {
        val headers = mutableMapOf("Referer" to stream.referer)
        stream.cookie?.takeIf { it.isNotBlank() }?.let { headers["Cookie"] = it }
        val factory = DefaultHttpDataSource.Factory()
            .setUserAgent(USER_AGENT)
            .setAllowCrossProtocolRedirects(true)
            .setDefaultRequestProperties(headers)
        ExoPlayer.Builder(ctx)
            .setMediaSourceFactory(DefaultMediaSourceFactory(factory))
            .build()
            .apply {
                setMediaItem(MediaItem.fromUri(stream.url))
                prepare()
                playWhenReady = true
            }
    }

    DisposableEffect(player) {
        val l = object : Player.Listener {
            override fun onPlayerError(e: PlaybackException) {
                error = "Lecture impossible (${e.errorCodeName})"
            }
        }
        player.addListener(l)
        onDispose {
            player.removeListener(l)
            player.release()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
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
        error?.let {
            Text(
                it,
                color = Color(0xFFFF8A80),
                modifier = Modifier.align(Alignment.TopCenter).padding(16.dp).background(Color(0xCC000000)).padding(8.dp),
            )
        }
    }
}
