package com.duwongsoftware.nyanime.escritorio.nucleo

import com.duwongsoftware.nyanime.idioma.tr

/** Un pedazo del episodio (opening o ending), en segundos. */
data class Tramo(val inicio: Double, val fin: Double) {
    val duracion get() = fin - inicio
}

/** Botón "Saltar…" que corresponde mostrar, y hasta qué segundo salta. */
data class SaltoSugerido(val texto: String, val hasta: Double, val esOpening: Boolean)

/** Cuándo se ofrece saltar y cuándo se pasa al siguiente episodio. Son cuentas sueltas, sin pantalla ni red. */
object ReglasSalto {
    /** Si después del ending queda más que esto (segundos), hay una escena final: no se la saltea. */
    private const val ESCENA_FINAL = 45.0
    private const val ULTIMOS = 10.0

    /** Descarta tiempos que no pueden ser de este video (los carga la gente y a veces son de otra versión). */
    fun openingValido(t: Tramo?, duracion: Double): Tramo? = t?.takeIf { it.duracion > 5 && it.inicio >= 0 && it.fin < duracion }
    fun endingValido(t: Tramo?, duracion: Double): Tramo? = t?.takeIf { it.duracion > 5 && it.inicio > duracion / 2 && it.inicio < duracion }

    fun hayEscenaFinal(ending: Tramo, duracion: Double) = duracion - ending.fin > ESCENA_FINAL

    /** @param cuentaPosible true si al llegar al ending va a aparecer "Siguiente episodio en…" (y entonces no hace falta saltarlo). */
    fun sugerencia(seg: Double, duracion: Double, opening: Tramo?, ending: Tramo?, cuentaPosible: Boolean): SaltoSugerido? {
        if (opening != null && seg >= opening.inicio - 1 && seg < opening.fin - 2) return SaltoSugerido(tr("Saltar opening"), opening.fin, true)
        if (ending != null && seg >= ending.inicio - 1 && seg < ending.fin - 2 && (!cuentaPosible || hayEscenaFinal(ending, duracion))) {
            return SaltoSugerido(tr("Saltar ending"), minOf(ending.fin, duracion - 1), false)
        }
        return null
    }

    /** ¿Ya hay que contar para el siguiente? Al empezar el ending o, sin datos o con escena final, en los últimos 10 segundos. */
    fun tocaContar(seg: Double, duracion: Double, ending: Tramo?): Boolean {
        if (duracion <= 0) return false
        if (ending != null && !hayEscenaFinal(ending, duracion) && seg >= ending.inicio) return true
        return duracion > 60 && duracion - seg <= ULTIMOS
    }
}
