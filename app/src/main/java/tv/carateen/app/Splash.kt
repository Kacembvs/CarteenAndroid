package tv.carateen.app

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.material3.Text
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.runtime.rememberCoroutineScope

/** Animation d'ouverture : les lettres de CARATEEN arrivent une à une, une barre dorée se déploie, puis fondu vers l'appli. */
@Composable
fun SplashHost(content: @Composable () -> Unit) {
    var done by remember { mutableStateOf(!Prefs.bool("splash", true)) }
    Box(modifier = Modifier.fillMaxSize().background(T.bgC)) {
        // L'appli se prépare dès le début, mais seulement affichée à la fin
        if (done) content()
        if (!done) SplashScreen { done = true }
    }
}

@Composable
private fun SplashScreen(onFinish: () -> Unit) {
    val word = "CARATEEN"
    val letters = remember { word.map { Animatable(0f) } }
    val bar = remember { Animatable(0f) }
    val fade = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(Unit) {
        letters.forEachIndexed { i, a ->
            scope.launch {
                delay(i * 90L)
                a.animateTo(1f, tween(450, easing = FastOutSlowInEasing))
            }
        }
        delay(word.length * 90L + 250)
        bar.animateTo(1f, tween(500, easing = FastOutSlowInEasing))
        delay(500)
        fade.animateTo(0f, tween(350))
        onFinish()
    }

    Box(
        modifier = Modifier.fillMaxSize().background(T.bgC).alpha(fade.value),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row {
                letters.forEachIndexed { i, a ->
                    Text(
                        text = word[i].toString(),
                        color = T.accentC,
                        fontSize = 44.sp,
                        fontWeight = FontWeight.Black,
                        modifier = Modifier.graphicsLayer {
                            alpha = a.value
                            translationY = (1f - a.value) * 40f
                            val s = 0.6f + 0.4f * a.value
                            scaleX = s
                            scaleY = s
                        },
                    )
                    Spacer(Modifier.width(4.dp))
                }
            }
            Spacer(Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .width(220.dp * bar.value)
                    .height(4.dp)
                    .background(T.accentC),
            )
        }
    }
}
