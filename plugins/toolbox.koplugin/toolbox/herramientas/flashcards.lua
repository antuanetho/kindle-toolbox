--[[--
Herramienta: Flashcards.

Primera herramienta con red. Levanta un servidor HTTP local y sirve las
palabras guardadas por el Vocabulary Builder de KOReader, para repasarlas
desde el navegador del celular.

El celular no habla con KOReader: habla con una API HTTP mínima, documentada
en docs/API.md. La app web y la app Android consumen esa misma API.

Solo lectura sobre la base de vocabulario. El progreso de repaso se guarda
en un JSON propio, aparte.
--]]

local KeyValuePage = require("ui/widget/keyvaluepage")
local NetworkMgr = require("ui/network/manager")
local UIManager = require("ui/uimanager")
local json = require("json")
local Almacen = require("toolbox.almacen")
local Descubrimiento = require("toolbox.descubrimiento")
local Diccionario = require("toolbox.diccionario")
local Dispositivo = require("toolbox.dispositivo")
local Red = require("toolbox.red")
local Repaso = require("toolbox.repaso")
local Servidor = require("toolbox.servidor")
local UI = require("toolbox.ui")
local Vocabulario = require("toolbox.vocabulario")
local _ = require("gettext")

local PUERTO = 8899
local ARCHIVO_PROGRESO = "progreso.json"
local ARCHIVO_AJUSTES = "ajustes.json"

local Herramienta = {
    id = "flashcards",
    nombre = _("Flashcards (vocabulario)"),
    descripcion = _("Sirve las palabras guardadas al celular como tarjetas."),
    orden = 40,
}

--------------------------------------------------------------------------
-- Progreso propio (nunca tocamos la base de KOReader)
--------------------------------------------------------------------------

local function leerProgreso()
    local texto = Almacen.leer(Almacen.ruta(ARCHIVO_PROGRESO))
    if not texto then
        return {}
    end
    local ok, datos = pcall(json.decode, texto)
    if not ok or type(datos) ~= "table" then
        return {}
    end
    return datos
end

local function guardarProgreso(datos)
    Almacen.escribir(Almacen.ruta(ARCHIVO_PROGRESO), json.encode(datos))
end

--------------------------------------------------------------------------
-- Ajustes (el PIN se guarda entre sesiones)
--------------------------------------------------------------------------

local function leerAjustes()
    local texto = Almacen.leer(Almacen.ruta(ARCHIVO_AJUSTES))
    if not texto then
        return {}
    end
    local ok, datos = pcall(json.decode, texto)
    if not ok or type(datos) ~= "table" then
        return {}
    end
    return datos
end

--[[--
El PIN se genera una sola vez y queda en toolbox/ajustes.json.

Antes cambiaba en cada arranque del servidor, y eso obligaba a escribir el PIN
de nuevo en la app cada vez. Ahora la app guarda la sesión y sigue entrando
después de que el lector se suspenda o se reinicie. Se puede rotar desde el
panel cuando quieras.
--]]
local function guardarAjustes(ajustes)
    return Almacen.escribir(Almacen.ruta(ARCHIVO_AJUSTES), json.encode(ajustes))
end

local function pinGuardado()
    local pin = leerAjustes().pin
    if type(pin) == "string" and pin:match("^%d%d%d%d%d%d$") then
        return pin
    end
    return nil
end

local function nuevoPin()
    math.randomseed(os.time())
    local pin = string.format("%06d", math.random(0, 999999))
    local ajustes = leerAjustes()
    ajustes.pin = pin
    guardarAjustes(ajustes)
    return pin
end

--------------------------------------------------------------------------
-- API
--------------------------------------------------------------------------

local function construirRutas(ctx)
    return {
        ["GET /api/estado"] = function()
            return 200, "json", json.encode({
                nombre = "Toolbox",
                version = ctx.version,
                dispositivo = Dispositivo.modelo(),
                palabras = Vocabulario.contar(),
                servidor = ctx.servidor.puerto,
            })
        end,

        ["GET /api/mazo"] = function(pedido)
            local palabras = Vocabulario.listar{
                soloPendientes = pedido.parametros.modo == "pendientes",
            }

            -- Adjuntamos solo lo que ya está en caché. Nunca disparamos sdcv
            -- desde acá: bloquearía la interfaz por cada palabra del mazo.
            for _, carta in ipairs(palabras) do
                local guardada = Diccionario.definicionCacheada(carta.palabra)
                if guardada then
                    if guardada.definicion then
                        carta.definicion = guardada.definicion
                        carta.diccionario = guardada.diccionario
                        carta.otras = guardada.otras
                    elseif guardada.sin_resultado then
                        carta.sin_resultado = true
                    end
                end
            end

            return 200, "json", json.encode({
                total = #palabras,
                palabras = palabras,
            })
        end,

        ["GET /api/definir"] = function(pedido)
            local palabra = pedido.parametros.palabra

            if not palabra or palabra == "" then
                return 400, "json", '{"error":"Falta el parámetro palabra"}'
            end

            if not Diccionario.disponible() then
                return 503, "json", '{"error":"No hay diccionarios instalados"}'
            end

            local resultado = Diccionario.buscar(palabra)

            if not resultado or resultado.sin_resultado then
                return 200, "json", json.encode({
                    palabra = palabra,
                    sin_resultado = true,
                })
            end

            return 200, "json", json.encode({
                palabra = palabra,
                definicion = resultado.definicion,
                diccionario = resultado.diccionario,
                otras = resultado.otras,
            })
        end,

        ["GET /api/progreso"] = function()
            return 200, "json", json.encode(leerProgreso())
        end,

        ["POST /api/progreso"] = function(pedido)
            local ok, datos = pcall(json.decode, pedido.cuerpo or "")
            if not ok or type(datos) ~= "table" or not datos.palabra then
                return 400, "json", '{"error":"Falta el campo palabra"}'
            end

            local sabia = datos.sabia == true
            local palabra = tostring(datos.palabra)

            -- Primero el registro propio: es barato y nunca falla por culpa de
            -- la base de KOReader.
            local progreso = leerProgreso()
            local entrada = progreso[palabra] or { sabidas = 0, falladas = 0 }

            if sabia then
                entrada.sabidas = (entrada.sabidas or 0) + 1
            else
                entrada.falladas = (entrada.falladas or 0) + 1
            end
            entrada.ultima = os.time()

            progreso[palabra] = entrada
            guardarProgreso(progreso)

            -- Después, el write-back. Si falla, la respuesta lo dice: no
            -- mentimos con un 200 seco.
            local escrito, detalle = Repaso.registrar(palabra, sabia)

            local respuesta = { ok = true, kindle = escrito == true }

            if escrito then
                respuesta.racha = detalle.racha
                respuesta.repasos = detalle.repasos
                respuesta.proximo = detalle.vence
            else
                respuesta.motivo = tostring(detalle)
            end

            return 200, "json", json.encode(respuesta)
        end,
    }
