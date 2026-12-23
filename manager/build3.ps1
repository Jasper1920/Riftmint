$ErrorActionPreference='Stop'
$j="$env:APPDATA/.minecraft/runtime/java-runtime-delta/bin"
& "$j/javac.exe" '-J-Duser.language=en' -encoding UTF-8 -cp gson-2.10.1.jar -d classes Manager.java Dashboard.java Repo.java
if($LASTEXITCODE){throw 'compile'}
& "$j/jar.exe" cfm Riftmint-Manager-0.3.jar manifest.mf -C classes . -C . web
if($LASTEXITCODE){throw 'archive'}
