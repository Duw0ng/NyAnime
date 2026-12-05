package com.duwongsoftware.NyAnime.Fragmentos

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.duwongsoftware.NyAnime.Adaptadores.Recyclers.RecyclerView_Estrenos
import com.duwongsoftware.NyAnime.R
import com.duwongsoftware.NyAnime.Utiles.HorarioAnime
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.htmlunit.BrowserVersion
import org.htmlunit.WebClient
import org.htmlunit.html.HtmlPage
import org.json.JSONArray
import java.text.SimpleDateFormat
import java.util.*

class NewEstrenosFragment2 : Fragment() {

    private lateinit var recyclerViewList: List<RecyclerView?>
    private lateinit var progressBar: ProgressBar
    private lateinit var Cargando: TextView

    override fun onCreateView(
        inflater: LayoutInflater, container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        return inflater.inflate(R.layout.new_fragment_estrenos, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        recyclerViewList = listOf(
            view.findViewById(R.id.EstrenosListaDia1),
            view.findViewById(R.id.EstrenosListaDia2),
            view.findViewById(R.id.EstrenosListaDia3),
            view.findViewById(R.id.EstrenosListaDia4),
            view.findViewById(R.id.EstrenosListaDia5),
            view.findViewById(R.id.EstrenosListaDia6),
            view.findViewById(R.id.EstrenosListaDia7)
        )

        val scrollView: ScrollView = view.findViewById(R.id.Terminado)
        progressBar = view.findViewById(R.id.progressBar) // Inicialización de la ProgressBar
        Cargando = view.findViewById<TextView>(R.id.Cargando)
        scrollView.isVisible = false

        val exceptionHandler = CoroutineExceptionHandler { _, throwable ->
            throwable.printStackTrace()
            showErrorToast()
        }

        lifecycleScope.launch(Dispatchers.IO + exceptionHandler) {
            try {
                val data = cargarDatos()
                withContext(Dispatchers.Main) {
                    scrollView.isVisible = true
                    progressBar.isVisible = false
                    Cargando.isVisible = false
                    mostrarDatosEnUI(data)
                }
            } catch (e: Exception) {
                e.printStackTrace()
                showErrorToast()
            }
        }
    }

    /**
     * 1) AniList / Jikan (HorarioAnime): esta semana y la siguiente, con día, hora y episodio.
     * 2) Si las dos APIs fallan, se usa el calendario viejo de chibiotaku.
     */
    private suspend fun cargarDatos(): List<List<NewEstrenosFragment2.Anime>> {
        estado(15, "Buscando la programación de la semana")
        val programacion = try {
            HorarioAnime.obtenerProgramacion(semanas = 2)
        } catch (e: Exception) {
            e.printStackTrace()
            emptyList()
        }

        if (programacion.isNotEmpty()) {
            estado(90, "Datos casi cargados...")
            val dias = arrayOf(
                DiaSemana.DOMINGO, DiaSemana.LUNES, DiaSemana.MARTES, DiaSemana.MIERCOLES,
                DiaSemana.JUEVES, DiaSemana.VIERNES, DiaSemana.SABADO
            )
            val animes = programacion.map {
                Anime(
                    dato0 = it.Titulo,
                    dato3 = "${it.Episodio} · ${it.fecha}",
                    dato5 = dias[it.diaSemana],
                    dato6 = it.Imagen,
                    hora = it.hora
                )
            }
            return filtrarPorDiasDeSemana(animes)
        }

        estado(20, "Probando servidor alternativo")
        return cargarDatosChibiotaku()
    }

    /** Actualiza la barra y el texto de carga desde cualquier hilo. */
    private suspend fun estado(progreso: Int, texto: String) = withContext(Dispatchers.Main) {
        progressBar.progress = progreso
        Cargando.text = texto
    }

    private suspend fun cargarDatosChibiotaku(): List<List<NewEstrenosFragment2.Anime>> {
        val webClient = WebClient(BrowserVersion.CHROME)
        webClient.options.isThrowExceptionOnScriptError = false
        webClient.options.isThrowExceptionOnFailingStatusCode = false
        webClient.options.isCssEnabled = false
        webClient.options.isJavaScriptEnabled = true
        estado(10, "Conectandose al servidor")

        val url = "https://chibiotaku.com/calendario-anime/" // URL de la página web
        val page: HtmlPage = webClient.getPage(url)
        estado(25, "Descifrando los datos")
        val javascriptCode = """
function obtenerDatos(lista) {
  const datosObtenidos = [];

  for (const objeto of lista) {
    const dato0 = obtenerContenidoEntreComillas(objeto[0]);
    const dato3 = objeto[3];
    const dato5 = objeto[5];
    const dato6 = objeto[6];

    datosObtenidos.push({ dato0, dato3, dato5, dato6 });
  }

  return JSON.stringify(datosObtenidos);
}

// Llamada a la función para obtener los datos de la lista
const datosObtenidos = obtenerDatos(anime);

function obtenerContenidoEntreComillas(cadena) {
  const primerComilla = cadena.indexOf('"');
  const segundoComilla = cadena.indexOf('"', primerComilla + 1);

  return cadena.substring(primerComilla + 1, segundoComilla);
}
const resultado = datosObtenidos.toString();
resultado
            """
        estado(45, "Datos descifrados, Extrayendo...")
        try {
            // Ejecutar el JavaScript en la página
            webClient.waitForBackgroundJavaScript(2000)
            webClient.waitForBackgroundJavaScript(2000)
            estado(67, "Ordenando los datos")
            val result = page.executeJavaScript(javascriptCode).javaScriptResult

            val jsonString = result?.toString() ?: ""
            estado(85, "Cargando datos")
            webClient.close()
            val listaTotalAnimes = obtenerDatos(parsearJson(jsonString))

            estado(90, "Datos casi cargados...")


            return filtrarPorDiasDeSemana(listaTotalAnimes)
        } catch (e: Exception) {
            e.printStackTrace()
        }
        return emptyList()
    }

    private fun mostrarDatosEnUI(data: List<List<NewEstrenosFragment2.Anime>>) {
        for (i in 0 until data.size) {
            val recyclerView = recyclerViewList[i]
            recyclerView?.layoutManager = GridLayoutManager(context, 1, GridLayoutManager.HORIZONTAL, false)
            recyclerView?.adapter = RecyclerView_Estrenos(requireContext(), data[i])
        }
    }

    private fun showErrorToast() {
        Toast.makeText(context, "Error al cargar datos.", Toast.LENGTH_SHORT).show()
    }

    data class Anime(
        val dato0: String,
        val dato3: String,
        val dato5: DiaSemana,
        val dato6: String,
        val hora: String
    )

    enum class DiaSemana {
        LUNES, MARTES, MIERCOLES, JUEVES, VIERNES, SABADO, DOMINGO
    }

    private fun parsearJson(jsonString: String): List<Array<String>> {
        val jsonArray = JSONArray(jsonString)

        val listaDeObjetos = mutableListOf<Array<String>>()
        for (i in 0 until jsonArray.length()) {
            val jsonObject = jsonArray.getJSONObject(i)
            val objeto = arrayOf(
                jsonObject.optString("dato0"),
                jsonObject.optString("dato3"),
                jsonObject.optString("dato5"),
                jsonObject.optString("dato6")
            )
            listaDeObjetos.add(objeto)
        }

        return listaDeObjetos
    }

    private fun obtenerDatos(lista: List<Array<String>>): List<Anime> {
        val datosObtenidos = mutableListOf<Anime>()

        for (objeto in lista) {
            val dato0 = obtenerContenidoEntreComillas(objeto[0])
            val dato3 = objeto[1]
            val dato5 = obtenerDiaSemana(obtenerFechaFormateada(objeto[2]))
            val dato6 = objeto[3].substringAfter("src=\"").substringBefore("\"")
            val hora = obtenerHora(objeto[2])

            datosObtenidos.add(Anime(dato0, dato3, dato5, dato6, hora))
        }

        return datosObtenidos
    }

    fun obtenerFechaFormateada(fechaString: String): String {
        val meses = arrayOf(
            "enero", "febrero", "marzo", "abril", "mayo", "junio", "julio", "agosto",
            "septiembre", "octubre", "noviembre", "diciembre"
        )
        val diasSemana = arrayOf(
            "domingo", "lunes", "martes", "miercoles", "jueves", "viernes", "sabado"
        )

        // Definimos el patrón para analizar la fecha sin la zona horaria
        val patron = "MMMM dd yyyy HH:mm:ss"
        val formatoFecha = SimpleDateFormat(patron, Locale("es", "ES"))

        // Parseamos la fecha
        val fecha = formatoFecha.parse(fechaString.substringBefore(" a.").replace(",", "").trim())

        val calendar = Calendar.getInstance()
        calendar.time = fecha!!

        val diaSemana = diasSemana[calendar.get(Calendar.DAY_OF_WEEK) - 1]
        val mes = meses[calendar.get(Calendar.MONTH)]
        val hora = SimpleDateFormat("hh:mm a", Locale.US).format(fecha)

        val fechaFormateada = "$diaSemana, ${calendar.get(Calendar.DAY_OF_MONTH)} de $mes $hora"
        return fechaFormateada
    }

    fun obtenerHora(fechaString: String): String {
        val meses = arrayOf(
            "enero", "febrero", "marzo", "abril", "mayo", "junio", "julio", "agosto",
            "septiembre", "octubre", "noviembre", "diciembre"
        )
        val diasSemana = arrayOf(
            "domingo", "lunes", "martes", "miercoles", "jueves", "viernes", "sabado"
        )

        // Definimos el patrón para analizar la fecha sin la zona horaria
        val patron = "MMMM dd yyyy HH:mm:ss"
        val formatoFecha = SimpleDateFormat(patron, Locale("es", "ES"))

        // Parseamos la fecha
        val fecha = formatoFecha.parse(fechaString.substringBefore(" a.").replace(",", "").trim())

        val calendar = Calendar.getInstance()
        calendar.time = fecha!!

        val diaSemana = diasSemana[calendar.get(Calendar.DAY_OF_WEEK) - 1]
        val mes = meses[calendar.get(Calendar.MONTH)]
        val hora = SimpleDateFormat("hh:mm a", Locale.US).format(fecha)

        val fechaFormateada = "$diaSemana, ${calendar.get(Calendar.DAY_OF_MONTH)} de $mes $hora"
        return hora
    }

    private fun obtenerContenidoEntreComillas(cadena: String): String {
        return cadena.substringAfter("\"").substringBefore("\"")
    }

    private fun obtenerDiaSemana(cadena: String): NewEstrenosFragment2.DiaSemana {
        // Aquí implementa la lógica para obtener el día de la semana según la cadena proporcionada.
        // Puedes usar condiciones if-else o un when para determinar el día de la semana.
        // Por ejemplo:
        return when {
            cadena.contains("lunes", ignoreCase = true) -> NewEstrenosFragment2.DiaSemana.LUNES
            cadena.contains("martes", ignoreCase = true) -> NewEstrenosFragment2.DiaSemana.MARTES
            cadena.contains("miercoles", ignoreCase = true) -> NewEstrenosFragment2.DiaSemana.MIERCOLES
            cadena.contains("jueves", ignoreCase = true) -> NewEstrenosFragment2.DiaSemana.JUEVES
            cadena.contains("viernes", ignoreCase = true) -> NewEstrenosFragment2.DiaSemana.VIERNES
            cadena.contains("sabado", ignoreCase = true) -> NewEstrenosFragment2.DiaSemana.SABADO
            cadena.contains("domingo", ignoreCase = true) -> NewEstrenosFragment2.DiaSemana.DOMINGO
            else -> NewEstrenosFragment2.DiaSemana.LUNES // Valor por defecto si no se encuentra el día de la semana.
        }
    }

    private fun filtrarPorDiasDeSemana(animes: List<Anime>): List<List<Anime>> {
        val diasSemana = arrayOf(DiaSemana.DOMINGO, DiaSemana.LUNES, DiaSemana.MARTES, DiaSemana.MIERCOLES, DiaSemana.JUEVES, DiaSemana.VIERNES, DiaSemana.SABADO)

        val animesPorDia = Array(diasSemana.size) { diaSemana ->
            animes.filter { it.dato5 == diasSemana[diaSemana] }
        }.toList()

        return animesPorDia
    }
}