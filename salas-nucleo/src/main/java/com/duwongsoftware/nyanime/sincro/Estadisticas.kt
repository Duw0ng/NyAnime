package com.duwongsoftware.nyanime.sincro

import com.duwongsoftware.nyanime.idioma.Idioma
import org.json.JSONObject
import java.io.File
import java.text.Normalizer
import java.util.Calendar
import java.util.TreeMap

/*
 * Cuánto anime se ve, en qué días y cuál. Lo usan Android y la PC.
 *
 * Cada equipo anota solo lo suyo, en un cuaderno cada diez días ("equipo:2026-12.0", ".1" y ".2": un mes entero podría no
 * entrar en un envío). Los cuadernos de los otros equipos llegan con la
 * sincronización y se guardan sin tocarlos, así al sumar todo nada se cuenta dos veces.
 *
 * Un cuaderno es un texto con un renglón por día y anime, y otro por anime:
 *   27|jkanime.net:naruto|1234|1-3          día | anime | segundos | episodios terminados
 *   =jkanime.net:naruto|Naruto|ficha|portada
 */
class Estadisticas(private val archivo: File, private val reloj: () -> Long = { System.currentTimeMillis() }) {
    class Anime(val titulo: String, val url: String, val imagen: String)
    private class Fila(var ms: Long, val episodios: MutableSet<Int>)

    private class Cuaderno {
        val filas = TreeMap<String, Fila>() // "27|anime"
        val animes = TreeMap<String, Anime>()

        fun texto(): String = buildString {
            for ((k, f) in filas) if (f.ms >= 1000 || f.episodios.isNotEmpty()) append(k).append('|').append(f.ms / 1000).append('|').append(Numeros.texto(f.episodios)).append('\n')
            for ((k, a) in animes) append('=').append(k).append('|').append(a.titulo).append('|').append(a.url).append('|').append(a.imagen).append('\n')
        }

        companion object {
            /** Sin lo que separa los datos. */
            fun limpio(t: String) = t.replace('|', ' ').replace('\n', ' ').replace('\r', ' ').trim()

            fun de(texto: String) = Cuaderno().apply {
                for (r in texto.split('\n')) {
                    val p = r.split('|')
                    if (p.size != 4) continue
                    if (r.startsWith("=")) animes[p[0].drop(1)] = Anime(p[1], p[2], p[3])
                    else if (p[0].toIntOrNull() in 1..31) filas[p[0] + "|" + p[1]] = Fila((p[2].toLongOrNull() ?: 0) * 1000, Numeros.leer(p[3]).toMutableSet())
                }
            }
        }
    }

    private val equipo: String
    private val cuadernos = TreeMap<String, Cuaderno>()
    private var sinGuardar = false
    private var guardadoEn = 0L

    init {
        val o = runCatching { JSONObject(archivo.readText()) }.getOrDefault(JSONObject())
        equipo = o.optString("equipo").ifBlank { Cifrado.azar(6).hex() }
        o.optJSONObject("meses")?.let { m -> m.claves().forEach { cuadernos[it] = Cuaderno.de(m.optString(it)) } }
    }

    // ------------------------------------------------------------ anotar

    private fun anotar(url: String, titulo: String, imagen: String, que: (Fila) -> Unit) {
        val clave = Fichas.clave(url)?.replace('|', ' ') ?: return
        val hoy = Dias.de(reloj())
        val c = cuadernos.getOrPut("$equipo:${"%04d-%02d.%d".format(java.util.Locale.ROOT, hoy / 10000, hoy / 100 % 100, minOf((hoy % 100 - 1) / 10, 2))}") { Cuaderno() }
        que(c.filas.getOrPut("%02d|%s".format(java.util.Locale.ROOT, hoy % 100, clave)) { Fila(0, mutableSetOf()) })
        val a = c.animes[clave]
        if (a == null || (a.imagen.isBlank() && imagen.isNotBlank()) || (a.titulo.isBlank() && titulo.isNotBlank()))
            c.animes[clave] = Anime(Cuaderno.limpio(titulo).ifBlank { a?.titulo.orEmpty() }, Cuaderno.limpio(url), Cuaderno.limpio(imagen).ifBlank { a?.imagen.orEmpty() })
        sinGuardar = true
    }

