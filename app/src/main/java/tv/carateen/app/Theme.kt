package tv.carateen.app

import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp

enum class HomeLayout { HERO, ROWS, LIST, GRID }

/** Les 6 thèmes de l'appli iOS : couleurs, disposition de l'accueil, arrondis, taille des affiches. */
enum class AppTheme(
    val id: String, val label: String, val bg: Long, val accent: Long, val onAccent: Long,
    val layout: HomeLayout, val radius: Int, val gridMin: Int, val rounded: Boolean = false, val fullBleed: Boolean = false,
    val controlTint: Long? = null,
) {
    NETFLIX("netflix", "Netflix", 0x141414, 0xE50914, 0xFFFFFF, HomeLayout.HERO, 12, 105),
    TIVIMATE("tivimate", "TiviMate", 0x0A0E17, 0x3B82F6, 0xFFFFFF, HomeLayout.LIST, 8, 105),
    DISNEY("disney", "Disney+", 0x040714, 0x0063E5, 0xFFFFFF, HomeLayout.GRID, 22, 120, rounded = true),
    PRIME("prime", "Prime Video", 0x0F171E, 0x00A8E1, 0xFFFFFF, HomeLayout.ROWS, 12, 105),
    CRUNCHYROLL("crunchyroll", "Crunchyroll", 0x141519, 0xF47521, 0xFFFFFF, HomeLayout.GRID, 6, 92, rounded = true),
    CANAL("canal", "Canal+", 0x000000, 0xFFFFFF, 0x000000, HomeLayout.HERO, 14, 105, fullBleed = true, controlTint = 0x34C759);

    val bgC get() = Color(0xFF000000 or bg)
    val accentC get() = Color(0xFF000000 or accent)
    val onAccentC get() = Color(0xFF000000 or onAccent)
    val tintC get() = Color(0xFF000000 or (controlTint ?: accent))
    val panel get() = Color.White.copy(alpha = 0.08f)
    val panelStrong get() = Color.White.copy(alpha = 0.14f)
    val font get() = if (rounded) FontFamily.SansSerif else FontFamily.Default
    val shape get() = RoundedCornerShape(radius.dp)

    companion object {
        fun of(id: String) = values().firstOrNull { it.id == id } ?: NETFLIX
    }
}

object Themes {
    var current by mutableStateOf(AppTheme.of(Prefs.str("theme", "netflix")))
    fun set(t: AppTheme) { current = t; Prefs.put("theme", t.id) }
}

val T: AppTheme get() = Themes.current

@Composable
fun CarateenTheme(content: @Composable () -> Unit) {
    val t = Themes.current
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = t.accentC, onPrimary = t.onAccentC, background = t.bgC, surface = t.bgC, onSurface = Color.White,
        ),
        content = content,
    )
}

/** Cadre autour de l'élément sélectionné à la télécommande (D-pad) ; à placer AVANT clickable. */
@Composable
fun Modifier.tvFocus(radius: Int = 10): Modifier {
    var focused by remember { mutableStateOf(false) }
    return this
        .onFocusChanged { focused = it.hasFocus }
        .border(
            width = if (focused) 3.dp else 0.dp,
            color = if (focused) Color.White else Color.Transparent,
            shape = RoundedCornerShape(radius.dp),
        )
}
