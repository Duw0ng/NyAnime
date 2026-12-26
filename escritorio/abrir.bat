@echo off
rem Abre NyAnime para escritorio (compila si hace falta). El registro queda en abrir.log
cd /d "%~dp0"
if "%JAVA_HOME%"=="" (
  if exist "C:\Program Files\Android\Android Studio\jbr\bin\java.exe" set "JAVA_HOME=C:\Program Files\Android\Android Studio\jbr"
)
set LOG=abrir.log
del abrir.log 2>nul
if exist abrir.log set LOG=abrir-2.log
call gradlew.bat :app:run --console=plain > %LOG% 2>&1
