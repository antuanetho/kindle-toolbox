--[[--
Dispositivo: consultas al equipo que sobreviven a los cambios de KOReader.

KOReader movió el modelo de lugar más de una vez:

  * versiones viejas: `Device:getModel()` (método)
  * versiones intermedias: `Device:model()` (método)
  * desde 2025/2026: `Device.model` (campo de texto)

Llamar `Device:model()` cuando `model` ya es texto lanza
"attempt to call method 'model' (a string value)" y KOReader se cierra con
su diálogo de crash. Eso pasaba al abrir "Acerca de Toolbox".

Acá se prueban todas las variantes conocidas y siempre se devuelve un valor
usable. El resto del plugin consulta el equipo a través de este módulo y no
toca `Device` directamente.
--]]

local Device = require("device")
local _ = require("gettext")

local Dispositivo = {}

-- Llama a un método solo si realmente es una función. En KOReader muchos de
-- estos nombres pasaron de método a campo (o al revés) entre versiones.
local function invocar(objeto, nombre)
    local metodo = objeto and objeto[nombre]
    if type(metodo) ~= "function" then
        return nil
    end
    local ok, resultado = pcall(metodo, objeto)
    if ok then
        return resultado
    end
    return nil
end

local function texto(valor)
    if type(valor) == "string" and valor ~= "" then
        return valor
    end
    return nil
end

-- Nombre del modelo: "KindleBasic5", "Kobo Aura", etc.
function Dispositivo.modelo()
    -- 1. Campo de texto (KOReader 2025/2026 en adelante).
    local modelo = texto(Device.model)
    if modelo then
        return modelo
    end

    -- 2. Métodos, del más nuevo al más viejo.
    for _, nombre in ipairs({ "model", "getModel", "info" }) do
        modelo = texto(invocar(Device, nombre))
        if modelo then
            return modelo
        end
    end

    return _("desconocido")
end

-- Capacidades que KOReader declara como función (`hasFrontlight`, `hasKeys`,
-- `isKindle`) o, en alguna versión futura, como campo booleano.
function Dispositivo.capacidad(nombre)
    local valor = Device[nombre]
    if type(valor) == "function" then
        return invocar(Device, nombre) and true or false
    end
    return valor and true or false
end

function Dispositivo.luzFrontal()
    return Dispositivo.capacidad("hasFrontlight")
end

function Dispositivo.teclado()
    return Dispositivo.capacidad("hasKeys")
end

function Dispositivo.esKindle()
    return Dispositivo.capacidad("isKindle")
end

-- Ancho y alto de la pantalla en píxeles. Devuelve nil si la versión de
-- KOReader no expone `Device.screen` (no debería pasar).
function Dispositivo.pantalla()
    local screen = Device.screen
    if not screen then
        return nil, nil
    end

    local ancho = invocar(screen, "getWidth")
    local alto = invocar(screen, "getHeight")
    if ancho and alto then
        return ancho, alto
    end

    -- Alternativa: getSize() devuelve un Geom con w y h.
    local tamano = invocar(screen, "getSize")
    if type(tamano) == "table" then
        return tamano.w, tamano.h
    end

    return nil, nil
end

return Dispositivo
