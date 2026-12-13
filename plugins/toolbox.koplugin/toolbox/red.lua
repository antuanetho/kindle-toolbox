--[[--
Red: lo mínimo para saber en qué dirección escuchar.

No hay API portable en KOReader para "dame mi IP", así que se pregunta al
sistema. Probamos `ifconfig` (Kindle, Kobo) y caemos a `ip addr` (Android,
sistemas modernos).
--]]

local Red = {}

local function ejecutar(comando)
    local pipe = io.popen(comando .. " 2>/dev/null")
    if not pipe then
        return ""
    end
    local salida = pipe:read("*a")
    pipe:close()
    return salida or ""
end

local function esLocalValida(ip)
    return ip ~= "127.0.0.1" and ip:sub(1, 4) ~= "127."
end

function Red.ipLocal()
    local salida = ejecutar("ifconfig")
    for ip in salida:gmatch("inet addr:(%d+%.%d+%.%d+%.%d+)") do
        if esLocalValida(ip) then
            return ip
        end
    end

    salida = ejecutar("ip -4 addr")
    for ip in salida:gmatch("inet (%d+%.%d+%.%d+%.%d+)/") do
        if esLocalValida(ip) then
            return ip
        end
    end

    return nil
end

return Red
