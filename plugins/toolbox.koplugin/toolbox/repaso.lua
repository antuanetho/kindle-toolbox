--[[--
Repaso: escribe el resultado de un repaso de vuelta en la base del
Vocabulary Builder de KOReader.

Este es el ÚNICO módulo del proyecto que escribe en
vocabulary_builder.sqlite3. Todo lo demás es de solo lectura.

Las tres guardas, y por qué cada una:

  1. Respaldo previo. Antes de cada escritura hay una copia consistente de la
     base en toolbox/respaldos/. Si no se puede respaldar, NO se escribe.
     El historial de vocabulario de un lector son años de lectura y no se
     puede regenerar.
  2. Versión de esquema. Se compara PRAGMA user_version con la que conocemos.
     Si KOReader cambió el esquema, no adivinamos columnas: no escribimos.
  3. Concurrencia. KOReader no guarda cada respuesta al instante: acumula los
     cambios en memoria y los vuelca al cerrar el diálogo. Si escribimos con
     ese diálogo abierto, al cerrarlo nos pisa la actualización (lost update).
     Mientras esté abierto, no escribimos.

La escritura es siempre un UPDATE de cuatro columnas numéricas de una fila que
ya existe. Nunca INSERT, nunca DELETE, nunca cambios de esquema.

Los intervalos son una réplica de VocabularyBuilder:gotOrForgot, en
plugins/vocabbuilder.koplugin/db.lua de KOReader.
--]]--

local UIManager = require("ui/uimanager")
local logger = require("logger")
local lfs = require("libs/libkoreader-lfs")
local Almacen = require("toolbox.almacen")
local Vocabulario = require("toolbox.vocabulario")
local _ = require("gettext")

local Repaso = {}

local VERSION_ESQUEMA = 20240905
local CARPETA_RESPALDOS = "respaldos"
local MAX_RESPALDOS = 5
local CLAVE_AJUSTE = "toolbox_escribir_vocabulario"

local MINUTO = 60
local HORA = 3600
local DIA = 24 * HORA

--------------------------------------------------------------------------
-- Intervalos (réplica de gotOrForgot)
--------------------------------------------------------------------------

local INTERVALOS = {
    [0] = 5 * MINUTO,
    [1] = 30 * MINUTO,
    [2] = 12 * HORA,
    [3] = 24 * HORA,
    [4] = 48 * HORA,
    [5] = 96 * HORA,
    [6] = 7 * DIA,
    [7] = 15 * DIA,
}

-- Segundos hasta el próximo repaso, según la racha que queda tras responder.
function Repaso.intervalo(racha)
    racha = math.max(0, tonumber(racha) or 0)

    local fijo = INTERVALOS[racha]
    if fijo then
        return fijo
    end

    -- A partir de 8 aciertos seguidos: 30 días, duplicando. El techo de 6
    -- doblajes (≈5 años) es el mismo de KOReader; sin él una racha alta
    -- agendaría la palabra para dentro de un siglo.
    return math.floor(30 * DIA * 2 ^ math.min(racha - 8, 6))
end

-- Valores nuevos de las cuatro columnas. Puro: no toca la base.
-- Devuelve { repasos, racha, revisado, vence }.
function Repaso.calcular(repasos, racha, sabia)
    repasos = math.max(0, tonumber(repasos) or 0)
    racha = math.max(0, tonumber(racha) or 0)

    local nuevaRacha = sabia and (racha + 1) or 0
    local nuevosRepasos = math.max(repasos + (sabia and 1 or -1), 0)
    local ahora = os.time()

    return {
        repasos = nuevosRepasos,
        racha = nuevaRacha,
        revisado = ahora,
        vence = ahora + Repaso.intervalo(nuevaRacha),
    }
end

--------------------------------------------------------------------------
-- Ajuste: se puede apagar
--------------------------------------------------------------------------

function Repaso.habilitado()
    if not G_reader_settings then
        return true
    end
    return G_reader_settings:readSetting(CLAVE_AJUSTE, true) == true
end

function Repaso.alternar()
    local nuevo = not Repaso.habilitado()
    if G_reader_settings then
        G_reader_settings:saveSetting(CLAVE_AJUSTE, nuevo)
    end
    return nuevo
end

