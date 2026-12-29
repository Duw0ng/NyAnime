package com.duwongsoftware.NyAnime.Utiles

import com.duwongsoftware.nyanime.idioma.tr
import android.content.Context
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Recomendaciones "basadas en contenido", como las de los sitios grandes, pero todo en el celular.
 *
 * 1) Perfil de gustos: de cada anime que abriste, viste o marcaste como favorito se toman sus
 *    géneros, su estudio, su tipo y de qué trata (sinopsis). Lo reciente pesa más
 *    (lo de hace un mes cuenta la mitad).
 * 2) Cada anime del índice recibe un puntaje:
 *      45 % géneros parecidos a los tuyos (los géneros raros pesan más que "Comedia")
 *      25 % sinopsis parecida a lo que viste (TF-IDF: palabras importantes en común)
 *      10 % popularidad · 8 % mismo estudio · 7 % mismo tipo · 5 % qué tan nuevo es
 * 3) Se sacan los que ya viste o marcaste "No me interesa", y se limita a 2 por saga
 *    para que la lista sea variada.
 */
object Recomendador {

    data class Recomendacion(val anime: IndiceAnimes.Anime, val motivo: String)

    data class Resultado(
        val paraVos: List<Recomendacion>,
        val porqueViste: Pair<String, List<Recomendacion>>?,   // (título visto, parecidos)
        val loMejorDe: Pair<String, List<Recomendacion>>?,     // (género favorito, populares de ese género)
        val populares: List<Recomendacion>,
        val generosFavoritos: List<String>,                    // slugs, para los accesos rápidos
        val personalizado: Boolean
    )

    private const val VIDA_MEDIA_DIAS = 30.0
    private const val CANTIDAD = 20

    // ---- TF-IDF de las sinopsis (se arma una vez por índice) ----
    private var vectoresDe: List<IndiceAnimes.Anime>? = null
    private var vectores: HashMap<Int, Map<String, Float>> = HashMap()

