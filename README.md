<div align="center">

<img src="docs/icono.png" alt="NyAnime" width="150" />

# NyAnime

**Anime en español para Android, armado con extensiones.**
Latino, castellano y subtitulado · Transmisión a la TV · Seguimiento en AniList y MyAnimeList

<br />

![Android](https://img.shields.io/badge/Android-7.0%2B-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-100%25-7F52FF?logo=kotlin&logoColor=white)
![Media3](https://img.shields.io/badge/Reproductor-Media3%20ExoPlayer-1A73E8)
![Extensiones](https://img.shields.io/badge/Extensiones-6-orange)
![Sin anuncios](https://img.shields.io/badge/Anuncios-ninguno-success)

[Descargar](#-instalación) ·
[Funciones](#-funciones) ·
[Extensiones](#-extensiones) ·
[Crear una extensión](#-crear-una-extensión) ·
[Compilar](#-compilar)

</div>

---

## ✨ Qué es

NyAnime es una app de anime **al estilo Tachiyomi / Mihon**: la app no trae ninguna web adentro.
Cada sitio es una **extensión** que se instala como un APK aparte, y la app se encarga del resto:
buscar, mostrar fichas, reproducir, descargar, llevar tu progreso y mandar el episodio a la tele.

Si una web cambia o se cae, se actualiza solo su extensión, no la app entera.

## 📦 Instalación

1. Bajá el APK de **NyAnime** desde la página de [Releases](https://github.com/Duw0ng/NyAnime/releases/latest).
2. Bajá las **extensiones** de las webs que quieras usar (en el mismo release).
3. Instalá todo. La app detecta las extensiones sola en **Ajustes → Extensiones**.

> Después, la app te avisa cuando hay una versión nueva de ella o de tus extensiones.

## 🎯 Funciones

### 📺 Ver

- **Reproductor propio** con Media3 / ExoPlayer: saltar opening y ending, siguiente episodio automático, imagen en imagen.
- **Extractores de servidores propios**: VOE, Streamwish, Vidhide, Lulustream, Mixdrop, MP4Upload, Streamtape, Doodstream, Uqload, Mediafire y los reproductores de cada web.
- **Si un servidor se cae, pasa solo al siguiente.** Además recuerda cuál anduvo mejor en cada web y lo prueba primero.
- **Descargas** en segundo plano (los HLS se guardan como MP4) para ver sin conexión.

### 📋 Organizar

- **Lista de episodios estilo Mihon**: todos juntos, buscar por número, orden ascendente o descendente, ocultar vistos, selección múltiple y botón **Continuar**.
- **Favoritos, historial y “Continuar viendo”.**
- **Aviso de episodios nuevos** de los animes que seguís.
- **Recomendaciones** según lo que ves.
- **Copia de seguridad** de tus datos en un archivo, para pasarlos a otro celular.

### 📡 Transmitir a la TV

Sin apps de terceros:

| | DLNA | LG webOS |
|---|:---:|:---:|
| Funciona con | Casi cualquier Smart TV | Teles LG |
| Pausa, volumen y detener | ✅ | ✅ |
| Barra para adelantar y ±10 s | ✅ | — |
| Seguir donde ibas en el celular | ✅ | ✅* |
| Siguiente episodio automático | ✅ | ✅* |

<sub>* En webOS, cuando el video viene en partes (HLS).</sub>

- Los videos **HLS se convierten en un solo video** para que la tele los acepte.
- **Controles en la notificación y en la pantalla bloqueada**: podés bloquear el celular y seguir manejando la tele.

- **Chromecast / Google TV**: también se detecta en el wifi (función nueva, todavía en prueba).

### 👥 Salas (ver juntos)

- **Mirá el mismo episodio en simultáneo** entre celulares y PC, con chat y reacciones.
- **En tu wifi** funciona sin servidor. Las salas en línea necesitan un servidor propio.

### 🔗 Seguimiento

- **AniList y MyAnimeList**: cada episodio que marcás como visto se anota solo en tu lista. Nunca baja tu progreso y marca el anime como completado al terminarlo.
- El anime se vincula solo si el nombre coincide; si no, se elige a mano desde la ficha.

## 🔌 Extensiones

| Web | Versión | Estado |
|---|:---:|---|
| [JKAnime](https://jkanime.net) | 3 | ✅ Lista |
| [AnimeAV1](https://animeav1.com) | 5 | ✅ Lista |
| [AnimeFLV](https://animeflv.or.at) | 1 | ✅ Lista |
| [Henaojara](https://ww1.henaojara.net) | 2 | ✅ Lista |
| [Latanime](https://latanime.org) — latino y castellano | 1 | ✅ Lista |
| [TioAnime](https://tioanime.com) | 1 | 🚧 En armado |
| Plantilla | — | Base para hacer nuevas |

## 🔧 Crear una extensión

Una extensión es un módulo chico que implementa la interfaz `Fuente` de [`fuente-api`](fuente-api/):

```kotlin
object FuenteMiWeb : Fuente {
    override val id = "miweb"
    override val nombre = "Mi Web"
    override val dominio = "miweb.com"

    override fun buscar(texto: String): List<ResultadoBusqueda> = TODO()
    override fun ficha(urlAnime: String): FichaAnime = TODO()
    override fun episodios(urlAnime: String): List<EpisodioFuente> = TODO()
    override fun video(urlEpisodio: String): String? = null      // o el link directo
    override fun servidores(urlEpisodio: String): List<Servidor> = TODO() // la app los extrae
}
```

Opcionales: `recientes`, `destacados`, `populares`, `horario`, `generos`, `directorio`.
Si la web tiene filtros, implementá también `FuenteConFiltros` y Explorar los muestra tal cual.

**Pasos**

1. Copiá `extension-plantilla` con otro nombre y agregala en `settings.gradle`.
2. En su `build.gradle`, cambiá el paquete y la versión: `ext.extension = [paquete: '...', version: 1]`.
3. En el `AndroidManifest.xml`, poné el nombre visible y la clase de tu fuente.
4. Compilá e instalá el APK: aparece solo en **Ajustes → Extensiones**.

> 💡 Usá `RedFuente.conectar(url)` para pedir páginas y `Herramientas.navegador` si la web necesita JavaScript o tiene protección anti-bots.

## 🔨 Compilar

**Requisitos:** Android Studio actualizado · JDK 17 · Android SDK 35

```bash
git clone https://github.com/Duw0ng/NyAnime.git
```

Abrí la carpeta en Android Studio y usá **Build → Assemble Project**. Se compilan la app y todas las extensiones.
En Windows también podés usar `compilar-android.bat`.

**Versión para Windows** (carpeta `escritorio/`, hecha con Compose Multiplatform; reusa las extensiones de Android):

| Archivo | Qué hace |
|---|---|
| `escritorio/abrir.bat` | Compila y abre la app |
| `escritorio/compilar.bat` | Solo compila (resultado en `compilar.log`) |
| `escritorio/instalador.bat` | Arma el instalador `.exe` en `escritorio/instalador/` |

<details>
<summary><b>📁 Estructura del proyecto</b></summary>

```
NyAnime/
├── app/                        La app
│   └── src/main/java/…/
│       ├── Actividades/        Pantallas (reproductor, ficha, ajustes…)
│       ├── Fragmentos/         Inicio, Explorar, Favoritos…
│       └── Utiles/
│           ├── Extractores/    Sacan el video de cada servidor
│           ├── Fuentes/        Carga de extensiones
│           ├── Seguimiento/    AniList y MyAnimeList
│           ├── Salas/          Ver juntos
│           └── Transmision/    DLNA, LG webOS, Chromecast y el servidor local
├── fuente-api/                 Contrato que implementan las extensiones
├── salas-nucleo/               Salas: código compartido entre Android y PC
├── escritorio/                 Versión para Windows
├── extension-*/                Una carpeta por web (cada una es un APK)
├── extensiones-comun.gradle    Configuración compartida de las extensiones
└── herramientas/               Script para armar los releases
```

</details>

<details>
<summary><b>🔗 Configurar AniList / MyAnimeList</b></summary>

Cada usuario carga su propio *Client ID* al primer inicio (se puede omitir) o en **Ajustes → Seguimiento**.
Queda guardado en su celular: el APK no lleva el de nadie. AniList trae uno por defecto.

| Servicio | Dónde se crea | Redirect URL |
|---|---|---|
| AniList | [anilist.co/settings/developer](https://anilist.co/settings/developer) → *Create New Client* | `nyanime://anilist` |
| MyAnimeList | [myanimelist.net/apiconfig](https://myanimelist.net/apiconfig) → *Create ID* (tipo *android*) | `nyanime://mal` |

</details>

<details>
<summary><b>🚀 Publicar una versión</b></summary>

1. Subí `versionCode` / `versionName` en `app/build.gradle` (y `version` en las extensiones que cambiaste).
2. Compilá con **Build → Assemble Project**.
3. Armá los archivos del release:
   ```bash
   python herramientas/generar_release.py "Qué hay de nuevo"
   ```
   Deja en `release/` los APK con nombres claros y el `index.json` que lee la app.
4. En GitHub: **Releases → Draft a new release**, etiqueta = `versionName`, y subí todo lo de `release/`.

> ⚠️ Los APK tienen que estar firmados con la **misma clave** que la versión instalada; si no, Android no deja actualizar.

</details>

## 📜 Aviso

NyAnime **no aloja ni distribuye ningún video**. Solo muestra lo que publican webs de terceros a través de extensiones
que instala cada usuario. El contenido y sus derechos pertenecen a sus respectivos dueños.

<div align="center">
<sub>Hecho con ❤️ · Sin anuncios</sub>
</div>
