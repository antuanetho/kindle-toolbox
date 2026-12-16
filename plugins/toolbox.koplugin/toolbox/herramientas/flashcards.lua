--[[--
Herramienta: Flashcards.

Primera herramienta con red. Levanta un servidor HTTP local y sirve las
palabras guardadas por el Vocabulary Builder de KOReader, para repasarlas
desde el navegador del celular.

El celular no habla con KOReader: habla con una API HTTP mínima, documentada
en docs/API.md. La app web y la app Android consumen esa misma API.

Solo lectura sobre la base de vocabulario. El progreso de repaso y los mazos
guardados viven en JSON propios, aparte.
--]]

local KeyValuePage = require("ui/widget/keyvaluepage")
local NetworkMgr = require("ui/network/manager")
local UIManager = require("ui/uimanager")
local json = require("json")
local Almacen = require("toolbox.almacen")
local Descubrimiento = require("toolbox.descubrimiento")
local Diccionario = require("toolbox.diccionario")
local Dispositivo = require("toolbox.dispositivo")
local Mazos = require("toolbox.mazos")
local Red = require("toolbox.red")
local Repaso = require("toolbox.repaso")
local Servidor = require("toolbox.servidor")
local UI = require("toolbox.ui")
local Vocabulario = require("toolbox.vocabulario")
local _ = require("gettext")

local PUERTO = 8899
local ARCHIVO_PROGRESO = "progreso.json"
local ARCHIVO_AJUSTES = "ajustes.json"

-- Paginado de las listas. 50 entra cómodo en un pedido y alcanza para ver la
-- pantalla llena; el celular pide más cuando el usuario baja.
local PALABRAS_POR_PAGINA = 50
local MAXIMO_POR_PAGINA = 500

-- Cuántas definiciones se buscan en un solo pedido de /api/definiciones.
-- sdcv es un proceso externo: de a 25 el pedido tarda segundos, no minutos, y
-- el celular puede mostrar el avance mientras pide el siguiente lote.
local DEFINICIONES_POR_LOTE = 25
local MAXIMO_DEFINICIONES = 50

local Herramienta = {
    id = "flashcards",
    nombre = _("Flashcards (vocabulario)"),
    descripcion = _("Sirve las palabras guardadas al celular como tarjetas."),
    orden = 40,
}

-- Mazos que no se guardan: se resuelven en cada pedido.
local MAZO_TODAS = "todas"
local MAZO_ERRORES = "errores"

-------------------------------------------------------------------------
-- Progreso propio (nunca tocamos la base de KOReader)
-------------------------------------------------------------------------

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

-------------------------------------------------------------------------
-- Ajustes (el PIN se guarda entre sesiones)
-------------------------------------------------------------------------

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

-------------------------------------------------------------------------
-- Mazos
-------------------------------------------------------------------------

--[[--
Palabras de "mis errores": aquellas cuyo último repaso fue un fallo.

`ultimaSabia` es nuevo; para progreso.json viejos (sin ese campo) se cae a
"alguna vez la falló", que es la mejor aproximación disponible.
--]]
local function palabrasDeErrores()
    local progreso = leerProgreso()

    local entradas = {}
    for palabra, entrada in pairs(progreso) do
        if type(entrada) == "table" and type(palabra) == "string" then
            local fallo
            if entrada.ultimaSabia ~= nil then
                fallo = entrada.ultimaSabia == false
            else
                fallo = (tonumber(entrada.falladas) or 0) > 0
            end

            if fallo then
                table.insert(entradas, {
                    palabra = palabra,
                    falladas = tonumber(entrada.falladas) or 0,
                    ultima = tonumber(entrada.ultima) or 0,
                })
            end
        end
    end

    -- Primero las que más se fallaron, después las más recientes.
    table.sort(entradas, function(a, b)
        if a.falladas ~= b.falladas then
            return a.falladas > b.falladas
        end
        if a.ultima ~= b.ultima then
            return a.ultima > b.ultima
        end
        return a.palabra:lower() < b.palabra:lower()
    end)

    local lista = {}
    for _, entrada in ipairs(entradas) do
        table.insert(lista, entrada.palabra)
    end
    return lista
end

--[[--
Resuelve un id de mazo. Devuelve una tabla con nombre, palabras (nil = todas
las del Vocabulary Builder), tamaño de tanda sugerido y si es fijo.

Devuelve nil si el id no existe.
--]]
local function resolverMazo(id)
    if not id or id == "" or id == MAZO_TODAS then
        return {
            id = MAZO_TODAS,
            nombre = _("Todas las palabras"),
            tipo = "todas",
            fijo = true,
            tamano = 0,
        }
    end

    if id == MAZO_ERRORES then
        return {
            id = MAZO_ERRORES,
            nombre = _("Mis errores"),
            tipo = "errores",
            fijo = true,
            tamano = 0,
            palabras = palabrasDeErrores(),
        }
    end

    local mazo = Mazos.buscar(id)
    if not mazo then
        return nil
    end

    return {
        id = mazo.id,
        nombre = mazo.nombre,
        tipo = "guardado",
        fijo = false,
        tamano = tonumber(mazo.tamano) or 0,
        libro = mazo.libro,
        creado = mazo.creado,
        origen = mazo.origen,
        palabras = mazo.palabras,
    }