    fun calcular(context: Context, animes: List<IndiceAnimes.Anime>): Resultado {
        if (animes.isEmpty()) return Resultado(emptyList(), null, null, emptyList(), emptyList(), false)
        prepararVectores(animes)

        val porSlug = animes.associateBy { it.slug }
        val ahora = System.currentTimeMillis()
        val interacciones = PerfilUsuario.interacciones(context)
        val ocultos = interacciones.filter { it.oculto }.map { it.slug }.toSet()
        val vistos = interacciones.filter { it.peso > 0f || it.oculto }.map { it.slug }.toSet()
        val ranking = IndiceGeneros.rankingPopularidad()

        // ---- Señales con su peso actual (decae con el tiempo) ----
        data class Senal(val inter: PerfilUsuario.Interaccion, val anime: IndiceAnimes.Anime?, val w: Double, val generos: Set<String>)
        val senales = interacciones.filter { !it.oculto && it.peso > 0f }.map { i ->
            val anime = porSlug[i.slug]
            val dias = (ahora - i.ultimaVez).coerceAtLeast(0) / 86_400_000.0
            val w = i.peso * 0.5.pow(dias / VIDA_MEDIA_DIAS)
            val generos = i.generos.ifEmpty { anime?.let { IndiceGeneros.generosDe(it.id) } ?: emptySet() }
            Senal(i, anime, w, generos)
        }.filter { it.w > 0.01 }

        val populares = animes.asSequence()
            .filter { ranking.containsKey(it.id) && it.slug !in ocultos && !esAdulto(it) }
            .sortedBy { ranking[it.id] }
            .take(CANTIDAD)
            .map { Recomendacion(it, tr("Popular")) }
            .toList()
            .ifEmpty {
                // Sin datos de popularidad todavía: los que están en emisión
                animes.filter { it.estado.contains("emision", true) }.take(CANTIDAD).map { Recomendacion(it, tr("En emisión")) }
            }

        if (senales.isEmpty()) {
            return Resultado(populares, null, null, populares, emptyList(), personalizado = false)
        }

        // ---- IDF de géneros: los raros dicen más de tus gustos que los comunes ----
        val n = animes.size.toDouble()
        fun idf(g: String): Double = ln(1.0 + n / (1.0 + IndiceGeneros.idsDe(g).size))

        // ---- Perfil ----
        val perfilGen = HashMap<String, Double>()
        val perfilEstudio = HashMap<String, Double>()
        val perfilTipo = HashMap<String, Double>()
        for (s in senales) {
            if (s.generos.isNotEmpty()) {
                val f = s.w / sqrt(s.generos.size.toDouble())
                s.generos.forEach { g -> perfilGen[g] = (perfilGen[g] ?: 0.0) + f * idf(g) }
            }
            s.anime?.let { a ->
                estudios(a).forEach { e -> perfilEstudio[e] = (perfilEstudio[e] ?: 0.0) + s.w }
                if (a.tipo.isNotBlank()) perfilTipo[a.tipo] = (perfilTipo[a.tipo] ?: 0.0) + s.w
            }
        }
        val normaGen = sqrt(perfilGen.values.sumOf { it * it }).takeIf { it > 0 } ?: 1.0
        val maxEstudio = perfilEstudio.values.maxOrNull() ?: 1.0
        val maxTipo = perfilTipo.values.maxOrNull() ?: 1.0
        val aceptaAdulto = perfilGen.containsKey("hentai")

        // Semillas para comparar sinopsis: los 8 que más pesan
        val semillas = senales.filter { s -> s.anime?.let { vectores.containsKey(it.id) } == true }
            .sortedByDescending { it.w }.take(8)
        val sumaSemillas = semillas.sumOf { it.w }.takeIf { it > 0 } ?: 1.0

        val idMin = animes.minOf { it.id }.toDouble()
        val idMax = animes.maxOf { it.id }.toDouble().let { if (it == idMin) idMin + 1 else it }

        fun cosGeneros(gen: Set<String>, perfil: Map<String, Double>, norma: Double): Double {
            if (gen.isEmpty()) return 0.0
            var punto = 0.0; var nc = 0.0
            for (g in gen) { val v = idf(g); nc += v * v; punto += (perfil[g] ?: 0.0) * v }
            return if (nc == 0.0) 0.0 else punto / (norma * sqrt(nc))
        }

        // ---- Puntaje de cada candidato ----
        data class Puntuado(val anime: IndiceAnimes.Anime, val puntaje: Double, val sinopsis: Double, val mejorSemilla: String)
        val puntuados = animes.asSequence()
            .filter { it.slug !in vistos && (aceptaAdulto || !esAdulto(it)) }
            .map { c ->
                val gen = IndiceGeneros.generosDe(c.id)
                val g = cosGeneros(gen, perfilGen, normaGen)
                var s = 0.0; var mejor = 0.0; var mejorTitulo = ""
                val vc = vectores[c.id]
                if (vc != null) for (sem in semillas) {
                    val animeSemilla = sem.anime ?: continue
                    val vs = vectores[animeSemilla.id] ?: continue
                    val cos = coseno(vs, vc)
                    s += cos * sem.w / sumaSemillas
                    if (cos > mejor) { mejor = cos; mejorTitulo = sem.inter.titulo.ifBlank { animeSemilla.titulo } }
                }
                val e = estudios(c).maxOfOrNull { (perfilEstudio[it] ?: 0.0) / maxEstudio } ?: 0.0
                val t = (perfilTipo[c.tipo] ?: 0.0) / maxTipo
                val p = ranking[c.id]?.let { 1.0 - it / 300.0 } ?: 0.0
                val r = (c.id - idMin) / (idMax - idMin)
                val total = 0.45 * g + 0.25 * (s * 2.5).coerceAtMost(1.0) + 0.10 * p + 0.08 * e + 0.07 * t + 0.05 * r
                Puntuado(c, total, mejor, mejorTitulo)
            }
            .sortedByDescending { it.puntaje }
            .take(200)
            .toList()

        val topGeneros = perfilGen.entries.sortedByDescending { it.value }.map { it.key }
        fun motivo(p: Puntuado): String {
            val comunes = topGeneros.filter { it in IndiceGeneros.generosDe(p.anime.id) }.take(2)
            return when {
                p.sinopsis > 0.2 && p.mejorSemilla.isNotBlank() -> tr("Parecido a {0}", p.mejorSemilla)
                comunes.isNotEmpty() -> tr("Porque te gusta ") + comunes.joinToString(" y ") { Catalogo.nombreGenero(it) }
                p.mejorSemilla.isNotBlank() && p.sinopsis > 0.08 -> tr("Parecido a {0}", p.mejorSemilla)
                else -> tr("Te puede gustar")
            }
        }
        val paraVos = variado(puntuados.map { it.anime }).map { a -> Recomendacion(a, motivo(puntuados.first { it.anime === a })) }

        // ---- "Porque viste X": el último anime que viste de verdad ----
        val base = senales.filter { it.anime != null && it.inter.peso >= PerfilUsuario.PESO_EPISODIO }
            .maxByOrNull { it.inter.ultimaVez }
            ?: senales.filter { it.anime != null }.maxByOrNull { it.w }
        val porqueViste = base?.let { b ->
            val a = b.anime!!
            val vb = vectores[a.id]
            val genB = b.generos
            val perfilB = genB.associateWith { idf(it) }
            val normaB = sqrt(perfilB.values.sumOf { it * it }).takeIf { it > 0 } ?: 1.0
            val estB = estudios(a).toSet()
            val lista = animes.asSequence()
                .filter { it.slug !in vistos && it.id != a.id && (aceptaAdulto || !esAdulto(it)) }
                .map { c ->
                    val s = if (vb != null) vectores[c.id]?.let { coseno(vb, it) } ?: 0.0 else 0.0
                    val g = cosGeneros(IndiceGeneros.generosDe(c.id), perfilB, normaB)
                    val e = if (estudios(c).any { it in estB }) 1.0 else 0.0
                    c to (0.55 * (s * 2.5).coerceAtMost(1.0) + 0.35 * g + 0.10 * e)
                }
                .filter { it.second > 0.12 }
                .sortedByDescending { it.second }
                .take(60).map { it.first }.toList()
            val titulo = b.inter.titulo.ifBlank { a.titulo }
            (titulo to variado(lista, porSaga = 3, cantidad = 15).map { Recomendacion(it, tr("Parecido a {0}", titulo)) })
                .takeIf { it.second.size >= 4 }
        }

        // ---- "Lo mejor de <tu género favorito>" ----
        val generoTop = topGeneros.firstOrNull { IndiceGeneros.idsDe(it).isNotEmpty() && it != "hentai" }
        val loMejorDe = generoTop?.let { g ->
            val ids = IndiceGeneros.idsDe(g)
            val lista = animes.filter { it.id in ids && it.slug !in vistos && (aceptaAdulto || !esAdulto(it)) }
                .sortedWith(compareBy({ ranking[it.id] ?: Int.MAX_VALUE }, { -it.id }))
            (Catalogo.nombreGenero(g) to variado(lista, cantidad = 15).map { Recomendacion(it, Catalogo.nombreGenero(g)) })
                .takeIf { it.second.size >= 4 }
        }

        return Resultado(
            paraVos = paraVos.ifEmpty { populares },
            porqueViste = porqueViste,
            loMejorDe = loMejorDe,
            populares = populares.filter { it.anime.slug !in vistos }.ifEmpty { populares },
            generosFavoritos = topGeneros.filter { it != "hentai" }.take(6),
            personalizado = paraVos.isNotEmpty()
        )
    }

