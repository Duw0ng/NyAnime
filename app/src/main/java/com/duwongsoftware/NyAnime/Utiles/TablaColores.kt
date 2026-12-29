package com.duwongsoftware.NyAnime.Utiles

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Arma en memoria una tabla de recursos de Android (resources.arsc) que solo cambia el valor de algunos colores.
 * Con eso, desde Android 11, los layouts pueden usar un color elegido por el usuario (ver [Tema]).
 * Es el mismo formato que usa Material para los colores dinámicos.
 */
object TablaColores {
    private const val SIN_VALOR = -1
    private const val PUBLICO = 0x40000000

    /** [colores]: id del recurso (R.color.x) -> color. Tienen que ser todos de esta app. */
    fun armar(paquete: String, colores: Map<Int, Int>): ByteArray {
        require(colores.isNotEmpty())
        val idPaquete = colores.keys.first() ushr 24
        val idTipo = (colores.keys.first() ushr 16) and 0xFF
        require(colores.keys.all { it ushr 24 == idPaquete && (it ushr 16) and 0xFF == idTipo })
        val porEntrada = colores.mapKeys { it.key and 0xFFFF }.toSortedMap()
        val cuantas = porEntrada.lastKey() + 1

        val tipos = textos(List(idTipo - 1) { "?${it + 1}" } + "color")
        val claves = textos(porEntrada.keys.map { "c$it" })

        // Qué entradas existen
        val especificacion = bloque(0x0202, 16, 16 + 4 * cuantas) {
            put(idTipo.toByte()); put(0); putShort(0); putInt(cuantas)
            for (i in 0 until cuantas) putInt(if (i in porEntrada) PUBLICO else 0)
        }
        // Los valores
        val cabeza = 20 + 64
        val inicio = cabeza + 4 * cuantas
        val valores = bloque(0x0201, cabeza, inicio + 16 * porEntrada.size) {
            put(idTipo.toByte()); put(0); putShort(0); putInt(cuantas); putInt(inicio)
            putInt(64); put(ByteArray(60)) // configuración: cualquiera
            var n = 0
            for (i in 0 until cuantas) putInt(if (i in porEntrada) 16 * n++ else SIN_VALOR)
            porEntrada.values.forEachIndexed { k, color ->
                putShort(8); putShort(2); putInt(k)
                putShort(8); put(0); put(0x1C); putInt(color)
            }
        }
        val contenido = tipos + claves + especificacion + valores
        val delPaquete = bloque(0x0200, 288, 288 + contenido.size) {
            putInt(idPaquete)
            val nombre = CharArray(128).also { paquete.take(127).toCharArray().copyInto(it) }
            nombre.forEach { putChar(it) }
            putInt(288); putInt(0); putInt(288 + tipos.size); putInt(0); putInt(0)
            put(contenido)
        }
        val generales = textos(emptyList())
        return bloque(0x0002, 12, 12 + generales.size + delPaquete.size) { putInt(1); put(generales); put(delPaquete) }
    }

    private fun bloque(tipo: Int, cabeza: Int, largo: Int, llenar: ByteBuffer.() -> Unit): ByteArray =
        ByteBuffer.allocate(largo).order(ByteOrder.LITTLE_ENDIAN).apply {
            putShort(tipo.toShort()); putShort(cabeza.toShort()); putInt(largo)
            llenar()
            check(position() == largo) { "bloque $tipo: ${position()} de $largo" }
        }.array()

    /** Lista de textos en UTF-8 (todos cortos y sin acentos). */
    private fun textos(lista: List<String>): ByteArray {
        val datos = java.io.ByteArrayOutputStream()
        val lugares = lista.map { t ->
            datos.size().also { datos.write(t.length); datos.write(t.length); datos.write(t.toByteArray()); datos.write(0) }
        }
        while (datos.size() % 4 != 0) datos.write(0)
        val inicio = 28 + 4 * lista.size
        return bloque(0x0001, 28, inicio + datos.size()) {
            putInt(lista.size); putInt(0); putInt(0x100); putInt(if (lista.isEmpty()) 0 else inicio); putInt(0)
            lugares.forEach { putInt(it) }
            put(datos.toByteArray())
        }
    }
}
