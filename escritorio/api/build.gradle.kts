import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// La misma API de extensiones que usa Android (../fuente-api), compilada para JVM.
plugins { kotlin("jvm") }

kotlin {
    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_17)
        freeCompilerArgs.add("-Xjvm-default=all")
    }
    sourceSets.getByName("main").kotlin.srcDir(rootProject.file("../fuente-api/src/main/java"))
}
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

dependencies {
    api("org.jsoup:jsoup:1.15.3")
}
