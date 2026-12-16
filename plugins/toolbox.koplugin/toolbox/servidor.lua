--[[--
Servidor: HTTP mínimo montado sobre el servidor TCP que ya trae KOReader.

Por qué no escribimos uno propio: `ui/message/simpletcpserver` está integrado
al bucle de eventos de UIManager (vía ZMQ), así que atiende pedidos sin
bloquear la interfaz. Escribir otro sería reinventar el problema.

Decisiones:
  * Una conexión por pedido (`Connection: close`). Simple y suficiente.
  * El cascarón web (index.html) se sirve sin PIN: no tiene datos adentro.
  * Todo lo que esté bajo /api/ exige PIN, por query (`?pin=`) o header.
  * En Kindle hay que abrir los puertos en iptables; si no, la conexión
    entrante se descarta sin aviso.
  * Si pasan 30 minutos sin ningún pedido, el servidor se detiene solo. Es la
    única forma de no dejar la radio WiFi y el bucle de UIManager trabajando
    para siempre cuando el usuario ya terminó de repasar.
--]]

local UIManager = require("ui/uimanager")
local logger = require("logger")
local Dispositivo = require("toolbox.dispositivo")
local _ = require("gettext")

local Servidor = {}
Servidor.__index = Servidor

local TIPOS = {
    html = "text/html; charset=utf-8",
    json = "application/json; charset=utf-8",
    texto = "text/plain; charset=utf-8",
}

-- Sin pedidos en este tiempo, el servidor se apaga solo.
local INACTIVIDAD = 30 * 60

