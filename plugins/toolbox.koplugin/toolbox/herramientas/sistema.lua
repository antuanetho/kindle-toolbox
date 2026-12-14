--[[--
Herramienta: Sistema.

Demuestra la tercera capacidad: ejecutar comandos del sistema sin congelar
la interfaz (Trapper crea un subproceso y muestra un widget descartable),
y mostrar el resultado en un KeyValuePage.

Todo lo que se pueda leer por API se lee por API. El shell es el último
recurso y siempre con parseo defensivo: si un comando no existe en un
modelo, simplemente falta esa fila.
--]]

local DataStorage = require("datastorage")
local Device = require("device")
local Dispositivo = require("toolbox.dispositivo")
local InfoMessage = require("ui/widget/infomessage")
local KeyValuePage = require("ui/widget/keyvaluepage")
local Trapper = require("ui/trapper")
local UIManager = require("ui/uimanager")
local _ = require("gettext")

local Herramienta = {
    id = "sistema",
    nombre = _("Sistema"),
    descripcion = _("Batería, almacenamiento, memoria y red."),
    orden = 30,
}

-- Usamos el directorio de datos de KOReader, que existe en todas las
-- plataformas (Kindle, Kobo, Android...), en vez de "/mnt/us".
local function comandoDelSistema()
    local ruta = (DataStorage:getDataDir() or "."):gsub("'", "")
    return table.concat({
        string.format("df -h '%s' 2>/dev/null | tail -1", ruta),
        "free -m 2>/dev/null | grep -i '^Mem:'",
        "ifconfig 2>/dev/null | grep 'inet addr' | head -1",
    }, "; ")
end

function Herramienta.abrir(_ctx)
    local pares = {}

    local function agregar(clave, valor)
        if valor and tostring(valor) ~= "" then
            table.insert(pares, { clave, tostring(valor) })
        end
    end

    -- 1. Lo que se puede preguntar por API, sin shell.
    local ancho, alto = Dispositivo.pantalla()
    agregar(_("Modelo"), Dispositivo.modelo())
    agregar(_("Pantalla"), ancho and alto and string.format("%d × %d px", ancho, alto))
    agregar(_("Luz frontal"), Dispositivo.luzFrontal() and _("sí") or _("no"))
    agregar(_("Teclado físico"), Dispositivo.teclado() and _("sí") or _("no"))

    local okBateria, bateria = pcall(function()
        local powerd = Device:getPowerDevice()
        if not powerd then
            return nil
        end
        local partes = { tostring(powerd:getCapacity()) .. " %" }
        if powerd:isCharging() then
            table.insert(partes, _("cargando"))
        end
        return table.concat(partes, "  ·  ")
    end)
    if okBateria then
        agregar(_("Batería"), bateria)
    end

    -- 2. Lo que solo se sabe por shell.
    local completado, salida = Trapper:dismissableRunInSubprocess(function()
        local pipe = io.popen(comandoDelSistema())
        if not pipe then
            return ""
        end
        local texto = pipe:read("*a")
        pipe:close()
        return texto
    end, _("Leyendo el sistema…"), true)

    if completado and salida then
        for linea in salida:gmatch("[^\r\n]+") do
            linea = linea:match("^%s*(.-)%s*$")

            -- df -h:  Filesystem Size Used Avail Use% Mounted
            local campos = {}
            for campo in linea:gmatch("%S+") do
                table.insert(campos, campo)
            end
            if #campos >= 6 and campos[5]:match("^%d+%%$") then
                agregar(_("Almacenamiento"), string.format(
                    "%s libres de %s (%s usado)", campos[4], campos[2], campos[5]))
            end

            -- free -m:  Mem: total used free ...
            local total, libre = linea:match("^Mem:%s+(%d+)%s+%d+%s+(%d+)")
            if total then
                agregar(_("Memoria"), string.format("%s MB libres de %s MB", libre, total))
            end

            -- ifconfig:  inet addr:192.168.1.5 ...
            local ip = linea:match("inet addr:(%d+%.%d+%.%d+%.%d+)")
            if ip then
                agregar(_("Dirección IP"), ip)
            end
        end
    end

    if #pares == 0 then
        UIManager:show(InfoMessage:new{
            text = _("No se pudo leer la información del sistema."),
            timeout = 4,
        })
        return
    end

    UIManager:show(KeyValuePage:new{
        title = _("Sistema"),
        kv_pairs = pares,
    })
end

return Herramienta
