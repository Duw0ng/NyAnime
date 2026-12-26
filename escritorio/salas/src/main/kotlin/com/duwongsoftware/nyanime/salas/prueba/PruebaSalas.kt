package com.duwongsoftware.nyanime.salas.prueba

import com.duwongsoftware.nyanime.salas.*
import java.io.File
import kotlin.system.exitProcess

/**
 * Prueba de punta a punta de las salas en Kotlin: levanta una sala local y conecta usuarios de prueba
 * con [ClienteSala] (el mismo cliente que usan Android y PC). Es el mismo recorrido que prueba.mjs
 * hace contra el servidor en línea. Uso: gradlew :salas:probar  → salas-prueba.log
 */
private val salida = StringBuilder()
private var fallas = 0

private fun ok(cond: Boolean, texto: String) {
    val linea = "${if (cond) "OK " else "MAL"} $texto"
    println(linea); salida.appendLine(linea)
    if (!cond) fallas++
}

private class Usuario(nombre: String, cliente: String) : ClienteSala.Oyente {
    val perfil = Perfil("id-$nombre", nombre, "🐱", cliente)
    lateinit var c: ClienteSala
    @Volatile var conectado = false
    @Volatile var desconexion: String? = null
    val errores = mutableListOf<String>()
    val chats = mutableListOf<String>()
    val reacciones = mutableListOf<String>()
    val fines = mutableListOf<String>()
    var ultimaAccion = ""

    fun entrar(servidor: String, codigo: String): Usuario {
        c = ClienteSala(servidor, codigo, perfil, oyente = this)
        c.conectar()
        val fin = System.currentTimeMillis() + 5000
        while (!conectado && desconexion == null && System.currentTimeMillis() < fin) Thread.sleep(50)
        Thread.sleep(200)
        return this
    }

    override fun alConectar() { conectado = true }
    override fun alError(texto: String) { synchronized(errores) { errores.add(texto) } }
    override fun alDesconectar(motivo: String) { desconexion = motivo }
    override fun alChat(msg: MensajeChat) { synchronized(chats) { chats.add(msg.texto) } }
    override fun alReaccion(idUsuario: String, nombre: String, emoji: String) { synchronized(reacciones) { reacciones.add("$nombre:$emoji") } }
    override fun alFin(urlEpisodio: String) { synchronized(fines) { fines.add(urlEpisodio) } }
    override fun alCambiarReproduccion(rep: Reproduccion, esperando: String?, por: String, accion: String) { ultimaAccion = "$accion:$por" }
}

private fun medio(n: Int) = Medio("animeav1", "AnimeAV1", "https://animeav1.com/media/fool-night", "Fool Night", "",
    "https://animeav1.com/media/fool-night/$n", n)

private fun esperar(ms: Long = 300) = Thread.sleep(ms)

fun main(args: Array<String>) {
    val log = File(args.firstOrNull() ?: "salas-prueba.log")
    try {
        probar()
    } catch (e: Throwable) {
        ok(false, "excepción: ${e.stackTraceToString()}")
    }
    salida.appendLine(if (fallas == 0) "\nTodo OK" else "\n$fallas prueba(s) fallaron")
    log.writeText(salida.toString())
    exitProcess(if (fallas == 0) 0 else 1)
}

