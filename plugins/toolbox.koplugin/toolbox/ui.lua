--[[--
UI: atajos para las cosas que toda herramienta termina necesitando.

Avisos, confirmaciones y cierre seguro de widgets. Nada de lógica de negocio.
--]]

local ConfirmBox = require("ui/widget/confirmbox")
local InfoMessage = require("ui/widget/infomessage")
local UIManager = require("ui/uimanager")
local _ = require("gettext")

local UI = {}

-- Aviso breve que se cierra solo.
function UI.aviso(texto, segundos)
    UIManager:show(InfoMessage:new{
        text = texto,
        timeout = segundos or 2,
    })
end

-- Aviso largo, para errores. Se toca para cerrar.
function UI.error(texto)
    UIManager:show(InfoMessage:new{
        text = texto,
        timeout = 5,
    })
end

-- Pregunta Sí/No. `alConfirmar` se ejecuta solo si elige "Sí".
function UI.confirmar(texto, alConfirmar, alCancelar)
    UIManager:show(ConfirmBox:new{
        text = texto,
        ok_text = _("Sí"),
        cancel_text = _("No"),
        ok_callback = alConfirmar,
        cancel_callback = alCancelar,
    })
end

-- Cerrar sin explotar si el widget ya no existe.
function UI.cerrar(widget)
    if widget then
        UIManager:close(widget)
    end
end

return UI