end

--------------------------------------------------------------------------
-- Pantalla
--------------------------------------------------------------------------

local function mostrarPanel(ctx)
    local url = ctx.servidor:url()
    local panel

    local estadoRepaso = select(2, Repaso.estado())

    panel = KeyValuePage:new{
        title = _("Flashcards en el celular"),
        kv_pairs = {
            { _("PIN para la app"), ctx.servidor.pin },
            { _("Abrir en el navegador"), url },
            { _("Palabras guardadas"), tostring(Vocabulario.contar()) },
            { _("Diccionario"), Diccionario.disponible() and _("disponible") or _("no instalado") },
            { _("Repaso guardado en el Kindle"), estadoRepaso },
            { _("Se detiene solo"), _("a los 30 min sin uso o al suspender") },
            { _("Activar/desactivar escritura"), Repaso.habilitado() and _("activada") or _("desactivada"),
              callback = function()
                local ahora = Repaso.alternar()
                UIManager:close(panel)
                UI.aviso(ahora and _("Toolbox escribirá el repaso en el Kindle.")
                    or _("Toolbox ya no escribirá en la base del vocabulario."))
            end },
            { _("Cambiar PIN"), _("tocar"), callback = function()
                local pin = nuevoPin()
                ctx.servidor.pin = pin
                UIManager:close(panel)
                UI.aviso(_("PIN nuevo: ") .. pin .. "\n" ..
                    _("La app va a pedirlo una vez más."))
            end },
            { _("Vaciar caché de definiciones"), _("tocar"), callback = function()
                Diccionario.vaciarCache()
                UI.aviso(_("Caché vaciada"))
            end },
            { _("Detener servidor"), _("tocar"), callback = function()
                UIManager:close(panel)
                ctx.servidor:detener()
                UI.aviso(_("Servidor detenido"))
            end },
        },
    }

    UIManager:show(panel)
end

local function iniciar(ctx)
    local ip = Red.ipLocal()
    if not ip then
        UI.error(_("No se pudo detectar la dirección IP.") .. "\n" ..
            _("Revisá que el WiFi esté conectado."))
        return
    end

    if not ctx.servidor then
        ctx.servidor = Servidor:new{
            puerto = PUERTO,
            pin = pinGuardado() or nuevoPin(),
            raizWeb = ctx.raiz .. "/toolbox/web",
            descubrimiento = Descubrimiento:new{
                puertoHttp = PUERTO,
                dispositivo = Dispositivo.modelo(),
                version = ctx.version,
            },
        }
        ctx.servidor.rutas = construirRutas(ctx)
    end

    ctx.servidor.ip = ip

    local ok, err = ctx.servidor:iniciar()
    if not ok then
        ctx.servidor = nil
        UI.error(_("No se pudo iniciar el servidor.") .. "\n\n" .. tostring(err))
        return
    end

    mostrarPanel(ctx)
end

--------------------------------------------------------------------------

function Herramienta.abrir(ctx)
    if ctx.servidor and ctx.servidor.activa then
        mostrarPanel(ctx)
        return
    end

    if Vocabulario.contar() == 0 then
        UI.error(_("No hay palabras guardadas en el Vocabulary Builder.") .. "\n\n" ..
            _("Buscá palabras en el diccionario y guardalas primero."))
        return
    end

    -- Si el WiFi está apagado, KOReader lo prende y sigue. Si ya está online,
    -- arrancamos derecho: evita pasar por el camino de corrutinas del
    -- network manager cuando no hace falta.
    if NetworkMgr:isOnline() then
        iniciar(ctx)
    else
        NetworkMgr:runWhenOnline(function()
            iniciar(ctx)
        end)
    end
end

return Herramienta
