package android.util

/** android.util.Log para escritorio: escribe en la consola (y en el registro de la app si está activo). */
object Log {
    const val VERBOSE = 2
    const val DEBUG = 3
    const val INFO = 4
    const val WARN = 5
    const val ERROR = 6

    /** La app lo cambia para guardar el registro en un archivo. */
    @JvmStatic
    @Volatile
    var salida: (nivel: Int, tag: String, mensaje: String, error: Throwable?) -> Unit = { nivel, tag, mensaje, error ->
        val letra = when (nivel) { VERBOSE -> "V"; DEBUG -> "D"; INFO -> "I"; WARN -> "W"; else -> "E" }
        System.err.println("$letra/$tag: $mensaje")
        error?.printStackTrace()
    }

    private fun log(nivel: Int, tag: String?, msg: String?, tr: Throwable? = null): Int {
        salida(nivel, tag ?: "", msg ?: "", tr)
        return 0
    }

    @JvmStatic fun v(tag: String?, msg: String?) = log(VERBOSE, tag, msg)
    @JvmStatic fun v(tag: String?, msg: String?, tr: Throwable?) = log(VERBOSE, tag, msg, tr)
    @JvmStatic fun d(tag: String?, msg: String?) = log(DEBUG, tag, msg)
    @JvmStatic fun d(tag: String?, msg: String?, tr: Throwable?) = log(DEBUG, tag, msg, tr)
    @JvmStatic fun i(tag: String?, msg: String?) = log(INFO, tag, msg)
    @JvmStatic fun i(tag: String?, msg: String?, tr: Throwable?) = log(INFO, tag, msg, tr)
    @JvmStatic fun w(tag: String?, msg: String?) = log(WARN, tag, msg)
    @JvmStatic fun w(tag: String?, msg: String?, tr: Throwable?) = log(WARN, tag, msg, tr)
    @JvmStatic fun w(tag: String?, tr: Throwable?) = log(WARN, tag, tr?.message, tr)
    @JvmStatic fun e(tag: String?, msg: String?) = log(ERROR, tag, msg)
    @JvmStatic fun e(tag: String?, msg: String?, tr: Throwable?) = log(ERROR, tag, msg, tr)
}
