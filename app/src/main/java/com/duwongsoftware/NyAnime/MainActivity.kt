package com.duwongsoftware.NyAnime

import com.duwongsoftware.nyanime.idioma.tr
import com.duwongsoftware.NyAnime.Utiles.Diseno
import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.util.Log
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.graphics.BlendModeColorFilterCompat
import androidx.core.graphics.BlendModeCompat
import androidx.lifecycle.lifecycleScope
import androidx.viewpager2.widget.ViewPager2
import kotlinx.coroutines.launch
import com.duwongsoftware.NyAnime.Adaptadores.Menu_Adapter
import com.duwongsoftware.NyAnime.Utiles.NotificacionesAnimeNuevo
import com.google.android.material.tabs.TabLayout
import com.google.android.material.tabs.TabLayoutMediator
import android.Manifest
import android.app.AlertDialog
import androidx.core.content.ContentProviderCompat.requireContext
import androidx.core.content.ContextCompat.getSystemService

var pressedTime: Long = 0

class MainActivity : AppCompatActivity() {
    companion object {
    val READ_EXTERNAL_STORAGE_PERMISSION_REQUEST_CODE = 101
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(Diseno.layout(R.layout.activity_main, R.layout.activity_main_moderno))
        supportActionBar?.hide()
        onBackPressedDispatcher.addCallback(this, onBackPressedCallback)

        val preferences = getSharedPreferences("Configuracion General",Context.MODE_PRIVATE)
        val almacenamiento =preferences.getBoolean("Almacenamiento",false)
        if (almacenamiento){

        }else{
            val builder = AlertDialog.Builder(this,R.style.CustomAlertDialogStyle)
            preferences.edit().putBoolean("Almacenamiento",true).apply()
            builder.setMessage(tr("En caso de que quieras descargar episodios debes dar permiso de almacenamiento a la app") +
                    tr("\nsi no quieres descargar puedes tocar no y esto ya no aparecera"))

            builder.setNegativeButton(tr("Cancelar")){ _, _ ->
                builder.setCancelable(true)
            }
            builder.setPositiveButton(tr("Dar permisos de almacenamiento")){ _, _ ->
                builder.setCancelable(true)
                checkReadExternalStoragePermission()
            }
            builder.setCancelable(false)
            val alertDialog: AlertDialog = builder.create()
            alertDialog.show()
        }



        fun isServiceRunning(serviceClass: Class<*>): Boolean {
            val activityManager = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val services = activityManager.getRunningServices(Int.MAX_VALUE)
            for (service in services) {
                if (serviceClass.name == service.service.className) {
                    return true
                }
            }
            return false
        }
        Log.i("Servicio",isServiceRunning(NotificacionesAnimeNuevo::class.java).toString())

        val tab_layout = findViewById<TabLayout>(R.id.tab_layout)
        val tabs_viewpager = findViewById<ViewPager2>(R.id.tabs_viewpager)

        tab_layout.isPaddingRelative
        tab_layout.tabMode = TabLayout.MODE_FIXED
        tab_layout.setTabTextColors(Color.parseColor("#727272"), Color.parseColor("#ffffff"));
        tabs_viewpager.isUserInputEnabled = false
        val numberOfTabs = 5
        val adapter = Menu_Adapter(supportFragmentManager, lifecycle, numberOfTabs)
        tabs_viewpager.adapter = adapter
        tabs_viewpager.offscreenPageLimit = 1

        TabLayoutMediator(tab_layout, tabs_viewpager) { tab, position ->
            when (position) {
                0 -> {
                    tab.setCustomView(R.layout.custom_item_tab)
                    tab.customView?.findViewById<ImageView>(R.id.tabIcon)
                        ?.setImageResource(R.drawable.home_tab)
                    tab.customView?.findViewById<TextView>(R.id.tabTitle)?.setText(tr("Inicio"))

                }
                1 -> {
                    tab.setCustomView(R.layout.custom_item_tab)
                    tab.customView?.findViewById<ImageView>(R.id.tabIcon)
                        ?.setImageResource(R.drawable.explorar_tab)
                    tab.customView?.findViewById<TextView>(R.id.tabTitle)?.setText(tr("Explorar"))
                }
                2 -> {
                    tab.setCustomView(R.layout.custom_item_tab)
                    tab.customView?.findViewById<ImageView>(R.id.tabIcon)
                        ?.setImageResource(R.drawable.fav_tab)
                    tab.customView?.findViewById<TextView>(R.id.tabTitle)?.setText(tr("Favoritos"))

                }
                3 -> {
                    tab.setCustomView(R.layout.custom_item_tab)
                    tab.customView?.findViewById<ImageView>(R.id.tabIcon)
                        ?.setImageResource(R.drawable.estreno_estrella)
                    tab.customView?.findViewById<TextView>(R.id.tabTitle)?.setText(tr("Estrenos"))
                }
                4 -> {
                    tab.setCustomView(R.layout.custom_item_tab)
                    tab.customView?.findViewById<ImageView>(R.id.tabIcon)
                        ?.setImageResource(R.drawable.ajustes_icon)
                    tab.customView?.findViewById<TextView>(R.id.tabTitle)?.setText(tr("Ajustes"))
                }


            }
            // Change color of the icons
            tab.icon?.colorFilter =
                BlendModeColorFilterCompat.createBlendModeColorFilterCompat(
                    Color.WHITE,
                    BlendModeCompat.SRC_ATOP
                )
        }.attach()

        // Primer inicio: cargar (u omitir) el Client ID de AniList / MyAnimeList
        com.duwongsoftware.NyAnime.Utiles.Seguimiento.DialogoClientId.bienvenida(this)
        // ¿Hay una versión nueva de la app o de las extensiones en GitHub? (una vez por día)
        com.duwongsoftware.NyAnime.Utiles.Actualizaciones.revisarAlIniciar(this)
        // Si la última vez se cerró por un error, se ofrece reportarlo (una sola vez)
        if (com.duwongsoftware.NyAnime.Utiles.RegistroErrores.huboCierreNuevo(this)) {
            AlertDialog.Builder(this, R.style.CustomAlertDialogStyle)
                .setTitle(tr("NyAnime se cerró por un error"))
                .setMessage(tr("¿Querés armar un informe para que se pueda arreglar? Lo ves antes de mandarlo."))
                .setPositiveButton(tr("Ver informe")) { _, _ ->
                    startActivity(android.content.Intent(this, com.duwongsoftware.NyAnime.Actividades.Ajustes.ReporteActivity::class.java)
                        .putExtra("problema", tr("La app se cerró sola.")))
                }
                .setNegativeButton("No", null)
                .show()
        }
    }

