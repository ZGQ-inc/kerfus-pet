$ErrorActionPreference = "Stop"

$ProjDir  = $PSScriptRoot
$OutRoot  = Split-Path $ProjDir -Parent
$RepoRoot = Split-Path $OutRoot -Parent
$SdkDir   = "$env:LOCALAPPDATA\Android\Sdk"

if (-not $env:JAVA_HOME -and (Test-Path "C:\Program Files\Android\Android Studio\jbr")) {
    $env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
}
if (-not $env:ANDROID_HOME -and (Test-Path $SdkDir)) {
    $env:ANDROID_HOME = $SdkDir
}

# Prefer bundled gradle wrapper if present, otherwise fall back to cached Gradle 9.8.0 or PATH.
$Gradle = Join-Path $ProjDir "gradlew.bat"
if (-not (Test-Path $Gradle)) {
    $Gradle = (Get-Command gradle -ErrorAction SilentlyContinue).Source
}
if (-not $Gradle) {
    $Gradle = Get-ChildItem "$env:USERPROFILE\.gradle\wrapper\dists" -Recurse -Filter "gradle.bat" -ErrorAction SilentlyContinue |
        Sort-Object FullName -Descending |
        Select-Object -First 1 -ExpandProperty FullName
}
if (-not $Gradle) { throw "gradle.bat not found." }

Write-Host "Using JAVA_HOME=$env:JAVA_HOME"
Write-Host "Using Gradle=$Gradle"

Push-Location $ProjDir
try {
    & $Gradle :app:assembleRelease :app:bundleRelease --no-daemon --stacktrace
    if ($LASTEXITCODE -ne 0) { throw "Gradle release build failed" }
} finally {
    Pop-Location
}

$BuiltApk = Join-Path $ProjDir "app\build\outputs\apk\release\app-release.apk"
$BuiltAab = Join-Path $ProjDir "app\build\outputs\bundle\release\app-release.aab"
if (-not (Test-Path $BuiltApk)) { throw "Built APK not found at $BuiltApk" }
if (-not (Test-Path $BuiltAab)) { throw "Built AAB not found at $BuiltAab" }

$LocalReleases = Join-Path $RepoRoot "local\releases"
if (Test-Path (Join-Path $RepoRoot ".git")) {
    New-Item -ItemType Directory -Force $LocalReleases | Out-Null
    $DestDir = $LocalReleases
} else {
    $DestDir = $OutRoot
}

$FinalApk  = Join-Path $DestDir "KerfusOuO-2.5.0.apk"
$FinalAab  = Join-Path $DestDir "KerfusOuO-2.5.0.aab"
$FinalApks = Join-Path $DestDir "KerfusOuO-2.5.0.apks"

Copy-Item -LiteralPath $BuiltApk -Destination $FinalApk -Force
Copy-Item -LiteralPath $BuiltAab -Destination $FinalAab -Force

& "$SdkDir\build-tools\36.1.0\apksigner.bat" verify --verbose "$FinalApk"
if ($LASTEXITCODE -ne 0) { throw "apksigner verify failed" }