end

-- Los mazos fijos no se pueden editar ni borrar.
local function esFijo(mazo)
    return mazo == nil or mazo.fijo == true
end

-------------------------------------------------------------------------
-- API
-------------------------------------------------------------------------

local function paginaDe(pedido)
    local pagina = tonumber(pedido.parametros.pagina) or 1
    pagina = math.max(1, math.floor(pagina))

    local tamano = tonumber(pedido.parametros.tamano) or PALABRAS_POR_PAGINA
    tamano = math.floor(tamano)
    if tamano < 1 then
        tamano = PALABRAS_POR_PAGINA
    end
    tamano = math.min(tamano, MAXIMO_POR_PAGINA)

    return pagina, tamano
end

-- Campos de una palabra para las listas (sin contexto ni definición: son
-- miles y el celular solo necesita el nombre).
local function resumen(fila)
    return {
        palabra = fila.palabra,
        libro = fila.libro,
        repasos = fila.repasos,
        racha = fila.racha,
        vence = fila.vence,
        creada = fila.creada,
    }
end

local function librosDelMazo(mazo, opciones)
    if mazo.palabras == nil then
        return Vocabulario.libros()
    end

    -- Para un mazo guardado los libros se derivan de sus propias palabras.
    local cuenta = {}
    local orden = {}
    for _, fila in ipairs(Vocabulario.listar{
        palabras = mazo.palabras,
        orden = "mazo",
    }) do
        local nombre = fila.libro
        local clave = nombre or ""
        if not cuenta[clave] then
            cuenta[clave] = { nombre = nombre, total = 0 }
            table.insert(orden, clave)
        end
        cuenta[clave].total = cuenta[clave].total + 1
    end

    local lista = {}
    for _, clave in ipairs(orden) do
        table.insert(lista, cuenta[clave])
    end
    table.sort(lista, function(a, b)
        if a.total ~= b.total then
            return a.total > b.total
        end
        return tostring(a.nombre or "") < tostring(b.nombre or "")
    end)
    return lista
end

