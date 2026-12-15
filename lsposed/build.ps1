$ErrorActionPreference = 'Stop'

$root = Split-Path -Parent $MyInvocation.MyCommand.Path
$jdk = if ($env:JAVA_HOME) { Join-Path $env:JAVA_HOME 'bin' } else { 'C:\Program Files\Java\jdk-25.0.2\bin' }
$androidJar = $env:ANDROID_JAR       # e.g. ...\platforms\android-xx\android.jar
$r8Jar = $env:R8_JAR                 # Android Studio plugins/android/lib/r8.jar
$aapt2 = $env:AAPT2                  # aapt2.exe from build-tools
$frameworkRes = Join-Path $root 'build\framework-res.apk'
if (-not (Test-Path $frameworkRes)) {
    Write-Error "Put framework-res.apk (pulled from device /system/framework/framework-res.apk) at $frameworkRes first."
}

$build = Join-Path $root 'build'
foreach ($d in @('stubs', 'classes', 'dex')) {
    $p = Join-Path $build $d
    if (Test-Path $p) { Remove-Item -Recurse -Force $p }
    New-Item -ItemType Directory -Force -Path $p | Out-Null
}

$aapt2compile = Join-Path $build 'res.zip'
if (Test-Path $aapt2compile) { Remove-Item -Force $aapt2compile }
if (Test-Path (Join-Path $build 'app_unsigned.apk')) { Remove-Item -Force (Join-Path $build 'app_unsigned.apk') }

$stubJava = Get-ChildItem -Recurse -Filter *.java (Join-Path $root 'stubs') | ForEach-Object { $_.FullName }
& "$jdk\javac.exe" -encoding UTF-8 -d (Join-Path $build 'stubs') $stubJava
if ($LASTEXITCODE -ne 0) { throw 'stub javac failed' }

$srcJava = Get-ChildItem -Recurse -Filter *.java (Join-Path $root 'src') | ForEach-Object { $_.FullName }
& "$jdk\javac.exe" -encoding UTF-8 -cp "$androidJar;$(Join-Path $build 'stubs')" -d (Join-Path $build 'classes') $srcJava
if ($LASTEXITCODE -ne 0) { throw 'src javac failed' }

$classFiles = Get-ChildItem -Recurse (Join-Path $build 'classes') -Filter *.class | ForEach-Object { $_.FullName }
& java -cp $r8Jar com.android.tools.r8.D8 --lib $androidJar --min-api 26 --output (Join-Path $build 'dex') $classFiles
if ($LASTEXITCODE -ne 0) { throw 'D8 failed' }

& $aapt2 compile --dir (Join-Path $root 'res') -o $aapt2compile
if ($LASTEXITCODE -ne 0) { throw 'aapt2 compile failed' }

& $aapt2 link -o (Join-Path $build 'app_unsigned.apk') -I $frameworkRes --manifest (Join-Path $root 'AndroidManifest.xml') --auto-add-overlay $aapt2compile
if ($LASTEXITCODE -ne 0) { throw 'aapt2 link failed' }

& python (Join-Path $root '_tools\pack_apk.py')
if ($LASTEXITCODE -ne 0) { throw 'pack_apk.py failed' }

Copy-Item (Join-Path $build 'app_unsigned.apk') (Join-Path $root 'ShortcutBlocker.apk') -Force
if (-not (Test-Path (Join-Path $build 'shortcutblocker.keystore'))) {
    & "$jdk\keytool.exe" -genkeypair -v -keystore (Join-Path $build 'shortcutblocker.keystore') -alias shortcutblocker -keyalg RSA -keysize 2048 -validity 10000 -storepass android -keypass android -dname 'CN=ShortcutBlocker, O=Example, C=CN'
    if ($LASTEXITCODE -ne 0) { throw 'keytool failed' }
}
& "$jdk\jarsigner.exe" -keystore (Join-Path $build 'shortcutblocker.keystore') -storepass android -keypass android -sigalg SHA256withRSA -digestalg SHA-256 (Join-Path $root 'ShortcutBlocker.apk') shortcutblocker
if ($LASTEXITCODE -ne 0) { throw 'jarsigner failed' }

Write-Host 'BUILD OK:' (Join-Path $root 'ShortcutBlocker.apk')
