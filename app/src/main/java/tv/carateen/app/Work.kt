package tv.carateen.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/** Avancement d'une tâche longue (catalogues, épisodes) : titre, détail et pourcentage global. Équivalent de Activity.swift. */
class Work {
    var title by mutableStateOf("")
    var detail by mutableStateOf("")
    var fraction by mutableStateOf<Float?>(null)
    var active by mutableStateOf(false)
    private var steps = 1
    private var step = 0

    fun begin(title: String, steps: Int) {
        this.title = title; this.steps = maxOf(1, steps); step = 0
        detail = ""; fraction = 0f; active = true
    }

    fun startStep(i: Int, detail: String) {
        step = i; this.detail = detail
        fraction = i.toFloat() / steps
    }

    fun sub(f: Float, detail: String? = null) {
        if (!active) return
        fraction = (step + f.coerceIn(0f, 1f)) / steps
        detail?.let { this.detail = it }
    }

    fun end() { active = false; fraction = null; detail = "" }

    companion object {
        val sync = Work()
        val eps = Work()
    }
}

@Composable
fun WorkBanner(w: Work, modifier: Modifier = Modifier) {
    if (!w.active) return
    val t = T
    Column(modifier.fillMaxWidth().padding(horizontal = 16.dp).clip(RoundedCornerShape(12.dp)).background(t.panel).padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(w.title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            w.fraction?.let { Text("${(it * 100).toInt()} %", color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp) }
        }
        val f = w.fraction
        if (f != null) LinearProgressIndicator(progress = { f }, color = t.accentC, trackColor = Color.White.copy(alpha = 0.15f), modifier = Modifier.fillMaxWidth())
        else LinearProgressIndicator(color = t.accentC, modifier = Modifier.fillMaxWidth())
        if (w.detail.isNotEmpty()) Text(w.detail, color = Color.White.copy(alpha = 0.6f), fontSize = 12.sp)
    }
}

/** Attente d'une durée inconnue : temps écoulé et estimation par rapport à la durée maximale. */
@Composable
fun ElapsedLoading(label: String, limit: Int) {
    var e by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(500); e++ } }
    val sec = e / 2
    val frac = minOf(e / 2f / limit, 0.95f)
    Column(Modifier.padding(16.dp).widthIn(max = 320.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        LinearProgressIndicator(progress = { frac }, color = T.accentC, trackColor = Color.White.copy(alpha = 0.15f), modifier = Modifier.fillMaxWidth())
        Text("$label $sec s · estimation ${(frac * 100).toInt()} %", color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp)
    }
}
