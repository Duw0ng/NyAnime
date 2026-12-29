<div align="center">

<img src="docs/icono.png" alt="NyAnime" width="150" />

# NyAnime

**An anime app for Android and Windows, built around extensions.**
Watch parties · Casting to your TV · Phone and PC sync · AniList and MyAnimeList tracking

[Español](README.md) · **English**

[Download](https://github.com/Duw0ng/NyAnime/releases/latest) ·
[Create an extension](docs/EXTENSIONS.md)

</div>

---

## What it is

NyAnime works like Tachiyomi / Mihon, but for anime: **the app itself isn't tied to any website**. Each site is an extension, and the app does everything else: searching, playing, downloading, tracking your progress and casting to your TV.

**Anyone can write an extension, for a site in any language.** The [guide](docs/EXTENSIONS.md) has a complete example and a glossary of the API.

> **Current language support:** the app is in English and Spanish, but the extensions available today are for Spanish-language sites. You can add other people's extension lists from the app.

## Install

Everything is on the [Releases](https://github.com/Duw0ng/NyAnime/releases/latest) page.

- **Windows (64-bit):** run `NyAnime-….exe`. The player and five extensions are included. The installer isn't signed, so Windows may warn you: choose **More info → Run anyway**.
- **Android 7.0 or later:** install `NyAnime-V….apk`, open it, tap **Extensions** and install the sites you want.

## Screenshots

<div align="center">

<img src="docs/pc-ficha.png" alt="Title page on Windows" width="49%" />
<img src="docs/pc-explorar.png" alt="Explore on Windows" width="49%" />

<img src="docs/android-inicio.png" alt="Home on Android" width="24%" />
<img src="docs/android-ficha.png" alt="Title page on Android" width="24%" />
<img src="docs/android-capitulos.png" alt="Episodes on Android" width="24%" />
<img src="docs/android-explorar.png" alt="Explore on Android" width="24%" />

</div>

## Features

- **English and Spanish**, chosen from your device's language or in the settings.
- **Player** with opening and ending skip, automatic next episode and picture-in-picture, plus brightness and volume gestures, speed and screen lock on Android. If a server or a whole site fails, it carries on with another one.
- **Downloads** for offline viewing, including automatic downloads of new episodes.
- **Watch parties** across phones and PCs, online or on your Wi-Fi, with chat, reactions and voting. No account needed.
- **Casting** to Chromecast, LG webOS and DLNA TVs.
- **Sync** between your devices, encrypted, plus using your phone as a remote for the PC.
- **AniList and MyAnimeList** tracking.
- **Library** with favourites, history, custom lists, statistics, achievements and backups.
- **Custom colours** (Android 11 or later, and Windows) and a “continue watching” home screen widget on Android.
- **On Windows:** screenshots and clips, an always-on-top mini player and Discord status.

## Build

You need an up-to-date Android Studio, JDK 17 and Android SDK 35.

- **Android:** open the folder in Android Studio and choose **Build → Assemble Project**.
- **Windows:** run `escritorio/abrir.bat` to build and open the app, or `escritorio/instalador.bat` to make the installer.

## Disclaimer

NyAnime **doesn't host or distribute any video**. It only shows what third-party websites publish, through extensions each user installs. All content belongs to its respective owners.
