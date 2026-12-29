package com.duwongsoftware.nyanime.escritorio.nucleo

import com.duwongsoftware.nyanime.idioma.tr
import com.duwongsoftware.nyanime.sugerir.Titulos
import java.text.Normalizer
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * El mismo cálculo que Recomendador.kt de Android, sobre el catálogo de JKAnime:
 * 45 % géneros (los raros pesan más), 25 % sinopsis parecida (TF-IDF), 10 % popularidad, 8 % estudio, 7 % tipo, 5 % qué tan nuevo es.
 * Si se cambian los pesos, cambiarlos en los dos lados.
 */
object RecomendadorPreciso {
    /** Algo que se vio. [anime] es null si JKAnime no lo tiene: igual cuentan sus géneros. */
    class Senal(val titulo: String, val anime: AnimeJk?, val peso: Double, val generos: Set<String>, val fecha: Long)
    class Candidato(val anime: AnimeJk, val motivo: String)
    /** Listas largas y ordenadas: después se quedan los que estén en la web elegida. */
    class Salida(val paraVos: List<Candidato>, val porqueViste: Pair<String, List<Candidato>>?, val loMejorDe: Pair<String, List<Candidato>>?)

    private var vectoresDe: CatalogoJk.Catalogo? = null
    private var vectores: Map<Int, Map<String, Float>> = emptyMap()

    /** [vistos]: ids que no hay que recomendar. */
    @Synchronized
    fun calcular(cat: CatalogoJk.Catalogo, senales: List<Senal>, vistos: Set<Int>): Salida {
        prepararVectores(cat)
        val n = cat.animes.size.toDouble()
        val idfs = HashMap<String, Double>()
        fun idf(g: String) = idfs.getOrPut(g) { ln(1.0 + n / (1.0 + (cat.porGenero[g]?.size ?: 0))) }
        fun generos(a: AnimeJk) = cat.generosDe[a.id].orEmpty()

        val perfilGen = HashMap<String, Double>()
        val perfilEstudio = HashMap<String, Double>()
        val perfilTipo = HashMap<String, Double>()
        for (s in senales) {
            val f = s.peso / sqrt(s.generos.size.coerceAtLeast(1).toDouble())
            s.generos.forEach { perfilGen[it] = (perfilGen[it] ?: 0.0) + f * idf(it) }
            s.anime?.let { a ->
                estudios(a).forEach { perfilEstudio[it] = (perfilEstudio[it] ?: 0.0) + s.peso }
                if (a.tipo.isNotBlank()) perfilTipo[a.tipo] = (perfilTipo[a.tipo] ?: 0.0) + s.peso
            }
        }
        fun norma(p: Map<String, Double>) = sqrt(p.values.sumOf { it * it }).takeIf { it > 0 } ?: 1.0
        val normaGen = norma(perfilGen)
        val maxEstudio = perfilEstudio.values.maxOrNull() ?: 1.0
        val maxTipo = perfilTipo.values.maxOrNull() ?: 1.0
        val aceptaAdulto = "hentai" in perfilGen
        val adultos = cat.porGenero["hentai"].orEmpty()
        val posibles = cat.animes.filter { it.id !in vistos && (aceptaAdulto || it.id !in adultos) }

        fun cosGeneros(gen: Set<String>, perfil: Map<String, Double>, norma: Double): Double {
            var punto = 0.0; var nc = 0.0
            for (g in gen) { val v = idf(g); nc += v * v; punto += (perfil[g] ?: 0.0) * v }
            return if (nc == 0.0) 0.0 else punto / (norma * sqrt(nc))
        }

        // Para comparar sinopsis: los 8 que más pesan
        val semillas = senales.filter { it.anime != null && it.anime.id in vectores }.sortedByDescending { it.peso }.take(8)
        val sumaSemillas = semillas.sumOf { it.peso }.takeIf { it > 0 } ?: 1.0
        val idMin = cat.animes.minOf { it.id }
        val rango = (cat.animes.maxOf { it.id } - idMin).coerceAtLeast(1).toDouble()
        val top = perfilGen.entries.sortedByDescending { it.value }.map { it.key }
        fun nombre(g: String) = cat.nombres[g] ?: g

        class Puntuado(val a: AnimeJk, val puntaje: Double, val sinopsis: Double, val semilla: String)
        val puntuados = posibles.map { c ->
            var s = 0.0; var mejor = 0.0; var semilla = ""
            vectores[c.id]?.let { vc ->
                for (sem in semillas) {
                    val cos = coseno(vectores.getValue(sem.anime!!.id), vc)
                    s += cos * sem.peso / sumaSemillas
                    if (cos > mejor) { mejor = cos; semilla = sem.titulo }
                }
            }
            val g = cosGeneros(generos(c), perfilGen, normaGen)
            val e = estudios(c).maxOfOrNull { (perfilEstudio[it] ?: 0.0) / maxEstudio } ?: 0.0
            val t = (perfilTipo[c.tipo] ?: 0.0) / maxTipo
            val p = cat.ranking[c.id]?.let { (1.0 - it / 300.0).coerceAtLeast(0.0) } ?: 0.0
            val r = (c.id - idMin) / rango
            Puntuado(c, 0.45 * g + 0.25 * (s * 2.5).coerceAtMost(1.0) + 0.10 * p + 0.08 * e + 0.07 * t + 0.05 * r, mejor, semilla)
        }.sortedByDescending { it.puntaje }.take(400)
        val paraVos = puntuados.map { p ->
            val comunes = top.filter { it in generos(p.a) }.take(2)
            Candidato(p.a, when {
                p.sinopsis > 0.2 -> tr("Parecido a {0}", p.semilla)
                comunes.isNotEmpty() -> tr("Porque te gusta ") + comunes.joinToString(" y ") { nombre(it) }
                p.sinopsis > 0.08 -> tr("Parecido a {0}", p.semilla)
                else -> tr("Te puede gustar")
            })
        }

        val porque = senales.filter { it.anime != null && it.fecha > 0 }.maxByOrNull { it.fecha }?.let { b ->
            val a = b.anime!!
            val vb = vectores[a.id]
            val perfilB = b.generos.associateWith { idf(it) }
            val normaB = norma(perfilB)
            val estB = estudios(a).toSet()
            b.titulo to posibles.filter { it.id != a.id }.map { c ->
                val s = if (vb != null) vectores[c.id]?.let { coseno(vb, it) } ?: 0.0 else 0.0
                c to 0.55 * (s * 2.5).coerceAtMost(1.0) + 0.35 * cosGeneros(generos(c), perfilB, normaB) + (if (estudios(c).any { it in estB }) 0.10 else 0.0)
            }.filter { it.second > 0.12 }.sortedByDescending { it.second }.take(120).map { (c, _) -> Candidato(c, generos(c).filter { it in b.generos }.sortedByDescending { idf(it) }.take(2).joinToString(" y ") { nombre(it) }) }
        }

        val mejor = top.firstOrNull { it != "hentai" && !cat.porGenero[it].isNullOrEmpty() }?.let { g ->
            val ids = cat.porGenero.getValue(g)
            nombre(g) to posibles.filter { it.id in ids }.sortedWith(compareBy({ cat.ranking[it.id] ?: Int.MAX_VALUE }, { -it.id })).take(120).map { Candidato(it, "") }
        }
        return Salida(paraVos, porque, mejor)
    }

