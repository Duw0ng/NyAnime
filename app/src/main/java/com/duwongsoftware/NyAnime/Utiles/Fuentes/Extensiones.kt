package com.duwongsoftware.NyAnime.Utiles.Fuentes

import com.duwongsoftware.nyanime.idioma.tr
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import com.duwongsoftware.nyanime.api.ApiFuentes
import com.duwongsoftware.nyanime.api.FabricaFuentes
import com.duwongsoftware.nyanime.api.Fuente
import dalvik.system.PathClassLoader
import java.security.MessageDigest

/** Una extensión (APK aparte) instalada en el celular. */
data class ExtensionInstalada(
    val paquete: String,
    val nombre: String,
    val version: String,
    val versionApi: Int,
    /** SHA-256 del certificado con que se firmó el APK. */
    val firma: String,
    val confiable: Boolean,
    val fuentes: List<Fuente> = emptyList(),
    val error: String? = null
) {
    val cargada get() = confiable && error == null && fuentes.isNotEmpty()
}

/**
 * Busca y carga extensiones al estilo Tachiyomi/Mihon.
 *
 * Una extensión es un APK que declara un receptor con la acción [ApiFuentes.ACCION_EXTENSION]
 * y meta-data con la clase que implementa [Fuente]. Como ejecutar código de otro APK es delicado,
 * una extensión nueva NO se carga hasta que el usuario la marque como confiable; la confianza
 * queda atada a la firma del APK, así que si alguien la reemplaza por otra firmada distinto,
 * vuelve a quedar bloqueada.
 */
object Extensiones {
    private const val TAG = "Extensiones"
    private const val PREFS = "extensiones_confiables"

    @Volatile
    var instaladas: List<ExtensionInstalada> = emptyList()
        private set

    /** Fuentes de todas las extensiones confiables cargadas bien. */
    val fuentes: List<Fuente> get() = instaladas.filter { it.cargada }.flatMap { it.fuentes }

    /** Vuelve a leer las extensiones instaladas. Llamar desde un hilo de fondo. */
    @Synchronized
    fun cargar(context: Context): List<ExtensionInstalada> {
        val ctx = context.applicationContext
        val pm = ctx.packageManager
        val paquetes = try {
            pm.queryBroadcastReceivers(Intent(ApiFuentes.ACCION_EXTENSION), PackageManager.GET_META_DATA)
                .map { it.activityInfo.packageName }
                .distinct()
                .filter { it != ctx.packageName }
        } catch (e: Exception) {
            Log.e(TAG, "No se pudo listar extensiones", e); emptyList()
        }
        val usadas = Fuentes.integradas.map { it.id }.toMutableSet()
        instaladas = paquetes.mapNotNull { paquete ->
            try {
                leer(ctx, pm, paquete, usadas)
            } catch (e: Throwable) {
                Log.e(TAG, "Extensión $paquete con problemas", e)
                ExtensionInstalada(paquete, paquete, "?", 0, "", false, error = e.message ?: e.javaClass.simpleName)
            }
        }.sortedBy { it.nombre.lowercase() }
        Log.i(TAG, "Extensiones: ${instaladas.size} instaladas, ${fuentes.size} fuentes cargadas")
        return instaladas
    }