--------------------------------------------------------------------------
-- Base de datos
--------------------------------------------------------------------------

-- SQLite: dentro de una cadena entre comillas simples, la comilla simple se
-- escapa duplicándola. Así nunca interpolamos texto crudo venido del celular.
local function citar(texto)
    return "'" .. tostring(texto):gsub("'", "''") .. "'"
end

local function conexion()
    local ok, SQ3 = pcall(require, "lua-ljsqlite3/init")
    if not ok then
        logger.warn("Toolbox: no se pudo cargar lua-ljsqlite3", SQ3)
        return nil
    end

    local okAbrir, conn = pcall(SQ3.open, Vocabulario.ruta())
    if not okAbrir or not conn then
        logger.warn("Toolbox: no se pudo abrir la base para escribir")
        return nil
    end

    return conn
end

local function versionEsquema(conn)
    local ok, version = pcall(function()
        return conn:rowexec("PRAGMA user_version")
    end)
    if not ok then
        return nil
    end
    return tonumber(version)
end

-- Lee la fila. Devuelve { encontrada = false } si la palabra no está.
local function leerFila(conn, palabra)
    local res = conn:exec(table.concat({
        "SELECT review_count, streak_count FROM vocabulary",
        "WHERE word = " .. citar(palabra),
        "LIMIT 1",
    }, " "))

    if not res or not res.review_count or not res.review_count[1] then
        return { encontrada = false }
    end

    return {
        encontrada = true,
        repasos = tonumber(res.review_count[1]) or 0,
        racha = tonumber(res.streak_count[1]) or 0,
    }
end

--------------------------------------------------------------------------
-- Respaldos
--------------------------------------------------------------------------

local function carpetaRespaldos()
    return Almacen.ruta(CARPETA_RESPALDOS)
end

-- Copia consistente de la base. VACUUM INTO funciona con la base abierta,
-- a diferencia de copiar el archivo a mano.
local function respaldar(conn)
    local carpeta = carpetaRespaldos()
    if not Almacen.asegurarDir(carpeta) then
        return nil, _("No se pudo crear la carpeta de respaldos")
    end

    -- Un respaldo por día: si ya hay uno de hoy, se reutiliza.
    local hoy = os.date("%Y-%m-%d")
    for _, item in ipairs(Almacen.listar(carpeta, "^vocabulary_builder%-")) do
        if item.nombre:find(hoy, 1, true) then
            return item.ruta
        end
    end

    local destino = carpeta .. "/vocabulary_builder-" .. os.date("%Y-%m-%d-%H%M%S") .. ".sqlite3"

    local ok = pcall(function()
        conn:exec("VACUUM INTO " .. citar(destino))
    end)

    local tamano = lfs.attributes(destino, "size")
    if not ok or not tamano or tamano == 0 then
        -- SQLite viejo, sin VACUUM INTO. Un checkpoint primero deja el
        -- archivo principal consistente; después una copia simple.
        logger.warn("Toolbox: VACUUM INTO falló, se intenta copia simple")
        pcall(function() conn:exec("PRAGMA wal_checkpoint(TRUNCATE)") end)

        local origen = io.open(Vocabulario.ruta(), "rb")
        if not origen then
            return nil, _("No se pudo leer la base para respaldarla")
        end
        local contenido = origen:read("*a")
        origen:close()

        if not contenido or contenido == "" then
            return nil, _("El respaldo quedó vacío")
        end

        local archivo = io.open(destino, "wb")
        if not archivo then
            return nil, _("No se pudo escribir el respaldo")
        end
        archivo:write(contenido)
        archivo:close()
    end

    -- Se conservan los últimos MAX_RESPALDOS (Almacen.listar ordena de más
    -- nuevo a más viejo).
    local todos = Almacen.listar(carpeta, "^vocabulary_builder%-")
    for i = MAX_RESPALDOS + 1, #todos do
        Almacen.borrar(todos[i].ruta)
    end

    logger.info("Toolbox: respaldo del vocabulario en " .. destino)
    return destino
end

function Repaso.respaldos()
    return Almacen.listar(carpetaRespaldos(), "^vocabulary_builder%-")
end

--------------------------------------------------------------------------
-- Concurrencia
--------------------------------------------------------------------------

