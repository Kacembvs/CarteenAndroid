package tv.carateen.app

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun AppRoot(vm: AppViewModel) {
    val t = T
    Surface(Modifier.fillMaxSize(), color = t.bgC) {
        when (val s = vm.screen) {
            is Screen.Show -> ShowScreen(vm, s.card)
            is Screen.Play -> PlayerScreen(vm, s)
            null -> Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) {
                    when (vm.tab) {
                        Tab.HOME -> HomeScreen(vm)
                        Tab.LIST -> MyListScreen(vm)
                        Tab.DOWNLOADS -> DownloadsScreen(vm)
                        Tab.SETTINGS -> SettingsScreen(vm)
                    }
                }
                Row(Modifier.fillMaxWidth().background(Color.White.copy(alpha = 0.06f)).navigationBarsPadding()) {
                    Tab.values().forEach { tab ->
                        val on = vm.tab == tab
                        Column(
                            Modifier.weight(1f).tvFocus().clickable { vm.tab = tab }.padding(vertical = 8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Text(tab.glyph, color = if (on) t.accentC else Color.White.copy(alpha = 0.6f), fontSize = 20.sp)
                            Text(tab.label, color = if (on) t.accentC else Color.White.copy(alpha = 0.6f), fontSize = 11.sp, fontWeight = if (on) FontWeight.Bold else FontWeight.Normal)
                        }
                    }
                }
            }
        }
    }
}
