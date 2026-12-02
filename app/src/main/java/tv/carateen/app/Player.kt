package tv.carateen.app

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.media.AudioManager
import android.view.KeyEvent as AKeyEvent
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.Lock as LockOutline
import androidx.compose.material.icons.outlined.Bedtime as BedtimeOutline
import androidx.compose.material.icons.outlined.Speed as SpeedOutline
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay

private tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

fun clock(s: Double): String {
    if (s.isNaN() || s < 0) return "0:00"
    val t = s.toInt(); val h = t / 3600; val m = (t % 3600) / 60; val sec = t % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

@Composable
fun PlayerScreen(vm: AppViewModel, s: Screen.Play) {
    val stream = vm.stream
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (stream != null) {
            VideoPlayer(vm, s, stream)
        } else {
            Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(s.card.title, color = Color.White.copy(alpha = 0.7f), fontSize = 14.sp, textAlign = TextAlign.Center)
                Text(s.episode.plainTitle, color = Color.White, fontSize = 18.sp, textAlign = TextAlign.Center)
                Spacer(Modifier.height(12.dp))
                if (vm.playState is Loading.Busy) ElapsedLoading("Recherche du flux vidéo", if (s.episode.href.contains("franime")) 55 else 30)
                Status(vm.playState) { vm.play(s.card, s.episode, s.list) }
                Spacer(Modifier.height(8.dp))
                SecondaryButton("‹ Retour") { vm.back() }
            }
        }
    }
}

private data class TrackOpt(val label: String, val group: Tracks.Group, val index: Int, val selected: Boolean)

