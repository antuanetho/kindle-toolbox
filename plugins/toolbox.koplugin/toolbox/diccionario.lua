--[[--
Diccionario: saca definiciones de los diccionarios StarDict que tenga
instalados KOReader.

Cómo funciona, y por qué así:

  KOReader NO parsea StarDict en Lua. Le pasa el trabajo al binario `sdcv`
  que viene incluido, con `--json-output`, y parsea ese JSON.
  (Ver frontend/apps/reader/modules/readerdictionary.lua, rawSdcv.)

  Hacemos exactamente lo mismo: mismo binario, mismos argumentos, mismo
  directorio de datos. Ventaja: las definiciones son idénticas a las que ve
  el usuario al tocar una palabra en el lector.

Contra: `sdcv` es un proceso externo y bloquea mientras corre (100 ms a 2 s).
Por eso:
  * Todo se cachea en disco: la segunda vez es instantáneo.
  * El cliente pide definiciones de a una, al dar vuelta cada tarjeta.
  * Los fallos también se cachean, para no reintentar en cada vuelta.
--]]

local DataStorage = require("datastorage")
local json = require("json")
local logger = require("logger")
local lfs = require("libs/libkoreader-lfs")
local Almacen = require("toolbox.almacen")

local Diccionario = {}

local ARCHIVO_CACHE = "definiciones.json"
local cache = nil

--------------------------------------------------------------------------
-- Entorno
--------------------------------------------------------------------------

local function escapar(texto)
    -- Comillas simples para el shell; una comilla simple adentro se cierra,
    -- escapa y reabre.
    return "'" .. tostring(texto):gsub("'", "'\\''") .. "'"
end

local function rutaSdcv()
    local androide = rawget(_G, "android")
    if androide and androide.nativeLibraryDir then
        return androide.nativeLibraryDir .. "/libsdcv.so"
    end

    -- KOReader lo invoca como "./sdcv": el proceso ya corre desde su raíz.
    if lfs.attributes("./sdcv", "mode") == "file" then
        return "./sdcv"
    end

    local candidato = DataStorage:getDataDir() .. "/sdcv"
    if lfs.attributes(candidato, "mode") == "file" then
        return candidato
    end

    return nil
end

local function dirDatos()
    local dir
    if G_defaults then
        dir = G_defaults:readSetting("STARDICT_DATA_DIR")
    end
    return dir or os.getenv("STARDICT_DATA_DIR")
        or (DataStorage:getDataDir() .. "/data/dict")
end

function Diccionario.disponible()
    return rutaSdcv() ~= nil and lfs.attributes(dirDatos(), "mode") == "directory"
end

--------------------------------------------------------------------------
-- Caché
--------------------------------------------------------------------------

local function leerCache()
    if cache then
        return cache
    end

    local texto = Almacen.leer(Almacen.ruta(ARCHIVO_CACHE))
    if texto then
        local ok, datos = pcall(json.decode, texto)
        if ok and type(datos) == "table" then
            cache = datos
            return cache
        end
    end

    cache = {}
    return cache
end

local function guardarCache()
    if cache then
        Almacen.escribir(Almacen.ruta(ARCHIVO_CACHE), json.encode(cache))
    end
end

function Diccionario.definicionCacheada(palabra)
    if not palabra then
        return nil
    end
    return leerCache()[palabra]
end

--------------------------------------------------------------------------
-- Limpieza de HTML
--------------------------------------------------------------------------

-- Algunos diccionarios traen la definición en HTML. En el celular la
-- mostramos como texto plano, así que convertimos los bloques en saltos
-- de línea y sacamos las etiquetas.
local function aTextoPlano(texto)
    texto = texto:gsub("<\r?\n?br%s*/?>", "\n")
    texto = texto:gsub("</p%s*>", "\n\n")
    texto = texto:gsub("</div%s*>", "\n")
    texto = texto:gsub("</tr%s*>", "\n")
    texto = texto:gsub("</li%s*>", "\n")
    texto = texto:gsub("<[^>]+>", "")

    texto = texto:gsub("&nbsp;", " ")
    texto = texto:gsub("&lt;", "<")
    texto = texto:gsub("&gt;", ">")
    texto = texto:gsub("&quot;", '"')
    texto = texto:gsub("&#39;", "'")
    texto = texto:gsub("&amp;", "&")

    texto = texto:gsub("[ \t]+", " ")
    texto = texto:gsub("\r", "")
    texto = texto:gsub("\n[ \t]*\n[ \t]*\n+", "\n\n")

    return (texto:match("^%s*(.-)%s*$"))
end

--------------------------------------------------------------------------
-- Consulta
--------------------------------------------------------------------------

local function ejecutarSdcv(palabra, exacta)
    local binario = rutaSdcv()
    if not binario then
        return nil
    end

    local argumentos = {
        escapar(binario),
        "--utf8-input",
        "--utf8-output",
        "--json-output",
        "--non-interactive",
        "--data-dir", escapar(dirDatos()),
    }
    if exacta then
        table.insert(argumentos, "--exact-search")
    end
    -- Evita que una palabra que empiece con "-" se lea como opción.
    table.insert(argumentos, "--")
    table.insert(argumentos, escapar(palabra))

    -- El "echo" final garantiza que haya al menos un salto de línea.
    local comando = table.concat(argumentos, " ") .. "; echo"

    local pipe = io.popen(comando, "r")
    if not pipe then
        return nil
    end
    local salida = pipe:read("*a")
    pipe:close()

    if not salida or salida == "" or salida == "\n" then
        return nil
    end

    -- sdcv puede devolver una línea JSON por palabra consultada.
    local linea = salida:match("([^\n]+)")
    if not linea then
        return nil
    end

    local ok, resultados = pcall(json.decode, linea)
    if not ok or type(resultados) ~= "table" then
        logger.warn("Toolbox: sdcv devolvió JSON ilegible")
        return nil
    end

    -- Normalmente es un array; contemplamos también el objeto suelto.
    local primera = resultados[1] or (resultados.definition and resultados)
    if not primera or not primera.definition then
        return nil
    end

    local definicion = aTextoPlano(primera.definition)
    if definicion == "" then
        return nil
    end

    return {
        definicion = definicion,
        diccionario = primera.dict or "",
        otras = math.max(0, #resultados - 1),
        cuando = os.time(),
    }
end

-- Devuelve { definicion, diccionario, otras, cuando } o
-- { sin_resultado = true } si el diccionario no la tiene.
function Diccionario.buscar(palabra)
    if not palabra or palabra == "" then
        return nil
    end

    local memoria = leerCache()
    if memoria[palabra] then
        return memoria[palabra]
    end

    local resultado = ejecutarSdcv(palabra, true)

    -- Si la forma exacta no está (plurales, conjugaciones), un único intento
    -- aproximado. sdcv puede tardar, pero queda cacheado para siempre.
    if not resultado then
        resultado = ejecutarSdcv(palabra, false)
    end

    if not resultado then
        resultado = { sin_resultado = true, cuando = os.time() }
    end

    memoria[palabra] = resultado
    guardarCache()

    return resultado
end

function Diccionario.vaciarCache()
    cache = {}
    guardarCache()
end

return Diccionario
