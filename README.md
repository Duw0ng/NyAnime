# NyAnime

App de Android para ver anime, armada como **base para extensiones** (al estilo Tachiyomi / Mihon):
la app no trae ninguna web adentro; cada sitio es una extensión que se instala como un APK aparte.

## Qué tiene

- **Extensiones** instalables: jkanime, AnimeAV1, Henaojara, AnimeFLV, Tioanime (en armado) y una plantilla para hacer nuevas.
- **Explorar** con los filtros reales de cada web (géneros, tipo, estado, año, orden…).
- **Lista de episodios estilo Mihon**: todos juntos, buscar por número, orden ascendente/descendente,
  ocultar vistos, selección múltiple (marcar vistos / no vistos / descargar) y botón *Continuar*.
- **Extractores propios de servidores**: VOE, Streamwish / Vidhide / Lulustream, Mixdrop, MP4Upload,
  Streamtape, Doodstream, Uqload, Mediafire y los reproductores de cada web. Si un servidor falla,
  el reproductor pasa solo al siguiente.
- Reproductor con ExoPlayer (Media3), descargas en segundo plano (HLS → MP4), historial, favoritos,
  recomendaciones y aviso de episodios nuevos. Recuerda qué servidor anduvo mejor en cada web y lo prueba primero.
- **Transmitir a la tele** sin apps de terceros: DLNA (casi cualquier Smart TV) y LG webOS. Los HLS se
  convierten en un solo video para que la tele los acepte, pasa solo al episodio siguiente y tiene
  controles en la notificación y la pantalla bloqueada.
- **Seguimiento en AniList y MyAnimeList**: los episodios que ves se anotan solos en tu lista.
- **Aviso de versiones nuevas** de la app y de las extensiones, leyendo los releases de este repositorio.

## Estructura

| Carpeta | Qué es |
|---|---|
| `app/` | La app |
| `fuente-api/` | Contrato que implementan las extensiones (`Fuente`, `FuenteConFiltros`) |
| `extension-*/` | Cada extensión, se compila como un APK aparte |
| `extensiones-comun.gradle` | Configuración compartida de las extensiones |

## Hacer una extensión nueva

1. Copiá `extension-plantilla` con otro nombre y agregala en `settings.gradle`.
2. Cambiá el paquete y la versión en su `build.gradle` (`ext.extension = [paquete: ..., version: 1]`).
3. Implementá `Fuente` (y `FuenteConFiltros` si la web tiene filtros).
4. Compilá el módulo e instalá el APK: la app lo detecta sola en *Ajustes → Extensiones*.

## Compilar

Abrí el proyecto en Android Studio y usá *Build → Assemble Project*.

## Seguimiento (AniList / MyAnimeList)

Cada servicio necesita un *Client ID* propio de la app (es público, no un secreto). Se crea una vez:

- AniList: <https://anilist.co/settings/developer> → *Create New Client*, Redirect URL `nyanime://anilist`.
- MyAnimeList: <https://myanimelist.net/apiconfig> → *Create ID*, App Type *android*, Redirect URL `nyanime://mal`.

El de AniList va en `app/src/main/java/com/duwongsoftware/NyAnime/Utiles/Seguimiento/ClavesSeguimiento.kt`.
El de MyAnimeList (MAL pide no publicarlo) va en `local.properties`, que no se sube: `MAL_CLIENT_ID=tu_client_id`.

## Publicar una versión

1. Subí `versionCode` / `versionName` en `app/build.gradle` (y `version` en las extensiones que cambiaste).
2. Compilá (*Build → Assemble Project*, o la variante release).
3. `python herramientas/generar_release.py "Qué hay de nuevo"` → arma la carpeta `release/` con los APK e `index.json`.
4. En GitHub: *Releases → Draft a new release*, etiqueta = `versionName`, y subí todo lo de `release/`.

La app lee `index.json` del último release y avisa si hay algo nuevo. Los APK tienen que estar firmados
con la misma clave que la versión instalada, si no Android no deja actualizar.

## Aviso

NyAnime no aloja ningún video: solo muestra lo que publican webs de terceros a través de extensiones.