local RAZONES = {
    [200] = "OK",
    [201] = "Created",
    [204] = "No Content",
    [400] = "Bad Request",
    [401] = "Unauthorized",
    [404] = "Not Found",
    [405] = "Method Not Allowed",
    [409] = "Conflict",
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
    instancia.descubrimiento = o.descubrimiento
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

--[[--
¿El socket TCP que escucha sigue vivo?

Si `SimpleTCPServer` está creado pero su `server` ya se cerró (por ejemplo
porque KOReader lo detuvo al suspender), hay que pedir el puerto de nuevo. Si
sigue abierto, se reutiliza tal cual.
--]]
local function socketVivo(objeto)
    if not objeto or not objeto.server then
        return false
    end
    local ok, descriptor = pcall(objeto.server.getfd, objeto.server)
    if not ok then
        --[[--
        Sin `getfd` no hay forma de saber si el socket sigue abierto. Ante la
        duda, se da por vivo: cerrarlo y volver a pedir el puerto es justamente
        lo que falla con "address already in use".
        --]]
        return true
    end
    return type(descriptor) == "number" and descriptor >= 0
end

function Servidor:iniciar()
    if self.activa then
        return true
    end

    local ok, SimpleTCPServer = pcall(require, "ui/message/simpletcpserver")
    if not ok then
        logger.warn("Toolbox: no está simpletcpserver", SimpleTCPServer)
        return false, _("Esta versión de KOReader no trae el servidor TCP integrado.")
    end

    --[[--
    El socket se reutiliza entre "detener" y "reabrir". Cerrar y volver a
    pedir el puerto 8899 en el Kindle falla con "address already in use"
    mientras el sistema termina de soltar las conexiones anteriores (pasa al
    salir de Flashcards, agregar una palabra y volver a entrar).

    Solo se crea uno nuevo si el anterior está cerrado o no existe.
    --]]
    local reutilizado = socketVivo(self.socket)
    if not reutilizado then
        self:_cerrarSocket()
        self.socket = SimpleTCPServer:new{
            host = "*",
            port = self.puerto,
            receiveCallback = function(datos, cliente)
                self:_alRecibir(datos, cliente)
            end,
        }

        local arrancado, err = self.socket:start()
        if not arrancado then
            logger.warn("Toolbox: no se pudo abrir el puerto " .. self.puerto ..
                ": " .. tostring(err))
            self.socket = nil
            return false, err
        end
    end

    logger.info("Toolbox: servidor " .. (reutilizado and "reutiliza el socket"
        or "abre un socket nuevo"))

    self:_abrirFirewall()

    local okZMQ, consulta = pcall(UIManager.insertZMQ, UIManager, self.socket)
    if not okZMQ then
        self:_apagar()
        self:_cerrarSocket()
        return false, tostring(consulta)
    end
    self.consulta = consulta

    -- El descubrimiento es opcional: si el puerto UDP está ocupado o KOReader
    -- no trae LuaSocket, el servidor HTTP tiene que seguir funcionando igual.
    if self.descubrimiento then
        local okDesc, errDesc = self.descubrimiento:iniciar()
        if okDesc then
            local okZ, consultaDesc = pcall(UIManager.insertZMQ, UIManager, self.descubrimiento)
            if okZ then
                self.consultaDescubrimiento = consultaDesc
            else
                self.descubrimiento:detener()
                logger.warn("Toolbox: no se pudo registrar el descubrimiento", consultaDesc)
            end
        else
            logger.warn("Toolbox: no se pudo iniciar el descubrimiento", errDesc)
        end
    end

    self.activa = true
    self:_programarApagado()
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

--[[--
Cierra de verdad el socket TCP. Solo se usa cuando hay que descartar la
instancia (fallo al arrancar) o al salir del todo. Para "detener" no: el
socket se conserva para poder reabrir sin volver a pedir el puerto.
--]]
function Servidor:_cerrarSocket()
    if not self.socket then
        return
    end

    -- SimpleTCPServer:stop() falla si su `server` ya es nil (KOReader pudo
    -- haberlo cerrado). Se protege y, además, se cierra la referencia directa
    -- para no dejar el puerto tomado.
    pcall(function()
        self.socket:stop()
    end)
    pcall(function()
        if self.socket.server then
            self.socket.server:close()
        end
    end)

    self.socket.server = nil
    self.socket = nil
end

--[[--
Apaga el servicio sin soltar el puerto: saca el socket del bucle de
UIManager, cierra el firewall y detiene el descubrimiento. El socket TCP queda
escuchando pero nadie lo atiende, así reabrir es inmediato y sin conflictos.
--]]
function Servidor:_apagar()
    self:_cerrarFirewall()
    self:_cancelarApagado()

    if self.consultaDescubrimiento then
        pcall(UIManager.removeZMQ, UIManager, self.consultaDescubrimiento)
        self.consultaDescubrimiento = nil
    end

    if self.descubrimiento then
        self.descubrimiento:detener()
    end

    if self.consulta then
        pcall(UIManager.removeZMQ, UIManager, self.consulta)
        self.consulta = nil
    end
end

--[[--
Apagado definitivo: además de detener, libera el socket. Se llama cuando la
instancia se descarta por un error, no en el uso normal.
--]]
function Servidor:cerrar()
    self:_apagar()
    self:_cerrarSocket()
    self.activa = false
    logger.info("Toolbox: servidor cerrado")
end

--[[--
Un pedido reinicia la cuenta. Si nadie habla con el servidor en 30 minutos,
se apaga solo. No interrumpe una ronda: mientras el celular repasa hay
pedidos cada pocos segundos.

`UIManager:scheduleIn` no devuelve nada y `unschedule` espera la función, así
que guardamos la función misma: reprogramar es cancelar la anterior y agendar
otra. Si no, el primer temporizador apagaría el servidor 30 minutos después
del primer pedido, aunque siguieran llegando.
--]]
function Servidor:_cancelarApagado()
    if self.temporizador then
        pcall(UIManager.unschedule, UIManager, self.temporizador)
        self.temporizador = nil
    end
end

function Servidor:_programarApagado()
    self:_cancelarApagado()

    local function alVencer()
        self.temporizador = nil
        if not self.activa then
            return
        end
        logger.info("Toolbox: sin actividad, servidor detenido")
        self:detener()
    end

    self.temporizador = alVencer
    UIManager:scheduleIn(INACTIVIDAD, alVencer)
end

--------------------------------------------------------------------------
-- Firewall de Kindle
--------------------------------------------------------------------------

function Servidor:_abrirFirewall()
    if not Dispositivo.esKindle() then
        return
    end

    os.execute(string.format(
        "iptables -A INPUT -p tcp --dport %d -m conntrack --ctstate NEW,ESTABLISHED -j ACCEPT",
        self.puerto))
    os.execute(string.format(
        "iptables -A OUTPUT -p tcp --sport %d -m conntrack --ctstate ESTABLISHED -j ACCEPT",
        self.puerto))

    -- El descubrimiento de la app también necesita su puerto UDP. Acá no se
    -- usa conntrack: la respuesta a una difusión no siempre queda como
    -- ESTABLISHED y el celular se quedaría sin respuesta.
    if self.descubrimiento then
        local puertoUdp = self.descubrimiento.puerto
        os.execute(string.format("iptables -A INPUT -p udp --dport %d -j ACCEPT", puertoUdp))
        os.execute(string.format("iptables -A OUTPUT -p udp --sport %d -j ACCEPT", puertoUdp))
        self.firewallUdp = puertoUdp
    end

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

    if self.firewallUdp then
        os.execute(string.format("iptables -D INPUT -p udp --dport %d -j ACCEPT", self.firewallUdp))
        os.execute(string.format("iptables -D OUTPUT -p udp --sport %d -j ACCEPT", self.firewallUdp))
        self.firewallUdp = nil
    end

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

--[[--
Busca el manejador de una ruta. Primero la coincidencia exacta
("GET /api/mazo"); si no hay, prueba las rutas con parámetros
("GET /api/mazos/:id") y devuelve los valores capturados.

Los segmentos literales se escapan: una ruta como /api/mazos/:id no tiene
comodines de patrón Lua más allá del `:nombre`.
--]]
function Servidor:_buscarRuta(metodo, camino)
    local exacto = self.rutas[metodo .. " " .. camino]
    if exacto then
        return exacto, nil
    end

    for clave, manejador in pairs(self.rutas) do
        local metodoRuta, caminoRuta = clave:match("^(%u+) (.+)$")
        if metodoRuta == metodo and caminoRuta:find(":", 1, true) then
            local nombres = {}
            local partes = {}
            for parte in caminoRuta:gmatch("[^/]+") do
                local nombre = parte:match("^:(.+)$")
                if nombre then
                    table.insert(nombres, nombre)
                    table.insert(partes, "([^/]+)")
                else
                    table.insert(partes, (parte:gsub("%p", "%%%0")))
                end
            end

            local coincidencias = { camino:match("^/" .. table.concat(partes, "/") .. "$") }
            if #coincidencias == #nombres and #nombres > 0 then
                local valores = {}
                for i, nombre in ipairs(nombres) do
                    valores[nombre] = urlDecode(coincidencias[i])
                end
                return manejador, valores
            end
        end
    end

    return nil, nil
end

function Servidor:_cuerpo(datos)
    local _, fin = datos:find("\r?\n\r?\n")
    if not fin then
        return ""
    end
    return datos:sub(fin + 1)
end

function Servidor:_alRecibir(datos, cliente)
    -- Cada pedido mantiene el servidor despierto 30 minutos más.
    self:_programarApagado()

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

    local manejador, ruta = self:_buscarRuta(metodo, camino)
    if not manejador then
        return self:_responder(cliente, 404, "json", '{"error":"No existe"}')
    end

    local ok, codigo, tipo, cuerpo = pcall(manejador, {
        metodo = metodo,
        camino = camino,
        ruta = ruta,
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
