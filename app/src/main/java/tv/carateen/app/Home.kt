package tv.carateen.app

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

private fun LazyGridScope.full(key: Any? = null, content: @Composable () -> Unit) =
    item(key = key, span = { GridItemSpan(maxLineSpan) }) { content() }

/** Six programmes mis en avant, une source après l'autre pour varier. */
private fun featured(catalog: List<Card>): List<Card> {
    val bySource = Source.values().map { s -> catalog.filter { it.source == s && AnisamaPosters.posterFor(it) != null && !it.isMovie }.take(12) }
    val out = mutableListOf<Card>()
    var i = 0
    while (out.size < 6 && bySource.any { i < it.size }) {
        bySource.forEach { l -> if (out.size < 6 && i < l.size) out.add(l[i]) }
        i++
    }
    return out
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun HomeScreen(vm: AppViewModel) {
    val t = T
    val focus = LocalFocusManager.current
    LaunchedEffect(Unit) { focus.clearFocus() }
    var sheet by remember { mutableStateOf(false) }
    var reloadMenu by remember { mutableStateOf(false) }

    val shown = remember(vm.catalog, vm.query, vm.source, vm.type, vm.genre, vm.showFilter, vm.sort, GenreStore.version, Library.history, Library.myList) { vm.filtered() }
    val filtering = vm.hasActiveFilter
    val feat = remember(vm.catalog) { featured(vm.catalog) }

    LazyVerticalGrid(
        columns = GridCells.Adaptive(t.gridMin.dp),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // ---- barre du haut
        full("top") {
            Row(Modifier.fillMaxWidth().statusBarsPadding().padding(start = 16.dp, end = 8.dp, top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("CARATEEN", color = t.accentC, fontSize = 22.sp, fontWeight = FontWeight.Black, fontFamily = t.font, modifier = Modifier.weight(1f))
                if (vm.syncing.isNotEmpty()) CircularProgressIndicator(Modifier.size(20.dp).padding(end = 2.dp), strokeWidth = 2.dp, color = t.accentC)
                Box {
                    Box(Modifier.clip(CircleShape).tvFocus(20).clickable { reloadMenu = true }.padding(10.dp)) { Text("↻", color = Color.White, fontSize = 20.sp) }
                    DropdownMenu(reloadMenu, { reloadMenu = false }) {
                        DropdownMenuItem(text = { Text("Tout recharger") }, onClick = { reloadMenu = false; vm.syncAll() })
                        Source.values().forEach { s -> DropdownMenuItem(text = { Text("Recharger ${s.label}") }, onClick = { reloadMenu = false; vm.reload(s) }) }
                    }
                }
            }
        }
        // ---- recherche
        full("search") {
            OutlinedTextField(
                value = vm.query, onValueChange = { vm.query = it }, singleLine = true,
                placeholder = { Text("Rechercher un programme…") },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                shape = RoundedCornerShape(t.radius.dp),
            )
        }
        // ---- sources
        full("sources") {
            LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { Chip("Tout", vm.source == null) { vm.source = null } }
                items(Source.values().toList()) { s -> Chip(s.label, vm.source == s) { vm.source = if (vm.source == s) null else s } }
            }
        }
        // ---- type + filtres
        full("types") {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                TypeFilter.values().forEach { f -> Chip(f.label, vm.type == f) { vm.type = f } }
                Spacer(Modifier.weight(1f))
                Chip(if (vm.hasActiveFilter) "Filtres •" else "Filtres", vm.hasActiveFilter) { sheet = true }
            }
        }
        // ---- genres
        full("genres") {
            val genres = remember(GenreStore.version) { GenreStore.available() }
            if (genres.isNotEmpty()) {
                LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(genres) { g -> Chip(GenreStore.french[g] ?: g, vm.genre == g) { vm.genre = if (vm.genre == g) null else g } }
                }
            }
        }
        full("work") { WorkBanner(Work.sync) }
        if (vm.status.isNotEmpty() && !Work.sync.active) full("status") {
            Text(vm.status, color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp))
        }
        vm.error?.let { e -> full("error") { Text(e, color = Color(0xFFFF8A80), fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp)) } }

        // ---- contenu
        if (!vm.loaded || (vm.catalog.isEmpty() && vm.syncing.isNotEmpty())) {
            items(12) { Skeleton(Modifier.fillMaxWidth().aspectRatio(2f / 3f)) }
        } else if (filtering) {
            full("count") { SectionTitle("${shown.size} résultat${if (shown.size > 1) "s" else ""}", Modifier.padding(horizontal = 16.dp)) }
            catalogItems(shown, vm)
        } else when (t.layout) {
            HomeLayout.HERO, HomeLayout.ROWS -> {
                if (t.layout == HomeLayout.HERO && feat.isNotEmpty()) full("hero") { Hero(feat, vm) }
                full("rows") { Rows(vm) }
                full("all") { SectionTitle("Tout le catalogue", Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) }
                catalogItems(vm.catalog, vm)
            }
            HomeLayout.GRID -> {
                if (Library.history.isNotEmpty() || Library.myList.isNotEmpty()) full("rows") { Rows(vm, withThemes = false) }
                catalogItems(vm.catalog, vm)
            }
            HomeLayout.LIST -> {
                if (Library.history.isNotEmpty() || Library.myList.isNotEmpty()) full("rows") { Rows(vm, withThemes = false) }
                catalogItems(vm.catalog, vm)
            }
        }
    }

    if (sheet) FilterSheet(vm) { sheet = false }
}

