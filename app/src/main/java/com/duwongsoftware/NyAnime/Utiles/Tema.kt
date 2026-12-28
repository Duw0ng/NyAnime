package com.duwongsoftware.NyAnime.Utiles

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import android.util.TypedValue
import androidx.core.content.ContextCompat
import com.duwongsoftware.NyAnime.R

/**
 * Colores de la app, que se eligen en Ajustes > Personalización.
 *
 * Los layouts y dibujos usan ?attr/nyAcento, ?attr/nyFondo y ?attr/nySuperficie. Al crear cada pantalla se le agrega el estilo
 * elegido (values/temas.xml y values-night/temas.xml), que cambia esos tres. Las pantallas armadas por código con EstiloSala
 * son siempre oscuras y toman los colores de acá.
 */
object Tema {
    /** [claro]: para las pantallas oscuras de EstiloSala, con texto negro encima (los mismos que en la PC). */
    enum class Acento(val nombre: String, val claro: Int, val estilo: Int) {
        ORIGINAL("De la app", 0xFFFF9800.toInt(), 0),
        NARANJA("Naranja", 0xFFFF9D00.toInt(), R.style.AcentoNaranja),
        AMARILLO("Amarillo", 0xFFFFD53D.toInt(), R.style.AcentoDorado),
        VERDE("Verde", 0xFF4ADE80.toInt(), R.style.AcentoVerde),
        CELESTE("Celeste", 0xFF3DD6E0.toInt(), R.style.AcentoCeleste),
        AZUL("Azul", 0xFF6BB5FF.toInt(), R.style.AcentoAzul),
        VIOLETA("Violeta", 0xFFBE9BFF.toInt(), R.style.AcentoVioleta),
        ROSA("Rosa", 0xFFFF8AC4.toInt(), R.style.AcentoRosa),
        ROJO("Rojo", 0xFFFF7B72.toInt(), R.style.AcentoRojo)
    }

    enum class Fondo(val nombre: String, val fondo: Int, val superficie: Int, val superficie2: Int, val estilo: Int) {
        ORIGINAL("De la app", 0xFF101217.toInt(), 0xFF1A1D24.toInt(), 0xFF242833.toInt(), 0),
        NEGRO("Negro", 0xFF000000.toInt(), 0xFF0E0E10.toInt(), 0xFF1A1A1E.toInt(), R.style.FondoNegro),
        NOCHE("Azul noche", 0xFF0A101E.toInt(), 0xFF121A2D.toInt(), 0xFF1B2640.toInt(), R.style.FondoNoche),
        UVA("Uva", 0xFF130D1C.toInt(), 0xFF1D1529.toInt(), 0xFF291F3A.toInt(), R.style.FondoUva),
        BOSQUE("Bosque", 0xFF0A1410.toInt(), 0xFF121F1A.toInt(), 0xFF1B2D26.toInt(), R.style.FondoBosque)
    }

    private const val PREFS = "Configuracion General"
    private const val CLAVE_ACENTO = "tema_acento"
    private const val CLAVE_FONDO = "tema_fondo"

    var acento = Acento.ORIGINAL
        private set
    var fondo = Fondo.ORIGINAL
        private set

    /** Se llama una vez al iniciar la app, antes de que se cree ninguna pantalla. */
    fun iniciar(app: Application) {
        val p = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        acento = Acento.values().firstOrNull { it.name == p.getString(CLAVE_ACENTO, null) } ?: Acento.ORIGINAL
        fondo = Fondo.values().firstOrNull { it.name == p.getString(CLAVE_FONDO, null) } ?: Fondo.ORIGINAL
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            // Corre dentro de super.onCreate(), antes de que la pantalla ponga su layout
            override fun onActivityCreated(a: Activity, b: Bundle?) {
                if (acento.estilo != 0) a.theme.applyStyle(acento.estilo, true)
                if (fondo.estilo != 0) a.theme.applyStyle(fondo.estilo, true)
            }
            override fun onActivityStarted(a: Activity) {}
            override fun onActivityResumed(a: Activity) {}
            override fun onActivityPaused(a: Activity) {}
            override fun onActivityStopped(a: Activity) {}
            override fun onActivitySaveInstanceState(a: Activity, b: Bundle) {}
            override fun onActivityDestroyed(a: Activity) {}
        })
    }

    fun elegir(c: Context, a: Acento) { acento = a; guardar(c, CLAVE_ACENTO, a.name) }
    fun elegir(c: Context, f: Fondo) { fondo = f; guardar(c, CLAVE_FONDO, f.name) }
    private fun guardar(c: Context, clave: String, valor: String) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(clave, valor).apply()

    /** El color que resalta, para usar desde el código. */
    fun acento(c: Context) = leer(c, R.attr.nyAcento, R.color.color_primary)
    fun fondo(c: Context) = leer(c, R.attr.nyFondo, R.color.color_background_primary)
    fun superficie(c: Context) = leer(c, R.attr.nySuperficie, R.color.color_background_secondary)

    private fun leer(c: Context, atributo: Int, siNo: Int): Int {
        val v = TypedValue()
        return when {
            !c.theme.resolveAttribute(atributo, v, true) -> ContextCompat.getColor(c, siNo)
            v.resourceId != 0 -> ContextCompat.getColor(c, v.resourceId)
            else -> v.data
        }
    }
}
