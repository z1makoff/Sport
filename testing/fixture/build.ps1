# Run from Sport with JAVA_HOME and ANDROID_HOME set. Does not install the APK.
$ErrorActionPreference = 'Stop'
$bt = "$env:ANDROID_HOME/build-tools/35.0.0"
$api = "$env:ANDROID_HOME/platforms/android-35/android.jar"
$out = New-Item -ItemType Directory -Force -Path build/fixture
& "$env:JAVA_HOME/bin/javac" --release 17 -cp $api -d $out "$PSScriptRoot/Source.java"
if ($LASTEXITCODE) { throw 'javac failed' }
$classes = (Get-ChildItem "$out/sport/fixture/*.class").FullName
& "$bt/d8.bat" --min-api 34 --lib $api --output $out @classes
if ($LASTEXITCODE) { throw 'd8 failed' }
& "$bt/aapt.exe" package -f -M "$PSScriptRoot/AndroidManifest.xml" -I $api -F "$out/source.apk"
if ($LASTEXITCODE) { throw 'aapt failed' }
Push-Location $out
try {
    & "$bt/aapt.exe" add source.apk classes.dex
    if ($LASTEXITCODE) { throw 'aapt add failed' }
    & "$bt/apksigner.bat" sign --ks ../../app/debug.keystore --ks-pass pass:android source.apk
    if ($LASTEXITCODE) { throw 'signing failed' }
} finally { Pop-Location }
