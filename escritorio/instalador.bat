@echo off
rem Arma el instalador de NyAnime para Windows (.exe) y lo deja en la carpeta "instalador".
rem La primera vez Gradle baja un JDK completo (Temurin 21) y WiX: tarda unos minutos.
cd /d "%~dp0"
if "%JAVA_HOME%"=="" (
  if exist "C:\Program Files\Android\Android Studio\jbr\bin\java.exe" set "JAVA_HOME=C:\Program Files\Android\Android Studio\jbr"
)
echo [%date% %time%] Armando el instalador > instalador.log
call gradlew.bat :app:packageExe --console=plain >> instalador.log 2>&1
set CODIGO=%ERRORLEVEL%
if not exist instalador mkdir instalador
copy /y app\build\compose\binaries\main\exe\*.exe instalador\ >> instalador.log 2>&1
echo. >> instalador.log
echo CODIGO DE SALIDA: %CODIGO% >> instalador.log