    private val onBackPressedCallback: OnBackPressedCallback = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {

            if (com.duwongsoftware.NyAnime.pressedTime + 2000 > System.currentTimeMillis()) {
                finishAndRemoveTask()
            }
            else {

                Toast.makeText(baseContext, tr("Presione otra vez para salir"), Toast.LENGTH_SHORT).show()
            }
            com.duwongsoftware.NyAnime.pressedTime = System.currentTimeMillis()
        }
    }

    private fun checkReadExternalStoragePermission() {
        // Verificar si el permiso ya está otorgado
        if (isReadExternalStoragePermissionGranted()) {
            // Ya tienes el permiso, puedes realizar la acción que requiere el permiso aquí
            // ...
        } else {
            // No tienes el permiso, solicítalo al usuario
            requestReadExternalStoragePermission()
        }
    }

    /** Al volver al inicio (por ejemplo del reproductor) se fija si se consiguió algún logro. */
    override fun onResume() {
        super.onResume()
        lifecycleScope.launch {
            kotlinx.coroutines.delay(3_000) // que no compita con la carga del inicio
            val aviso = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                try { com.duwongsoftware.NyAnime.Utiles.Logros.revisar() } catch (e: Exception) { Log.w("Logros", "No se pudieron revisar", e); null }
            } ?: return@launch
            Toast.makeText(this@MainActivity, aviso, Toast.LENGTH_LONG).show()
        }
    }

    private fun isReadExternalStoragePermissionGranted(): Boolean {
        return ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.READ_EXTERNAL_STORAGE
        ) == PackageManager.PERMISSION_GRANTED
    }

    private fun requestReadExternalStoragePermission() {
        // Solicitar el permiso de "Archivos y contenido multimedia"
        ActivityCompat.requestPermissions(
            this,
            arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE),
            READ_EXTERNAL_STORAGE_PERMISSION_REQUEST_CODE
        )
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        when (requestCode) {
            READ_EXTERNAL_STORAGE_PERMISSION_REQUEST_CODE -> {
                if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                    // El usuario otorgó el permiso, puedes realizar la acción que requiere el permiso aquí
                    // ...
                } else {
                    // El usuario denegó el permiso, muestra un mensaje o toma alguna acción adecuada
                    // ...
                }
            }
        }
    }

}