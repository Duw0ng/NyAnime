@echo off
rem Compila NyAnime para Android (debug) y, si hay un celular conectado por USB, lo instala.
rem El resultado queda en compilar-android.log
cd /d "%~dp0"
set "JAVA_HOME=C:\Program Files\Android\Android Studio\jbr"
set "ADB=%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe"
echo Compilando... > compilar-android.log
call gradlew.bat :app:assembleDebug --console=plain >> compilar-android.log 2>&1
echo CODIGO DE SALIDA: %ERRORLEVEL% >> compilar-android.log
if not exist "app\build\outputs\apk\debug\app-debug.apk" goto fin
echo. >> compilar-android.log
echo === Celulares conectados === >> compilar-android.log
"%ADB%" devices >> compilar-android.log 2>&1
"%ADB%" install -r "app\build\outputs\apk\debug\app-debug.apk" >> compilar-android.log 2>&1
echo INSTALACION: %ERRORLEVEL% >> compilar-android.log
:fin
echo LISTO >> compilar-android.log
