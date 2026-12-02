package tv.carateen.app

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun ShowScreen(vm: AppViewModel, card: Card) {
    val t = T
    val ctx = LocalContext.current
    val eps = vm.episodes
    var newestFirst by remember(card.href) { mutableStateOf(false) }
    var listsDialog by remember { mutableStateOf(false) }

    val seasons = remember(eps) { eps.mapNotNull { it.season }.distinctBy { it.first } }
    var season by remember(card.href, seasons) { mutableStateOf(seasons.firstOrNull()?.first) }
    val shown = remember(eps, season, newestFirst) {
        val l = if (seasons.size > 1) eps.filter { it.season?.first == season } else eps
        (if (newestFirst) l.reversed() else l).distinctBy { it.href }
    }

    val last = Library.history.firstOrNull { it.showHref == card.href }
    val resumeEp = last?.let { h -> eps.firstOrNull { it.href == h.key } }
    val nextEp = eps.firstOrNull { !Library.isWatched(it.href) }
    val target = resumeEp ?: nextEp ?: eps.firstOrNull()
    val similar = remember(card.href, vm.showState) { Suggestions.resolved(card.href) }

    Box(Modifier.fillMaxSize()) {
        // arrière-plan : affiche agrandie, assombrie
        Poster(card, Modifier.fillMaxWidth().height(320.dp).alpha(0.35f))
        Box(Modifier.fillMaxWidth().height(320.dp).background(Brush.verticalGradient(listOf(Color.Transparent, t.bgC))))

        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
            item {
                Column(Modifier.statusBarsPadding().padding(16.dp)) {
                    Box(Modifier.clip(CircleShape).tvFocus(20).clickable { vm.back() }.background(Color.Black.copy(alpha = 0.5f)).padding(horizontal = 14.dp, vertical = 8.dp)) {
                        Text("‹ Retour", color = Color.White, fontSize = 14.sp)
                    }
                    Spacer(Modifier.height(12.dp))
                    Row {
                        Poster(card, Modifier.width(120.dp).aspectRatio(2f / 3f).clip(t.shape))
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text(card.source.label.uppercase(), color = t.accentC, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            Text(card.title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Black, fontFamily = t.font, maxLines = 4, overflow = TextOverflow.Ellipsis)
                            val sub = when {
                                card.isMovie -> "Film"
                                eps.isNotEmpty() -> "${eps.size} épisode${if (eps.size > 1) "s" else ""}" + if (seasons.size > 1) " · ${seasons.size} saisons" else ""
                                else -> card.episodeCount?.let { "$it épisodes" } ?: ""
                            }
                            if (sub.isNotEmpty()) Text(sub, color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp)
                            if (last != null && last.dur > 0) {
                                Spacer(Modifier.height(8.dp))
                                LinearProgressIndicator(progress = { (last.pos / last.dur).toFloat().coerceIn(0f, 1f) }, color = t.accentC, trackColor = Color.White.copy(alpha = 0.2f), modifier = Modifier.fillMaxWidth())
                            }
                        }
                    }
                    Spacer(Modifier.height(14.dp))
                    target?.let { ep ->
                        val label = if (resumeEp != null && (last?.pos ?: 0.0) > 5) "▶  Reprendre · ${ep.plainTitle}" else "▶  Lecture"
                        PrimaryButton(label, Modifier.fillMaxWidth()) { vm.play(card, ep, eps) }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                        ActionButton(if (Library.inMyList(card)) "✓" else "+", "Ma liste", Library.inMyList(card)) { Library.toggleMyList(card) }
                        ActionButton(if (Library.isFavorite(card)) "♥" else "♡", "Favori", Library.isFavorite(card)) { Library.toggleFavorite(card) }
                        ActionButton("☰", "Listes") { listsDialog = true }
                        ActionButton("⇪", "Partager") {
                            ctx.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain")
                                .putExtra(Intent.EXTRA_TEXT, "${card.title} — ${card.href}"), null))
                        }
                    }
                    WorkBanner(Work.eps, Modifier.padding(top = 8.dp).offset(x = (-16).dp))
                    Status(vm.showState) { vm.loadEpisodes(card, force = true) }
                }
            }

            if (seasons.size > 1) item {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(seasons) { (id, label) ->
                        val n = eps.count { it.season?.first == id }
                        Chip("$label · $n", season == id) { season = id }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }

            if (eps.size > 1) item {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    SectionTitle("Épisodes", Modifier.weight(1f))
                    Chip(if (newestFirst) "Récents d'abord" else "Anciens d'abord", false) { newestFirst = !newestFirst }
                    Spacer(Modifier.width(8.dp))
                    Chip("Tout vu", false) { Library.markAllWatched(shown.map { it.href }) }
                    if (card.source.supportsDownload) {
                        Spacer(Modifier.width(8.dp))
                        Chip("Tout ⇩", false) { shown.forEach { Downloads.enqueue(Prefs.app, it, card) } }
                    }
                }
            }

            items(shown, key = { it.href }) { ep ->
                EpisodeRow(vm, card, ep, isNext = ep.href == nextEp?.href && eps.size > 1, list = eps)
            }

            if (similar.isNotEmpty()) item {
                Spacer(Modifier.height(12.dp))
                CardRow("Séries similaires", similar, vm)
            }
        }
    }

    if (listsDialog) ListsDialog(SavedEntry.of(card)) { listsDialog = false }
}

