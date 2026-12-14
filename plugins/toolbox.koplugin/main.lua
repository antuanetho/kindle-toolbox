--[[--
Toolbox: caja de herramientas para KOReader.

Este archivo es solo el punto de entrada: registra el menú y delega
cada herramienta a un módulo independiente dentro de `toolbox/herramientas/`.

Para agregar una herramienta nueva NO hace falta tocar este archivo:
alcanza con soltar un .lua en esa carpeta. Ver README.md.
--]]

local DataStorage = require("datastorage")
local KeyValuePage = require("ui/widget/keyvaluepage")
local UIManager = require("ui/uimanager")
local WidgetContainer = require("ui/widget/container/widgetcontainer")
local Almacen = require("toolbox.almacen")
local Dispositivo = require("toolbox.dispositivo")
local Registro = require("toolbox.registro")
local _ = require("gettext")

local Toolbox = WidgetContainer:extend{
    name = "toolbox",
    -- false = aparece también en el gestor de archivos, no solo leyendo un libro
    is_doc_only = false,
}

-- Directorio de este archivo, sin depender del directorio de trabajo.
-- Si la librería debug no está disponible, se cae a self.path.
local function directorioDelPlugin()
    local ok, fuente = pcall(function()
        return debug.getinfo(1, "S").source
    end)
    if not ok or type(fuente) ~= "string" then
        return nil
    end
    local ruta = fuente:match("^@(.*)$") or fuente
    return ruta:match("^(.*)[/\\][^/\\]+$")
end

function Toolbox:init()
    self.raiz = directorioDelPlugin() or self.path or "."
    self.herramientas = Registro.cargar(self.raiz)

    if self.ui and self.ui.menu then
        self.ui.menu:registerToMainMenu(self)
    end
end

function Toolbox:addToMainMenu(menu_items)
    local submenu = {}
    local cantidad = 0

    for _, herramienta in ipairs(self.herramientas or {}) do
        -- Una herramienta puede esconderse si el dispositivo no la soporta.
        local visible = true
        if herramienta.disponible then
            local ok, resultado = pcall(herramienta.disponible, self)
            visible = ok and resultado or false
        end

        if visible then
            cantidad = cantidad + 1
            table.insert(submenu, {
                text = herramienta.nombre,
                callback = function()
                    self:abrirHerramienta(herramienta)
                end,
            })
        end
    end

    if cantidad == 0 then
        table.insert(submenu, {
            text = _("(todavía no hay herramientas instaladas)"),
        })
    end

    table.insert(submenu, {
        text = _("Acerca de Toolbox"),
        keep_menu_open = true,
        callback = function()
            self:acercaDe()
        end,
    })

    menu_items.toolbox = {
        text = _("Toolbox"),
        sorting_hint = "more_tools",
        sub_item_table = submenu,
    }
end

function Toolbox:abrirHerramienta(herramienta)
    -- Ojo: acá NO va pcall. Varias herramientas usan Trapper, que hace
    -- coroutine.yield() para correr comandos en un subproceso; envolver eso
    -- en pcall rompe el yield. Un error acá lo reporta KOReader con su
    -- diálogo de siempre y queda en crash.log.
    herramienta.abrir(self)
end

-- Si el equipo se suspende o KOReader se cierra, el servidor no puede quedar
-- escuchando: además de gastar batería, dejaría el puerto abierto en iptables.
function Toolbox:onSuspend()
    if self.servidor then
        self.servidor:detener()
    end
end

function Toolbox:onEnterStandby()
    self:onSuspend()
end

function Toolbox:onExit()
    self:onSuspend()
end

function Toolbox:acercaDe()
    local ancho, alto = Dispositivo.pantalla()
    local pares = {
        { _("Versión"), self.version or "?" },
        { _("Herramientas"), tostring(#(self.herramientas or {})) },
        { _("Dispositivo"), Dispositivo.modelo() },
        { _("Pantalla"), ancho and alto and string.format("%d × %d", ancho, alto)
            or _("desconocida") },
        { _("Luz frontal"), Dispositivo.luzFrontal() and _("sí") or _("no") },
        { _("Teclado físico"), Dispositivo.teclado() and _("sí") or _("no") },
        { _("Carpeta del plugin"), self.raiz or "?" },
        { _("Ajustes de KOReader"), DataStorage:getSettingsDir() },
        { _("Datos de Toolbox"), Almacen.raiz() },
    }

    UIManager:show(KeyValuePage:new{
        title = _("Acerca de Toolbox"),
        kv_pairs = pares,
    })
end

return Toolbox
