--[[--
Herramienta: Reloj.

Demuestra tres cosas que cualquier herramienta va a necesitar:
  1. Un widget propio a pantalla completa.
  2. Refresco controlado de e-ink (parcial cada minuto, total al abrir).
  3. Cancelar temporizadores al cerrar, para no dejar basura corriendo.

Nota: si el dispositivo se suspende, el reloj se apaga. Es lo esperado;
no forzamos "quedarse despierto" para no comerse la batería.
--]]

local Blitbuffer = require("ffi/blitbuffer")
local Button = require("ui/widget/button")
local CenterContainer = require("ui/widget/container/centercontainer")
local Device = require("device")
local Font = require("ui/font")
local FrameContainer = require("ui/widget/container/framecontainer")
local TextWidget = require("ui/widget/textwidget")
local UIManager = require("ui/uimanager")
local VerticalGroup = require("ui/widget/verticalgroup")
local _ = require("gettext")

local Screen = Device.screen

local Herramienta = {
    id = "reloj",
    nombre = _("Reloj"),
    descripcion = _("Hora a pantalla completa, con refresco mínimo."),
    orden = 10,
}

function Herramienta.abrir(_ctx)
    local pantalla = Screen:getSize()

    local contenedor
    local texto
    local temporizador
    local abierto = true

    local function detener()
        if temporizador then
            UIManager:unschedule(temporizador)
            temporizador = nil
        end
    end

    local function cerrar()
        abierto = false
        detener()
        if contenedor then
            UIManager:close(contenedor)
            contenedor = nil
        end
    end

    -- Se reprograma sola, alineada al cambio de minuto.
    local function tick()
        if not abierto or not contenedor then
            return
        end
        texto:setText(os.date("%H:%M"))
        UIManager:setDirty(contenedor, "partial")
        temporizador = UIManager:scheduleIn(60 - os.date("*t").sec, tick)
    end

    -- El tamaño sale de la pantalla, no de constantes: así funciona igual
    -- en un Kindle 4 de 600×800 y en un Scribe.
    -- Limitamos por alto Y por ancho: "12:34" mide ~2,7 veces el tamaño de
    -- fuente, así que dividir el ancho por 3,2 deja margen.
    local tamanoFuente = math.floor(math.min(pantalla.h * 0.35, pantalla.w / 3.2))
    tamanoFuente = math.max(40, math.min(400, tamanoFuente))

    texto = TextWidget:new{
        text = os.date("%H:%M"),
        face = Font:getFace("tfont", tamanoFuente),
    }

    contenedor = FrameContainer:new{
        margin = 0,
        padding = 0,
        bordersize = 0,
        background = Blitbuffer.COLOR_WHITE,
        dimen = pantalla,
        CenterContainer:new{
            dimen = pantalla,
            VerticalGroup:new{
                align = "center",
                texto,
                Button:new{
                    text = _("Cerrar"),
                    callback = cerrar,
                },
            },
        },
    }

    -- Si el widget se cierra por otra vía, apagamos el temporizador igual.
    contenedor.onCloseWidget = function()
        abierto = false
        detener()
    end

    UIManager:show(contenedor)
    UIManager:setDirty(contenedor, "full") -- flash: limpia el ghosting inicial
    temporizador = UIManager:scheduleIn(60 - os.date("*t").sec, tick)
end

return Herramienta
