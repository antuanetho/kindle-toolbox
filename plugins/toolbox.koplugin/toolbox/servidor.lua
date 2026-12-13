--[[--
Servidor: HTTP mínimo montado sobre el servidor TCP que ya trae KOReader.

Por qué no escribimos uno propio: `ui/message/simpletcpserver` está integrado
al bucle de eventos de UIManager (vía ZMQ), así que atiende pedidos sin
bloquear la interfaz. Escribir otro sería reinventar el problema.

Decisiones:
  * Una conexión por pedido (`Connection: close`). Simple y suficiente.
  * El cascarón web (index.html) se sirve sin PIN: no tiene datos adentro.
  * Todo lo que esté bajo /api/ exige PIN, por query (`?pin=`) o header.
  * En Kindle hay que abrir el puerto en iptables; si no, la conexión
    entrante se descarta sin aviso.
--]]

local Device = require("device")
local UIManager = require("ui/uimanager")
local logger = require("logger")
local _ = require("gettext")

local Servidor = {}
Servidor.__index = Servidor

local TIPOS = {
    html = "text/html; charset=utf-8",
    json = "application/json; charset=utf-8",
    texto = "text/plain; charset=utf-8",
}

local RAZONES = {
    [200] = "OK",
    [204] = "No Content",
    [400] = "Bad Request",
    [401] = "Unauthorized",
    [404] = "Not Found",
    [405] = "Method Not Allowed",
    [500] = "Internal Server Error",
    [503] = "Service Unavailable",
}

local function urlDecode(texto)
    texto = texto:gsub("+", " ")
    return (texto:gsub("%%(%x%x)", function(hex)
        return string.char(tonumber(hex, 16))
    end))
end

-- Constructor al estilo de KOReader: Servidor:new{ puerto = ..., pin = ... }
function Servidor:new(opciones)
    local o = opciones or {}
    local instancia = setmetatable({}, Servidor)
    instancia.puerto = o.puerto or 8899
    instancia.pin = o.pin or "000000"
    instancia.rutas = o.rutas or {}
    instancia.raizWeb = o.raizWeb
    instancia.ip = nil
    instancia.activa = false
    return instancia
end

function Servidor:url()
    return string.format("http://%s:%d/?pin=%s", self.ip or "?", self.puerto, self.pin)
end

--------------------------------------------------------------------------
-- Ciclo de vida
--------------------------------------------------------------------------

function Servidor:iniciar()
    if self.activa then
        return true
    end

    local ok, SimpleTCPServer = pcall(require, "ui/message/simpletcpserver")
    if not ok then
        logger.warn("Toolbox: no está simpletcpserver", SimpleTCPServer)
        return false, _("Esta versión de KOReader no trae el servidor TCP integrado.")
    end

    self.socket = SimpleTCPServer:new{
        host = "*",
        port = self.puerto,
        receiveCallback = function(datos, cliente)
            self:_alRecibir(datos, cliente)
        end,
    }

    local arrancado, err = self.socket:start()
    if not arrancado then
        self.socket = nil
        return false, err
    end

    self:_abrirFirewall()

    local okZMQ, consulta = pcall(UIManager.insertZMQ, UIManager, self.socket)
    if not okZMQ then
        self:_apagar()
        return false, tostring(consulta)
    end
    self.consulta = consulta

    self.activa = true
    logger.info("Toolbox: servidor escuchando en el puerto " .. self.puerto)
    return true
end

function Servidor:detener()
    if not self.activa then
        return
    end
    self:_apagar()
    self.activa = false
    logger.info("Toolbox: servidor detenido")
end

function Servidor:_apagar()
    self:_cerrarFirewall()

    if self.consulta then
        pcall(UIManager.removeZMQ, UIManager, self.consulta)
        self.consulta = nil
    end

    if self.socket then
        pcall(self.socket.stop, self.socket)
        self.socket = nil
    end
end

--------------------------------------------------------------------------
-- Firewall de Kindle
--------------------------------------------------------------------------

function Servidor:_abrirFirewall()
    if not Device:isKindle() then
        return
    end

    os.execute(string.format(
        "iptables -A INPUT -p tcp --dport %d -m conntrack --ctstate NEW,ESTABLISHED -j ACCEPT",
        self.puerto))
    os.execute(string.format(
        "iptables -A OUTPUT -p tcp --sport %d -m conntrack --ctstate ESTABLISHED -j ACCEPT",
        self.puerto))

    self.firewall = true