    private fun leer(ctx: Context, pm: PackageManager, paquete: String, usadas: MutableSet<String>): ExtensionInstalada {
        val info = paqueteInfo(pm, paquete)
        val app = info.applicationInfo ?: error(tr("sin datos de aplicación"))
        val meta = app.metaData
        val nombre = pm.getApplicationLabel(app).toString().removePrefix("NyAnime:").trim()
        val version = info.versionName ?: info.longVersionCodeCompat().toString()
        val versionApi = meta?.getInt(ApiFuentes.META_API, 0) ?: 0
        val firma = firmaDe(info)
        val confiable = esConfiable(ctx, paquete, firma) || confirmarPedida(ctx, pm, paquete, firma)
        val base = ExtensionInstalada(paquete, nombre, version, versionApi, firma, confiable)

        if (!confiable) return base
        if (versionApi != ApiFuentes.VERSION)
            return base.copy(error = tr("Hecha para la API {0}; esta versión de NyAnime usa la API {1}", versionApi, ApiFuentes.VERSION))
        val clases = meta?.getString(ApiFuentes.META_CLASE)?.split(';')?.map { it.trim() }?.filter { it.isNotEmpty() }
        if (clases.isNullOrEmpty()) return base.copy(error = tr("Falta el meta-data {0}", ApiFuentes.META_CLASE))

        // El cargador hijo usa la app como padre: Fuente, Jsoup y Kotlin salen de NyAnime,
        // así la extensión y la app hablan de las mismas clases.
        val cargador = PathClassLoader(app.sourceDir, app.nativeLibraryDir, ctx.classLoader)
        val fuentes = clases.flatMap { nombreClase ->
            val completo = if (nombreClase.startsWith(".")) paquete + nombreClase else nombreClase
            when (val obj = instanciar(Class.forName(completo, true, cargador))) {
                is Fuente -> listOf(obj)
                is FabricaFuentes -> obj.crear()
                else -> throw IllegalStateException(tr("{0} no implementa Fuente ni FabricaFuentes", completo))
            }
        }.filter { f ->
            val libre = usadas.add(f.id)
            if (!libre) Log.w(TAG, "Fuente ${f.id} de $paquete ignorada: ese id ya existe")
            libre
        }
        if (fuentes.isEmpty()) return base.copy(error = tr("No trajo fuentes nuevas (¿id repetido?)"))
        return base.copy(fuentes = fuentes)
    }

    /** Kotlin object (campo INSTANCE) o clase con constructor vacío. */
    private fun instanciar(clase: Class<*>): Any =
        runCatching { clase.getField("INSTANCE").get(null) }.getOrNull()
            ?: clase.getDeclaredConstructor().newInstance()

    // --- Confianza ---

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun esConfiable(ctx: Context, paquete: String, firma: String) =
        firma.isNotEmpty() && prefs(ctx).getString(paquete, null) == firma

    fun confiar(ctx: Context, ext: ExtensionInstalada) {
        prefs(ctx).edit().putString(ext.paquete, ext.firma).apply()
    }

    fun dejarDeConfiar(ctx: Context, ext: ExtensionInstalada) {
        prefs(ctx).edit().remove(ext.paquete).apply()
    }

    private const val PREFS_PEDIDAS = "extensiones_pedidas"

    /** El usuario tocó Instalar en la lista de NyAnime (ver InstaladorApk). */
    fun pedida(ctx: Context, paquete: String) {
        ctx.getSharedPreferences(PREFS_PEDIDAS, Context.MODE_PRIVATE).edit().putBoolean(paquete, true).apply()
    }

    /**
     * Una extensión instalada desde la lista de la app no necesita otra confirmación, pero solo si está firmada con
     * la misma clave que NyAnime. Cualquier otra sigue bloqueada hasta que el usuario confíe en ella.
     */
    private fun confirmarPedida(ctx: Context, pm: PackageManager, paquete: String, firma: String): Boolean {
        val pedidas = ctx.getSharedPreferences(PREFS_PEDIDAS, Context.MODE_PRIVATE)
        if (!pedidas.getBoolean(paquete, false) || firma.isEmpty()) return false
        pedidas.edit().remove(paquete).apply()
        val nuestra = runCatching { firmaDe(paqueteInfo(pm, ctx.packageName)) }.getOrDefault("")
        if (firma != nuestra) return false
        prefs(ctx).edit().putString(paquete, firma).apply()
        return true
    }

    // --- Utilidades de PackageManager ---

    @Suppress("DEPRECATION")
    private fun paqueteInfo(pm: PackageManager, paquete: String): PackageInfo {
        val flags = PackageManager.GET_META_DATA or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) PackageManager.GET_SIGNING_CERTIFICATES
            else PackageManager.GET_SIGNATURES
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU)
            pm.getPackageInfo(paquete, PackageManager.PackageInfoFlags.of(flags.toLong()))
        else pm.getPackageInfo(paquete, flags)
    }

    @Suppress("DEPRECATION")
    private fun firmaDe(info: PackageInfo): String {
        val certificados = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P)
            info.signingInfo?.let { if (it.hasMultipleSigners()) it.apkContentsSigners else it.signingCertificateHistory }
        else info.signatures
        val cert = certificados?.firstOrNull() ?: return ""
        return MessageDigest.getInstance("SHA-256").digest(cert.toByteArray())
            .joinToString("") { "%02x".format(it) }
    }

    @Suppress("DEPRECATION")
    private fun PackageInfo.longVersionCodeCompat(): Long =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) longVersionCode else versionCode.toLong()
}
