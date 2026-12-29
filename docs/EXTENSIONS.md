# Creating an extension for NyAnime

[Español](../README.md#-crear-una-extensión) · **English**

NyAnime ships the player, downloads, tracking, watch parties and casting. Each website is a separate **extension**: a small Kotlin module that tells the app how to search a site, read a title page, list episodes and find the video.

You can write one for a site in **any language**. One module gives you both versions:

| Platform | You get | How users install it |
|---|---|---|
| Android | an `.apk` | From your list or by hand, then **Extensions → Trust** |
| Windows | a `.jar` | From your list or with **Settings → Add .jar**, then mark it as trusted |

> **Good to know:** the names in the API are in Spanish. You don't need to speak it: every name you'll use is translated [below](#api-glossary). Your extension's titles, synopses and filters appear exactly as you return them, in your site's language.

## What you need

- Android Studio, up to date
- JDK 17
- Android SDK 35
- Basic Kotlin, and CSS selectors (pages are parsed with [Jsoup](https://jsoup.org))

## Steps

1. **Clone the project**

   ```bash
   git clone https://github.com/Duw0ng/NyAnime.git
   ```

2. **Copy the template.** Duplicate `extension-plantilla` as `extension-mysite`, and add this to `settings.gradle`:

   ```groovy
   include ':extension-mysite'
   ```

3. **Set the package and version** in `extension-mysite/build.gradle`. Use a package of your own, and rename the folders under `src/main/java` and the `package` line of both `.kt` files to match.

   ```groovy
   ext.extension = [paquete: 'com.example.nyanime.mysite', version: 1]
   ```

4. **Set the name and class** in `src/main/AndroidManifest.xml`. Leave the rest as it is, including `Marcador`, which is how the app recognises the APK.

   ```xml
   android:label="NyAnime: My Site"
   ...
   <meta-data android:name="nyanime.extension.clase" android:value=".MySiteSource" />
   ```

5. **Write the source** (see the example).

6. **Build it**

   ```bash
   # Android  ->  extension-mysite/build/outputs/apk/debug/
   ./gradlew :extension-mysite:assembleDebug

   # Windows  ->  escritorio/extensiones/extension-mysite/build/libs/extension-mysite.jar
   cd escritorio
   ./gradlew :extension-mysite:jar
   ```

   On Windows, use `gradlew.bat` instead of `./gradlew`.

7. **Test it.** Install it, trust it, and tap **Test** in the extensions screen. It runs your source and shows what worked and what didn't.

## Example

The selectors are made up: replace them with the ones from your site.

```kotlin
package com.example.nyanime.mysite

import com.duwongsoftware.nyanime.api.EpisodioFuente
import com.duwongsoftware.nyanime.api.FichaAnime
import com.duwongsoftware.nyanime.api.Fuente
import com.duwongsoftware.nyanime.api.RedFuente
import com.duwongsoftware.nyanime.api.ResultadoBusqueda
import com.duwongsoftware.nyanime.api.Servidor
import java.net.URLEncoder

object MySiteSource : Fuente {
    override val id = "mysite"            // short, unique, never change it: it's saved in users' history
    override val nombre = "My Site"       // display name
    override val dominio = "example.com"  // without https://
    override val idioma = "en"            // content language: "en", "es", "pt", "fr"...

    // Search
    override fun buscar(texto: String): List<ResultadoBusqueda> {
        val query = URLEncoder.encode(texto, "UTF-8")
        val page = RedFuente.conectar("https://$dominio/search?q=$query").get()
        return page.select(".card").mapNotNull { card ->
            val link = card.selectFirst("a[href]")?.absUrl("href") ?: return@mapNotNull null
            ResultadoBusqueda(
                titulo = card.selectFirst(".title")?.text().orEmpty(),
                urlAnime = link,
                imagen = card.selectFirst("img")?.absUrl("src").orEmpty(),
                fuente = id
            )
        }
    }

    // Title page
    override fun ficha(urlAnime: String): FichaAnime {
        val page = RedFuente.conectar(urlAnime).get()
        return FichaAnime(
            titulo = page.selectFirst("h1")?.text().orEmpty(),
            urlAnime = urlAnime,
            imagen = page.selectFirst(".cover img")?.absUrl("src").orEmpty(),
            sinopsis = page.selectFirst(".synopsis")?.text().orEmpty(),
            generos = page.select(".genres a").map { it.text() },
            fuente = id
        )
    }

    // Episodes, from 1 onwards
    override fun episodios(urlAnime: String): List<EpisodioFuente> =
        RedFuente.conectar(urlAnime).get().select(".episodes a[href]").mapNotNull { a ->
            val number = Regex("\\d+").findAll(a.text()).lastOrNull()?.value?.toIntOrNull()
                ?: return@mapNotNull null
            EpisodioFuente(number, a.absUrl("href"), titulo = "Episode $number")
        }.sortedBy { it.numero }

    // Direct .m3u8 / .mp4 link, or null to let the app try the servers below
    override fun video(urlEpisodio: String): String? = null

    // Embedded players: the app extracts the video from the ones it knows
    override fun servidores(urlEpisodio: String): List<Servidor> =
        RedFuente.conectar(urlEpisodio).get().select("iframe[src]")
            .map { Servidor(nombre = it.attr("title").ifBlank { "Server" }, url = it.absUrl("src")) }
}
```

## API glossary

The full contract is in [`Fuente.kt`](../fuente-api/src/main/java/com/duwongsoftware/nyanime/api/Fuente.kt).

**Required**

| Name | Meaning |
|---|---|
| `Fuente` | Source: the interface you implement |
| `id`, `nombre`, `dominio` | Id, display name, domain |
| `buscar(texto)` | Search by text |
| `ficha(urlAnime)` | Title page details |
| `episodios(urlAnime)` | Episode list |
| `video(urlEpisodio)` | Direct video link, or `null` |

**Optional** (if you skip one, the app hides that section)

| Name | Meaning |
|---|---|
| `idioma` | Content language. Defaults to `"es"`, so **set it** |
| `servidores(urlEpisodio)` | Embedded players to try. Needed if `video` returns `null` |
| `encabezadosVideo(urlEpisodio)` | HTTP headers for the player, such as `Referer` |
| `recientes()`, `destacados()`, `populares(pagina)` | Latest, featured, popular |
| `horario()` | Airing schedule |
| `generos()`, `porGenero(genero, pagina)` | Genres, titles in a genre |
| `directorio(filtros, pagina)` | Full catalogue, by page |
| `preparar()` | Runs once at start-up, for example to get cookies |

**Data classes**

| Class | Fields |
|---|---|
| `ResultadoBusqueda` (search result) | `titulo` title · `urlAnime` link · `imagen` cover · `tipo` type · `estado` status · `sinopsis` synopsis · `estudio` studio · `fuente` your `id` |
| `FichaAnime` (title details) | the above, plus `generos` genres · `totalEpisodios` episode count · `datos` extra label/value pairs · `relacionados` related titles |
| `EpisodioFuente` (episode) | `numero` number · `urlEpisodio` link · `titulo` title |
| `Servidor` (server) | `nombre` name · `url` |
| `FabricaFuentes` (factory) | `crear()` returns several sources, for a site available in more than one language |

**Values the app recognises.** `tipo` and `estado` are free text, but the app's own labels and filters look for these Spanish words:

| Field | Value | Meaning |
|---|---|---|
| `tipo` | `Serie` · `Película` · `OVA` | Series · Movie · OVA |
| `estado` | `En emision` · `Concluido` · `Por estrenar` | Airing · Finished · Upcoming |

## Filters

If the site has its own filters, also implement [`FuenteConFiltros`](../fuente-api/src/main/java/FuenteConFiltros.kt). `filtros()` returns the sections to show, and `buscarConFiltros(texto, filtros, pagina)` runs the search. The app shows your labels as they are.

## Tips

- **Request pages with `RedFuente.conectar(url)`.** It sets the user agent and timeout. Add `.referrer("https://...")` if the site needs it.
- **Is the page empty in Jsoup?** The site builds it with JavaScript. First look in your browser's Network tab for a JSON request you can call directly. If there isn't one, use the app's built-in browser, which is slower: `Herramientas.navegador?.html(url, esperarA = ".episodes")`.
- **Throw an exception with a clear message when something fails**, instead of returning half the data. The app uses it to tell users whether the site or the extension is the problem.
- **All functions run in the background**, so you can make network calls directly.
- **Don't bundle Jsoup, Kotlin or `org.json`**: the app provides them.
- **For the Windows version, avoid Android classes.** Only `android.util.Log` and `android.util.Base64` are available there.

## Sharing it

Open a pull request here to propose adding your extension to the project, or publish your own **list**, so that people can install and update your extensions from inside the app.

### Publishing a list

1. In your own GitHub repository, create a release with your `.apk` and `.jar` files and an `index.json`:

   ```json
   {
     "extensiones": [
       {
         "paquete": "com.example.nyanime.mysite",
         "nombre": "My Site",
         "versionCode": 1,
         "apk": "mysite-v1.apk",
         "idioma": "en"
       }
     ],
     "windowsExtensiones": [
       {
         "paquete": "com.example.nyanime.mysite",
         "nombre": "My Site",
         "version": "1.1",
         "api": 2,
         "archivo": "mysite-v1.jar",
         "sha256": "the SHA-256 of the .jar, in lowercase",
         "idioma": "en"
       }
     ]
   }
   ```

   - Leave out either section if you don't publish for that platform.
   - On Windows, `version` is always `1.` followed by the version in `build.gradle`: version 3 is `"1.3"`.
   - `sha256` is required for the `.jar` and optional for the `.apk`. Get it with `certutil -hashfile mysite-v1.jar SHA256` on Windows, or `sha256sum` on Linux.

2. Tell people to add `your-user/your-repo` in the extensions screen, under **Other people's lists**. You can also host the files elsewhere: any `https` link to a `.json` works, with the files in the same folder.

For an update, create a new release with all the files. The app always reads the latest one.

### Good to know

- **Raise `version` with every update.**
- **Always sign the APK with the same key.** If the signature changes, Android won't install the update.
- On Windows, users are asked to trust the extension again whenever the `.jar` changes.

Extensions run code inside the app, so users should only trust ones from people they know. Publishing your source code helps.

Questions or problems? [Open an issue](https://github.com/Duw0ng/NyAnime/issues), in English or Spanish.