private fun LazyGridScope.catalogItems(list0: List<Card>, vm: AppViewModel) {
    val list = list0.distinctBy { it.href }
    if (T.layout == HomeLayout.LIST) {
        items(list, key = { it.href }, span = { GridItemSpan(maxLineSpan) }) { c -> ListRow(c, vm) }
    } else {
        items(list, key = { it.href }) { c -> PosterCard(c, vm, Modifier.padding(horizontal = 6.dp)) }
    }
}

@Composable
private fun ListRow(c: Card, vm: AppViewModel) {
    val t = T
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp).clip(t.shape).tvFocus(t.radius).background(t.panel).clickable { vm.openShow(c) }.padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Poster(c, Modifier.width(48.dp).height(72.dp).clip(RoundedCornerShape(6.dp)))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(c.title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(listOfNotNull(c.source.label, if (c.isMovie) "Film" else c.episodeCount?.let { "$it épisodes" }).joinToString(" · "), color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp)
        }
        val inList = Library.inMyList(c)
        Box(Modifier.size(34.dp).clip(CircleShape).clickable { Library.toggleMyList(c) }, contentAlignment = Alignment.Center) {
            Text(if (inList) "✓" else "+", color = if (inList) t.accentC else Color.White, fontSize = 20.sp)
        }
    }
}

/** Reprendre, Ma liste, favoris, puis des rangées thématiques. */
@Composable
private fun Rows(vm: AppViewModel, withThemes: Boolean = true) {
    val resume = remember(Library.history, vm.catalog) {
        Library.history.filter { it.pos > 5 && it.dur > 0 }.distinctBy { it.showHref }.map { h ->
            vm.catalog.firstOrNull { it.href == h.showHref } ?: Card(h.show, h.showHref, h.poster)
        }
    }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        CardRow("Reprendre", resume, vm)
        CardRow("Ma liste", Library.myList, vm)
        CardRow("Mes favoris", Library.favorites, vm)
        if (withThemes) {
            Source.values().forEach { s ->
                val l = remember(vm.catalog) { vm.catalog.filter { it.source == s }.take(24) }
                CardRow("Nouveautés · ${s.label}", l, vm)
            }
            CardRow("Films", remember(vm.catalog) { vm.catalog.filter { it.isMovie }.take(24) }, vm)
            CardRow("Séries", remember(vm.catalog) { vm.catalog.filter { !it.isMovie }.take(24) }, vm)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Hero(feat: List<Card>, vm: AppViewModel) {
    val t = T
    val pager = rememberPagerState { feat.size }
    LaunchedEffect(feat) {
        while (true) {
            delay(6000)
            pager.animateScrollToPage((pager.currentPage + 1) % feat.size)
        }
    }
    val bleed = t.fullBleed
    Box(
        Modifier.fillMaxWidth().padding(horizontal = if (bleed) 0.dp else 16.dp)
            .height(if (bleed) 460.dp else 400.dp).clip(RoundedCornerShape(if (bleed) 0.dp else 18.dp)),
    ) {
        HorizontalPager(pager, Modifier.fillMaxSize()) { i ->
            val c = feat[i]
            Box(Modifier.fillMaxSize()) {
                Poster(c, Modifier.fillMaxSize())
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, t.bgC.copy(alpha = 0.55f), t.bgC))))
                Column(
                    Modifier.align(if (bleed) Alignment.BottomStart else Alignment.BottomCenter).padding(20.dp),
                    horizontalAlignment = if (bleed) Alignment.Start else Alignment.CenterHorizontally,
                ) {
                    Text(c.source.label.uppercase(), color = t.accentC, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    Text(c.title, color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Black, fontFamily = t.font, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        PrimaryButton("▶  Lecture") { vm.openShow(c) }
                        SecondaryButton(if (Library.inMyList(c)) "✓ Ma liste" else "+ Ma liste") { Library.toggleMyList(c) }
                    }
                }
            }
        }
        Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            feat.indices.forEach { i ->
                Box(Modifier.size(if (i == pager.currentPage) 8.dp else 6.dp).clip(CircleShape).background(if (i == pager.currentPage) t.accentC else Color.White.copy(alpha = 0.4f)))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun FilterSheet(vm: AppViewModel, onClose: () -> Unit) {
    val t = T
    ModalBottomSheet(onDismissRequest = onClose, containerColor = t.bgC, contentColor = Color.White) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Filtres", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text("Source", color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("Toutes", vm.source == null) { vm.source = null }
                Source.values().forEach { s -> Chip(s.label, vm.source == s) { vm.source = s } }
            }
            Text("Type", color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { TypeFilter.values().forEach { f -> Chip(f.label, vm.type == f) { vm.type = f } } }
            Text("Afficher", color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ShowFilter.values().forEach { f -> Chip(f.label, vm.showFilter == f) { vm.showFilter = f } }
            }
            Text("Tri", color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { SortMode.values().forEach { f -> Chip(f.label, vm.sort == f) { vm.sort = f } } }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SecondaryButton("Réinitialiser") { vm.resetFilters() }
                PrimaryButton("Terminé", onClick = onClose)
            }
        }
    }
}
