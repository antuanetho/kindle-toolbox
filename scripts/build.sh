#!/usr/bin/env bash
#
# Empaqueta el plugin en dist/toolbox-<version>.zip
#
# Uso:  ./scripts/build.sh
#
# Necesita `zip`. En Windows usá scripts/build.ps1 (Compress-Archive),
# o corré esto desde Git Bash / WSL si tenés zip instalado.

set -euo pipefail

RAIZ="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$RAIZ"

META="plugins/toolbox.koplugin/_meta.lua"
VERSION="$(sed -n 's/.*version *= *"\([^"]*\)".*/\1/p' "$META" | head -1)"
VERSION="${VERSION:-0.0.0}"

SALIDA="dist/toolbox-${VERSION}.zip"

if ! command -v zip >/dev/null 2>&1; then
    echo "Error: falta 'zip'." >&2
    echo "En Windows usá:  pwsh -File scripts/build.ps1" >&2
    exit 1
fi

rm -rf dist
mkdir -p dist

# Se empaqueta la carpeta del plugin tal cual: al descomprimir en
# koreader/plugins/ tiene que quedar koreader/plugins/toolbox.koplugin/...
(
    cd plugins
    zip -r -q "../${SALIDA}" toolbox.koplugin \
        -x '*.DS_Store' -x '*__MACOSX*' -x '*.lua.txt'
)

echo "Listo: ${SALIDA}"
echo
echo "Instalar: descomprimir en  koreader/plugins/  y reiniciar KOReader."