local function datosDelMazo(mazo)
    local total
    local faltantes = 0

    if mazo.palabras == nil then
        total = Vocabulario.contar()
    else
        total = Vocabulario.total{ palabras = mazo.palabras }
        faltantes = math.max(0, #mazo.palabras - total)
    end

    return {
        id = mazo.id,
        nombre = mazo.nombre,
        tipo = mazo.tipo,
        libro = mazo.libro,
        tamano = mazo.tamano or 0,
        fijo = mazo.fijo == true,
        creado = mazo.creado,
        origen = mazo.origen,
        palabras = total,
        faltantes = faltantes,
    }
end

local function listaDeMazos()
    local lista = {}

    table.insert(lista, {
        id = MAZO_TODAS,
        nombre = _("Todas las palabras"),
        tipo = "todas",
        fijo = true,
        tamano = 0,
        palabras = Vocabulario.contar(),
    })

    table.insert(lista, {
        id = MAZO_ERRORES,
        nombre = _("Mis errores"),
        tipo = "errores",
        fijo = true,
        tamano = 0,
        palabras = #palabrasDeErrores(),
    })

    for _, mazo in ipairs(Mazos.listar()) do
        table.insert(lista, {
            id = mazo.id,
            nombre = mazo.nombre,
            tipo = "guardado",
            fijo = false,
            tamano = tonumber(mazo.tamano) or 0,
            libro = mazo.libro,
            origen = mazo.origen,
            creado = mazo.creado,
            palabras = #(mazo.palabras or {}),
        })
    end

    return lista
end

-- Arma el mazo de repaso: palabras completas, con definiciones cacheadas.
local function mazoDeRepaso(pedido)
    local id = pedido.parametros.mazo
    local mazo = resolverMazo(id)
    if not mazo then
        return nil, 404, json.encode({ error = _("No existe ese mazo") })
    end

    -- Los mazos guardados conservan el orden en que se crearon; los armados
    -- usan el vencimiento, que es lo que tiene sentido para repasar.
    local orden = pedido.parametros.orden
    if not orden then
        orden = mazo.palabras and "mazo" or "vencimiento"
    end

    local palabras = Vocabulario.listar{
        palabras = mazo.palabras,
        soloPendientes = pedido.parametros.modo == "pendientes",
        orden = orden,
    }

    -- Adjuntamos solo lo que ya está en caché. Nunca disparamos sdcv desde
    -- acá: bloquearía la interfaz por cada palabra del mazo.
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

    local faltantes = 0
    if mazo.palabras then
        faltantes = math.max(0, #mazo.palabras - #palabras)
    end

    return json.encode({
        total = #palabras,
        mazo = mazo.id,
        nombre = mazo.nombre,
        orden = Vocabulario.orden(orden),
        faltantes = faltantes,
        palabras = palabras,
    })
end

local function construirRutas(ctx)
    return {
        ["GET /api/estado"] = function()
            return 200, "json", json.encode({
                nombre = "Toolbox",
                version = ctx.version,
                dispositivo = Dispositivo.modelo(),
                palabras = Vocabulario.contar(),
                mazos = #Mazos.listar() + 2,
                servidor = ctx.servidor.puerto,
            })
        end,

        ["GET /api/mazo"] = function(pedido)
            local cuerpo, codigo, error = mazoDeRepaso(pedido)
            if not cuerpo then
                return codigo, "json", error
            end
            return 200, "json", cuerpo
        end,

        ["GET /api/palabras"] = function(pedido)
            local mazo = resolverMazo(pedido.parametros.mazo)
            if not mazo then
                return 404, "json", json.encode({ error = _("No existe ese mazo") })
            end

            local pagina, tamano = paginaDe(pedido)
            local orden = pedido.parametros.orden
                or (mazo.palabras and "mazo" or "vencimiento")

            local opciones = {
                palabras = mazo.palabras,
                orden = orden,
                libro = pedido.parametros.libro,
                sinLibro = pedido.parametros.sinLibro == "1",
            }

            local total = Vocabulario.total(opciones)
            local palabras = Vocabulario.listar({
                palabras = opciones.palabras,
                orden = opciones.orden,
                libro = opciones.libro,
                sinLibro = opciones.sinLibro,
                limite = tamano,
                desplazamiento = (pagina - 1) * tamano,
            })

            local lista = {}
            for _, fila in ipairs(palabras) do
                table.insert(lista, resumen(fila))
            end

            return 200, "json", json.encode({
                mazo = mazo.id,
                nombre = mazo.nombre,
                orden = Vocabulario.orden(orden),
                pagina = pagina,
                tamano = tamano,
                total = total,
                paginas = math.ceil(total / tamano),
                libros = librosDelMazo(mazo, opciones),
                palabras = lista,
            })
        end,

        ["GET /api/mazos"] = function()
            return 200, "json", json.encode({ mazos = listaDeMazos() })
        end,

        ["POST /api/mazos"] = function(pedido)
            local ok, datos = pcall(json.decode, pedido.cuerpo or "")
            if not ok or type(datos) ~= "table" then
                return 400, "json", json.encode({ error = _("Cuerpo inválido") })
            end

            local palabras
            local origen = "manual"
            local libro = nil

            if type(datos.palabras) == "table" then
                palabras = datos.palabras
            elseif datos.desde == MAZO_ERRORES then
                palabras = palabrasDeErrores()
                origen = MAZO_ERRORES
            elseif datos.desde == "libro" then
                if type(datos.libro) ~= "string" or datos.libro == "" then
                    return 400, "json", json.encode({
                        error = _("Falta el libro"),
                    })
                end
                libro = datos.libro
                origen = "libro"
                local filas = Vocabulario.listar{
                    libro = libro,
                    orden = "alfabetico",
                }
                palabras = {}
                for _, fila in ipairs(filas) do
                    table.insert(palabras, fila.palabra)
                end
            elseif datos.desde == MAZO_TODAS then
                origen = MAZO_TODAS
                local filas = Vocabulario.listar{ orden = "alfabetico" }
                palabras = {}
                for _, fila in ipairs(filas) do
                    table.insert(palabras, fila.palabra)
                end
            else
                return 400, "json", json.encode({
                    error = _("Falta palabras o un origen de mazo"),
                })
            end

            local mazo, motivo = Mazos.crear(
                datos.nombre, palabras, datos.tamano, origen, libro)
            if not mazo then
                return 400, "json", json.encode({ error = motivo })
            end

            return 201, "json", json.encode(datosDelMazo(resolverMazo(mazo.id)))
        end,

        ["GET /api/mazos/:id"] = function(pedido)
            local id = pedido.ruta and pedido.ruta.id
            local mazo = resolverMazo(id)
            if not mazo then
                return 404, "json", json.encode({ error = _("No existe ese mazo") })
            end
            return 200, "json", json.encode(datosDelMazo(mazo))
        end,

        ["PATCH /api/mazos/:id"] = function(pedido)
            local id = pedido.ruta and pedido.ruta.id
            local mazo = resolverMazo(id)
            if not mazo then
                return 404, "json", json.encode({ error = _("No existe ese mazo") })
            end
            if esFijo(mazo) then
                return 409, "json", json.encode({
                    error = _("Ese mazo no se puede cambiar"),
                })
            end

            local ok, datos = pcall(json.decode, pedido.cuerpo or "")
            if not ok or type(datos) ~= "table" then
                return 400, "json", json.encode({ error = _("Cuerpo inválido") })
            end

            local actualizado, motivo = Mazos.actualizar(id, {
                nombre = datos.nombre,
                tamano = datos.tamano,
            })
            if not actualizado then
                return 400, "json", json.encode({ error = motivo })
            end

            return 200, "json", json.encode(datosDelMazo(resolverMazo(id)))
        end,

        ["DELETE /api/mazos/:id"] = function(pedido)
            local id = pedido.ruta and pedido.ruta.id
            local mazo = resolverMazo(id)
            if not mazo then
                return 404, "json", json.encode({ error = _("No existe ese mazo") })
            end
            if esFijo(mazo) then
                return 409, "json", json.encode({
                    error = _("Ese mazo no se puede borrar"),
                })
            end

            local ok, motivo = Mazos.borrar(id)
            if not ok then
                return 400, "json", json.encode({ error = motivo })
            end

            return 200, "json", json.encode({ ok = true })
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

        -- Definiciones en lote, para que el celular pueda repasar sin conexión.
        --
        -- Es el mismo trabajo que /api/definir (caché primero, sdcv después),
        -- pero de a varias palabras y en un solo pedido. El cliente manda solo
        -- las que no tiene guardadas y repite hasta que `faltan` sea 0.
        ["POST /api/definiciones"] = function(pedido)
            if not Diccionario.disponible() then
                return 503, "json", '{"error":"No hay diccionarios instalados"}'
            end

            local ok, datos = pcall(json.decode, pedido.cuerpo or "")
            if not ok or type(datos) ~= "table" or type(datos.palabras) ~= "table" then
                return 400, "json", '{"error":"Faltan las palabras"}'
            end

            local limite = tonumber(datos.limite) or DEFINICIONES_POR_LOTE
            limite = math.floor(limite)
            if limite < 1 then
                limite = DEFINICIONES_POR_LOTE
            end
            limite = math.min(limite, MAXIMO_DEFINICIONES)

            local lista = {}
            local procesadas = 0
            local pendientes = 0

            for _, palabra in ipairs(datos.palabras) do
                if type(palabra) == "string" and palabra ~= "" then
                    if procesadas < limite then
                        procesadas = procesadas + 1
                        local resultado = Diccionario.buscar(palabra)
                        if not resultado or resultado.sin_resultado then
                            table.insert(lista, { palabra = palabra, sin_resultado = true })
                        else
                            table.insert(lista, {
                                palabra = palabra,
                                definicion = resultado.definicion,
                                diccionario = resultado.diccionario,
                                otras = resultado.otras,
                            })
                        end
                    else
                        pendientes = pendientes + 1
                    end
                end
            end

            return 200, "json", json.encode({
                definiciones = lista,
                faltan = pendientes,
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
            -- Para el mazo "Mis errores": solo cuenta la última respuesta.
            entrada.ultimaSabia = sabia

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

-------------------------------------------------------------------------
-- Pantalla
-------------------------------------------------------------------------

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
            { _("Mazos guardados"), tostring(#Mazos.listar()) },
            { _("Palabras falladas"), tostring(#palabrasDeErrores()) },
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

local function iniciar(ctx, reintento)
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
        --[[--
        Si el puerto quedó tomado un instante (el sistema todavía no soltó una
        conexión anterior), se reintenta hasta tres veces, con 2 s entre
        intento e intento. Si sigue fallando, se muestra el error.
        --]]
        local intentos = reintento or 0
        if intentos > 1 and not ctx.servidor.reintentando then
            ctx.servidor.reintentando = true
            UIManager:scheduleIn(2, function()
                if ctx.servidor then
                    ctx.servidor.reintentando = false
                end
                iniciar(ctx, intentos - 1)
            end)
            return
        end

        ctx.servidor:cerrar()
        ctx.servidor = nil
        UI.error(_("No se pudo iniciar el servidor.") .. "\n\n" .. tostring(err))
        return
    end

    mostrarPanel(ctx)
end

-------------------------------------------------------------------------

function Herramienta.abrir(ctx)
    if ctx.servidor and ctx.servidor.activa then
        mostrarPanel(ctx)
        return
    end

    -- Ya hay un reintento en camino: no encolamos otro ni mostramos error.
    if ctx.servidor and ctx.servidor.reintentando then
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
        iniciar(ctx, 3)
    else
        NetworkMgr:runWhenOnline(function()
            iniciar(ctx, 3)
        end)
    end
end

return Herramienta
