import org.jetbrains.kotlin.gradle.dsl.JvmTarget

// Reemplazos chiquitos de clases de Android (android.util.Base64 y Log) para que
// el código de las extensiones compile y corra igual en escritorio.
plugins { kotlin("jvm") }

kotlin { compilerOptions { jvmTarget.set(JvmTarget.JVM_17) } }
java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}
