--[[--
Descubrimiento: le dice a la app Android dónde está el servidor, sin que el
usuario escriba una dirección IP.

El plugin escucha un pedido UDP fijo en el puerto 8898 y responde con el
puerto HTTP y el modelo del lector. El teléfono lo manda por broadcast a la
red local; no hay mDNS ni dependencias nuevas: LuaSocket ya viene con KOReader.

Qué NO viaja por acá: el PIN. Ese se sigue pidiendo por HTTP con el header
`X-Pin`. Cualquiera en la red puede descubrir el lector, pero no puede leer
el vocabulario sin el PIN.

El objeto se registra en UIManager con `insertZMQ`, igual que el servidor
TCP: UIManager llama a `waitEvent` en su bucle normal, así que no hace falta
un temporizador propio ni despertar al equipo más seguido.
--]]

local json = require("json")
local logger = require("logger")
local socket = require("socket")

local Descubrimiento = {}
Descubrimiento.__index = Descubrimiento

-- Este puerto tiene que coincidir con PUERTO_DESCUBRIMIENTO de la app.
local PUERTO = 8898

-- Versión del protocolo. El 1 va en el pedido para poder cambiarlo sin
-- romper apps viejas (que simplemente no van a recibir respuesta).
local CONSULTA = "TOOLBOX?1"

function Descubrimiento:new(opciones)
    local o = opciones or {}
    local instancia = setmetatable({}, Descubrimiento)
    instancia.puerto = o.puerto or PUERTO
    instancia.puertoHttp = o.puertoHttp or 8899
    instancia.dispositivo = o.dispositivo
    instancia.version = o.version
    instancia.activa = false
    return instancia
end

function Descubrimiento:iniciar()
    if self.activa then
        return true
    end

    local udp, err = socket.udp()
    if not udp then
        return false, err
    end

    -- Escucha en todas las interfaces. En Kindle es la única que hay.
    local ok, errSocket = udp:setsockname("*", self.puerto)
    if not ok then
        udp:close()
        return false, errSocket
    end

    -- Sin bloqueo: UIManager ya nos llama seguido.
    udp:settimeout(0)

    self.socket = udp
    self.activa = true
    logger.info("Toolbox: descubrimiento escuchando en el puerto UDP " .. self.puerto)
    return true
end

function Descubrimiento:detener()
    if self.socket then
        pcall(self.socket.close, self.socket)
        self.socket = nil
    end
    self.activa = false
end

function Descubrimiento:respuesta()
    return json.encode({
        app = "toolbox",
        v = 1,
        puerto = self.puertoHttp,
        dispositivo = self.dispositivo or "?",
        version = self.version or "?",
    })
end

-- UIManager trata a los ZMQ como iteradores: llamar a waitEvent tiene que
-- tener el efecto y devolver nil para terminar el for. Drenamos unos pocos
-- paquetes por vuelta para no quedarnos atrás si llegan varios pedidos.
function Descubrimiento:waitEvent()
    if not self.socket then
        return
    end

    for _ = 1, 8 do
        local datos, ip, puerto = self.socket:receivefrom()
        if not datos then
            return
        end

        if datos == CONSULTA then
            pcall(self.socket.sendto, self.socket, self:respuesta(), ip, puerto)
        end
    end
end

-- UIManager:quit() llama a stop() sobre cada ZMQ registrado.
function Descubrimiento:stop()
    self:detener()
end

return Descubrimiento
