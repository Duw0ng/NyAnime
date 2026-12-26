@echo off
rem Compila NyAnime para escritorio y deja el resultado en compilar.log
rem Uso: compilar.bat [tareas de gradle]   (por defecto: compila todo sin abrir la app)
cd /d "%~dp0"
if "%JAVA_HOME%"=="" (
  if exist "C:\Program Files\Android\Android Studio\jbr\bin\java.exe" set "JAVA_HOME=C:\Program Files\Android\Android Studio\jbr"
)
set TAREAS=%*
if "%TAREAS%"=="" set TAREAS=:app:compileKotlin :app:copiarExtensiones
echo [%date% %time%] gradlew %TAREAS% > compilar.log
call gradlew.bat %TAREAS% --console=plain >> compilar.log 2>&1
echo. >> compilar.log
echo CODIGO DE SALIDA: %ERRORLEVEL% >> compilar.log
