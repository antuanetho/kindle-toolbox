--[[--
Metadatos de Toolbox.

KOReader copia estas claves dentro del módulo del plugin al cargarlo,
así que `version` queda disponible como `self.version`.

Ojo: la clave `name` está obsoleta acá (el cargador lo ignora y avisa).
El nombre real se define en main.lua.
--]]

local _ = require("gettext")

return {
    fullname = _("Toolbox"),
    description = _([[Caja de herramientas: reloj, notas, sistema y lo que venga.]]),
    version = "0.4.0",
    author = "antuanetho",
}
