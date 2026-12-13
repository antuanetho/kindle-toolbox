--[[--
Herramienta: Notas.

Demuestra el otro 80% de una herramienta "de verdad":
listas, entrada de texto, persistencia en disco y borrado.

Las notas son archivos .txt sueltos en <ajustes>/toolbox/notas/.
El nombre es la fecha (2026-12-13_143005.txt), así el orden alfabético
descendente ya viene ordenado por fecha.
--]]

local InputDialog = require("ui/widget/inputdialog")
local Menu = require("ui/widget/menu")
local TextViewer = require("ui/widget/textviewer")
local UIManager = require("ui/uimanager")
local T = require("ffi/util").template
local Almacen = require("toolbox.almacen")
local UI = require("toolbox.ui")
local _ = require("gettext")

local Herramienta = {
    id = "notas",
    nombre = _("Notas"),
    descripcion = _("Notas rápidas en texto plano, guardadas en el equipo."),
    orden = 20,
}

local EXTENSION = "%.txt$"

local function carpeta()
    return Almacen.ruta("notas")
end

-- 2026-12-13_143005.txt  ->  13/12/2026  14:30
local function titulo(archivo)
    local anio, mes, dia, hora, minuto =
        archivo.nombre:match("^(%d%d%d%d)%-(%d%d)%-(%d%d)_(%d%d)(%d%d)")
    if anio then
        return string.format("%s/%s/%s  %s:%s", dia, mes, anio, hora, minuto)
    end
    return archivo.nombre
end

local function nuevaNota(alGuardar)
    local dialogo

    dialogo = InputDialog:new{
        title = _("Nueva nota"),
        input = "",
        input_hint = _("Escribí la nota…"),
        buttons = {{
            {
                text = _("Cancelar"),
                callback = function()
                    UI.cerrar(dialogo)
                end,
            },
            {
                text = _("Guardar"),
                is_enter_default = true,
                callback = function()
                    local contenido = dialogo:getInputText()
                    if not contenido or contenido == "" then
                        UI.aviso(_("La nota está vacía"))
                        return
                    end

                    local nombre = os.date("%Y-%m-%d_%H%M%S") .. ".txt"
                    local ok = Almacen.escribir(carpeta() .. "/" .. nombre, contenido)

                    UI.cerrar(dialogo)
                    if ok then
                        UI.aviso(_("Nota guardada"))
                        if alGuardar then
                            alGuardar()
                        end
                    else
                        UI.error(_("No se pudo guardar la nota. Revisá el espacio libre."))
                    end
                end,
            },
        }},
    }

    UIManager:show(dialogo)
    dialogo:onShowKeyboard()
end

local abrirLista

abrirLista = function(modo)
    local menu

    local function construir()
        local items = {}
        local archivos = Almacen.listar(carpeta(), EXTENSION)

        if modo == "leer" then
            table.insert(items, {
                text = "＋ " .. _("Nueva nota"),
                callback = function()
                    nuevaNota(function()
                        menu:switchItemTable(nil, construir())
                        UIManager:setDirty(menu, "ui")
                    end)
                end,
            })
        end

        if #archivos == 0 then
            table.insert(items, {
                text = _("(todavía no hay notas)"),
            })
        end

        for _, archivo in ipairs(archivos) do
            local nombreVisible = titulo(archivo)

            table.insert(items, {
                text = string.format("%s   ·   %s", nombreVisible,
                    Almacen.tamanoLegible(archivo.tamano)),
                callback = function()
                    if modo == "borrar" then
                        UI.confirmar(
                            T(_("¿Borrar la nota del %1?"), nombreVisible),
                            function()
                                Almacen.borrar(archivo.ruta)
                                menu:switchItemTable(nil, construir())
                                UIManager:setDirty(menu, "ui")
                            end)
                    else
                        UIManager:show(TextViewer:new{
                            title = nombreVisible,
                            text = Almacen.leer(archivo.ruta) or "",
                        })
                    end
                end,
            })
        end

        if modo == "leer" and #archivos > 0 then
            table.insert(items, {
                text = _("Borrar notas…"),
                callback = function()
                    UI.cerrar(menu)
                    abrirLista("borrar")
                end,
            })
        end

        return items
    end

    menu = Menu:new{
        title = modo == "borrar" and _("Borrar notas") or _("Notas"),
        item_table = construir(),
    }

    UIManager:show(menu)
end

function Herramienta.abrir(_ctx)
    abrirLista("leer")
end

return Herramienta
