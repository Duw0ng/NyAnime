# ===== Reglas R8 de NyAnime =====
# Si algo se rompe solo en la versión con R8, buscá en el Logcat la clase que falta y agregá un -keep acá.

# Stack traces legibles (con mapping.txt se traducen los nombres)
-keepattributes Signature,InnerClasses,EnclosingMethod,*Annotation*,SourceFile,LineNumberTable,Exceptions
-renamesourcefileattribute SourceFile

# --- API de extensiones, Jsoup y Kotlin: vienen de fuente-api/consumer-rules.pro ---

# --- Clases propias que se guardan o leen por nombre ---
# Entidades de Room y modelos (por si algo los lee por reflexión o se pasan como Serializable)
-keep class com.duwongsoftware.NyAnime.Clases.** { *; }
# Workers: WorkManager los crea por nombre de clase
-keep class * extends androidx.work.ListenableWorker { <init>(android.content.Context, androidx.work.WorkerParameters); }
-keepnames class * implements java.io.Serializable
-keepclassmembers class * implements java.io.Serializable {
    static final long serialVersionUID;
    private static final java.io.ObjectStreamField[] serialPersistentFields;
    private void writeObject(java.io.ObjectOutputStream);
    private void readObject(java.io.ObjectInputStream);
    java.lang.Object writeReplace();
    java.lang.Object readResolve();
}

# --- HtmlUnit (usa reflexión en todos lados) y sus dependencias ---
-keep class org.htmlunit.** { *; }
-keep class org.apache.** { *; }
-keep class org.w3c.** { *; }
-keep class org.xml.** { *; }
-dontwarn org.htmlunit.**
-dontwarn org.apache.**
-dontwarn org.eclipse.jetty.**
-dontwarn org.slf4j.**
-dontwarn org.brotli.**
-dontwarn javax.**
-dontwarn java.awt.**
-dontwarn java.beans.**
-dontwarn java.lang.management.**
-dontwarn javax.xml.**
-dontwarn com.google.errorprone.annotations.**

# --- Socket.io / OkHttp / Picasso ---
-keep class io.socket.** { *; }
-dontwarn io.socket.**
-dontwarn okhttp3.**
-dontwarn okio.**
-dontwarn com.squareup.okhttp.**

# --- Jackson ---
-keep class com.fasterxml.jackson.** { *; }
-dontwarn com.fasterxml.jackson.**
