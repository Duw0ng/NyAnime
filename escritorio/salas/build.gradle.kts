import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Salas ("ver juntos"): las mismas fuentes que usa Android (../salas-nucleo), compiladas para la PC.
plugins { kotlin("jvm") }

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
    sourceSets.getByName("main").kotlin.srcDir(rootProject.file("../salas-nucleo/src/main/java"))
}
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

dependencies {
    api("com.squareup.okhttp3:okhttp:4.12.0")
    api("org.nanohttpd:nanohttpd-websocket:2.3.1")
    api("org.json:json:20240303")
}

// Prueba de punta a punta: sala local + varios usuarios (salas-prueba.log)
tasks.register<JavaExec>("probar") {
    group = "nyanime"
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("com.duwongsoftware.nyanime.salas.prueba.PruebaSalasKt")
    args(rootProject.file("salas-prueba.log").absolutePath)
}
