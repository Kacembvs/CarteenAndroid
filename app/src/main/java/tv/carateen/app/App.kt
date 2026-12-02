package tv.carateen.app

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import okhttp3.OkHttpClient

class CarateenApp : Application(), ImageLoaderFactory {
    /** Affiches : même identité qu'un navigateur (User-Agent + Referer du site), sinon certains sites refusent les images. */
    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .okHttpClient {
            OkHttpClient.Builder().addInterceptor { chain ->
                val req = chain.request()
                val host = req.url.host
                chain.proceed(req.newBuilder()
                    .header("User-Agent", USER_AGENT)
                    .header("Referer", "https://$host/")
                    .build())
            }.build()
        }
        .crossfade(true)
        .build()

    override fun onCreate() {
        super.onCreate()
        Prefs.init(this)
        CrashLog.install()
        CrashLog.checkExit(this)
        Themes.current = AppTheme.of(Prefs.str("theme", "netflix"))
        Library.load()
        GenreStore.load()
        AnisamaPosters.load()
        Downloads.load()
    }
}
