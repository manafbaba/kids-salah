# Builds salati.apk from ..\index.html with the Android SDK tools (no Gradle needed),
# and latest.json beside it, both also copied to ..\download (the folder -UpdateUrl points at: commit and push it).
param(
  # where the app looks for updates; built into the app. Empty = no self-update.
  [string]$UpdateUrl = 'https://raw.githubusercontent.com/manafbaba/kids-salah/main/download/latest.json'
)
$ErrorActionPreference = 'Stop'
$root  = $PSScriptRoot
$sdk   = "$env:LOCALAPPDATA\Android\Sdk"
$bt    = "$sdk\build-tools\36.0.0"
$jar   = "$sdk\platforms\android-34\android.jar"
$env:JAVA_HOME = 'C:\Program Files\Android\Android Studio\jbr'
$jbin  = "$env:JAVA_HOME\bin"
$out   = "$root\build"

if (Test-Path $out) { Remove-Item -Recurse -Force $out }
New-Item -ItemType Directory -Force "$out\assets","$out\classes","$out\dex","$out\res" | Out-Null
Copy-Item "$root\..\index.html" "$out\assets\index.html"
[IO.File]::WriteAllText("$out\assets\update-url.txt", $UpdateUrl)
# voice files (wudu-0.mp3 or .wav …) from ..\voice, if any
$mp3 = Get-ChildItem "$root\..\voice" -ErrorAction SilentlyContinue | Where-Object { $_.Extension -in ".mp3",".wav" -and $_.BaseName -notlike 'my voice*' }  # not the family's sample
if ($mp3) { New-Item -ItemType Directory -Force "$out\extra\assets\voice" | Out-Null; $mp3 | Copy-Item -Destination "$out\extra\assets\voice" }
Write-Host "Voice files bundled: $(@($mp3).Count)"

# 1. resources + manifest + assets
& "$bt\aapt2.exe" compile --dir "$root\res" -o "$out\res.zip"
if ($LASTEXITCODE) { throw 'aapt2 compile failed' }
& "$bt\aapt2.exe" link -o "$out\unsigned.apk" -I $jar --manifest "$root\AndroidManifest.xml" -A "$out\assets" "$out\res.zip"
if ($LASTEXITCODE) { throw 'aapt2 link failed' }

# 2. java -> dex
$src = Get-ChildItem "$root\src" -Recurse -Filter *.java | ForEach-Object FullName
& "$jbin\javac.exe" --release 11 -classpath $jar -d "$out\classes" $src
if ($LASTEXITCODE) { throw 'javac failed' }
$cls = Get-ChildItem "$out\classes" -Recurse -Filter *.class | ForEach-Object FullName
& "$bt\d8.bat" --release --min-api 26 --lib $jar --output "$out\dex" $cls
if ($LASTEXITCODE) { throw 'd8 failed' }

# 3. add classes.dex to the apk
Push-Location "$out\dex"
& "$jbin\jar.exe" uf "$out\unsigned.apk" classes.dex
Pop-Location
if ($LASTEXITCODE) { throw 'adding dex failed' }
# voice files go in with jar (aapt2 -A on Windows writes "assets/voice\x.mp3"), stored uncompressed
if ($mp3) {
  Push-Location "$out\extra"
  & "$jbin\jar.exe" uf0 "$out\unsigned.apk" ($mp3 | ForEach-Object { "assets/voice/$($_.Name)" })
  Pop-Location
  if ($LASTEXITCODE) { throw 'adding voice files failed' }
}

# 4. align and sign (a local key is made once and reused for updates)
$ks = "$root\salati.keystore"
if (-not (Test-Path $ks)) {
  & "$jbin\keytool.exe" -genkeypair -keystore $ks -storepass salati123 -keypass salati123 -alias salati `
    -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Salati, O=Kids"
}
& "$bt\zipalign.exe" -f -p 4 "$out\unsigned.apk" "$out\aligned.apk"
& "$bt\apksigner.bat" sign --ks $ks --ks-pass pass:salati123 --ks-key-alias salati --out "$root\salati.apk" "$out\aligned.apk"
if ($LASTEXITCODE) { throw 'signing failed' }
& "$bt\apksigner.bat" verify "$root\salati.apk"

# 5. latest.json: what the installed apps compare with their own version (url is relative to latest.json)
[xml]$m = Get-Content "$root\AndroidManifest.xml" -Encoding UTF8
$ns = 'http://schemas.android.com/apk/res/android'
$code = [int]$m.manifest.GetAttribute('versionCode', $ns)
$name = $m.manifest.GetAttribute('versionName', $ns)
[IO.File]::WriteAllText("$root\latest.json", "{`"versionCode`":$code,`"versionName`":`"$name`",`"url`":`"salati.apk`"}`n")
New-Item -ItemType Directory -Force "$root\..\download" | Out-Null
Copy-Item "$root\salati.apk","$root\latest.json" "$root\..\download" -Force
Write-Host "Built $root\salati.apk (version $name, code $code) and latest.json; updates from: $UpdateUrl"
