package tv.carateen.app

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.viewModels

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContent {
            CarateenTheme {
                BackHandler(enabled = vm.stack.isNotEmpty()) { vm.back() }
                SplashHost { AppRoot(vm) }
            }
        }
        BrowserHost.container = findViewById(android.R.id.content)
    }

    override fun onDestroy() {
        BrowserHost.container = null
        super.onDestroy()
    }
}
