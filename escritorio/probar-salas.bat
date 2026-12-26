@echo off
rem Prueba las salas (sala local + usuarios de prueba). Resultado en salas-prueba.log y probar-salas.log
cd /d "%~dp0"
if "%JAVA_HOME%"=="" (
  if exist "C:\Program Files\Android\Android Studio\jbr\bin\java.exe" set "JAVA_HOME=C:\Program Files\Android\Android Studio\jbr"
)
call gradlew.bat :salas:probar --console=plain > probar-salas.log 2>&1
echo CODIGO DE SALIDA: %ERRORLEVEL% >> probar-salas.log
