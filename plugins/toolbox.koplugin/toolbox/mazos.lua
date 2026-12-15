--[[--
Mazos: colecciones de palabras guardadas por el usuario.

Un mazo es una foto: la lista de palabras queda fija en `toolbox/mazos.json`
aunque después se borren del Vocabulary Builder. Así "eliminar mazo" siempre
tiene sentido y un mazo de "mis errores" no cambia solo en medio del repaso.

Los mazos armados (todas las palabras, mis errores) no viven acá: son
consultas que resuelve flashcards.lua. Este módulo solo guarda los del
usuario y valida todo lo que llega por HTTP.
--]]

local json = require("json")
local Almacen = require("toolbox.almacen")
local logger = require("logger")
local _ = require("gettext")

local Mazos = {}

local ARCHIVO = "mazos.json"
local MAX_MAZOS = 50
local MAX_PALABRAS = 5000
local MAX_LARGO_PALABRA = 120
local MAX_LARGO_NOMBRE = 60
local MAX_TAMANO = 500

local function vacio()
    return { siguiente = 1, mazos = {} }
end

local function leer()
    local texto = Almacen.leer(Almacen.ruta(ARCHIVO))
    if not texto then
        return vacio()
    end

    local ok, datos = pcall(json.decode, texto)
    if not ok or type(datos) ~= "table" or type(datos.mazos) ~= "table" then
        logger.warn("Toolbox: mazos.json ilegible, se empieza de cero")
        return vacio()
    end

    datos.siguiente = tonumber(datos.siguiente) or 1
    return datos
end

-- Se escribe a un temporal y se renombra: si se corta la luz a mitad de
-- camino, el archivo viejo sigue entero.
local function guardar(datos)
    local ruta = Almacen.ruta(ARCHIVO)
    local temporal = ruta .. ".tmp"

    if not Almacen.escribir(temporal, json.encode(datos)) then
        return false
    end

    os.remove(ruta)
    local ok, err = os.rename(temporal, ruta)
    if not ok then
        logger.warn("Toolbox: no se pudo guardar mazos.json", err)
        return false
    end
    return true
end

local function texto(valor)
    if type(valor) ~= "string" then
        return nil
    end
    local limpio = valor:gsub("^%s+", ""):gsub("%s+$", "")
    if limpio == "" then
        return nil
    end
    return limpio
end

function Mazos.nombre(valor)
    local limpio = texto(valor)
    if not limpio then
        return nil, _("El mazo necesita un nombre")
    end
    if #limpio > MAX_LARGO_NOMBRE then
        limpio = limpio:sub(1, MAX_LARGO_NOMBRE)
    end
    return limpio
end

-- Deja la lista de palabras en algo predecible: sin vacías, sin repetidas y
-- con el largo acotado. El orden de entrada se conserva.
function Mazos.palabras(lista)
    if type(lista) ~= "table" then
        return {}
    end

    local vistas = {}
    local limpias = {}
    for _, valor in ipairs(lista) do
        local palabra = texto(valor)
        if palabra then
            palabra = palabra:sub(1, MAX_LARGO_PALABRA)
            if not vistas[palabra] then
                vistas[palabra] = true
                table.insert(limpias, palabra)
                if #limpias >= MAX_PALABRAS then
                    break
                end
            end
        end
    end

    return limpias
end

function Mazos.tamano(valor)
    local numero = tonumber(valor)
    if not numero then
        return nil
    end
    numero = math.floor(numero)
    if numero < 0 then
        return nil
    end
    return math.min(numero, MAX_TAMANO)
end

function Mazos.listar()
    local datos = leer()
    local lista = {}
    for _, mazo in ipairs(datos.mazos) do
        table.insert(lista, mazo)
    end
    return lista
end

function Mazos.buscar(id)
    if type(id) ~= "string" or id == "" then
        return nil
    end
    for _, mazo in ipairs(leer().mazos) do
        if mazo.id == id then
            return mazo
        end
    end
    return nil
end

--[[--
Crea un mazo. Las palabras ya tienen que venir resueltas (el llamador decide
si salen de los errores, de un libro o de una lista explícita).

Devuelve (mazo) o (nil, motivo).
--]]
function Mazos.crear(nombre, palabras, tamano, origen, libro)
    local limpio, errorNombre = Mazos.nombre(nombre)
    if not limpio then
        return nil, errorNombre
    end

    local lista = Mazos.palabras(palabras)
    if #lista == 0 then
        return nil, _("El mazo quedó sin palabras")
    end

    local datos = leer()
    if #datos.mazos >= MAX_MAZOS then
        return nil, string.format(_("Ya hay %d mazos guardados"), MAX_MAZOS)
    end

    local mazo = {
        id = "m" .. tostring(datos.siguiente),
        nombre = limpio,
        palabras = lista,
        tamano = Mazos.tamano(tamano) or 0,
        creado = os.time(),
        origen = type(origen) == "string" and origen or "manual",
        libro = texto(libro),
        fijo = false,
    }

    datos.siguiente = datos.siguiente + 1
    table.insert(datos.mazos, mazo)

    if not guardar(datos) then
        return nil, _("No se pudo guardar el mazo")
    end

    return mazo
end

-- Cambia el nombre y/o el tamaño de tanda. Solo mazos del usuario.
function Mazos.actualizar(id, cambios)
    local mazo = Mazos.buscar(id)
    if not mazo then
        return nil, _("No existe ese mazo")
    end

    if cambios.nombre ~= nil then
        local limpio, errorNombre = Mazos.nombre(cambios.nombre)
        if not limpio then
            return nil, errorNombre
        end
        mazo.nombre = limpio
    end

    if cambios.tamano ~= nil then
        local tamano = Mazos.tamano(cambios.tamano)
        if tamano == nil then
            return nil, _("Tamaño de tanda inválido")
        end
        mazo.tamano = tamano
    end

    local datos = leer()
    local encontrado = false
    for i, guardado in ipairs(datos.mazos) do
        if guardado.id == id then
            datos.mazos[i] = mazo
            encontrado = true
            break
        end
    end

    if not encontrado then
        return nil, _("No existe ese mazo")
    end

    if not guardar(datos) then
        return nil, _("No se pudo guardar el mazo")
    end

    return mazo
end

function Mazos.borrar(id)
    local datos = leer()

    local restantes = {}
    local encontrado = false
    for _, mazo in ipairs(datos.mazos) do
        if mazo.id == id then
            encontrado = true
        else
            table.insert(restantes, mazo)
        end
    end

    if not encontrado then
        return false, _("No existe ese mazo")
    end

    datos.mazos = restantes
    if not guardar(datos) then
        return false, _("No se pudo guardar el cambio")
    end

    return true
end

return Mazos
