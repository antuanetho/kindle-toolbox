--[[--
Registro de herramientas.

Cada archivo `.lua` dentro de `toolbox/herramientas/` ES una herramienta.
Se descubren solas al iniciar KOReader: no hay que anotarlas en ninguna lista.

Contrato
--------
Obligatorio:
    id      string            identificador único, sin espacios
    nombre  string            lo que se ve en el menú
    abrir   function(ctx)     ctx es la instancia del plugin (self)

Opcional:
    orden       number                    menor = más arriba (defecto: 100)
    descripcion string                    documentación
    disponible  function(ctx) -> boolean  para esconderla en dispositivos
                                          que no la soportan

Si un archivo no cumple el contrato o tira un error al cargarse, se ignora
con un aviso en el log. Una herramienta rota nunca rompe el resto.
--]]

local logger = require("logger")
local lfs = require("libs/libkoreader-lfs")

local Registro = {}

-- Prefijo de require. Mantiene las herramientas bajo el namespace del plugin
-- para no chocar con carpetas "lib/" de otros plugins.
local PREFIJO = "toolbox.herramientas"

local OBLIGATORIOS = { "id", "nombre", "abrir" }

local function validar(herramienta, archivo)
    local problemas = {}

    for _, campo in ipairs(OBLIGATORIOS) do
        if herramienta[campo] == nil then
            table.insert(problemas, campo)
        end
    end

    if herramienta.abrir ~= nil and type(herramienta.abrir) ~= "function" then
        table.insert(problemas, "abrir no es una función")
    end

    if #problemas > 0 then
        logger.warn(string.format(
            "Toolbox: la herramienta %q no cumple el contrato (falta o inválido: %s)",
            archivo, table.concat(problemas, ", ")))
        return false
    end

    return true
end

-- raiz = directorio del plugin (donde está main.lua)
function Registro.cargar(raiz)
    local resultado = {}
    local carpeta = raiz .. "/toolbox/herramientas"

    if lfs.attributes(carpeta, "mode") ~= "directory" then
        logger.warn("Toolbox: no existe la carpeta de herramientas", carpeta)
        return resultado
    end

    for archivo in lfs.dir(carpeta) do
        local modulo = archivo:match("^(.-)%.lua$")

        -- Ignoramos todo lo que no sea *.lua (por ejemplo _plantilla.lua.txt).
        if modulo and modulo:sub(1, 1) ~= "_" then
            local ok, herramienta = pcall(require, PREFIJO .. "." .. modulo)

            if not ok then
                logger.warn("Toolbox: error al cargar la herramienta", modulo, herramienta)
            elseif type(herramienta) ~= "table" then
                logger.warn("Toolbox: la herramienta no devuelve una tabla", modulo)
            elseif validar(herramienta, modulo) then
                herramienta.archivo = modulo
                herramienta.orden = tonumber(herramienta.orden) or 100
                table.insert(resultado, herramienta)
            end
        end
    end

    table.sort(resultado, function(a, b)
        if a.orden ~= b.orden then
            return a.orden < b.orden
        end
        return a.id < b.id
    end)

    logger.dbg(string.format("Toolbox: %d herramienta(s) cargada(s)", #resultado))
    return resultado
end

return Registro
