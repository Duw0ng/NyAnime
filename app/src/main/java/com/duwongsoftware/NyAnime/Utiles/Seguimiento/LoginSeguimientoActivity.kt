package com.duwongsoftware.NyAnime.Utiles.Seguimiento

import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Recibe la vuelta del navegador después de autorizar NyAnime en AniList (nyanime://anilist)
 * o MyAnimeList (nyanime://mal), guarda el acceso y se cierra.
 */
class LoginSeguimientoActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uri = intent?.data
        val rastreador = when (uri?.host) {
            "anilist" -> AniList
            "mal" -> MyAnimeList
            else -> null
        }
        if (uri == null || rastreador == null) { finish(); return }
        lifecycleScope.launch {
            val mensaje = try {
                withContext(Dispatchers.IO) { rastreador.completarLogin(this@LoginSeguimientoActivity, uri) }
                val quien = rastreador.usuario(this@LoginSeguimientoActivity)?.let { " como $it" }.orEmpty()
                "${rastreador.nombre} conectado$quien. Los episodios que veas se van a anotar solos."
            } catch (e: Exception) {
                "No se pudo conectar ${rastreador.nombre}: ${e.message}"
            }
            Toast.makeText(this@LoginSeguimientoActivity, mensaje, Toast.LENGTH_LONG).show()
            finish()
        }
    }
}
