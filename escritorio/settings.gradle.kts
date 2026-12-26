// NyAnime para escritorio (Windows / Linux / macOS) con Compose Multiplatform.
// Reusa el código de la versión Android que está en la carpeta de arriba:
//  - la API de extensiones (../fuente-api) se compila tal cual como librería JVM
//  - cada extensión (../extension-*) se compila tal cual como un .jar
pluginManagement {
    repositories {
        gradlePluginPortal()
        google()
        mavenCentral()
    }
}
// Para el instalador: Gradle baja solo un JDK completo (con jpackage) si la PC no tiene uno
plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version "0.9.0"
}

dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "NyAnime-Escritorio"

include(":api", ":compat-android", ":salas", ":app")

// Una extensión de escritorio por cada carpeta extension-* del proyecto Android.
// Gradle necesita una carpeta por proyecto: se crean solas en extensiones/<nombre>.
file("..").listFiles { f -> f.isDirectory && f.name.startsWith("extension-") }
    ?.sortedBy { it.name }
    ?.forEach { carpeta ->
        val dir = file("extensiones/${carpeta.name}").apply { mkdirs() }
        include(":${carpeta.name}")
        project(":${carpeta.name}").projectDir = dir
    }
