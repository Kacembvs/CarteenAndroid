package tv.carateen.app

import android.app.Application

class CarateenApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Prefs.init(this)
        CrashLog.install()
        Themes.current = AppTheme.of(Prefs.str("theme", "netflix"))
        Library.load()
        GenreStore.load()
        AnisamaPosters.load()
    }
}
