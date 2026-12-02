package tv.carateen.app

import android.content.Context
import android.content.SharedPreferences

/** Réglages et petites données (équivalent d'UserDefaults). Initialisé au lancement de l'appli. */
object Prefs {
    lateinit var sp: SharedPreferences
    lateinit var app: Context

    fun init(ctx: Context) {
        app = ctx.applicationContext
        sp = app.getSharedPreferences("carateen", Context.MODE_PRIVATE)
    }

    fun str(key: String, def: String = ""): String = sp.getString(key, def) ?: def
    fun bool(key: String, def: Boolean = false): Boolean = sp.getBoolean(key, def)
    fun int(key: String, def: Int = 0): Int = sp.getInt(key, def)
    fun long(key: String, def: Long = 0L): Long = sp.getLong(key, def)
    fun float(key: String, def: Float = 0f): Float = sp.getFloat(key, def)

    fun put(key: String, v: String) = sp.edit().putString(key, v).apply()
    fun put(key: String, v: Boolean) = sp.edit().putBoolean(key, v).apply()
    fun put(key: String, v: Int) = sp.edit().putInt(key, v).apply()
    fun put(key: String, v: Long) = sp.edit().putLong(key, v).apply()
    fun put(key: String, v: Float) = sp.edit().putFloat(key, v).apply()
}
