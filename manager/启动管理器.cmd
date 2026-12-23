@echo off
setlocal
cd /d "%~dp0"
set "RUNTIME=%JAVA_HOME%\bin\javaw.exe"
if not exist "%RUNTIME%" set "RUNTIME=%APPDATA%\.minecraft\runtime\java-runtime-delta\bin\javaw.exe"
if not exist "%RUNTIME%" (
 echo Java 21 not found. Please check JAVA_HOME.
 pause
 exit /b 1
)
if not exist "win-state\server.txt" (
 echo Missing win-state\server.txt
 pause
 exit /b 1
)
start "" "%RUNTIME%" -Xms8m -Xmx48m -XX:+UseSerialGC -XX:TieredStopAtLevel=1 -Drift.home=win-state -jar "Riftmint-Manager-0.3.jar"


