package com.duwongsoftware.nyanime.vigia

import com.duwongsoftware.nyanime.api.Diagnostico
import com.duwongsoftware.nyanime.api.DiagnosticoWeb
import com.duwongsoftware.nyanime.api.EstadoWeb
import com.duwongsoftware.nyanime.api.FabricaFuentes
import com.duwongsoftware.nyanime.api.Fuente
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import kotlin.system.exitProcess

/*
 * Prueba cada extensión contra su web, igual que hace la app, y guarda el resultado en un .json.
 * Lo corre GitHub todos los días (.github/workflows/vigia-webs.yml); avisar.py abre o cierra los avisos.
 *
 * Uso: Vigia <carpeta del repo> <resultado.json>
 */

/** No están publicadas: una es el ejemplo y la otra está en armado. */
private val SIN_PUBLICAR = setOf("extension-plantilla", "extension-tioanime")

class Extension(val nombre: String, val version: String, val codigo: String, val fuentes: List<Fuente>)

/** [partes]: lo que no anda aunque el anime se pueda ver (el inicio, el directorio...). */
class Resultado(val diagnostico: DiagnosticoWeb, val partes: List<String>) {
    val bien get() = diagnostico.estado == EstadoWeb.ANDA && partes.isEmpty()
}

fun leerExtension(carpeta: File): Extension {
    val manifiesto = carpeta.resolve("src/main/AndroidManifest.xml").readText()
    val gradle = carpeta.resolve("build.gradle").readText()
    fun gradle(r: String) = Regex(r).find(gradle)?.groupValues?.get(1) ?: error("${carpeta.name}: no encontré $r en build.gradle")
    val paquete = gradle("""paquete\s*:\s*['"]([^'"]+)['"]""")
    val clases = Regex("""android:name="nyanime\.extension\.clase"\s+android:value="([^"]+)"""").find(manifiesto)?.groupValues?.get(1)
        ?: error("${carpeta.name}: falta nyanime.extension.clase en el manifiesto")
    val nombre = Regex("""android:label="([^"]+)"""").find(manifiesto)?.groupValues?.get(1)?.removePrefix("NyAnime:")?.trim() ?: carpeta.name
    val fuentes = clases.split(';').map { it.trim() }.filter { it.isNotEmpty() }.flatMap { c ->
        val clase = Class.forName(if (c.startsWith(".")) paquete + c else c)
        val objeto = runCatching { clase.getField("INSTANCE").get(null) }.getOrNull() ?: clase.getDeclaredConstructor().newInstance()
        when (objeto) {
            is Fuente -> listOf(objeto)
            is FabricaFuentes -> objeto.crear()
            else -> error("${clase.name} no es una fuente")
        }
    }
    val codigo = carpeta.resolve("src/main/java").walk().filter { it.extension == "kt" }.joinToString("\n") { it.readText() }
    return Extension(nombre, "1." + gradle("""version\s*:\s*(\d+)"""), codigo, fuentes)
}

/** Las secciones que la extensión implementa y no trajeron nada. */
fun partesRotas(f: Fuente, codigo: String): List<String> {
    val partes = listOf<Triple<String, String, () -> Collection<*>>>(
        Triple("recientes", "Recién agregados del inicio") { f.recientes() },
        Triple("destacados", "Destacados del inicio") { f.destacados() },
        Triple("populares", "Populares") { f.populares() },
        Triple("horario", "Horario") { f.horario() },
        Triple("directorio", "Directorio de Explorar") { f.directorio().animes }
    )
    return partes.filter { (funcion, _, _) -> Regex("""override\s+fun\s+$funcion\s*\(""").containsMatchIn(codigo) }
        .mapNotNull { (_, titulo, pedir) ->
            try {
                if (pedir().isEmpty()) "$titulo: vacío" else null
            } catch (e: Throwable) {
                "$titulo: ${e.javaClass.simpleName}: ${e.message?.lineSequence()?.firstOrNull()?.take(120)}"
            }
        }
}

fun probar(f: Fuente, codigo: String, diagnosticar: (Fuente) -> DiagnosticoWeb = { Diagnostico.probar(it) }): Resultado {
    val d = diagnosticar(f)
    return Resultado(d, if (d.estado == EstadoWeb.ANDA) partesRotas(f, codigo) else emptyList())
}

/** Prueba dos veces antes de dar algo por roto: solo cuenta lo que falló en las dos. */
fun probarConRevancha(espera: Long, prueba: () -> Resultado): Resultado {
    val primera = prueba()
    if (primera.bien) return primera
    Thread.sleep(espera)
    val segunda = prueba()
    val fallaronAntes = primera.partes.map { it.substringBefore(':') }.toSet()
    return Resultado(segunda.diagnostico,
        // Si la primera vez ni siquiera se llegó a mirar las partes, vale lo de la segunda
        if (primera.diagnostico.estado == EstadoWeb.ANDA) segunda.partes.filter { it.substringBefore(':') in fallaronAntes } else segunda.partes)
}

fun main(args: Array<String>) {
    val repo = File(args[0])
    val carpetas = repo.listFiles { c -> c.isDirectory && c.name.startsWith("extension-") && c.name !in SIN_PUBLICAR }.orEmpty().sortedBy { it.name }
    check(carpetas.isNotEmpty()) { "No hay extensiones en $repo" }
    val hilos = Executors.newFixedThreadPool(carpetas.size) { r -> Thread(r).apply { isDaemon = true } }
    val resultados = carpetas.map { leerExtension(it) }.flatMap { e -> e.fuentes.map { e to it } }.map { (e, f) ->
        hilos.submit(Callable {
            val r = probarConRevancha(60_000) { probar(f, e.codigo) }
            println("${f.nombre}: ${r.diagnostico.estado} (${r.diagnostico.detalle}) ${r.partes}")
            JSONObject().put("id", f.id).put("nombre", f.nombre).put("dominio", f.dominio).put("version", e.version)
                .put("estado", r.diagnostico.estado.name).put("detalle", r.diagnostico.detalle).put("partes", JSONArray(r.partes))
        })
    }.map { it.get() }
    File(args[1]).writeText(JSONArray(resultados).toString(2))
    exitProcess(0)
}