    fun saga(a: AnimeJk): String {
        val p = Titulos.palabras(a.titulo)
        return if ((p.firstOrNull()?.length ?: 0) >= 5) p.first() else p.take(2).joinToString(" ")
    }

    private fun estudios(a: AnimeJk) = a.estudio.split(",").map { it.trim().lowercase() }.filter { it.isNotBlank() && it != "desconocido" }

    private fun prepararVectores(cat: CatalogoJk.Catalogo) {
        if (vectoresDe === cat) return
        val tokens = HashMap<Int, Map<String, Int>>()
        val df = HashMap<String, Int>()
        for (a in cat.animes) {
            val tf = HashMap<String, Int>()
            normalizar(a.sinopsis).split(" ").forEach { t -> if (t.length >= 4 && t !in VACIAS && t.any { !it.isDigit() }) tf[t] = (tf[t] ?: 0) + 1 }
            if (tf.isEmpty()) continue
            tokens[a.id] = tf
            tf.keys.forEach { df[it] = (df[it] ?: 0) + 1 }
        }
        val n = tokens.size.toDouble()
        val nuevos = HashMap<Int, Map<String, Float>>()
        for ((id, tf) in tokens) {
            val v = HashMap<String, Float>()
            for ((t, f) in tf) {
                val d = df.getValue(t)
                if (d < 2 || d > n * 0.3) continue // únicas o demasiado comunes: no sirven
                v[t] = ((1 + ln(f.toDouble())) * ln(n / d)).toFloat()
            }
            val norma = sqrt(v.values.sumOf { (it * it).toDouble() }).toFloat()
            if (norma > 0f) nuevos[id] = v.mapValues { it.value / norma }
        }
        vectores = nuevos
        vectoresDe = cat
    }

    private fun coseno(a: Map<String, Float>, b: Map<String, Float>): Double {
        val (chico, grande) = if (a.size <= b.size) a to b else b to a
        var s = 0.0
        for ((t, x) in chico) s += x * (grande[t] ?: continue)
        return s
    }

    private fun normalizar(t: String) = Normalizer.normalize(t, Normalizer.Form.NFD).replace(Regex("\\p{M}"), "").lowercase().replace(Regex("[^a-z0-9]+"), " ").trim()

    /** Palabras sin significado propio (ya sin tildes). */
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
