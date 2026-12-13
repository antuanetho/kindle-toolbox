# Empaqueta el plugin en dist/toolbox-<version>.zip (Windows / PowerShell)
#
# Uso:  powershell -ExecutionPolicy Bypass -File scripts/build.ps1
#
# No usamos Compress-Archive: en Windows PowerShell 5.1 escribe las rutas
# internas con "\" y al descomprimir en Linux/Android eso genera archivos
# con nombre literal. Acá forzamos "/" a mano.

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
$salida = Join-Path (Get-Location) "dist/toolbox-$version.zip"

if (Test-Path $salida) { Remove-Item $salida -Force }

Add-Type -AssemblyName System.IO.Compression
Add-Type -AssemblyName System.IO.Compression.FileSystem

$origen = (Resolve-Path "plugins").Path
$flujo = [System.IO.File]::Create($salida)
$zip = New-Object System.IO.Compression.ZipArchive(
    $flujo, [System.IO.Compression.ZipArchiveMode]::Create, $false)

try {
    Get-ChildItem -Path "plugins/toolbox.koplugin" -Recurse -File | ForEach-Object {
        # Ruta relativa a plugins/, siempre con "/"
        $relativa = $_.FullName.Substring($origen.Length + 1).Replace('\', '/')
        $entrada = $zip.CreateEntry($relativa,
            [System.IO.Compression.CompressionLevel]::Optimal)
        $stream = $entrada.Open()
        $bytes = [System.IO.File]::ReadAllBytes($_.FullName)
        $stream.Write($bytes, 0, $bytes.Length)
        $stream.Dispose()
    }
}
finally {
    $zip.Dispose()
    $flujo.Dispose()
}

Write-Host "Listo: dist/toolbox-$version.zip"
Write-Host ""
Write-Host "Instalar: descomprimir en  koreader/plugins/  y reiniciar KOReader."
