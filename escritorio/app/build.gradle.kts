import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.security.MessageDigest
import java.util.Properties
import org.jetbrains.compose.desktop.application.dsl.TargetFormat
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    kotlin("jvm")
    id("org.jetbrains.compose")
    id("org.jetbrains.kotlin.plugin.compose")
}

kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

val versionApp = "1.4.0"

// Client ID de MyAnimeList: está en el local.properties de Android, que no se sube a GitHub (ver app/build.gradle)
val clienteMal = Properties().apply {
    val archivo = rootDir.resolve("../local.properties")
    if (archivo.exists()) archivo.inputStream().use { load(it) }
}.getProperty("mal.clientId").orEmpty().trim()

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)
    implementation(project(":api"))
    implementation(project(":salas"))
    // Prestados a las extensiones (igual que en Android): Base64/Log de Android y org.json
    implementation(project(":compat-android"))
    implementation("org.json:json:20240303")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.10.2")
    // Reproductor: usa el motor de VLC que viene con la app (ver copiarVlc)
    implementation("uk.co.caprica:vlcj:4.8.3")
    // Transmitir a la tele: servidor local para el televisor y WebSocket para LG webOS
    implementation("org.nanohttpd:nanohttpd:2.3.1")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("com.google.zxing:core:3.5.3")
}

// Extensiones que vienen con la app (las mismas que se publican para Android)
val noIncluir = setOf("extension-plantilla", "extension-tioanime")
val extensionesIncluidas = rootProject.subprojects.filter { it.name.startsWith("extension-") && it.name !in noIncluir }
val recursos = layout.buildDirectory.dir("recursos-app")

val copiarExtensiones by tasks.registering(Sync::class) {
    group = "nyanime"
    description = "Copia los .jar de las extensiones a los recursos de la app"
    extensionesIncluidas.forEach { from(it.tasks.named("jar")) }
    into(recursos.map { it.dir("common/extensiones") })
}

// ---------------------------------------------------------------- motor de VLC incluido (Windows de 64 bits)
// Se baja una sola vez el .zip oficial de VideoLAN (queda en la carpeta de Gradle del usuario, no en el repo), se
// comprueba su SHA-256 y se copia a los recursos lo que hace falta para reproducir: así no hay que instalar VLC.
// Para cambiar de versión: poner la versión nueva y el SHA-256 que publica get.videolan.org.
val versionVlc = "3.0.24"
val sha256Vlc = "fcf30850371ad10c9373cc4f0f4501e7dee49e3e9ae9f20c72fb2661a1ca6323"
val zipVlc = gradle.gradleUserHomeDir.resolve("nyanime/vlc-$versionVlc-win64.zip")
val enWindows = System.getProperty("os.name").startsWith("Windows")

fun sha256(archivo: File): String {
    val resumen = MessageDigest.getInstance("SHA-256")
    archivo.inputStream().use { entrada ->
        val buffer = ByteArray(1 shl 16)
        while (true) {
            val n = entrada.read(buffer)
            if (n < 0) break
            resumen.update(buffer, 0, n)
        }
    }
    return resumen.digest().joinToString("") { b -> "%02x".format(b) }
}

