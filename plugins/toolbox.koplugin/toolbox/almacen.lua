--[[--
Almacen: rutas y archivos, portables entre dispositivos.

Nada de "/mnt/us" hardcodeado: la raíz sale de DataStorage, que KOReader
resuelve según la plataforma (Kindle, Kobo, PocketBook, Android...).

Todo lo que escriba el plugin vive en:
    <ajustes de KOReader>/toolbox/
que sobrevive a las actualizaciones de KOReader.
--]]

local DataStorage = require("datastorage")
local logger = require("logger")
local lfs = require("libs/libkoreader-lfs")

local Almacen = {}

local RAIZ = nil

-- Normaliza separadores y saca la barra final. Los paréntesis externos
-- evitan que gsub devuelva dos valores y rompa table.insert más abajo.
local function normalizar(ruta)
    return (tostring(ruta):gsub("\\", "/"):gsub("^%./", ""):gsub("/+$", ""))
end

function Almacen.raiz()
    if not RAIZ then
        RAIZ = normalizar(DataStorage:getSettingsDir()) .. "/toolbox"
    end
    return RAIZ
end

-- Arma una ruta dentro de la raíz: Almacen.ruta("notas", "2026.txt")
function Almacen.ruta(...)
    local partes = { Almacen.raiz() }
    for i = 1, select("#", ...) do
        local parte = select(i, ...)
        if parte and parte ~= "" then
            table.insert(partes, (normalizar(parte):gsub("^/", "")))
        end
    end
    return table.concat(partes, "/")
end

-- mkdir -p en Lua puro (no depende de busybox ni de os.execute).
function Almacen.asegurarDir(ruta)
    ruta = normalizar(ruta)

    local acumulada = ruta:sub(1, 1) == "/" and "" or "."

    for parte in ruta:gmatch("[^/]+") do
        acumulada = acumulada .. "/" .. parte
        local modo = lfs.attributes(acumulada, "mode")
        if not modo then
            local ok, err = lfs.mkdir(acumulada)
            if not ok then
                logger.warn("Toolbox: no se pudo crear", acumulada, err)
                return false
            end
        elseif modo ~= "directory" then
            logger.warn("Toolbox: no es un directorio", acumulada)
            return false
        end
    end

    return true
end

function Almacen.escribir(ruta, contenido)
    local carpeta = ruta:match("^(.*)/[^/]+$")
    if carpeta then
        Almacen.asegurarDir(carpeta)
    end

    local archivo, err = io.open(ruta, "w")
    if not archivo then
        logger.warn("Toolbox: no se pudo escribir", ruta, err)
        return false, err
    end

    archivo:write(contenido)
    archivo:close()
    return true
end

function Almacen.leer(ruta)
    local archivo = io.open(ruta, "r")
    if not archivo then
        return nil
    end
    local contenido = archivo:read("*a")
    archivo:close()
    return contenido
end

-- Lista archivos de un directorio. `patron` es un patrón Lua opcional.
-- Devuelve una tabla de { nombre, ruta, tamano, modificado }.
function Almacen.listar(directorio, patron)
    local items = {}

    if lfs.attributes(directorio, "mode") ~= "directory" then
        return items
    end

    for nombre in lfs.dir(directorio) do
        if nombre ~= "." and nombre ~= ".." and (not patron or nombre:match(patron)) then
            local ruta = directorio .. "/" .. nombre
            local atributos = lfs.attributes(ruta)
            if atributos and atributos.mode == "file" then
                table.insert(items, {
                    nombre = nombre,
                    ruta = ruta,
                    tamano = atributos.size or 0,
                    modificado = atributos.modification or 0,
                })
            end
        end
    end

    -- más nuevos primero
    table.sort(items, function(a, b)
        return a.nombre > b.nombre
    end)

    return items
end

function Almacen.borrar(ruta)
    return os.remove(ruta)
end

-- "1,4 KB" / "3,2 MB", para mostrar en listas.
function Almacen.tamanoLegible(bytes)
    bytes = tonumber(bytes) or 0
    if bytes < 1024 then
        return bytes .. " B"
    elseif bytes < 1024 * 1024 then
        return string.format("%.1f KB", bytes / 1024)
    end
    return string.format("%.1f MB", bytes / (1024 * 1024))
end

return Almacen
