package tv.carateen.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
private fun EntryRow(e: SavedEntry, vm: AppViewModel, trailing: (@Composable () -> Unit)? = null) {
    val t = T
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 3.dp).clip(t.shape).tvFocus(t.radius).background(t.panel)
            .clickable { vm.openShow(vm.catalog.firstOrNull { it.href == e.showHref } ?: e.card) }.padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Poster(e.card, Modifier.width(44.dp).height(66.dp).clip(RoundedCornerShape(6.dp)))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(e.title, color = Color.White, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (e.isEpisode) Text(e.show, color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp, maxLines = 1)
        }
        trailing?.invoke()
    }
}

@Composable
fun MyListScreen(vm: AppViewModel) {
    val t = T
    val resume = Library.history.filter { it.pos > 5 }
    val empty = resume.isEmpty() && Library.myList.isEmpty() && Library.favorites.isEmpty() && Library.later.isEmpty() && Library.liked.isEmpty() && Library.lists.isEmpty()
    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item { Text("Ma liste", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Black, fontFamily = t.font, modifier = Modifier.padding(16.dp)) }
        if (empty) item {
            Text("Rien ici pour l'instant. Appuie sur « + » sur une affiche, ou ajoute des épisodes à « Plus tard » ou « J'aime ».",
                color = Color.White.copy(alpha = 0.6f), modifier = Modifier.padding(16.dp))
        }
        if (resume.isNotEmpty()) {
            item { SectionTitle("Reprendre", Modifier.padding(horizontal = 16.dp)) }
            items(resume.distinctBy { it.key }, key = { "h" + it.key }) { h ->
                val e = SavedEntry(h.key, h.title, h.show, h.showHref, h.poster, true)
                EntryRow(e, vm) {
                    if (h.dur > 0) Text("${(h.pos / h.dur * 100).toInt().coerceIn(0, 100)} %", color = t.accentC, fontSize = 12.sp)
                    Text("✕", color = Color.White.copy(alpha = 0.6f), modifier = Modifier.clip(RoundedCornerShape(50)).clickable { Library.removeHistory(h.key) }.padding(10.dp))
                }
            }
        }
        item { CardRow("Ma liste", Library.myList, vm) }
        item { CardRow("Mes favoris", Library.favorites, vm) }
        Library.lists.forEach { l ->
            item(key = "l" + l.id) {
                Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    SectionTitle(l.name, Modifier.weight(1f))
                    Text("Supprimer", color = Color.White.copy(alpha = 0.5f), fontSize = 12.sp, modifier = Modifier.clickable { Library.deleteList(l.id) }.padding(8.dp))
                }
            }
            items(l.items.distinctBy { it.key }, key = { "li" + l.id + it.key }) { e -> EntryRow(e, vm) { Text("✕", color = Color.White.copy(alpha = 0.6f), modifier = Modifier.clickable { Library.remove(e.key, l.id) }.padding(10.dp)) } }
        }
        if (Library.later.isNotEmpty()) {
            item { SectionTitle("Plus tard", Modifier.padding(horizontal = 16.dp)) }
            items(Library.later.distinctBy { it.key }, key = { "lt" + it.key }) { e -> EntryRow(e, vm) }
        }
        if (Library.liked.isNotEmpty()) {
            item { SectionTitle("J'aime", Modifier.padding(horizontal = 16.dp)) }
            items(Library.liked.distinctBy { it.key }, key = { "lk" + it.key }) { e -> EntryRow(e, vm) }
        }
    }
}

@Composable
fun DownloadsScreen(vm: AppViewModel) {
    val t = T
    val recs = Downloads.records
    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item { Text("Hors-ligne", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Black, fontFamily = t.font, modifier = Modifier.padding(16.dp)) }
        if (recs.isEmpty()) item {
            Text("Aucun téléchargement. Sur la fiche d'une série, touche ⇩ à côté d'un épisode, ou « Tout télécharger ».",
                color = Color.White.copy(alpha = 0.6f), modifier = Modifier.padding(16.dp))
        }
        recs.groupBy { it.show }.forEach { (show, list) ->
            item(key = "s$show") { SectionTitle(show, Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
            items(list, key = { "d" + it.id }) { r ->
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp).clip(t.shape).tvFocus(t.radius).background(t.panel)
                        .clickable(enabled = r.state == DLState.DONE) { vm.playOffline(r) }.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Poster(Card(r.show, r.showHref, r.poster), Modifier.width(44.dp).height(66.dp).clip(RoundedCornerShape(6.dp)))
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(r.title, color = Color.White, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        val status = when (r.state) {
                            DLState.DONE -> "✓ Téléchargé" + (r.message?.let { " · $it" } ?: "")
                            DLState.FAILED -> r.message ?: "Échec"
                            DLState.RESOLVING -> r.message ?: "Préparation…"
                            DLState.DOWNLOADING -> "${(r.progress * 100).toInt()} %" + (r.message?.let { " · $it" } ?: "")
                        }
                        Text(status, color = if (r.state == DLState.FAILED) Color(0xFFFF8A80) else Color.White.copy(alpha = 0.6f), fontSize = 12.sp)
                        if (r.state == DLState.DOWNLOADING) {
                            Spacer(Modifier.height(4.dp))
                            LinearProgressIndicator(progress = { r.progress }, color = t.accentC, trackColor = Color.White.copy(alpha = 0.2f), modifier = Modifier.fillMaxWidth().height(3.dp))
                        }
                    }
                    if (r.state == DLState.FAILED) Text("↻", color = Color.White, fontSize = 20.sp, modifier = Modifier.clip(RoundedCornerShape(50)).clickable {
                        Downloads.enqueue(Prefs.app, Episode(r.title, r.id), Card(r.show, r.showHref, r.poster))
                    }.padding(10.dp))
                    Text("✕", color = Color.White.copy(alpha = 0.6f), modifier = Modifier.clip(RoundedCornerShape(50)).clickable { Downloads.delete(r.id) }.padding(10.dp))
                }
            }
        }
        if (recs.isNotEmpty()) item {
            Text("Fichiers enregistrés dans : ${Downloads.dir.absolutePath}", color = Color.White.copy(alpha = 0.4f), fontSize = 11.sp, modifier = Modifier.padding(16.dp))
        }
    }
}