    /** Se miraron [ms] más. Se llama seguido: al disco va cada medio minuto. */
    @Synchronized fun sumar(url: String, titulo: String, imagen: String, ms: Long) {
        if (ms <= 0) return
        anotar(url, titulo, imagen) { it.ms += ms }
        if (reloj() - guardadoEn !in 0..30_000L) guardar()
    }

    /** Se terminó el episodio [numero]. Se puede llamar varias veces. */
    @Synchronized fun terminado(url: String, titulo: String, imagen: String, numero: Int) {
        anotar(url, titulo, imagen) { it.episodios += numero }
    }

    @Synchronized fun guardar() {
        if (!sinGuardar) return
        guardadoEn = reloj()
        val m = JSONObject()
        for ((k, c) in cuadernos) m.put(k, c.texto())
        val tmp = File(archivo.path + ".tmp")
        try {
            tmp.writeText(JSONObject().put("equipo", equipo).put("meses", m).toString())
            if (!tmp.renameTo(archivo)) { archivo.delete(); tmp.renameTo(archivo) }
            sinGuardar = false
        } catch (e: java.io.IOException) {
            // Se vuelve a intentar en medio minuto
        }
    }

    /** Vacía todo, también lo que se sumó desde otros equipos (en ellos se vacía al sincronizar). */
    @Synchronized fun borrar() {
        for (k in cuadernos.keys.toList()) cuadernos[k] = Cuaderno()
        sinGuardar = true
        guardar()
    }

    // ------------------------------------------------------------ sincronizar

    @Synchronized fun registros(): List<Registro> = cuadernos.map { (k, c) -> Registro("s|$k", JSONObject().put("x", c.texto())) }

    @Synchronized fun aplicar(cambios: List<Registro>) {
        for (r in cambios) if (r.tipo == 's' && r.valor != null) { cuadernos[r.clave.drop(2)] = Cuaderno.de(r.valor.optString("x")); sinGuardar = true }
        guardar()
    }

    // ------------------------------------------------------------ mirar

    class DeAnime(val titulo: String, val url: String, val imagen: String, val ms: Long, val episodios: Int)

    class Resumen(
        val ms: Long,
        val episodios: Int,
        /** Del que más se vio al que menos. */
        val animes: List<DeAnime>,
        /** Días en los que se vio algo. */
        val dias: Int,
        val racha: Int,
        /** aaaammdd y cuánto. null si no hay nada. */
        val mejorDia: Pair<Int, Long>?,
        /** Tiempo de cada día (aaaammdd). */
        val porDia: Map<Int, Long>
    ) {
        val vacio get() = ms < UN_MINUTO && episodios == 0
        /** De lunes a domingo. */
        val porDiaDeSemana: List<Long> get() = LongArray(7).also { for ((d, t) in porDia) it[Dias.deSemana(d)] += t }.toList()
        /** De enero a diciembre. */
        val porMes: List<Long> get() = LongArray(12).also { for ((d, t) in porDia) it[d / 100 % 100 - 1] += t }.toList()
    }

    /** Lo visto entre dos días (aaaammdd), contando los dos. */
    @Synchronized fun resumen(desde: Int = 0, hasta: Int = 99999999): Resumen {
        class Suma(var ms: Long = 0, val episodios: MutableSet<Int> = mutableSetOf(), var datos: Anime? = null, var mayor: Long = -1)
        val animes = LinkedHashMap<String, Suma>()
        val porDia = TreeMap<Int, Long>()
        for ((k, c) in cuadernos) {
            val mes = k.substringAfterLast(':').substringBefore('.').split('-').mapNotNull { it.toIntOrNull() }
            if (mes.size != 2 || mes[1] !in 1..12) continue
            for ((kf, f) in c.filas) {
                val dia = mes[0] * 10000 + mes[1] * 100 + kf.substringBefore('|').toInt()
                if (dia !in desde..hasta) continue
                val clave = kf.substringAfter('|')
                val a = c.animes[clave]
                // El mismo anime en dos webs cuenta como uno
                val s = animes.getOrPut(a?.titulo?.let { normal(it) }?.ifBlank { null } ?: clave) { Suma() }
                s.ms += f.ms
                s.episodios += f.episodios
                if (a != null && (s.datos == null || f.ms > s.mayor || s.datos!!.imagen.isBlank()) && !(s.datos != null && a.imagen.isBlank())) { s.datos = a; s.mayor = f.ms }
                porDia[dia] = (porDia[dia] ?: 0) + f.ms
            }
        }
        val lista = animes.map { (k, s) -> DeAnime(s.datos?.titulo?.ifBlank { null } ?: k.substringAfter(':'), s.datos?.url.orEmpty(), s.datos?.imagen.orEmpty(), s.ms, s.episodios.size) }
            .filter { it.ms >= UN_MINUTO || it.episodios > 0 }.sortedByDescending { it.ms }
        val activos = porDia.filterValues { it >= UN_MINUTO }.keys.toList()
        var racha = 0; var seguidos = 0; var previo = Int.MIN_VALUE
        for (d in activos) {
            val n = Dias.numero(d)
            seguidos = if (n == previo + 1) seguidos + 1 else 1
            previo = n
            racha = maxOf(racha, seguidos)
        }
        return Resumen(porDia.values.sum(), animes.values.sumOf { it.episodios.size }, lista, activos.size, racha,
            porDia.maxByOrNull { it.value }?.takeIf { it.value >= UN_MINUTO }?.let { it.key to it.value }, porDia)
    }

