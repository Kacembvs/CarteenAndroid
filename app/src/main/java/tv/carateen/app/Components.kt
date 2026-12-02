package tv.carateen.app

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.withContext

@Composable
fun Chip(text: String, selected: Boolean, onClick: () -> Unit) {
    val t = T
    Box(
        Modifier.clip(RoundedCornerShape(50)).tvFocus(20)
            .background(if (selected) t.accentC else t.panel)
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Text(text, color = if (selected) t.onAccentC else Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, fontFamily = t.font, maxLines = 1)
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    val t = T
    if (t == AppTheme.CANAL)
        Text(text.uppercase().toList().joinToString(" "), color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = modifier)
    else
        Text(text, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, fontFamily = t.font, modifier = modifier)
}

@Composable
fun Badge(text: String, bg: Color = Color.Black.copy(alpha = 0.65f), fg: Color = Color.White) {
    Text(text, color = fg, fontSize = 9.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(bg).padding(horizontal = 5.dp, vertical = 2.dp))
}

@Composable
fun Poster(card: Card, modifier: Modifier = Modifier, scale: ContentScale = ContentScale.Crop) {
    var url by remember(card.href) { mutableStateOf(AnisamaPosters.posterFor(card)) }
    if (card.source == Source.ANISAMA) LaunchedEffect(card.href) {
        withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { AnisamaPosters.ensure(card) } }
        url = AnisamaPosters.posterFor(card)
    }
    Box(modifier.background(T.panel), contentAlignment = Alignment.Center) {
        if (url != null) AsyncImage(url, card.title, Modifier.fillMaxSize(), contentScale = scale)
        else Text(card.title, color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp, textAlign = TextAlign.Center, maxLines = 4, modifier = Modifier.padding(8.dp))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PosterCard(card: Card, vm: AppViewModel, modifier: Modifier = Modifier, showTitle: Boolean = true) {
    val t = T
    var menu by remember { mutableStateOf(false) }
    Column(modifier) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(t.shape).tvFocus(t.radius)
                .combinedClickable(onClick = { vm.openShow(card) }, onLongClick = { menu = true }),
        ) {
            Poster(card, Modifier.fillMaxSize())
            Row(Modifier.align(Alignment.TopStart).padding(5.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                if (card.isMovie) Badge("FILM", t.accentC, t.onAccentC)
                else card.episodeCount?.let { Badge("$it ÉP.") }
            }
            Box(Modifier.align(Alignment.BottomStart).padding(5.dp)) { Badge(card.source.label) }
            val inList = Library.inMyList(card)
            Box(
                Modifier.align(Alignment.TopEnd).padding(5.dp).size(26.dp).clip(CircleShape)
                    .background(if (inList) t.accentC else Color.Black.copy(alpha = 0.6f))
                    .clickable { Library.toggleMyList(card) },
                contentAlignment = Alignment.Center,
            ) { Text(if (inList) "✓" else "+", color = if (inList) t.onAccentC else Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold) }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem(text = { Text("Ouvrir") }, onClick = { menu = false; vm.openShow(card) })
                DropdownMenuItem(text = { Text(if (Library.inMyList(card)) "Retirer de Ma liste" else "Ajouter à Ma liste") }, onClick = { menu = false; Library.toggleMyList(card) })
                DropdownMenuItem(text = { Text(if (Library.isFavorite(card)) "Retirer des favoris" else "Ajouter aux favoris") }, onClick = { menu = false; Library.toggleFavorite(card) })
            }
        }
        if (showTitle) Text(card.title, color = Color.White, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, fontFamily = t.font, modifier = Modifier.padding(top = 5.dp))
    }
}

@Composable
fun CardRow(title: String, cards: List<Card>, vm: AppViewModel, width: Dp = 112.dp) {
    if (cards.isEmpty()) return
    Column(Modifier.fillMaxWidth()) {
        SectionTitle(title, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(cards.distinctBy { it.href }, key = { it.href }) { PosterCard(it, vm, Modifier.width(width)) }
        }
    }
}

@Composable
fun ActionButton(glyph: String, label: String, active: Boolean = false, onClick: () -> Unit) {
    val t = T
    Column(Modifier.clip(RoundedCornerShape(10.dp)).tvFocus().clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        Text(glyph, color = if (active) t.tintC else Color.White, fontSize = 20.sp)
        Text(label, color = Color.White.copy(alpha = 0.8f), fontSize = 11.sp, maxLines = 1)
    }
}

@Composable
fun PrimaryButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val t = T
    Box(modifier.clip(RoundedCornerShape(t.radius.dp)).tvFocus(t.radius).background(t.accentC).clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center) {
        Text(text, color = t.onAccentC, fontWeight = FontWeight.Bold, fontSize = 15.sp, fontFamily = t.font, maxLines = 1)
    }
}

@Composable
fun SecondaryButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val t = T
    Box(modifier.clip(RoundedCornerShape(t.radius.dp)).tvFocus(t.radius).background(t.panelStrong).clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center) {
        Text(text, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, fontFamily = t.font, maxLines = 1)
    }
}

@Composable
fun Status(state: Loading, onRetry: (() -> Unit)? = null) {
    when (state) {
        Loading.Idle -> {}
        is Loading.Busy -> Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = T.accentC)
            Spacer(Modifier.width(10.dp))
            Text(state.text, color = Color.White.copy(alpha = 0.8f), fontSize = 13.sp)
        }
        is Loading.Failed -> Column(Modifier.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(state.text, color = Color(0xFFFF8A80), fontSize = 13.sp, textAlign = TextAlign.Center)
            onRetry?.let { Spacer(Modifier.height(8.dp)); SecondaryButton("Réessayer", onClick = it) }
        }
    }
}

@Composable
fun Skeleton(modifier: Modifier = Modifier) {
    Box(modifier.clip(T.shape).background(Color.White.copy(alpha = 0.06f)))
}

/** Dégradé du bas vers le haut, pour lire le texte sur une image. */
fun fadeBottom(bg: Color) = Brush.verticalGradient(listOf(Color.Transparent, bg.copy(alpha = 0.85f), bg))
