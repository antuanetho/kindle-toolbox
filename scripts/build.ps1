# Empaqueta el plugin en dist/toolbox-<version>.zip (Windows / PowerShell)
#
# Uso:  pwsh -File scripts/build.ps1

$ErrorActionPreference = "Stop"

$raiz = Split-Path -Parent $PSScriptRoot
Set-Location $raiz

$meta = Get-Content "plugins/toolbox.koplugin/_meta.lua" -Raw
if ($meta -match 'version\s*=\s*"([^"]+)"') {
    $version = $matches[1]
} else {
    $version = "0.0.0"
}

New-Item -ItemType Directory -Force -Path "dist" | Out-Null
$salida = "dist/toolbox-$version.zip"

if (Test-Path $salida) { Remove-Item $salida -Force }

# Se empaqueta la carpeta del plugin tal cual. Al descomprimir en
# koreader/plugins/ tiene que quedar koreader/plugins/toolbox.koplugin/...
Compress-Archive -Path "plugins/toolbox.koplugin" -DestinationPath $salida

Write-Host "Listo: $salida"
Write-Host ""
Write-Host "Instalar: descomprimir en  koreader/plugins/  y reiniciar KOReader."
