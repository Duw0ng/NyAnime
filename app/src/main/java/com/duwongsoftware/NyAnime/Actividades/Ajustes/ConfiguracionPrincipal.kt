package com.duwongsoftware.NyAnime.Actividades.Ajustes

import com.duwongsoftware.nyanime.idioma.tr
import androidx.appcompat.app.AlertDialog
import android.widget.Toast
import com.duwongsoftware.NyAnime.Utiles.RespaldoDatos
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import androidx.lifecycle.lifecycleScope
import androidx.activity.result.contract.ActivityResultContracts
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import androidx.appcompat.app.AppCompatActivity
import android.os.Bundle
import android.util.Log
import android.view.View
import android.widget.*
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.view.isVisible
import com.duwongsoftware.NyAnime.Actividades.ExoPlayerActivity
import com.duwongsoftware.NyAnime.Actividades.pressedTime
import com.duwongsoftware.NyAnime.R

class ConfiguracionPrincipal : AppCompatActivity() {

    private lateinit var themeSpinner: Spinner

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_configuracion_principal)
        onBackPressedDispatcher.addCallback(this, onBackPressedCallback)
        val preferences = getSharedPreferences("Configuracion General",Context.MODE_PRIVATE)

        val BotonGeneralNotificaciones = findViewById<RelativeLayout>(R.id.BotonGeneralNotificaciones)
        val SwitchNotificaciones = findViewById<androidx.appcompat.widget.SwitchCompat>(R.id.BotonNotificaciones)
        SwitchNotificaciones.isChecked = preferences.getBoolean("Notificaciones",true)

        SwitchNotificaciones.setOnClickListener {
            val editor: SharedPreferences.Editor = preferences.edit()
            if (SwitchNotificaciones.isChecked){
                editor.putBoolean("Notificaciones", true) // value to store
                com.duwongsoftware.NyAnime.Utiles.EpisodiosNuevosWorker.programar(this)
                editor.apply()
            }else{
                editor.putBoolean("Notificaciones", false) // value to store
                com.duwongsoftware.NyAnime.Utiles.EpisodiosNuevosWorker.cancelar(this)
                editor.apply()
            }
        }
        BotonGeneralNotificaciones.setOnClickListener {
            SwitchNotificaciones.performClick()
        }


        val NotificacionesAjustes = findViewById<RelativeLayout>(R.id.BotonAjustesNotificaciones)
        NotificacionesAjustes.setOnClickListener {
            openNotificationSettings()
        }

        val BotonGeneralSalas = findViewById<RelativeLayout>(R.id.BotonGeneralSalas)
        val SwitchSalas = findViewById<androidx.appcompat.widget.SwitchCompat>(R.id.BotonSalas)

        val BotonGeneralSiguienteCap = findViewById<RelativeLayout>(R.id.BotonGeneralSiguienteCap)
        val BotonSiguienteCap = findViewById<androidx.appcompat.widget.SwitchCompat>(R.id.BotonSiguienteCap)

        SwitchSalas.isChecked = preferences.getBoolean("Salas",false)
        // Salas nuevas: la fila abre la pantalla de salas (el interruptor viejo ya no hace falta)
        BotonGeneralSalas.isVisible = false   // ahora está en la pestaña Ajustes (Utiles/Accesos.kt)
        SwitchSalas.isVisible = false
        BotonSiguienteCap.isChecked = preferences.getBoolean("SiguienteCap",true)

        Log.i("Preferencias Salas",preferences.getBoolean("Salas",true).toString())

        BotonSiguienteCap.setOnClickListener{
            val editor: SharedPreferences.Editor = preferences.edit()
            if (BotonSiguienteCap.isChecked){
                editor.putBoolean("SiguienteCap", true) // value to store
                editor.apply()
            }else{
                editor.putBoolean("SiguienteCap", false) // value to store
                editor.apply()
            }
        }
        BotonGeneralSiguienteCap.setOnClickListener {
            BotonSiguienteCap.performClick()
        }

        SwitchSalas.setOnClickListener{
            val editor: SharedPreferences.Editor = preferences.edit()
            if (SwitchSalas.isChecked){
                    editor.putBoolean("Salas", true) // value to store
                    editor.apply()
                }else{
                    editor.putBoolean("Salas", false) // value to store
                    editor.apply()
                }
        }
        BotonGeneralSalas.setOnClickListener {
            startActivity(android.content.Intent(this, com.duwongsoftware.NyAnime.Actividades.SalasActivity::class.java))
        }

        // Reproductor: siguiente episodio automático y saltar opening sin tocar el botón
        enlazarInterruptor(preferences, R.id.BotonGeneralAutoSiguiente, R.id.BotonAutoSiguiente, "AutoSiguiente", true)
        enlazarInterruptor(preferences, R.id.BotonGeneralAutoSaltar, R.id.BotonAutoSaltar, "AutoSaltarOpening", false)
        enlazarInterruptor(preferences, R.id.BotonGeneralOtraWeb, R.id.BotonOtraWeb, com.duwongsoftware.NyAnime.Utiles.Fuentes.SeguirEnOtraWeb.CLAVE, true)

        // Tus datos: respaldo en un archivo
        findViewById<View>(R.id.BotonExportarDatos).setOnClickListener {
            val fecha = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())
            elegirDestino.launch("NyAnime_respaldo_$fecha.json")
        }
        findViewById<View>(R.id.BotonControlRemoto).setOnClickListener {
            startActivity(Intent(this, com.duwongsoftware.NyAnime.Actividades.ControlRemotoActivity::class.java))
        }
        findViewById<View>(R.id.BotonLogros).setOnClickListener { startActivity(Intent(this, LogrosActivity::class.java)) }
        findViewById<View>(R.id.BotonEstadisticas).setOnClickListener {
            startActivity(Intent(this, com.duwongsoftware.NyAnime.Actividades.Ajustes.EstadisticasActivity::class.java))
        }
        findViewById<View>(R.id.BotonSincronizacion).setOnClickListener {
            startActivity(Intent(this, com.duwongsoftware.NyAnime.Actividades.Ajustes.SincroActivity::class.java))
        }
        findViewById<View>(R.id.BotonImportarDatos).setOnClickListener {
            elegirOrigen.launch(arrayOf("application/json", "application/octet-stream", "text/plain", "*/*"))
        }

        // Solo en la versión debug: mantener apretado "Tus datos" prueba todas las fuentes
        if ((applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) {
            findViewById<View>(R.id.TituloDatos).setOnLongClickListener { probarFuentes(); true }
        }

        // Extensiones: webs extra instaladas como APK aparte (estilo Tachiyomi/Mihon)
        findViewById<View>(R.id.BotonExtensiones).setOnClickListener {
            startActivity(Intent(this, ExtensionesActivity::class.java))
        }

        // Seguimiento: AniList y MyAnimeList
        findViewById<View>(R.id.BotonAniList).setOnClickListener { tocarCuenta(com.duwongsoftware.NyAnime.Utiles.Seguimiento.AniList) }
        findViewById<View>(R.id.BotonMAL).setOnClickListener { tocarCuenta(com.duwongsoftware.NyAnime.Utiles.Seguimiento.MyAnimeList) }

        // Actualizaciones desde GitHub
        val version = try { packageManager.getPackageInfo(packageName, 0).versionName } catch (e: Exception) { null }
        findViewById<TextView>(R.id.TextoVersionApp).text = tr("Versión instalada: {0} · app y extensiones", version ?: "?")
        findViewById<View>(R.id.BotonBuscarActualizaciones).setOnClickListener {
            com.duwongsoftware.NyAnime.Utiles.Actualizaciones.revisarAhora(this)
        }
        val avisoActualizaciones = findViewById<androidx.appcompat.widget.SwitchCompat>(R.id.BotonAvisoActualizaciones)
        avisoActualizaciones.isChecked = com.duwongsoftware.NyAnime.Utiles.Actualizaciones.automatico(this)
        avisoActualizaciones.setOnCheckedChangeListener { _, activo ->
            com.duwongsoftware.NyAnime.Utiles.Actualizaciones.ponerAutomatico(this, activo)
        }
        findViewById<View>(R.id.BotonGeneralAvisoActualizaciones).setOnClickListener { avisoActualizaciones.toggle() }

        findViewById<View>(R.id.BotonReporte).setOnClickListener { startActivity(Intent(this, ReporteActivity::class.java)) }

        val BotonPrivacidad = findViewById<RelativeLayout>(R.id.BotonGeneraPoliticaPrivacidad)
        BotonPrivacidad.setOnClickListener {
            openURLInBrowser()
        }



        //Elegir Modo Oscuro/Claro/ Por defecto//
        // Referencia al Spinner del tema
        themeSpinner = findViewById(R.id.themeSpinner)

        // Define las opciones del Spinner (modo claro, modo oscuro, por defecto)
        val themeOptions = arrayOf(tr("Claro"), tr("Oscuro"), tr("Sistema"))

        // Crea un ArrayAdapter para el Spinner con las opciones
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, themeOptions)
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        themeSpinner.adapter = adapter

        // Carga la preferencia de tema actual del usuario y selecciona la opción correspondiente en el Spinner
        val currentThemeMode = preferences.getInt("theme_mode", AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
        themeSpinner.setSelection(getSelectedOptionIndex(currentThemeMode))

        // Escucha los cambios de selección en el Spinner
        themeSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                // Cambia el tema de la app y guarda la preferencia en SharedPreferences
                val themeMode = getThemeModeFromPosition(position)
                AppCompatDelegate.setDefaultNightMode(themeMode)
                saveThemePreference(themeMode)
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

    }

    override fun onResume() {
        super.onResume()
        mostrarCuentas()   // al volver del navegador después de conectar
    }

    private fun mostrarCuentas() {
        fun texto(r: com.duwongsoftware.NyAnime.Utiles.Seguimiento.Rastreador) = when {
            !r.configurado(this) -> tr("Falta el Client ID. Tocá para cargarlo.")
            r.conectado(this) -> tr("Conectado") + (r.usuario(this)?.let { tr(" como {0}", it) } ?: "") + tr(". Tocá para desconectar.")
            else -> tr("Sin conectar. Tocá para iniciar sesión y anotar solo los episodios que ves.")
        }
        findViewById<TextView>(R.id.TextoAniList).text = texto(com.duwongsoftware.NyAnime.Utiles.Seguimiento.AniList)
        findViewById<TextView>(R.id.TextoMAL).text = texto(com.duwongsoftware.NyAnime.Utiles.Seguimiento.MyAnimeList)
    }

    private fun tocarCuenta(r: com.duwongsoftware.NyAnime.Utiles.Seguimiento.Rastreador) {
        when {
            !r.configurado(this) -> com.duwongsoftware.NyAnime.Utiles.Seguimiento.DialogoClientId.pedir(this, r) { mostrarCuentas() }
            r.conectado(this) -> AlertDialog.Builder(this, R.style.CustomAlertDialogStyle)
                .setTitle(tr("Desconectar {0}", r.nombre))
                .setMessage(tr("Los episodios que veas ya no se van a anotar en {0}. Lo que ya está en tu lista queda igual.", r.nombre))
                .setPositiveButton(tr("Desconectar")) { _, _ -> r.desconectar(this); mostrarCuentas() }
                .apply { if (r.paginaClientId != null) setNeutralButton(tr("Usar mi Client ID")) { _, _ -> com.duwongsoftware.NyAnime.Utiles.Seguimiento.DialogoClientId.pedir(this@ConfiguracionPrincipal, r) { mostrarCuentas() } } }
                .setNegativeButton(tr("Cancelar"), null)
                .show()
            // Solo hace falta iniciar sesión; el Client ID propio es para quien lo quiera
            r.paginaClientId == null -> iniciarSesion(r)
            else -> AlertDialog.Builder(this, R.style.CustomAlertDialogStyle)
                .setTitle(r.nombre)
                .setItems(arrayOf(tr("Iniciar sesión"), tr("Usar mi Client ID"))) { _, i ->
                    if (i == 0) iniciarSesion(r) else com.duwongsoftware.NyAnime.Utiles.Seguimiento.DialogoClientId.pedir(this, r) { mostrarCuentas() }
                }
                .show()
        }
    }

    private fun iniciarSesion(r: com.duwongsoftware.NyAnime.Utiles.Seguimiento.Rastreador) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(r.urlLogin(this))))
        } catch (e: Exception) {
            Toast.makeText(this, tr("No hay un navegador para iniciar sesión"), Toast.LENGTH_SHORT).show()
        }
    }

    private fun enlazarInterruptor(prefs: SharedPreferences, idFila: Int, idSwitch: Int, clave: String, porDefecto: Boolean) {
        val interruptor = findViewById<androidx.appcompat.widget.SwitchCompat>(idSwitch)
        interruptor.isChecked = prefs.getBoolean(clave, porDefecto)
        interruptor.setOnCheckedChangeListener { _, activo -> prefs.edit().putBoolean(clave, activo).apply() }
        findViewById<View>(idFila).setOnClickListener { interruptor.toggle() }
    }

    private val elegirDestino = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) trabajarConRespaldo(tr("Exportando…")) {
            val r = RespaldoDatos.exportar(this, uri)
            tr("Respaldo guardado: {0}.", r.texto())
        }
    }

    private val elegirOrigen = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) trabajarConRespaldo(tr("Importando…")) {
            val r = RespaldoDatos.importar(this, uri)
            tr("Se agregaron {0}.\n\nCerrá y volvé a abrir la app para ver todo actualizado.", r.texto())
        }
    }

    private fun trabajarConRespaldo(mensaje: String, titulo: String = tr("Respaldo de datos"), tarea: () -> String) {
        Toast.makeText(this, mensaje, Toast.LENGTH_SHORT).show()
        lifecycleScope.launch {
            val resultado = withContext(Dispatchers.IO) {
                try { tarea() } catch (e: Exception) {
                    Log.e("Respaldo", "Falló el respaldo", e)
                    tr("No se pudo completar: {0}", e.message ?: e.javaClass.simpleName)
                }
            }
            AlertDialog.Builder(this@ConfiguracionPrincipal, R.style.CustomAlertDialogStyle)
                .setTitle(titulo)
                .setMessage(resultado)
                .setPositiveButton(tr("Aceptar"), null)
                .show()
        }
    }

    /** Herramienta para quien programa fuentes nuevas: corre ProbadorFuentes con una búsqueda. */
    private fun probarFuentes() {
        val campo = EditText(this).apply { hint = tr("Anime a buscar (ej: one piece)"); setText("one piece") }
        AlertDialog.Builder(this, R.style.CustomAlertDialogStyle)
            .setTitle(tr("Probar fuentes"))
            .setView(campo)
            .setPositiveButton(tr("Probar")) { _, _ ->
                val texto = campo.text.toString().trim().ifEmpty { "one piece" }
                trabajarConRespaldo(tr("Probando {0} fuente(s)…", com.duwongsoftware.NyAnime.Utiles.Fuentes.Fuentes.todas.size), tr("Prueba de fuentes")) {
                    com.duwongsoftware.NyAnime.Utiles.Fuentes.Fuentes.todas.joinToString("\n────────\n") {
                        com.duwongsoftware.NyAnime.Utiles.Fuentes.ProbadorFuentes.probar(it, texto)
                    }
                }
            }
            .setNegativeButton(tr("Cancelar"), null)
            .show()
    }

    fun openURLInBrowser() {
        val url = "https://github.com/" + com.duwongsoftware.NyAnime.Utiles.Actualizaciones.REPOSITORIO

        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
        startActivity(intent)
    }

    private fun getSelectedOptionIndex(themeMode: Int): Int {
        return when (themeMode) {
            AppCompatDelegate.MODE_NIGHT_YES -> 1 // Modo Oscuro
            AppCompatDelegate.MODE_NIGHT_NO -> 0  // Modo Claro
            else -> 2 // Por Defecto (MODE_NIGHT_FOLLOW_SYSTEM)
        }
    }

    private fun getThemeModeFromPosition(position: Int): Int {
        return when (position) {
            1 -> AppCompatDelegate.MODE_NIGHT_YES  // Modo Oscuro
            0 -> AppCompatDelegate.MODE_NIGHT_NO   // Modo Claro
            else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM // Por Defecto
        }
    }

    private fun saveThemePreference(themeMode: Int) {
        val preferences = getSharedPreferences("Configuracion General",Context.MODE_PRIVATE)
        val editor = preferences.edit()
        editor.putInt("theme_mode", themeMode)
        editor.apply()
    }


    private fun openNotificationSettings() {
        // Intent para abrir la configuración de notificaciones de la aplicación en el dispositivo.
        val intent = Intent()

        // Verifica la versión de Android y crea el intent apropiado
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            // A partir de Android 8.0 (API 26), se debe usar el canal de notificación para abrir la configuración
            intent.action = "android.settings.APP_NOTIFICATION_SETTINGS"
            intent.putExtra("android.provider.extra.APP_PACKAGE", packageName)
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            // Para versiones anteriores a Android 8.0 y desde Android 5.0 (API 21) hasta Android 7.1 (API 25)
            intent.action = "android.settings.APP_NOTIFICATION_SETTINGS"
            intent.putExtra("app_package", packageName)
            intent.putExtra("app_uid", applicationInfo.uid)
        } else {
            // Versiones anteriores a Android 5.0
            intent.action = "android.settings.APPLICATION_DETAILS_SETTINGS"
            intent.data = Uri.fromParts("package", packageName, null)
        }

        // Abre la configuración de notificaciones de la aplicación en el dispositivo
        startActivity(intent)
    }

    private val onBackPressedCallback: OnBackPressedCallback = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
            if (pressedTime + 2000 > System.currentTimeMillis()) {
                finish()
            }
            else {
                Toast.makeText(baseContext, tr("Presione otra vez para salir"), Toast.LENGTH_SHORT).show()
            }
            pressedTime = System.currentTimeMillis()
        }
    }
}