end

function Servidor:_cerrarFirewall()
    if not self.firewall then
        return
    end

    os.execute(string.format(
        "iptables -D INPUT -p tcp --dport %d -m conntrack --ctstate NEW,ESTABLISHED -j ACCEPT",
        self.puerto))
    os.execute(string.format(
        "iptables -D OUTPUT -p tcp --sport %d -m conntrack --ctstate ESTABLISHED -j ACCEPT",
        self.puerto))

    self.firewall = false
end

--------------------------------------------------------------------------
-- Pedidos
--------------------------------------------------------------------------

function Servidor:_parsearConsulta(consulta)
    local parametros = {}
    if not consulta or consulta == "" then
        return parametros
    end

    for par in consulta:gmatch("[^&]+") do
        local clave, valor = par:match("^([^=]*)=(.*)$")
        if clave then
            parametros[urlDecode(clave)] = urlDecode(valor)
        else
            parametros[urlDecode(par)] = ""
        end
    end

    return parametros
end

function Servidor:_autorizado(datos, parametros)
    local recibido = parametros.pin
    if not recibido then
        recibido = datos:lower():match("\r?\nx%-pin:%s*([^\r\n]+)")
        recibido = recibido and recibido:gsub("%s+$", "")
    end
    return recibido == self.pin
end

function Servidor:_cuerpo(datos)
    local _, fin = datos:find("\r?\n\r?\n")
    if not fin then
        return ""
    end
    return datos:sub(fin + 1)
end

function Servidor:_alRecibir(datos, cliente)
    local metodo, objetivo = datos:match("^(%u+) ([^%s]+)")

    if not metodo then
        return self:_responder(cliente, 400, "texto", "Pedido inválido")
    end

    local camino, consulta = objetivo:match("^([^?]*)%??(.*)$")
    camino = camino or "/"
    local parametros = self:_parsearConsulta(consulta)

    if camino == "/favicon.ico" then
        return self:_responder(cliente, 204, "texto", "")
    end

    -- El cascarón de la app no tiene datos: se sirve sin PIN.
    if camino == "/" or camino == "/index.html" or camino == "/app.js" then
        return self:_servirArchivo(cliente, camino == "/" and "index.html" or camino:sub(2))
    end

    if not self:_autorizado(datos, parametros) then
        return self:_responder(cliente, 401, "json", '{"error":"PIN incorrecto"}')
    end

    local manejador = self.rutas[metodo .. " " .. camino]
    if not manejador then
        return self:_responder(cliente, 404, "json", '{"error":"No existe"}')
    end

    local ok, codigo, tipo, cuerpo = pcall(manejador, {
        metodo = metodo,
        camino = camino,
        parametros = parametros,
        cuerpo = self:_cuerpo(datos),
    })

    if not ok then
        logger.err("Toolbox: error atendiendo", camino, codigo)
        return self:_responder(cliente, 500, "json", '{"error":"Error interno"}')
    end

    return self:_responder(cliente, codigo or 200, tipo or "json", cuerpo or "")
end

function Servidor:_servirArchivo(cliente, nombre)
    local archivo = io.open(self.raizWeb .. "/" .. nombre, "rb")
    if not archivo then
        return self:_responder(cliente, 404, "texto", "Falta el archivo " .. nombre)
    end

    local contenido = archivo:read("*a")
    archivo:close()

    local tipo = nombre:match("%.js$") and "text/javascript; charset=utf-8"
        or TIPOS.html

    return self:_responder(cliente, 200, tipo, contenido)
end

function Servidor:_responder(cliente, codigo, tipo, cuerpo)
    cuerpo = cuerpo or ""

    local respuesta = table.concat({
        string.format("HTTP/1.1 %d %s", codigo, RAZONES[codigo] or "OK"),
        "Content-Type: " .. (TIPOS[tipo] or tipo or TIPOS.texto),
        "Content-Length: " .. #cuerpo,
        "Connection: close",
        "Cache-Control: no-store",
        "",
        cuerpo,
    }, "\r\n")

    if self.socket then
        self.socket:send(respuesta, cliente)
    else
        pcall(function()
            cliente:close()
        end)
    end
end

return Servidor
