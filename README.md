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
  recomendaciones y aviso de episodios nuevos.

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

## Aviso

NyAnime no aloja ningún video: solo muestra lo que publican webs de terceros a través de extensiones.
