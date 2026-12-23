@echo off
setlocal
cd /d "%~dp0"
set "J=%JAVA_HOME%\bin\javaw.exe"
if not exist "%J%" set "J=%APPDATA%\.minecraft\runtime\java-runtime-delta\bin\javaw.exe"
if not exist "%J%" (
 echo Java 21 is required.
 pause
 exit /b 1
)
start "" "%J%" -Xmx64m -cp "Riftmint-Patch.jar;Riftmint-Manager-0.3.jar;gson-2.10.1.jar" ApplyWindow