    // ----------------------------------------------------------------------

    /** Como mucho [porSaga] de la misma saga (ej. 2 de "Boku no Hero"), para que haya variedad. */
    private fun variado(lista: List<IndiceAnimes.Anime>, porSaga: Int = 2, cantidad: Int = CANTIDAD): List<IndiceAnimes.Anime> {
        val conteo = HashMap<String, Int>()
        val salida = ArrayList<IndiceAnimes.Anime>()
        for (a in lista) {
            val saga = saga(a)
            val c = conteo[saga] ?: 0
            if (c >= porSaga) continue
            conteo[saga] = c + 1
            salida += a
            if (salida.size >= cantidad) break
        }
        return salida
    }

    private fun saga(a: IndiceAnimes.Anime): String {
        val palabras = a.clave.split(" ").filter { it.isNotBlank() }
        return if ((palabras.firstOrNull()?.length ?: 0) >= 5) palabras.first() else palabras.take(2).joinToString(" ")
    }

    private fun estudios(a: IndiceAnimes.Anime): List<String> =
        a.estudio.split(",").map { it.trim().lowercase() }.filter { it.isNotBlank() && it != "desconocido" }

    private fun esAdulto(a: IndiceAnimes.Anime) = a.id in IndiceGeneros.idsDe("hentai")

