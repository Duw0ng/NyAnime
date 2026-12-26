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

val versionApp = "1.0.9"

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
    // Reproductor: usa el VLC instalado en la PC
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

// JDK completo (Temurin 21) para armar el instalador: el de Android Studio no trae jpackage/jmods
val jdkEmpaquetado = javaToolchains.launcherFor {
    languageVersion.set(JavaLanguageVersion.of(21))
    vendor.set(JvmVendorSpec.ADOPTIUM)
}

compose.desktop {
    application {
        mainClass = "com.duwongsoftware.nyanime.escritorio.MainKt"
        javaHome = jdkEmpaquetado.get().metadata.installationPath.asFile.absolutePath
        jvmArgs += listOf("-Dfile.encoding=UTF-8", "-Dnyanime.version=$versionApp")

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

// Que "run" y los empaquetados siempre tengan las extensiones al día
tasks.matching { it.name == "prepareAppResources" }.configureEach { dependsOn(copiarExtensiones) }
tasks.matching { it.name == "run" }.configureEach { dependsOn(copiarExtensiones) }

// Modo desarrollo al abrir con "run" (ver Desarrollo.kt)
tasks.withType<JavaExec>().configureEach {
    if (name == "run") systemProperty("nyanime.dev", rootDir.absolutePath)
}