$Bundletool = (Get-Command bundletool -ErrorAction SilentlyContinue).Source
if ($Bundletool) {
    $tmpStorePass = $null
    $tmpKeyPass = $null
    $tmpRawApks = [System.IO.Path]::Combine([System.IO.Path]::GetTempPath(), "kerfus_raw_splits.apks")
    try {
        $btArgs = @(
            "build-apks",
            "--bundle=$FinalAab",
            "--output=$tmpRawApks",
            "--overwrite"
        )
        if ($env:RELEASE_STORE_FILE -and (Test-Path $env:RELEASE_STORE_FILE) -and $env:RELEASE_STORE_PASSWORD -and $env:RELEASE_KEY_ALIAS) {
            $keyPwd = if ($env:RELEASE_KEY_PASSWORD) { $env:RELEASE_KEY_PASSWORD } else { $env:RELEASE_STORE_PASSWORD }
            $tmpStorePass = [System.IO.Path]::GetTempFileName()
            $tmpKeyPass = [System.IO.Path]::GetTempFileName()
            $utf8NoBom = New-Object System.Text.UTF8Encoding($false)
            [System.IO.File]::WriteAllText($tmpStorePass, $env:RELEASE_STORE_PASSWORD, $utf8NoBom)
            [System.IO.File]::WriteAllText($tmpKeyPass, $keyPwd, $utf8NoBom)
            $btArgs += @(
                "--ks=$env:RELEASE_STORE_FILE",
                "--ks-pass=file:$tmpStorePass",
                "--ks-key-alias=$env:RELEASE_KEY_ALIAS",
                "--key-pass=file:$tmpKeyPass"
            )
        }
        Write-Host "Using bundletool=$Bundletool"
        & $Bundletool @btArgs
        if ($LASTEXITCODE -ne 0 -or -not (Test-Path $tmpRawApks)) { throw "bundletool build-apks failed" }

        # Flatten the minSdk-24 split set into zip root as icon.png + base.apk + split_config.*.apk (SAI / MT Manager format).
        if (Test-Path $FinalApks) { Remove-Item -LiteralPath $FinalApks -Force }
        $pyPack = @'
import os, sys, zipfile
raw_apks, final_apks, fg_xml = sys.argv[1], sys.argv[2], sys.argv[3]
split_map = [
    ("splits/base-master.apk", "base.apk"),
    ("splits/base-arm64_v8a.apk", "split_config.arm64_v8a.apk"),
    ("splits/base-armeabi_v7a.apk", "split_config.armeabi_v7a.apk"),
    ("splits/base-x86.apk", "split_config.x86.apk"),
    ("splits/base-x86_64.apk", "split_config.x86_64.apk"),
    ("splits/base-en.apk", "split_config.en.apk"),
    ("splits/base-zh.apk", "split_config.zh.apk"),
]
icon_bytes = None
try:
    import xml.etree.ElementTree as ET, cairosvg
    ns = {"a": "http://schemas.android.com/apk/res/android"}
    root = ET.parse(fg_xml).getroot()
    paths = []
    for p in root.findall(".//path"):
        d = p.attrib.get(f"{{{ns['a']}}}pathData", "")
        fill = p.attrib.get(f"{{{ns['a']}}}fillColor", "none").replace("@color/icon_classic_fg", "#fdfdfd")
        if fill == "#00000000":
            fill = "none"
        stroke = p.attrib.get(f"{{{ns['a']}}}strokeColor", "none").replace("@color/icon_classic_fg", "#fdfdfd")
        sw = p.attrib.get(f"{{{ns['a']}}}strokeWidth", "")
        cap = p.attrib.get(f"{{{ns['a']}}}strokeLineCap", "")
        join = p.attrib.get(f"{{{ns['a']}}}strokeLineJoin", "")
        fr = "evenodd" if p.attrib.get(f"{{{ns['a']}}}fillType") == "evenOdd" else ""
        attrs = [f'd="{d}"', f'fill="{fill}"']
        if stroke != "none":
            attrs.append(f'stroke="{stroke}"')
        if sw:
            attrs.append(f'stroke-width="{sw}"')
        if cap:
            attrs.append(f'stroke-linecap="{cap}"')
        if join:
            attrs.append(f'stroke-linejoin="{join}"')
        if fr:
            attrs.append(f'fill-rule="{fr}"')
        paths.append("    <path " + " ".join(attrs) + "/>")
    svg = (
        '<svg xmlns="http://www.w3.org/2000/svg" width="512" height="512" viewBox="0 0 108 108">'
        '<rect x="0" y="0" width="108" height="108" rx="22" ry="22" fill="#000000"/>'
        '<g transform="translate(54 54) scale(0.86) translate(-54 -54)">'
        + "".join(paths) +
        "</g></svg>"
    )
    icon_bytes = cairosvg.svg2png(bytestring=svg.encode("utf-8"), output_width=512, output_height=512)
except Exception as e:
    print(f"Warning: skipped icon.png generation ({e})", file=sys.stderr)

with zipfile.ZipFile(raw_apks, "r") as zin, zipfile.ZipFile(final_apks, "w", compression=zipfile.ZIP_STORED) as zout:
    if icon_bytes:
        zout.writestr("icon.png", icon_bytes)
    for src_name, dst_name in split_map:
        zout.writestr(dst_name, zin.read(src_name))
'@
        $fgXml = Join-Path $ProjDir "app\src\main\res\drawable\ic_launcher_classic_fg.xml"
        $tmpPy = [System.IO.Path]::GetTempFileName() + ".py"
        try {
            $utf8NoBom = New-Object System.Text.UTF8Encoding($false)
            [System.IO.File]::WriteAllText($tmpPy, $pyPack, $utf8NoBom)
            python $tmpPy $tmpRawApks $FinalApks $fgXml
            if ($LASTEXITCODE -ne 0 -or -not (Test-Path $FinalApks)) { throw "Flat split .apks packing failed" }
        } finally {
            if (Test-Path $tmpPy) { Remove-Item -LiteralPath $tmpPy -Force }
        }
    } finally {
        if ($tmpStorePass -and (Test-Path $tmpStorePass)) { Remove-Item -LiteralPath $tmpStorePass -Force }
        if ($tmpKeyPass -and (Test-Path $tmpKeyPass)) { Remove-Item -LiteralPath $tmpKeyPass -Force }
        if (Test-Path $tmpRawApks) { Remove-Item -LiteralPath $tmpRawApks -Force }
    }
} else {
    Write-Warning "bundletool not found; skipped flat split .apks generation."
}

Get-Item $FinalApk, $FinalAab, $FinalApks -ErrorAction SilentlyContinue | Select-Object FullName, Length, LastWriteTime