    @Synchronized
    private fun prepararVectores(animes: List<IndiceAnimes.Anime>) {
        if (vectoresDe === animes) return
        val tokens = HashMap<Int, Map<String, Int>>(animes.size * 2)
        val df = HashMap<String, Int>()
        for (a in animes) {
            if (a.sinopsis.isBlank()) continue
            val tf = HashMap<String, Int>()
            IndiceAnimes.normalizar(a.sinopsis).split(" ").forEach { t ->
                if (t.length >= 4 && t !in VACIAS && t.any { !it.isDigit() }) tf[t] = (tf[t] ?: 0) + 1
            }
            if (tf.isEmpty()) continue
            tokens[a.id] = tf
            tf.keys.forEach { df[it] = (df[it] ?: 0) + 1 }
        }
        val n = tokens.size.toDouble()
        val nuevos = HashMap<Int, Map<String, Float>>(tokens.size * 2)
        for ((id, tf) in tokens) {
            val v = HashMap<String, Float>()
            for ((t, f) in tf) {
                val d = df[t] ?: continue
                if (d < 2 || d > n * 0.3) continue   // palabras únicas o demasiado comunes no sirven
                v[t] = ((1 + ln(f.toDouble())) * ln(n / d)).toFloat()
            }
            val norma = sqrt(v.values.sumOf { (it * it).toDouble() }).toFloat()
            if (norma > 0f) { v.replaceAll { _, x -> x / norma }; nuevos[id] = v }
        }
        vectores = nuevos
        vectoresDe = animes
    }

    private fun coseno(a: Map<String, Float>, b: Map<String, Float>): Double {
        val (chico, grande) = if (a.size <= b.size) a to b else b to a
        var s = 0.0
        for ((t, x) in chico) { val y = grande[t] ?: continue; s += x * y }
        return max(0.0, s)
    }

    /** Palabras sin significado propio (ya normalizadas, sin tildes). */
    private val VACIAS = setOf(
        "para", "pero", "como", "esta", "este", "esto", "estos", "estas", "esos", "esas", "eso", "ese", "esa",
        "porque", "cuando", "donde", "desde", "hasta", "entre", "sobre", "tras", "durante", "mediante",
        "todo", "todos", "toda", "todas", "otro", "otros", "otra", "otras", "mismo", "misma", "mismos",
        "muy", "mucho", "mucha", "muchos", "muchas", "poco", "poca", "pocos", "pocas", "algo", "alguien",
        "nada", "nadie", "cada", "siempre", "nunca", "tambien", "solo", "sola", "solos", "tanto", "tanta",
        "ellos", "ellas", "nosotros", "ustedes", "suyo", "suya", "suyos", "suyas", "sino", "aunque", "mientras",
        "luego", "despues", "antes", "ahora", "entonces", "aqui", "alli", "asi", "bien", "menos", "mas",
        "puede", "pueden", "poder", "tiene", "tienen", "tener", "hace", "hacen", "hacer", "sera", "seran",
        "estar", "estan", "estaba", "estaban", "habia", "haber", "hay", "sido", "siendo", "fueron", "fuera",
        "parece", "comienza", "empieza", "nueva", "nuevo", "nuevas", "nuevos", "vida", "historia", "serie",
        "anime", "temporada", "capitulo", "episodio", "episodios", "pelicula", "manga", "adaptacion",
        "personaje", "personajes", "joven", "jovenes", "dias", "anos", "tiempo", "mundo", "parte", "lugar",
        "forma", "manera", "veces", "embargo", "debe", "deben", "quien", "quienes", "cual", "cuales",
        "with", "that", "this", "from", "they", "have", "their", "when", "will", "into", "about", "after",
        "sinopsis", "sigue", "trata", "cuenta", "segunda", "tercera", "primera", "primer"
    )
}