-- Mejor esfuerzo: el diálogo del Vocabulary Builder es un FocusManager con
-- `item_table` y una referencia al plugin. Si no podemos inspeccionar la pila
-- de ventanas, se asume que no está abierto.
local function dialogoAbierto()
    local ok, pila = pcall(function()
        return UIManager._window_stack
    end)
    if not ok or type(pila) ~= "table" then
        return false
    end

    for _, entrada in ipairs(pila) do
        local widget = type(entrada) == "table" and (entrada.widget or entrada) or nil
        if type(widget) == "table" and widget.item_table ~= nil and widget.vocabbuilder ~= nil then
            return true
        end
    end

    return false
end

--------------------------------------------------------------------------
-- Estado
--------------------------------------------------------------------------

-- Devuelve (escribible, texto para mostrar).
function Repaso.estado()
    if not Repaso.habilitado() then
        return false, _("desactivado")
    end

    if not Vocabulario.disponible() then
        return false, _("sin base de vocabulario")
    end

    local conn = conexion()
    if not conn then
        return false, _("sin acceso a SQLite")
    end

    local version = versionEsquema(conn)
    conn:close()

    if version ~= VERSION_ESQUEMA then
        return false, string.format(_("esquema %s, no se escribe"), tostring(version))
    end

    return true, _("activo")
end

--------------------------------------------------------------------------
-- Escritura
--------------------------------------------------------------------------

-- Registra un repaso. Devuelve (true, valores) o (false, motivo).
function Repaso.registrar(palabra, sabia)
    if type(palabra) ~= "string" or palabra == "" then
        return false, _("Palabra inválida")
    end

    if not Repaso.habilitado() then
        return false, _("Escritura desactivada")
    end

    if not Vocabulario.disponible() then
        return false, _("No hay base de vocabulario")
    end

    if dialogoAbierto() then
        return false, _("El Vocabulary Builder está abierto en el lector")
    end

    local conn = conexion()
    if not conn then
        return false, _("No se pudo abrir la base")
    end

    local version = versionEsquema(conn)
    if version ~= VERSION_ESQUEMA then
        conn:close()
        return false, string.format(_("Esquema desconocido (%s)"), tostring(version))
    end

    pcall(function() conn:exec("PRAGMA busy_timeout = 5000") end)

    -- Guarda dura: sin respaldo no se escribe.
    local respaldo, motivoRespaldo = respaldar(conn)
    if not respaldo then
        conn:close()
        logger.warn("Toolbox: no se respaldó, no se escribe", motivoRespaldo)
        return false, motivoRespaldo or _("No se pudo respaldar la base")
    end

    local okBegin = pcall(function() conn:exec("BEGIN IMMEDIATE") end)
    if not okBegin then
        conn:close()
        return false, _("La base está bloqueada")
    end

    local okLectura, fila = pcall(leerFila, conn, palabra)
    if not okLectura or not fila or not fila.encontrada then
        pcall(function() conn:exec("ROLLBACK") end)
        conn:close()
        return false, _("La palabra no está en el Vocabulary Builder")
    end

    local nuevos = Repaso.calcular(fila.repasos, fila.racha, sabia == true)

    local okUpdate = pcall(function()
        conn:exec(string.format(
            "UPDATE vocabulary SET review_count = %d, streak_count = %d, " ..
            "review_time = %d, due_time = %d WHERE word = %s",
            math.floor(nuevos.repasos), math.floor(nuevos.racha),
            math.floor(nuevos.revisado), math.floor(nuevos.vence),
            citar(palabra)))
    end)

    if not okUpdate then
        pcall(function() conn:exec("ROLLBACK") end)
        conn:close()
        return false, _("No se pudo guardar el repaso")
    end

    -- Si el COMMIT falla, el repaso no quedó guardado: no lo reportamos como
    -- éxito.
    local okCommit = pcall(function() conn:exec("COMMIT") end)
    if not okCommit then
        pcall(function() conn:exec("ROLLBACK") end)
        conn:close()
        return false, _("No se pudo confirmar la escritura")
    end

    conn:close()

    logger.info(string.format("Toolbox: repaso de %q guardado (racha %d)", palabra, nuevos.racha))
    return true, nuevos, respaldo
end

return Repaso
