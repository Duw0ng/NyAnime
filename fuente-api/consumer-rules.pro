# Las extensiones se compilan contra estos nombres: R8 no debe renombrarlos ni quitarlos.
-keep class com.duwongsoftware.nyanime.api.** { *; }
-keep class org.jsoup.** { *; }
-dontwarn org.jsoup.**
# Las extensiones traen su propio Kotlin compilado contra los nombres reales de la librería estándar
-keep class kotlin.** { *; }
-dontwarn kotlin.**
