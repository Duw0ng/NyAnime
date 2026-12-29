package com.duwongsoftware.NyAnime.Utiles

import com.duwongsoftware.nyanime.idioma.tr
import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.system.Os
import android.system.OsConstants
import android.util.Log
import android.util.TypedValue
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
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
    enum class Acento(val nombre: String, private val fijo: Int, val estilo: Int) {
        ORIGINAL(tr("De la app"), 0xFFFF9800.toInt(), 0),
        NARANJA(tr("Naranja"), 0xFFFF9D00.toInt(), R.style.AcentoNaranja),
        AMARILLO(tr("Amarillo"), 0xFFFFD53D.toInt(), R.style.AcentoDorado),
        VERDE(tr("Verde"), 0xFF4ADE80.toInt(), R.style.AcentoVerde),
        CELESTE(tr("Celeste"), 0xFF3DD6E0.toInt(), R.style.AcentoCeleste),
        AZUL(tr("Azul"), 0xFF6BB5FF.toInt(), R.style.AcentoAzul),
        VIOLETA(tr("Violeta"), 0xFFBE9BFF.toInt(), R.style.AcentoVioleta),
        ROSA(tr("Rosa"), 0xFFFF8AC4.toInt(), R.style.AcentoRosa),
        ROJO(tr("Rojo"), 0xFFFF7B72.toInt(), R.style.AcentoRojo),
        /** El que arma el usuario (Android 11 o más nuevo). */
        PROPIO(tr("A tu gusto"), 0xFFFF9800.toInt(), R.style.AcentoPropio);

        val claro get() = if (this == PROPIO) acentoClaro(propio) else fijo
    }

    enum class Fondo(val nombre: String, private val f: Int, private val s: Int, private val s2: Int, val estilo: Int) {
        ORIGINAL(tr("De la app"), 0xFF101217.toInt(), 0xFF1A1D24.toInt(), 0xFF242833.toInt(), 0),
        NEGRO(tr("Negro"), 0xFF000000.toInt(), 0xFF0E0E10.toInt(), 0xFF1A1A1E.toInt(), R.style.FondoNegro),
        NOCHE(tr("Azul noche"), 0xFF0A101E.toInt(), 0xFF121A2D.toInt(), 0xFF1B2640.toInt(), R.style.FondoNoche),
        UVA(tr("Uva"), 0xFF130D1C.toInt(), 0xFF1D1529.toInt(), 0xFF291F3A.toInt(), R.style.FondoUva),
        BOSQUE(tr("Bosque"), 0xFF0A1410.toInt(), 0xFF121F1A.toInt(), 0xFF1B2D26.toInt(), R.style.FondoBosque),
        PROPIO(tr("A tu gusto"), 0xFF101217.toInt(), 0xFF1A1D24.toInt(), 0xFF242833.toInt(), R.style.FondoPropio);

        val fondo get() = if (this == PROPIO) fondoOscuro(fondoPropio, 0f) else f
        val superficie get() = if (this == PROPIO) fondoOscuro(fondoPropio, 0.05f) else s
        val superficie2 get() = if (this == PROPIO) fondoOscuro(fondoPropio, 0.10f) else s2
    }

    /** Los colores a medida cambian recursos con la app abierta: Android lo permite desde la versión 11. */
    val sePuedePropio get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

    /** Los que eligió el usuario, tal cual. */
    var propio = 0xFFFF9800.toInt()
        private set
    var fondoPropio = 0xFF141A2B.toInt()
        private set

    // Lo que elige el usuario se ajusta para que los textos se lean siempre
    private fun conLuz(color: Int, luz: (Float) -> Float): Int {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(color, hsl)
        hsl[2] = luz(hsl[2]).coerceIn(0f, 1f)
        return ColorUtils.HSLToColor(hsl)
    }
    private fun hasta(color: Int, texto: Int, contraste: Double, paso: Float): Int {
        var c = color or 0xFF000000.toInt()
        repeat(60) { if (ColorUtils.calculateContrast(texto, c) >= contraste) return c; c = conLuz(c) { it + paso } }
        return c
    }
    /** Con texto negro encima (pantallas de EstiloSala). */
    fun acentoClaro(c: Int) = hasta(c, 0xFF000000.toInt(), 6.5, 0.02f)
    /** Con texto blanco encima (los layouts). */
    fun acentoMedio(c: Int) = hasta(c, 0xFFFFFFFF.toInt(), 3.0, -0.02f)
    /** Los textos son claros, así que el fondo siempre es oscuro. */
    fun fondoOscuro(c: Int, mas: Float) = conLuz(c or 0xFF000000.toInt()) { it.coerceAtMost(0.14f) + mas }

    @Volatile private var cargador: android.content.res.loader.ResourcesLoader? = null

    /** Cambia los colores ny_propio_* de esta pantalla. false = no se pudo (se ven los de la app). */
    private fun ponerPropios(a: Activity): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
        return try {
            val l = cargador ?: crearCargador(a.packageName).also { cargador = it }
            a.resources.addLoaders(l)
            true
        } catch (e: Throwable) {
            Log.w("Tema", "No se pudieron poner los colores propios", e)
            false
        }
    }

    @androidx.annotation.RequiresApi(Build.VERSION_CODES.R)
    private fun crearCargador(paquete: String): android.content.res.loader.ResourcesLoader {
        val medio = acentoMedio(propio)
        val tabla = TablaColores.armar(paquete, mapOf(
            R.color.ny_propio_acento to medio,
            R.color.ny_propio_acento_oscuro to conLuz(medio) { it * 0.78f },
            R.color.ny_propio_fondo to fondoOscuro(fondoPropio, 0f),
            R.color.ny_propio_superficie to fondoOscuro(fondoPropio, 0.07f)))
        val fd = Os.memfd_create("colores.arsc", 0)
        try {
            var escrito = 0
            while (escrito < tabla.size) escrito += Os.write(fd, tabla, escrito, tabla.size - escrito)
            Os.lseek(fd, 0, OsConstants.SEEK_SET)
            return ParcelFileDescriptor.dup(fd).use { p ->
                android.content.res.loader.ResourcesLoader().apply {
                    addProvider(android.content.res.loader.ResourcesProvider.loadFromTable(p, null))
                }
            }
        } finally { runCatching { Os.close(fd) } }
    }

    private const val PREFS = "Configuracion General"
    private const val CLAVE_ACENTO = "tema_acento"
    private const val CLAVE_FONDO = "tema_fondo"
    private const val CLAVE_PROPIO = "tema_acento_propio"
    private const val CLAVE_FONDO_PROPIO = "tema_fondo_propio"

    var acento = Acento.ORIGINAL
        private set
    var fondo = Fondo.ORIGINAL
        private set

    /** Se llama una vez al iniciar la app, antes de que se cree ninguna pantalla. */
    fun iniciar(app: Application) {
        val p = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        propio = p.getInt(CLAVE_PROPIO, propio)
        fondoPropio = p.getInt(CLAVE_FONDO_PROPIO, fondoPropio)
        // Un respaldo de otro celular puede traer colores a medida que este Android no permite
        acento = Acento.values().firstOrNull { it.name == p.getString(CLAVE_ACENTO, null) }?.takeIf { it != Acento.PROPIO || sePuedePropio } ?: Acento.ORIGINAL
        fondo = Fondo.values().firstOrNull { it.name == p.getString(CLAVE_FONDO, null) }?.takeIf { it != Fondo.PROPIO || sePuedePropio } ?: Fondo.ORIGINAL
        app.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            // Corre dentro de super.onCreate(), antes de que la pantalla ponga su layout
            override fun onActivityCreated(a: Activity, b: Bundle?) {
                val propios = (acento == Acento.PROPIO || fondo == Fondo.PROPIO) && ponerPropios(a)
                if (acento.estilo != 0 && (acento != Acento.PROPIO || propios)) a.theme.applyStyle(acento.estilo, true)
                if (fondo.estilo != 0 && (fondo != Fondo.PROPIO || propios)) a.theme.applyStyle(fondo.estilo, true)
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
    fun elegirPropio(c: Context, color: Int) { propio = color; cargador = null; prefs(c).putInt(CLAVE_PROPIO, color).apply(); elegir(c, Acento.PROPIO) }
    fun elegirFondoPropio(c: Context, color: Int) { fondoPropio = color; cargador = null; prefs(c).putInt(CLAVE_FONDO_PROPIO, color).apply(); elegir(c, Fondo.PROPIO) }
    private fun prefs(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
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
