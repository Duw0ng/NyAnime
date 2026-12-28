package com.duwongsoftware.nyanime.escritorio.nucleo

import com.duwongsoftware.nyanime.informe.Informe
import java.io.File
import java.net.URLEncoder
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** Junta lo que hace falta para entender un problema: versión, equipo, webs y lo último del registro. */
object ReporteProblema {
    private const val MAXIMO_REGISTRO = 150_000
    private val version get() = "NyAnime para Windows ${Actualizaciones.versionActual ?: "(desarrollo)"}"

    /** Palabras de esta PC que no tienen que salir en el informe. */
    private fun privados() = listOfNotNull(
        System.getProperty("user.name"), System.getenv("COMPUTERNAME"), System.getenv("USERDOMAIN"),
        AniList.usuario, MyAnimeList.usuario
    )

    private fun equipo() = buildString {
        append("${System.getProperty("os.name")} (${System.getProperty("os.version")}, ${System.getProperty("os.arch")})\n")
        append("Java ${System.getProperty("java.version")}, ${Runtime.getRuntime().availableProcessors()} núcleos, memoria de la app ${Runtime.getRuntime().maxMemory() / 1_048_576} MB\n")
        append("Motor de video: ${if (VideoVlc.disponible) "sí" else "NO ENCONTRADO"}\n")
        append("Placa de video: ${if (Ajustes.booleano(AceleradorVideo.CLAVE, true)) "activada" else "apagada"}")
        AceleradorVideo.nombre?.let { append(", $it") }
        AceleradorVideo.motivo?.let { append(", se apagó sola: $it") }
    }

    private fun webs() = Extensiones.instaladas.joinToString("\n") { e ->
        val estado = e.fuentes.firstOrNull()?.let { EstadoWebs.estados[it.id] }
        "${e.nombre} ${e.version}" + (if (!e.incluida) " (agregada por el usuario)" else if (e.actualizada) " (actualizada)" else "") +
            (if (e.fuentes.any { it.id == Fuentes.principal()?.id }) " [principal]" else "") +
            (e.error?.let { " ERROR: $it" } ?: "") + (estado?.let { ": ${it.estado}, ${it.detalle}" } ?: "")
    }

    /** No usar en el hilo de la ventana: lee el registro. */
    fun armar(problema: String): String {
        val registro = Datos.archivo("nyanime.log").takeIf { it.exists() }?.let { f -> runCatching { f.readText() }.getOrNull() }.orEmpty()
        return Informe.armar(version, problema, listOf("Equipo" to equipo(), "Webs" to webs(),
            "Registro" to Informe.agrupar(Informe.final(registro, MAXIMO_REGISTRO))), privados())
    }

    /** Lo deja en Descargas. */
    fun guardar(texto: String): File {
        val f = File(Capturas.descargas, "NyAnime-informe-${LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmmss"))}.txt")
        f.parentFile.mkdirs()
        f.writeText(texto.replace("\n", System.lineSeparator()))
        return f
    }

    /** Un reporte nuevo en GitHub, ya empezado. El archivo lo agrega el usuario. */
    fun link(problema: String): String {
        val cuerpo = Informe.limpiar(problema.trim(), privados()).take(1500) + "\n\n---\n$version\n${System.getProperty("os.name")}\n\nArrastrá acá el archivo NyAnime-informe que se guardó en Descargas."
        val titulo = problema.trim().lineSequence().firstOrNull().orEmpty().take(70)
        fun c(t: String) = URLEncoder.encode(t, Charsets.UTF_8)
        return "https://github.com/Duw0ng/NyAnime/issues/new?title=${c(Informe.limpiar(titulo, privados()))}&body=${c(cuerpo)}"
    }
}
