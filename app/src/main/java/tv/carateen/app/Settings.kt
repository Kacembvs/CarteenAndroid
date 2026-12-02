package tv.carateen.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
private fun Group(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp)) {
        Text(title.uppercase(), color = Color.White.copy(alpha = 0.55f), fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 6.dp, bottom = 6.dp))
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(T.panel).padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

@Composable
private fun Toggle(label: String, key: String, def: Boolean, hint: String? = null) {
    var on by remember { mutableStateOf(Prefs.bool(key, def)) }
    Row(Modifier.fillMaxWidth().tvFocus().clickable { on = !on; Prefs.put(key, on) }, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, color = Color.White, fontSize = 15.sp)
            hint?.let { Text(it, color = Color.White.copy(alpha = 0.55f), fontSize = 12.sp) }
        }
        Switch(on, { on = it; Prefs.put(key, it) }, colors = SwitchDefaults.colors(checkedTrackColor = T.accentC, checkedThumbColor = T.onAccentC))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Choice(label: String, key: String, def: String, options: List<Pair<String, String>>, onChange: () -> Unit = {}) {
    var v by remember { mutableStateOf(Prefs.str(key, def)) }
    Column {
        Text(label, color = Color.White, fontSize = 15.sp)
        Spacer(Modifier.height(6.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { (id, text) -> Chip(text, v == id) { v = id; Prefs.put(key, id); onChange() } }
        }
    }
}

@Composable
private fun UrlField(label: String, key: String, def: String) {
    var v by remember { mutableStateOf(Prefs.str(key)) }
    OutlinedTextField(
        v, { v = it; Prefs.put(key, it.trim()) }, label = { Text(label) }, placeholder = { Text(def) },
        modifier = Modifier.fillMaxWidth(), textStyle = androidx.compose.ui.text.TextStyle(fontSize = 13.sp),
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(vm: AppViewModel) {
    val t = T
    var message by remember { mutableStateOf<String?>(null) }
    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(bottom = 32.dp)) {
        item { Text("Réglages", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Black, fontFamily = t.font, modifier = Modifier.padding(16.dp)) }

        item {
            Group("Apparence") {
                Text("Thème", color = Color.White, fontSize = 15.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    AppTheme.values().forEach { th -> Chip(th.label, t == th) { Themes.set(th) } }
                }
                Toggle("Animation de démarrage", "splash", true)
            }
        }
        item {
            Group("Lecture") {
                Toggle("Épisode suivant automatique", "autonext", true, "Passe à l'épisode suivant à la fin")
                Choice("Carte « Épisode suivant » avant la fin", "nextLead", "20", listOf("0" to "Désactivée", "10" to "10 s", "20" to "20 s", "30" to "30 s", "45" to "45 s"))
                Choice("Passer le générique", "skipintro", "85", listOf("0" to "Désactivé", "30" to "30 s", "60" to "60 s", "85" to "85 s", "90" to "90 s", "120" to "120 s"))
                Choice("Anisama : langue", "anisama.lang", "vf", listOf("vf" to "VF d'abord", "vostfr" to "VOSTFR d'abord", "all" to "Tout"), onChange = { vm.rebuild() })
            }
        }
        item {
            Group("Sources") {
                Source.values().forEach { s -> UrlField(s.label, s.urlKey, s.defaultUrl) }
                Choice("Franime : hébergeur", "franime.host", "auto", listOf("auto" to "Auto") + Franime.hosts.map { it to it })
                Text("Une ou plusieurs adresses par source, séparées par un espace.", color = Color.White.copy(alpha = 0.5f), fontSize = 12.sp)
            }
        }
        item {
            Group("Téléchargements") {
                val done = Downloads.records.count { it.state == DLState.DONE }
                val size = Downloads.records.mapNotNull { r -> r.path?.let { java.io.File(it).takeIf { f -> f.exists() }?.length() } }.sum()
                Text("$done épisode(s) · ${size / 1_048_576} Mo", color = Color.White)
                Text("Dossier : ${Downloads.dir.absolutePath}", color = Color.White.copy(alpha = 0.5f), fontSize = 11.sp)
                SecondaryButton("Supprimer les téléchargements échoués", Modifier.fillMaxWidth()) {
                    Downloads.records.filter { it.state == DLState.FAILED }.forEach { Downloads.delete(it.id) }
                }
            }
        }
        item {
            val hours = Library.watchSeconds / 3600.0
            Group("Statistiques") {
                Text("Temps de visionnage : ${"%.1f".format(hours)} h", color = Color.White)
                Text("Épisodes vus : ${Library.watched.size}", color = Color.White)
                Text("Ma liste : ${Library.myList.size} · Favoris : ${Library.favorites.size}", color = Color.White)
                Text("Catalogue : ${vm.catalog.size} programmes", color = Color.White)
            }
        }
        item {
            Group("Données") {
                SecondaryButton("Recharger tous les catalogues", Modifier.fillMaxWidth()) { message = if (vm.syncAll()) "Rechargement lancé" else "Une synchronisation est déjà en cours (voir l'accueil)" }
                SecondaryButton("Vider le cache des épisodes", Modifier.fillMaxWidth()) { vm.clearCaches(); message = "Cache des épisodes vidé" }
                message?.let { Text(it, color = t.tintC, fontSize = 12.sp) }
            }
        }
        item {
            Group("Diagnostic") {
                Source.values().forEach { src ->
                    Text("${src.label} : ${vm.report[src] ?: "pas encore synchronisée"} · ${vm.cachedCount(src)} en cache", color = Color.White, fontSize = 12.sp)
                    BrowserHost.collectLog[src.key]?.let { Text("   ↳ $it", color = Color.White.copy(alpha = 0.55f), fontSize = 11.sp) }
                }
                CrashLog.last()?.let { c ->
                    Text("Dernier plantage :", color = Color(0xFFFF8A80), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Text(c, color = Color(0xFFFF8A80), fontSize = 10.sp)
                    SecondaryButton("Effacer", Modifier.fillMaxWidth()) { CrashLog.clear(); message = "Journal effacé" }
                }
                if (Work.sync.active) Text("En cours : ${Work.sync.detail} (${((Work.sync.fraction ?: 0f) * 100).toInt()} %)", color = T.tintC, fontSize = 12.sp)
                Text("Genres : ${GenreStore.scanned}/${GenreStore.toScan} analysés", color = Color.White, fontSize = 13.sp)
                GenreStore.lastError?.let { Text(it, color = Color(0xFFFF8A80), fontSize = 12.sp) }
                if (Nakanime.lastEpisodesLog.isNotEmpty()) Text(Nakanime.lastEpisodesLog.joinToString("\n"), color = Color.White.copy(alpha = 0.6f), fontSize = 11.sp)
                Text("Carateen Android · build ${BuildConfigVersion}", color = Color.White.copy(alpha = 0.5f), fontSize = 12.sp)
            }
        }
    }
}

const val BuildConfigVersion = "parité iOS 1"
