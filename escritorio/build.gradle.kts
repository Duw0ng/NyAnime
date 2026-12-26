import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension

plugins {
    kotlin("jvm") version "2.1.21" apply false
    id("org.jetbrains.compose") version "1.8.2" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.1.21" apply false
}

// Configuración de cada extensión: compila el código de ../extension-x/src/main/java
// (sin Marcador.kt, que es solo para Android) y arma extension-x.jar con sus datos en el manifiesto.
configure(subprojects.filter { it.name.startsWith("extension-") }) {
    apply(plugin = "org.jetbrains.kotlin.jvm")
    val nombreExtension = name
    val origen = rootProject.file("../$nombreExtension")

    extensions.configure<KotlinJvmProjectExtension> {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
            freeCompilerArgs.add("-Xjvm-default=all")
        }
        sourceSets.getByName("main").kotlin.apply {
            srcDir(origen.resolve("src/main/java"))
            exclude("**/Marcador.kt")
        }
    }
    extensions.configure<JavaPluginExtension> {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    dependencies {
        // Igual que en Android: la API, Jsoup, org.json y Kotlin los presta la app
        "compileOnly"(project(":api"))
        "compileOnly"(project(":compat-android"))
        "compileOnly"("org.json:json:20240303")
    }

    // Datos de la extensión, sacados de su AndroidManifest.xml y build.gradle
    val manifiesto = origen.resolve("src/main/AndroidManifest.xml").takeIf { it.exists() }?.readText().orEmpty()
    val gradleAndroid = origen.resolve("build.gradle").takeIf { it.exists() }?.readText().orEmpty()
    val paquete = Regex("""paquete\s*:\s*['"]([^'"]+)['"]""").find(gradleAndroid)?.groupValues?.get(1).orEmpty()
    val version = Regex("""version\s*:\s*(\d+)""").find(gradleAndroid)?.groupValues?.get(1) ?: "1"
    val etiqueta = Regex("""android:label="([^"]+)"""").find(manifiesto)?.groupValues?.get(1).orEmpty()
        .removePrefix("NyAnime:").trim().ifBlank { nombreExtension.removePrefix("extension-") }
    fun meta(clave: String) = Regex("""android:name="${Regex.escape(clave)}"\s+android:value="([^"]+)"""")
        .find(manifiesto)?.groupValues?.get(1).orEmpty()
    val clases = meta("nyanime.extension.clase").split(';').map { it.trim() }.filter { it.isNotEmpty() }
        .joinToString(";") { if (it.startsWith(".")) paquete + it else it }
    val api = meta("nyanime.extension.api").ifBlank { "0" }

    tasks.named<Jar>("jar") {
        archiveFileName.set("$nombreExtension.jar")
        manifest {
            attributes(
                "NyAnime-Paquete" to paquete,
                "NyAnime-Nombre" to etiqueta,
                "NyAnime-Version" to "1.$version",
                "NyAnime-Clase" to clases,
                "NyAnime-Api" to api
            )
        }
    }
}