private fun probar() {
    val codigo = codigoAleatorio()
    ok(codigoValido(codigo), "código aleatorio válido: $codigo")
    val servidor = ServidorSalaLocal(codigo, "Sala de prueba", puerto = 0)
    servidor.iniciar(anunciar = true)
    val url = "http://127.0.0.1:${servidor.puertoReal}"
    ok(servidor.puertoReal > 0, "sala local escuchando en $url")

    // Descubrimiento por la red
    var vistas = emptyList<SalaEnRed>()
    val buscador = DescubridorSalas { vistas = it }
    buscador.iniciar()

    // Código equivocado
    val nadie = Usuario("Nadie", "pc").entrar(url, "ZZZZZZ")
    ok(nadie.desconexion?.contains("no existe") == true, "con otro código no se puede entrar (${nadie.desconexion})")

    val ana = Usuario("Ana", "android").entrar(url, codigo)
    val beto = Usuario("Beto", "pc").entrar(url, codigo)
    ok(ana.conectado && beto.conectado, "los dos entraron")
    esperar()
    ok(beto.c.sala?.miembros?.size == 2, "los dos están en la sala")
    ok(ana.c.soyAnfitrion && !beto.c.soyAnfitrion, "Ana (la primera) es la anfitriona")
    ok(!beto.c.puedoControlar, "Beto no puede controlar todavía")

    beto.c.ponerMedio(medio(1)); esperar()
    ok(beto.errores.any { "permiso" in it }, "sin permiso, la sala lo rechaza")

    ana.c.ponerMedio(medio(1)); esperar()
    val s = beto.c.sala!!
    ok(s.medio?.numero == 1 && s.rep.pausado && s.esperando == "todos", "episodio puesto, esperando que todos carguen")
    ana.c.avisarCarga(false); beto.c.avisarCarga(false); esperar()
    ok(ana.c.sala?.rep?.pausado == false && ana.c.sala?.esperando == null, "cuando todos cargaron, arranca solo")

    beto.c.avisarCarga(true); esperar()
    ok(ana.c.sala?.rep?.pausado == true && ana.c.sala?.esperando == "Beto", "se pausa para todos mientras Beto carga")
    beto.c.avisarCarga(false); esperar()
    ok(ana.c.sala?.rep?.pausado == false, "y sigue cuando Beto alcanza")

    // Reloj y minuto esperado
    esperar(1500)
    val pos = beto.c.posicionEsperada()
    ok(pos in 1000..5000, "el minuto avanza solo mientras se reproduce (${pos} ms)")
    ok(kotlin.math.abs(beto.c.desfaseReloj) < 500, "reloj sincronizado (desfase ${beto.c.desfaseReloj} ms)")

    ana.c.darPermiso(beto.c.miId, true); esperar()
    ok(beto.c.puedoControlar, "Ana le dio permiso a Beto")
    beto.c.irA(120_000); esperar()
    ok(ana.c.sala?.rep?.pos == 120_000L && ana.ultimaAccion == "ir:Beto", "Beto adelantó y a Ana le llega")
    beto.c.pausa(125_000); esperar()
    ok(ana.c.sala?.rep?.pausado == true && ana.c.posicionEsperada() == 125_000L, "Beto pausó en 2:05")

    beto.c.ajustes(controlLibre = true); esperar()
    ok(beto.errores.any { "anfitrión" in it }, "Beto no puede cambiar los ajustes")
    ana.c.ajustes(controlLibre = true, esperarATodos = false); esperar()
    ok(beto.c.sala?.controlLibre == true && beto.c.sala?.esperarATodos == false, "Ana activó control libre y desactivó esperar")

    ana.c.enviarChat("¡Qué buen episodio!"); beto.c.reaccionar("😂"); esperar()
    ok(beto.chats.contains("¡Qué buen episodio!"), "chat llega")
    ok(ana.reacciones.contains("Beto:😂"), "reacción llega")

    ana.c.colaAgregar(medio(2)); esperar()
    ok(beto.c.sala?.cola?.size == 1, "episodio 2 en la cola")
    ana.c.avisarFin(medio(1).urlEpisodio); beto.c.avisarFin(medio(1).urlEpisodio); esperar()
    ok(beto.c.sala?.medio?.numero == 2 && beto.c.sala?.cola?.isEmpty() == true, "al terminar pasa solo al de la cola (una sola vez)")
    ana.c.avisarFin(medio(2).urlEpisodio); esperar()
    ok(beto.fines.contains(medio(2).urlEpisodio), "sin cola avisa 'fin'")

    // Reconexión con el mismo id
    val beto2 = Usuario("Beto", "pc").entrar(url, codigo)
    esperar()
    ok(ana.c.sala?.miembros?.size == 2, "reconectar no duplica al usuario")

    val caro = Usuario("Caro", "android").entrar(url, codigo)
    ok(caro.c.chat.any { it.texto == "¡Qué buen episodio!" }, "el que entra ve el chat anterior")

    ana.c.salir(); esperar(600)
    ok(caro.c.sala?.anfitrion == beto2.c.miId, "Ana se fue: el anfitrión pasa a Beto")

    beto2.c.expulsar(caro.c.miId); esperar()
    ok(caro.desconexion?.contains("sacó") == true, "Beto (anfitrión) puede sacar a Caro")

    // Sincronizador con un reproductor de mentira
    val falso = object : Sincronizador.Reproductor {
        override var posicion = 0L
        override val duracion = 1_400_000L
        override var reproduciendo = false
        override var cargando = false
        var saltos = 0
        override fun play() { reproduciendo = true }
        override fun pausa() { reproduciendo = false }
        override fun irA(ms: Long) { posicion = ms; saltos++ }
    }
    val sinc = Sincronizador(beto2.c, falso)
    beto2.c.ponerMedio(medio(5), 300_000); esperar()
    sinc.episodioCargado = medio(5).urlEpisodio
    sinc.revisar(); esperar()
    ok(beto2.c.sala?.rep?.pausado == false, "el sincronizador avisó 'listo' y la sala arrancó")
    sinc.revisar()
    ok(falso.reproduciendo && kotlin.math.abs(falso.posicion - 300_000) < 3000, "el reproductor saltó al minuto de la sala (${falso.posicion})")
    beto2.c.pausa(310_000); esperar()
    sinc.revisar(); Thread.sleep(2600); sinc.revisar()
    ok(!falso.reproduciendo && falso.posicion == 310_000L, "y se pausó en el mismo minuto que la sala")

    esperar(2500)
    ok(vistas.any { it.codigo == codigo }, "la sala aparece sola en la búsqueda de la red (${vistas.size} encontrada/s)")

    buscador.detener()
    beto2.c.salir(); nadie.c.salir(); caro.c.salir()
    servidor.detener()
}
