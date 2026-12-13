# Toolbox para KOReader

Caja de herramientas para lectores con **KOReader**. La idea es que el
e-reader deje de ser solo un lector y pase a ser también una pequeña
navaja suiza: reloj, notas, panel del sistema, y lo que venga.

Está pensado para funcionar en **cualquier dispositivo que corra KOReader**
(Kindle, Kobo, PocketBook, Android…), no solo en el modelo de quien lo escribió.

> **Estado: 0.1.0 — fase 0 + 1.** Todo es local, sin red y sin celular.
> Tres herramientas de ejemplo que demuestran las tres capacidades base:
> dibujar en pantalla completa, persistir datos y ejecutar comandos del sistema.

---

## Requisitos

- Un lector con **KOReader** instalado y funcionando.
  En Kindle eso implica jailbreak + KUAL, pero eso es requisito de KOReader,
  no de este plugin: si KOReader corre, el plugin corre.
- Nada más. Es Lua puro, sin binarios compilados.

---

## Instalación

### Opción A — desde el zip

1. Descargá `toolbox-0.1.0.zip` de la sección *Releases* (o generálo con
   `scripts/build.sh` / `scripts/build.ps1`).
2. Descomprimilo dentro de la carpeta `plugins/` de KOReader.
3. Tiene que quedar así:

```
koreader/
└── plugins/
    └── toolbox.koplugin/
        ├── _meta.lua
        ├── main.lua
        └── toolbox/
```

4. Reiniciá KOReader.

### Opción B — desde el código

Copiá la carpeta `plugins/toolbox.koplugin` completa a `koreader/plugins/`.

En un Kindle la ruta es `/mnt/us/koreader/plugins/`.

### Comprobar que cargó

Menú de KOReader → **Herramientas** (o *More tools*) → **Toolbox**.

Si no aparece, revisá `/mnt/us/koreader/crash.log` y `koreader.log`.

---

## Qué trae

| Herramienta | Qué hace | Qué demuestra |
|---|---|---|
| **Reloj** | Hora gigante a pantalla completa | Widget propio, refresco e-ink controlado |
| **Notas** | Crear, leer y borrar notas `.txt` | Listas, entrada de texto, persistencia |
| **Sistema** | Modelo, pantalla, batería, disco, memoria, IP | Shell en subproceso sin congelar la UI |

Más **Acerca de Toolbox**, que muestra versión, rutas y qué hardware detecta.

---

## Cómo agregar una herramienta

Esta es la parte importante: **no hay que tocar `main.lua`**.

1. Copiá `toolbox/herramientas/_plantilla.lua.txt` a
   `toolbox/herramientas/mi_cosa.lua`.
2. Reiniciá KOReader. Ya está en el menú.

### El contrato

Un archivo `.lua` dentro de `toolbox/herramientas/` es una herramienta si
devuelve una tabla con esto:

```lua
return {
    -- Obligatorios
    id     = "mi_cosa",              -- único, sin espacios
    nombre = _("Mi cosa"),           -- texto del menú
    abrir  = function(ctx) end,      -- se ejecuta al tocarla

    -- Opcionales
    orden       = 100,                       -- menor = más arriba
    descripcion = _("Qué hace."),
    disponible  = function(ctx) return true end,  -- false = se oculta
}
```

`ctx` es la instancia del plugin: desde ahí tenés `ctx.ui`, `ctx.raiz`
y lo que le agregues a `main.lua`.

Si un archivo no cumple el contrato, o explota al cargarse, se ignora con
un aviso en el log. **Una herramienta rota no rompe el resto.**

### Utilidades disponibles

```lua
local Almacen = require("toolbox.almacen")  -- rutas y archivos portables
local UI      = require("toolbox.ui")       -- avisos y confirmaciones
```

- `Almacen.raiz()` → carpeta de datos del plugin
- `Almacen.ruta("notas", "x.txt")` → ruta armada
- `Almacen.escribir / leer / listar / borrar`
- `UI.aviso(texto)`, `UI.error(texto)`, `UI.confirmar(texto, callback)`

---

## Reglas de portabilidad

Si respetás estas cuatro, funciona en cualquier lector:

| ❌ No | ✅ Sí |
|---|---|
| `/mnt/us/...` | `DataStorage:getSettingsDir()` vía `Almacen` |
| Tamaños en píxeles fijos | `Screen:getWidth()`, `Screen:scaleBySize(n)` |
| `if modelo == "Kindle"` | `Device:hasFrontlight()`, `Device:hasKeys()`… |
| Colores | `Blitbuffer.COLOR_BLACK / WHITE / GRAY_*` |

Regla de oro: **detectar capacidades, no modelos**.

Y dos trampas de KOReader:

- **Nunca `os.execute` directo**: congela la interfaz. Usá
  `Trapper:dismissableRunInSubprocess(función, "texto…", true)`.
- **Nunca envuelvas en `pcall` una herramienta que use `Trapper`**: `Trapper`
  hace `coroutine.yield()` y el `pcall` rompe el yield.

---

## Desarrollo

### Probar sin el lector

KOReader trae `kodev`, que levanta un emulador de escritorio:

```sh
git clone https://github.com/koreader/koreader.git
cd koreader
ln -s /ruta/a/kindle-toolbox/plugins/toolbox.koplugin plugins/toolbox.koplugin
./kodev run
```

Funciona en Linux y macOS. En Windows, usá WSL2.

### Revisar estilo

```sh
luacheck plugins/
```

Es lo mismo que corre la integración continua en cada push.

### Empaquetar

```sh
./scripts/build.sh          # Linux / macOS / Git Bash (necesita zip)
pwsh -File scripts/build.ps1  # Windows
```

Genera `dist/toolbox-<versión>.zip`.

---

## Limitaciones conocidas

- **El reloj se apaga si el dispositivo se suspende.** Es a propósito: forzar
  "quedarse despierto" se come la batería. Un modo "reloj permanente" queda
  para más adelante.
- **Las notas son de una línea.** `InputDialog` en KOReader es de una línea;
  un editor multilínea propio es trabajo aparte.
- **Probado en un solo modelo** (Kindle Basic 2024, 11.ª gen). Las APIs son
  las abstractas de KOReader, pero falta confirmación en el resto.
- **Comandos de shell**: si un modelo no trae `free` o `ifconfig`, esa fila
  simplemente no aparece. No rompe nada.

---

## Hoja de ruta

- **0.1.0** — Fase 0 + 1: esqueleto instalable, reloj, notas, sistema. ✅
- **0.2.0** — Fase 1.5: más herramientas locales, atajos por gestos,
  traducciones (`l10n`).
- **0.3.0** — Fase 2: transporte. Servidor HTTP bajo demanda, PIN en pantalla,
  subida y descarga de archivos, `API.md` documentada.
- **1.0.0** — Fase 3: app Android en Kotlin como cliente de esa API.

La regla de siempre: **la API se congela recién en la 0.3.0**. Cualquier
cliente (app, web, script) se escribe después.

---

## Licencia

AGPL-3.0-or-later. Ver [`LICENSE`](LICENSE).

Es la misma familia que KOReader, así que no hay fricción si algún día se
mezcla código de plugins existentes.