    /** Días seguidos viendo algo hasta hoy (si hoy todavía no se vio nada, hasta ayer). */
    fun rachaActual(): Int {
        val dias = resumen().porDia.filterValues { it >= UN_MINUTO }.keys.map { Dias.numero(it) }.toSet()
        var d = Dias.numero(Dias.de(reloj()))
        if (d !in dias) d--
        var n = 0
        while (d in dias) { n++; d-- }
        return n
    }

    fun hoy() = Dias.de(reloj())
    /** El primer día con algo anotado, o null. */
    fun desde(): Int? = resumen().porDia.filterValues { it > 0 }.keys.firstOrNull()

    companion object {
        const val UN_MINUTO = 60_000L

        private fun normal(t: String) = Normalizer.normalize(t.lowercase(), Normalizer.Form.NFD).filter { it.isLetterOrDigit() }

        /** "12 h 30 min", "45 min" */
        fun tiempo(ms: Long): String {
            val m = ms / 60_000
            return when {
                m < 60 -> "$m min"
                m % 60 == 0L || m >= 6000 -> "${m / 60} h"
                else -> "${m / 60} h ${m % 60} min"
            }
        }

        internal fun segundosDe(texto: String): Long = texto.split('\n').filter { !it.startsWith("=") }.sumOf { it.split('|').getOrNull(2)?.toLongOrNull() ?: 0L }
    }
}

/** Días como números: 20261227. */
object Dias {
    private val MESES_ES = listOf("enero", "febrero", "marzo", "abril", "mayo", "junio", "julio", "agosto", "septiembre", "octubre", "noviembre", "diciembre")
    private val MESES_EN = listOf("January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December")
    val MESES get() = if (Idioma.ingles) MESES_EN else MESES_ES
    private val SEMANA_ES = listOf("lunes", "martes", "miércoles", "jueves", "viernes", "sábado", "domingo")
    private val SEMANA_EN = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")
    val SEMANA get() = if (Idioma.ingles) SEMANA_EN else SEMANA_ES

    fun de(ms: Long): Int = Calendar.getInstance().run { timeInMillis = ms; get(Calendar.YEAR) * 10000 + (get(Calendar.MONTH) + 1) * 100 + get(Calendar.DAY_OF_MONTH) }

    /** Cuántos días pasaron desde el 1/1/1970. */
    fun numero(dia: Int): Int {
        val m = dia / 100 % 100
        val a = dia / 10000 - (if (m <= 2) 1 else 0)
        val era = a / 400
        val deEra = a - era * 400
        val deAnio = (153 * (m + (if (m > 2) -3 else 9)) + 2) / 5 + dia % 100 - 1
        return era * 146097 + deEra * 365 + deEra / 4 - deEra / 100 + deAnio - 719468
    }

    /** 0 = lunes. */
    fun deSemana(dia: Int): Int = Math.floorMod(numero(dia) + 3, 7)
    fun texto(dia: Int) = MESES[dia / 100 % 100 - 1].let { mes -> if (Idioma.ingles) "$mes ${dia % 100}" else "${dia % 100} de $mes" }
    fun conAnio(dia: Int) = texto(dia) + (if (Idioma.ingles) ", " else " de ") + dia / 10000
    fun delMes(anio: Int, mes: Int): Int = when (mes) { 2 -> if (anio % 4 == 0 && (anio % 100 != 0 || anio % 400 == 0)) 29 else 28; 4, 6, 9, 11 -> 30; else -> 31 }
}