val descargarVlc by tasks.registering {
    group = "nyanime"
    description = "Baja el VLC oficial (una sola vez) y comprueba que sea el original"
    onlyIf { enWindows }
    outputs.file(zipVlc)
    outputs.upToDateWhen { zipVlc.exists() && sha256(zipVlc) == sha256Vlc }
    doLast {
        zipVlc.parentFile.mkdirs()
        val parcial = File(zipVlc.path + ".parcial")
        val ruta = "vlc/$versionVlc/win64/vlc-$versionVlc-win64.zip"
        val cliente = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).build()
        val errores = mutableListOf<String>()
        for (link in listOf("https://download.videolan.org/pub/videolan/$ruta", "https://get.videolan.org/$ruta")) {
            try {
                logger.lifecycle("Bajando VLC $versionVlc (unos 80 MB, solo la primera vez)...")
                val r = cliente.send(HttpRequest.newBuilder(URI(link)).build(), HttpResponse.BodyHandlers.ofFile(parcial.toPath()))
                check(r.statusCode() == 200) { "HTTP ${r.statusCode()}" }
                check(sha256(parcial) == sha256Vlc) { "el archivo bajado no es el original (SHA-256 distinto)" }
                zipVlc.delete()
                check(parcial.renameTo(zipVlc)) { "no se pudo guardar $zipVlc" }
                return@doLast
            } catch (e: Exception) {
                errores += "$link: ${e.message ?: e}"
                parcial.delete()
            }
        }
        throw GradleException("No se pudo bajar VLC:\n" + errores.joinToString("\n"))
    }
}

val copiarVlc by tasks.registering(Sync::class) {
    group = "nyanime"
    description = "Copia el motor de VLC a los recursos de la app"
    onlyIf { enWindows }
    dependsOn(descargarVlc)
    from(zipTree(zipVlc)) {
        include("*/libvlc.dll", "*/libvlccore.dll", "*/vlc.exe", // vlc.exe: para guardar clips
            "*/plugins/**", "*/COPYING.txt", "*/AUTHORS.txt", "*/THANKS.txt")
        // La ventana propia de VLC y sus agregados: NyAnime no los usa
        exclude("*/plugins/gui/**", "*/plugins/lua/**", "*/plugins/visualization/**")
        eachFile { relativePath = RelativePath(true, *relativePath.segments.drop(1).toTypedArray()) }
        includeEmptyDirs = false
    }
    // Gradle no nota los cambios en la lista de arriba: al cambiarla, subir este número
    inputs.property("partesVlc", 2)
    into(recursos.map { it.dir("windows-x64/vlc") })
}

// JDK completo (Temurin 21) para armar el instalador: el de Android Studio no trae jpackage/jmods
val jdkEmpaquetado = javaToolchains.launcherFor {
    languageVersion.set(JavaLanguageVersion.of(21))
    vendor.set(JvmVendorSpec.ADOPTIUM)
}

compose.desktop {
    application {
        mainClass = "com.duwongsoftware.nyanime.escritorio.MainKt"
        javaHome = jdkEmpaquetado.get().metadata.installationPath.asFile.absolutePath
        jvmArgs += listOf("-Dfile.encoding=UTF-8", "-Dnyanime.version=$versionApp", "-Dnyanime.mal=$clienteMal")

        nativeDistributions {
            targetFormats(TargetFormat.Exe, TargetFormat.Msi, TargetFormat.Deb)
            packageName = "NyAnime"
            packageVersion = versionApp
            description = "NyAnime para escritorio"
            vendor = "Duwong Software"
            appResourcesRootDir.set(recursos)
            // Todos los módulos de Java: más grande, pero no falta nada (VLC/JNA, red, criptografía)
            includeAllModules = true
            windows {
                iconFile.set(project.file("icono.ico"))
                menu = true
                shortcut = true
                dirChooser = true
                perUserInstall = true
                menuGroup = "NyAnime"
                exePackageVersion = versionApp
                msiPackageVersion = versionApp
                upgradeUuid = "6f1d3c1e-6c55-4a39-9a51-3c1b8f8e2a77"
            }
            linux { iconFile.set(project.file("icono.png")) }
        }
    }
}

// Que "run" y los empaquetados siempre tengan las extensiones y el motor de VLC al día
tasks.matching { it.name == "prepareAppResources" }.configureEach { dependsOn(copiarExtensiones, copiarVlc) }
tasks.matching { it.name == "run" }.configureEach { dependsOn(copiarExtensiones) }

// Modo desarrollo al abrir con "run" (ver Desarrollo.kt)
tasks.withType<JavaExec>().configureEach {
    if (name == "run") systemProperty("nyanime.dev", rootDir.absolutePath)
}