@Composable
private fun EpisodeRow(vm: AppViewModel, card: Card, ep: Episode, isNext: Boolean, list: List<Episode>) {
    val t = T
    val entry = remember(ep.href) { SavedEntry.of(ep, card) }
    val watched = Library.isWatched(ep.href)
    val prog = Library.progress(ep.href)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 3.dp).clip(t.shape).tvFocus(t.radius)
            .background(if (isNext) t.panelStrong else t.panel).clickable { vm.play(card, ep, list) }.padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(36.dp).clip(CircleShape).background(if (watched) t.accentC else Color.White.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
            Text(if (watched) "✓" else (ep.number?.toString() ?: "▶"), color = if (watched) t.onAccentC else Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            if (isNext) Text("À SUIVRE", color = t.accentC, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            Text(ep.plainTitle, color = Color.White.copy(alpha = if (watched) 0.55f else 1f), fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (prog != null && prog.dur > 0 && prog.pos > 5 && !watched) {
                Spacer(Modifier.height(4.dp))
                LinearProgressIndicator(progress = { (prog.pos / prog.dur).toFloat().coerceIn(0f, 1f) }, color = t.accentC, trackColor = Color.White.copy(alpha = 0.2f), modifier = Modifier.fillMaxWidth().height(3.dp))
            }
        }
        Text(if (Library.isLiked(ep.href)) "♥" else "♡", color = if (Library.isLiked(ep.href)) t.tintC else Color.White.copy(alpha = 0.7f), fontSize = 18.sp,
            modifier = Modifier.clip(CircleShape).clickable { Library.toggleLike(entry) }.padding(8.dp))
        Text("⏱", color = if (Library.isLater(ep.href)) t.tintC else Color.White.copy(alpha = 0.7f), fontSize = 16.sp,
            modifier = Modifier.clip(CircleShape).clickable { Library.toggleLater(entry) }.padding(8.dp))
        Text(if (watched) "◉" else "○", color = Color.White.copy(alpha = 0.7f), fontSize = 16.sp,
            modifier = Modifier.clip(CircleShape).clickable { Library.toggleWatched(ep.href) }.padding(8.dp))
        if (card.source.supportsDownload) {
            val dl = Downloads.record(ep.href)
            val (glyph, color) = when (dl?.state) {
                DLState.DONE -> "✓" to t.tintC
                DLState.DOWNLOADING -> "${((dl?.progress ?: 0f) * 100).toInt()}%" to t.accentC
                DLState.RESOLVING -> "…" to t.accentC
                DLState.FAILED -> "!" to Color(0xFFFF8A80)
                null -> "⇩" to Color.White.copy(alpha = 0.8f)
            }
            Text(glyph, color = color, fontSize = if (glyph.length > 2) 11.sp else 17.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.clip(CircleShape).clickable {
                    if (dl == null || dl.state == DLState.FAILED) Downloads.enqueue(Prefs.app, ep, card)
                }.padding(8.dp))
        }
    }
}

@Composable
fun ListsDialog(entry: SavedEntry, onClose: () -> Unit) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton(onClose) { Text("OK") } },
        title = { Text("Mes listes") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Library.lists.forEach { l ->
                    val on = Library.contains(entry, l.id)
                    Row(Modifier.fillMaxWidth().clickable { Library.toggle(entry, l.id) }.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (on) "☑" else "☐", fontSize = 18.sp)
                        Spacer(Modifier.width(10.dp))
                        Text(l.name)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(name, { name = it }, singleLine = true, placeholder = { Text("Nouvelle liste") }, modifier = Modifier.weight(1f))
                    TextButton({ Library.createList(name)?.let { id -> Library.toggle(entry, id) }; name = "" }) { Text("Créer") }
                }
            }
        },
    )
}
