param([Parameter(Mandatory)][string]$Sdk,[Parameter(Mandatory)][string]$Jdk,[Parameter(Mandatory)][string]$Work)
$ErrorActionPreference='Stop'
$Work=[IO.Path]::GetFullPath($Work)
New-Item -ItemType Directory -Force "$Work/classes" | Out-Null
$androidJar=Join-Path $Sdk 'platforms/android-36/android.jar'
$sources=Get-ChildItem -File -Filter '*.java' "$PSScriptRoot/../src/main/java/dev/ghostwallet/ai", $PSScriptRoot
$env:JAVA_HOME=$Jdk
& "$Jdk/bin/javac.exe" --release 11 -encoding UTF-8 -classpath $androidJar -d "$Work/classes" $sources.FullName
if($LASTEXITCODE){throw 'Harness compilation failed'}
& "$Jdk/bin/jar.exe" cf "$Work/classes.jar" -C "$Work/classes" .
if($LASTEXITCODE){throw 'Harness class archive failed'}
& "$Sdk/build-tools/36.0.0/d8.bat" --lib $androidJar --min-api 26 --output "$Work/eval.jar" "$Work/classes.jar"
if($LASTEXITCODE){throw 'DEX build failed'}
