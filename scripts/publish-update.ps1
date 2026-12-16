param(
    [switch]$Bump,
    [string]$Notes = "Atualização do aplicativo com melhorias e correções.",
    [switch]$Mandatory,
    [string]$BaseUrl = "",
    [switch]$SkipBuild
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $PSScriptRoot
$propsPath = Join-Path $root "gradle.properties"

$propsText = Get-Content $propsPath -Raw -Encoding UTF8
$codeMatch = [regex]::Match($propsText, 'WTV_VERSION_CODE=(\d+)')
$nameMatch = [regex]::Match($propsText, 'WTV_VERSION_NAME=([^\r\n]+)')
$urlMatch  = [regex]::Match($propsText, 'WTV_UPDATE_URL=([^\r\n]*)')

$versionCode = if ($codeMatch.Success) [int]$codeMatch.Groups[1].Value else 126
$versionName = if ($nameMatch.Success) $nameMatch.Groups[1].Value.Trim() else "2.4.16"
$configuredUrl = if ($urlMatch.Success) $urlMatch.Groups[1].Value.Trim() else ""

if ($Bump) {
    $versionCode += 1
    $parts = $versionName.Split('.')
    if ($parts.Length -eq 3 -and ($parts[2] -as [int]) -ne $null) {
        $versionName = "$($parts[0]).$($parts[1]).$(([int]$parts[2]) + 1)"
    } else {
        $versionName = "$versionName.1"
    }
    $propsText = [regex]::Replace($propsText, 'WTV_VERSION_CODE=\d+', "WTV_VERSION_CODE=$versionCode")
    $propsText = [regex]::Replace($propsText, 'WTV_VERSION_NAME=[^\r\n]+', "WTV_VERSION_NAME=$versionName")
    Set-Content -Path $propsPath -Value $propsText -Encoding UTF8 -NoNewline
    Write-Host "Versão incrementada para $versionName ($versionCode)"
}

if (-not $SkipBuild) {
    if (-not $env:JAVA_HOME -and (Test-Path "C:\Users\Desktop\.jdks\jdk-21.0.13.1+2")) {
        $env:JAVA_HOME = "C:\Users\Desktop\.jdks\jdk-21.0.13.1+2"
        $env:Path = "$env:JAVA_HOME\bin;$env:Path"
    }
    Push-Location $root
    try {
        & ".\gradlew.bat" assembleDebug --no-daemon --console=plain
        if ($LASTEXITCODE -ne 0) { throw "Falha ao compilar APK" }
    } finally {
        Pop-Location
    }
}

$apkSrc = Join-Path $root "app\build\outputs\apk\debug\app-debug.apk"
if (-not (Test-Path $apkSrc)) {
    throw "APK não encontrado em $apkSrc"
}

$outDir = Join-Path $root "dist\update"
New-Item -ItemType Directory -Force -Path $outDir | Out-Null

$apkFileName = "WTV-CANAIS-v$versionName.apk"
$apkDest = Join-Path $outDir $apkFileName
Copy-Item -Path $apkSrc -Destination $apkDest -Force

$sha256 = (Get-FileHash -Path $apkDest -Algorithm SHA256).Hash.ToLowerInvariant()
$effectiveBase = if ($BaseUrl) { $BaseUrl.TrimEnd('/') } elseif ($configuredUrl) {
    ($configuredUrl -replace '/[^/]*$', '')
} else { "" }

$apkUrl = if ($effectiveBase) { "$effectiveBase/$apkFileName" } else { $apkFileName }

$manifest = [ordered]@{
    versionCode = $versionCode
    versionName = $versionName
    apkUrl      = $apkUrl
    notes       = $Notes
    mandatory   = [bool]$Mandatory
    sha256      = $sha256
}
$jsonOut = Join-Path $outDir "version.json"
$manifest | ConvertTo-Json -Depth 4 | Set-Content -Path $jsonOut -Encoding UTF8

Write-Host "Pacote OTA gerado em: $outDir"
Write-Host " - APK: $apkDest"
Write-Host " - Manifesto: $jsonOut"