@OptIn(UnstableApi::class)
@Composable
fun VideoPlayer(vm: AppViewModel, s: Screen.Play, stream: Stream) {
    val ctx = LocalContext.current
    val activity = remember { ctx.activity() }
    val t = T
    val ep = s.episode
    val card = s.card
    val queue = s.list
    val index = queue.indexOfFirst { it.href == ep.href }
    val next = if (index >= 0) queue.getOrNull(index + 1) else null
    val prev = if (index > 0) queue.getOrNull(index - 1) else null

    var error by remember(stream) { mutableStateOf<String?>(null) }
    var pos by remember(stream) { mutableStateOf(0.0) }
    var dur by remember(stream) { mutableStateOf(0.0) }
    var playing by remember(stream) { mutableStateOf(true) }
    var buffering by remember(stream) { mutableStateOf(true) }
    var showUI by remember { mutableStateOf(true) }
    var lastTouch by remember { mutableStateOf(System.currentTimeMillis()) }
    var locked by remember { mutableStateOf(false) }
    var fill by remember { mutableStateOf(false) }
    var showList by remember { mutableStateOf(false) }
    var scrub by remember { mutableStateOf<Float?>(null) }
    var adjusting by remember { mutableStateOf<String?>(null) }
    var flash by remember { mutableStateOf<String?>(null) }
    var nextCancelled by remember(stream) { mutableStateOf(false) }
    var introSkipped by remember(stream) { mutableStateOf(false) }
    var sleepLeft by remember { mutableStateOf<Int?>(null) }
    var sleepAtEnd by remember { mutableStateOf(false) }
    var audioOpts by remember(stream) { mutableStateOf<List<TrackOpt>>(emptyList()) }
    var textOpts by remember(stream) { mutableStateOf<List<TrackOpt>>(emptyList()) }
    var subsOff by remember(stream) { mutableStateOf(false) }

    val rateKey = "rate." + card.href
    var rate by remember { mutableStateOf(Prefs.float(rateKey, 1f).takeIf { it > 0 } ?: 1f) }
    val autoNext = Prefs.bool("autonext", true)
    val nextLead = Prefs.str("nextLead", "20").toIntOrNull() ?: 20
    val introLen = Prefs.str("skipintro", "85").toIntOrNull() ?: 85

    val audio = remember { ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val maxVol = remember { audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1) }
    var volume by remember { mutableStateOf(audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxVol) }
    var brightness by remember {
        mutableStateOf(activity?.window?.attributes?.screenBrightness?.takeIf { it >= 0 } ?: 0.5f)
    }

    fun wake() { showUI = true; lastTouch = System.currentTimeMillis() }

    // plein écran immersif pendant la lecture, rétabli en sortant
    DisposableEffect(Unit) {
        val w = activity?.window
        val ctl = w?.let { WindowCompat.getInsetsController(it, it.decorView) }
        ctl?.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        ctl?.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            ctl?.show(WindowInsetsCompat.Type.systemBars())
            if (w != null) { val a = w.attributes; a.screenBrightness = -1f; w.attributes = a }
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    val player = remember(stream) {
        val headers = mutableMapOf<String, String>()
        stream.referer?.let { headers["Referer"] = it }
        stream.cookie?.takeIf { it.isNotBlank() }?.let { headers["Cookie"] = it }
        val http = DefaultHttpDataSource.Factory().setUserAgent(USER_AGENT).setAllowCrossProtocolRedirects(true).setDefaultRequestProperties(headers)
        val start = Library.progress(ep.href)?.takeIf { it.dur > 0 && it.pos > 5 }?.pos ?: 0.0
        ExoPlayer.Builder(ctx).setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(ctx, http))).build().apply {
            setMediaItem(MediaItem.fromUri(stream.url))
            if (start > 0) seekTo((start * 1000).toLong())
            setPlaybackSpeed(rate)
            prepare()
            playWhenReady = true
        }
    }

    fun save() {
        val d = player.duration.takeIf { it > 0 }?.div(1000.0) ?: return
        Library.update(ep.href, ep.plainTitle, card.title, card.href, card.poster, player.currentPosition / 1000.0, d)
    }
    fun seekTo(sec: Double) { player.seekTo((sec.coerceIn(0.0, if (dur > 0) dur else sec) * 1000).toLong()); wake() }
    fun skip(d: Double) { seekTo(player.currentPosition / 1000.0 + d); flash = if (d > 0) "+${d.toInt()} s" else "${d.toInt()} s" }
    fun toggle() { if (player.isPlaying) player.pause() else player.play(); wake() }
    fun jump(e: Episode) { save(); vm.play(card, e, queue) }

    fun readTracks(tr: Tracks) {
        val a = mutableListOf<TrackOpt>(); val x = mutableListOf<TrackOpt>()
        tr.groups.forEach { g ->
            for (i in 0 until g.length) {
                if (!g.isTrackSupported(i)) continue
                val f = g.getTrackFormat(i)
                val label = listOfNotNull(f.label, f.language?.uppercase()).distinct().joinToString(" · ").ifEmpty { "Piste ${a.size + x.size + 1}" }
                when (g.type) {
                    C.TRACK_TYPE_AUDIO -> a += TrackOpt(label, g, i, g.isTrackSelected(i))
                    C.TRACK_TYPE_TEXT -> x += TrackOpt(label, g, i, g.isTrackSelected(i))
                }
            }
        }
        audioOpts = a; textOpts = x
    }

    DisposableEffect(player) {
        val l = object : Player.Listener {
            override fun onPlayerError(e: PlaybackException) { error = "Lecture impossible (${e.errorCodeName})" }
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
            override fun onTracksChanged(tracks: Tracks) { readTracks(tracks) }
            override fun onPlaybackStateChanged(state: Int) {
                buffering = state == Player.STATE_BUFFERING
                if (state == Player.STATE_ENDED) {
                    Library.markWatched(ep.href)
                    Library.removeHistory(ep.href)
                    if (sleepAtEnd) { sleepAtEnd = false; return }
                    if (autoNext && next != null && !nextCancelled) vm.play(card, next, queue)
                }
            }
        }
        player.addListener(l)
        onDispose { save(); player.removeListener(l); player.release() }
    }

    // horloge : position, statistiques, sauvegarde, masquage automatique des commandes, minuterie
    LaunchedEffect(player) {
        var tick = 0
        while (true) {
            delay(500); tick++
            pos = player.currentPosition / 1000.0
            dur = (player.duration.takeIf { it > 0 } ?: 0L) / 1000.0
            if (tick % 2 == 0) {
                if (player.isPlaying) Library.addWatchTime(1.0)
                if (tick % 10 == 0) save()
                val left = sleepLeft
                if (left != null) {
                    if (left <= 1) { player.pause(); sleepLeft = null } else { sleepLeft = left - 1 }
                }
            }
            if (showUI && player.isPlaying && !showList && scrub == null && System.currentTimeMillis() - lastTouch > 4000) showUI = false
        }
    }
    LaunchedEffect(flash) { if (flash != null) { delay(700); flash = null } }

    val nextCountdown: Int? = run {
        val remaining = dur - pos
        if (nextLead > 0 && autoNext && !nextCancelled && dur > 120 && next != null && remaining > 0 && remaining <= nextLead) kotlin.math.ceil(remaining).toInt() else null
    }
    val canSkipIntro = introLen > 0 && !introSkipped && pos < introLen - 3 && dur > 600

    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    Box(
        Modifier.fillMaxSize().background(Color.Black)
            .focusRequester(focus).focusable()
            .onPreviewKeyEvent { e ->
                // télécommande Android TV
                if (e.type != KeyEventType.KeyDown || showList) return@onPreviewKeyEvent false
                when (e.nativeKeyEvent.keyCode) {
                    AKeyEvent.KEYCODE_DPAD_LEFT, AKeyEvent.KEYCODE_MEDIA_REWIND -> { if (!showUI) { skip(-10.0); true } else false }
                    AKeyEvent.KEYCODE_DPAD_RIGHT, AKeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { if (!showUI) { skip(10.0); true } else false }
                    AKeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, AKeyEvent.KEYCODE_MEDIA_PLAY, AKeyEvent.KEYCODE_MEDIA_PAUSE -> { toggle(); true }
                    AKeyEvent.KEYCODE_DPAD_CENTER, AKeyEvent.KEYCODE_ENTER -> { if (!showUI) { toggle(); true } else { wake(); false } }
                    AKeyEvent.KEYCODE_DPAD_UP, AKeyEvent.KEYCODE_DPAD_DOWN -> { if (!showUI) { wake(); true } else { wake(); false } }
                    AKeyEvent.KEYCODE_MEDIA_NEXT -> { next?.let { jump(it) }; true }
                    AKeyEvent.KEYCODE_MEDIA_PREVIOUS -> { prev?.let { jump(it) }; true }
                    else -> false
                }
            },
    ) {
        AndroidView(
            factory = { c -> PlayerView(c).apply { useController = false; this.player = player; setKeepContentOnPlayerReset(true) } },
            update = {
                it.player = player
                it.resizeMode = if (fill) AspectRatioFrameLayout.RESIZE_MODE_ZOOM else AspectRatioFrameLayout.RESIZE_MODE_FIT
            },
            modifier = Modifier.fillMaxSize(),
        )

        // gestes : moitié gauche = luminosité, moitié droite = volume ; double tape = ±10 s ; tape = commandes
        Row(Modifier.fillMaxSize()) {
            listOf("b", "v").forEach { side ->
                var base by remember { mutableStateOf(0f) }
                var acc by remember { mutableStateOf(0f) }
                Box(
                    Modifier.weight(1f).fillMaxHeight()
                        .pointerInput(locked) {
                            detectTapGestures(
                                onTap = { if (showUI) { showUI = false } else { wake() } },
                                onDoubleTap = { if (!locked) skip(if (side == "b") -10.0 else 10.0) },
                            )
                        }
                        .pointerInput(locked) {
                            if (locked) return@pointerInput
                            detectVerticalDragGestures(
                                onDragStart = { adjusting = side; acc = 0f; base = if (side == "b") brightness else volume },
                                onDragEnd = { adjusting = null },
                                onDragCancel = { adjusting = null },
                            ) { _, dy ->
                                acc += dy
                                val v = (base - acc / (size.height * 0.7f)).coerceIn(if (side == "b") 0.02f else 0f, 1f)
                                if (side == "b") {
                                    brightness = v
                                    activity?.window?.let { w -> val a = w.attributes; a.screenBrightness = v; w.attributes = a }
                                } else {
                                    volume = v
                                    audio.setStreamVolume(AudioManager.STREAM_MUSIC, (v * maxVol).toInt(), 0)
                                }
                            }
                        },
                )
            }
        }

        if (buffering && error == null) CircularProgressIndicator(Modifier.align(Alignment.Center).size(48.dp), color = Color.White)

        adjusting?.let { k ->
            val v = if (k == "b") brightness else volume
            Column(
                Modifier.align(if (k == "b") Alignment.CenterStart else Alignment.CenterEnd).padding(28.dp)
                    .clip(RoundedCornerShape(14.dp)).background(Color.Black.copy(alpha = 0.6f)).padding(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(if (k == "b") Icons.Filled.LightMode else Icons.Filled.VolumeUp, null, tint = Color.White, modifier = Modifier.size(20.dp))
                Box(Modifier.padding(vertical = 8.dp).width(6.dp).height(140.dp).clip(RoundedCornerShape(3.dp)).background(Color.White.copy(alpha = 0.25f))) {
                    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(v).background(Color.White))
                }
                Text("${(v * 100).toInt()} %", color = Color.White, fontSize = 12.sp)
            }
        }

        flash?.let { Text(it, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.Center).clip(RoundedCornerShape(12.dp)).background(Color.Black.copy(alpha = 0.55f)).padding(16.dp)) }

        error?.let {
            Column(Modifier.align(Alignment.Center).clip(RoundedCornerShape(12.dp)).background(Color(0xCC000000)).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(it, color = Color(0xFFFF8A80))
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SecondaryButton("Réessayer") { vm.play(card, ep, queue) }
                    if (next != null) SecondaryButton("Épisode suivant") { jump(next) }
                }
            }
        }

        // verrouillage : seul le cadenas reste
        if (locked && showUI) {
            IconBtn(Icons.Filled.Lock, Modifier.align(Alignment.TopEnd).padding(16.dp)) { locked = false; wake() }
        }

        AnimatedVisibility(showUI && !locked, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.fillMaxSize()) {
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.75f), Color.Transparent, Color.Transparent, Color.Black.copy(alpha = 0.8f))))) {
                Column(Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 8.dp)) {
                    // ---- haut : fermer à gauche ; liste, remplir, verrouiller, rotation à droite
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        IconBtn(Icons.Filled.Close) { vm.back() }
                        Spacer(Modifier.weight(1f))
                        if (queue.size > 1) IconBtn(if (showList) Icons.Filled.ListAlt else Icons.Filled.Subject) { showList = !showList; wake() }
                        IconBtn(if (fill) Icons.Filled.CloseFullscreen else Icons.Filled.OpenInFull) { fill = !fill; wake() }
                        IconBtn(Icons.Outlined.LockOutline) { locked = true; wake() }
                        IconBtn(Icons.Filled.ScreenRotation) {
                            val land = activity?.requestedOrientation == ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                            activity?.requestedOrientation = if (land) ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT else ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                            wake()
                        }
                    }
                    // ---- bandeau des épisodes, comme la liste de chaînes d'une app TV
                    if (queue.size > 1) {
                        val strip = rememberLazyListState(initialFirstVisibleItemIndex = maxOf(0, index - 3))
                        LazyRow(state = strip, modifier = Modifier.fillMaxWidth().height(46.dp).padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            itemsIndexed(queue, key = { _, e -> e.href }) { i, e ->
                                val cur = i == index
                                Box(
                                    Modifier.widthIn(min = 52.dp).fillMaxHeight().clip(RoundedCornerShape(8.dp)).tvFocus(8)
                                        .background(if (cur) t.accentC else Color.White.copy(alpha = 0.14f))
                                        .clickable { if (!cur) jump(e) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text("${e.number ?: i + 1}", color = if (cur) t.onAccentC else Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 12.dp))
                                }
                            }
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    // ---- centre
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(36.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
                        IconBtn(Icons.Filled.SkipPrevious, size = 34.dp, enabled = prev != null) { prev?.let { jump(it) } }
                        IconBtn(Icons.Filled.Replay10, size = 38.dp) { skip(-10.0) }
                        Box(
                            Modifier.size(76.dp).clip(CircleShape).tvFocus(40).background(Color.White).clickable { toggle() },
                            contentAlignment = Alignment.Center,
                        ) { Icon(if (playing) Icons.Filled.Pause else Icons.Filled.PlayArrow, null, tint = Color.Black, modifier = Modifier.size(44.dp)) }
                        IconBtn(Icons.Filled.Forward10, size = 38.dp) { skip(10.0) }
                        IconBtn(Icons.Filled.SkipNext, size = 34.dp, enabled = next != null) { next?.let { jump(it) } }
                    }
                    Spacer(Modifier.weight(1f))
                    // ---- bas : titre et temps, barre, options
                    Row(verticalAlignment = Alignment.Bottom) {
                        Column(Modifier.weight(1f)) {
                            Text(card.title, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(ep.plainTitle, color = Color.White.copy(alpha = 0.75f), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Text("${clock(scrub?.toDouble() ?: pos)} / ${clock(dur)}", color = Color.White, fontSize = 14.sp)
                    }
                    Slider(
                        value = (scrub ?: pos.toFloat()).coerceIn(0f, maxOf(dur.toFloat(), 1f)),
                        valueRange = 0f..maxOf(dur.toFloat(), 1f),
                        onValueChange = { scrub = it; wake() },
                        onValueChangeFinished = { scrub?.let { seekTo(it.toDouble()) }; scrub = null },
                        colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = if (t == AppTheme.CANAL) Color.White else t.accentC, inactiveTrackColor = Color.White.copy(alpha = 0.3f)),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
                        MenuBtn(Icons.Outlined.SpeedOutline, if (rate == 1f) "Vitesse" else "×$rate", listOf(0.75f, 1f, 1.25f, 1.5f, 2f).map { r ->
                            (if (r == 1f) "Normale" else "×$r") + (if (r == rate) "  ✓" else "") to {
                                rate = r; player.setPlaybackSpeed(r); Prefs.put(rateKey, r) // mémorisée pour cette série
                            }
                        }, ::wake)
                        val sleepLabel = sleepLeft?.let { "${it / 60}:" + "%02d".format(it % 60) } ?: if (sleepAtEnd) "Fin d'épisode" else "Sommeil"
                        MenuBtn(Icons.Outlined.BedtimeOutline, sleepLabel, listOf<Pair<String, () -> Unit>>("Désactivée" to { sleepLeft = null; sleepAtEnd = false }) +
                            listOf(15, 30, 45, 60).map { n -> "$n min" to { sleepAtEnd = false; sleepLeft = n * 60 } } +
                            listOf("À la fin de l'épisode" to { sleepLeft = null; sleepAtEnd = true }), ::wake)
                        if (audioOpts.size > 1) MenuBtn(Icons.Filled.GraphicEq, "Audio", audioOpts.map { o ->
                            o.label + (if (o.selected) "  ✓" else "") to {
                                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                                    .setOverrideForType(TrackSelectionOverride(o.group.mediaTrackGroup, o.index)).build()
                            }
                        }, ::wake)
                        if (textOpts.isNotEmpty()) MenuBtn(Icons.Filled.ClosedCaption, "Sous-titres", listOf<Pair<String, () -> Unit>>(("Désactivés" + if (subsOff) "  ✓" else "") to {
                            subsOff = true
                            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
                        }) + textOpts.map { o ->
                            o.label + (if (o.selected && !subsOff) "  ✓" else "") to {
                                subsOff = false
                                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                                    .setOverrideForType(TrackSelectionOverride(o.group.mediaTrackGroup, o.index)).build()
                            }
                        }, ::wake)
                        Spacer(Modifier.weight(1f))
                        if (!canSkipIntro && dur > 0 && introLen > 0) LabelBtn(Icons.Filled.FastForward, "+$introLen s") { introSkipped = true; seekTo(maxOf(pos, introLen.toDouble())) }
                    }
                }
                // ---- « Passer le générique » (pastille de couleur), pendant le générique
                if (canSkipIntro) {
                    Row(
                        Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = 150.dp).clip(RoundedCornerShape(50)).tvFocus(30)
                            .background(t.accentC).clickable { introSkipped = true; seekTo(maxOf(pos, introLen.toDouble())) }.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Filled.SkipNext, null, tint = t.onAccentC, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Passer le générique", color = t.onAccentC, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }

        // ---- carte « Épisode suivant »
        if (nextCountdown != null && next != null && !locked) {
            Column(
                Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = if (showUI) 110.dp else 24.dp)
                    .widthIn(max = 340.dp).clip(RoundedCornerShape(16.dp)).background(Color.Black.copy(alpha = 0.78f)).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(progress = { nextCountdown.toFloat() / maxOf(nextLead, 1) }, modifier = Modifier.fillMaxSize(),
                            color = t.accentC, trackColor = Color.White.copy(alpha = 0.25f), strokeWidth = 4.dp)
                        Text("$nextCountdown", color = Color.White, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text("Épisode suivant", color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp)
                        Text(next.plainTitle, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(Modifier.clip(RoundedCornerShape(50)).tvFocus(30).background(t.accentC).clickable { jump(next) }.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.PlayArrow, null, tint = t.onAccentC, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Lire maintenant", color = t.onAccentC, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Text("Annuler", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clip(RoundedCornerShape(50)).tvFocus(30).background(Color.White.copy(alpha = 0.18f)).clickable { nextCancelled = true }.padding(horizontal = 12.dp, vertical = 8.dp))
                }
            }
        }

        // ---- liste des épisodes (panneau latéral, avec recherche)
        if (showList) {
            var q by remember { mutableStateOf("") }
            Row(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxHeight().clickable(indication = null, interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }) { showList = false })
                val st = rememberLazyListState(initialFirstVisibleItemIndex = maxOf(0, index - 2))
                Column(Modifier.fillMaxHeight().width(340.dp).background(Color(0xF2141414)).padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Épisodes", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text(card.title, color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp, maxLines = 1)
                    OutlinedTextField(q, { q = it }, singleLine = true, placeholder = { Text("Rechercher") },
                        leadingIcon = { Icon(Icons.Filled.Search, null) }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp))
                    LazyColumn(state = st, modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        itemsIndexed(queue.filter { q.isBlank() || it.title.contains(q, ignoreCase = true) }, key = { _, e -> e.href }) { _, e ->
                            val cur = e.href == ep.href
                            Row(
                                Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).tvFocus()
                                    .background(if (cur) t.accentC.copy(alpha = 0.25f) else Color.Transparent)
                                    .clickable { showList = false; if (!cur) jump(e) }.padding(10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    if (cur) Icons.Filled.PlayArrow else if (Library.isWatched(e.href)) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked, null,
                                    tint = if (cur) t.accentC else Color.White.copy(alpha = 0.5f), modifier = Modifier.size(20.dp),
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(e.plainTitle, color = Color.White, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                if (Downloads.localFile(e.href) != null) Icon(Icons.Filled.DownloadDone, null, tint = t.tintC, modifier = Modifier.size(16.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun IconBtn(icon: ImageVector, modifier: Modifier = Modifier, size: androidx.compose.ui.unit.Dp = 26.dp, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        modifier.clip(CircleShape).tvFocus(30).clickable(enabled = enabled, onClick = onClick).padding(10.dp),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, null, tint = Color.White.copy(alpha = if (enabled) 1f else 0.3f), modifier = Modifier.size(size)) }
}

@Composable
private fun LabelBtn(icon: ImageVector, text: String, onClick: () -> Unit) {
    Row(Modifier.clip(RoundedCornerShape(8.dp)).tvFocus().clickable(onClick = onClick).padding(horizontal = 4.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(6.dp))
        Text(text, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun MenuBtn(icon: ImageVector, label: String, items: List<Pair<String, () -> Unit>>, wake: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        LabelBtn(icon, label) { open = true; wake() }
        DropdownMenu(open, { open = false }) {
            items.forEach { (text, action) -> DropdownMenuItem(text = { Text(text) }, onClick = { open = false; action(); wake() }) }
        }
    }
}
