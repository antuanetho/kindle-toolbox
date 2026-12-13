--[[--
Vocabulario: lee las palabras guardadas por el plugin "Vocabulary Builder"
de KOReader.

OJO: este módulo es de SOLO LECTURA. Nunca escribimos en
vocabulary_builder.sqlite3: es la base de datos del usuario y corromperla
sería imperdonable. El progreso de repaso se guarda aparte (ver flashcards.lua).

Esquema relevante (KOReader >= 2022):

    vocabulary(word, title_id, create_time, review_time, due_time,
               review_count, prev_context, next_context, streak_count, highlight)
    title(id, name, filter)

La definición del diccionario NO se guarda: Vocabulary Builder solo guarda
la palabra y el contexto donde apareció.
--]]

local DataStorage = require("datastorage")
local logger = require("logger")
local lfs = require("libs/libkoreader-lfs")

local Vocabulario = {}

local ARCHIVO = "vocabulary_builder.sqlite3"

function Vocabulario.ruta()
    return DataStorage:getSettingsDir() .. "/" .. ARCHIVO
end

function Vocabulario.disponible()
    return lfs.attributes(Vocabulario.ruta(), "mode") == "file"
end

-- Devuelve la conexión abierta, o nil si no se puede.
local function abrir()
    if not Vocabulario.disponible() then
        return nil
    end

    local ok, SQ3 = pcall(require, "lua-ljsqlite3/init")
    if not ok then
        logger.warn("Toolbox: no se pudo cargar lua-ljsqlite3", SQ3)
        return nil
    end

    local okAbrir, conn = pcall(SQ3.open, Vocabulario.ruta())
    if not okAbrir or not conn then
        logger.warn("Toolbox: no se pudo abrir la base de vocabulario")
        return nil
    end

    return conn
end

function Vocabulario.contar()
    local conn = abrir()
    if not conn then
        return 0
    end

    local ok, total = pcall(function()
        return conn:rowexec("SELECT count(0) FROM vocabulary")
    end)
    pcall(conn.close, conn)

    if not ok then
        return 0
    end
    return tonumber(total) or 0
end

-- Devuelve una lista plana y serializable:
--   { palabra, libro, resaltado, antes, despues, creada, vence, repasos, racha }
function Vocabulario.listar(opciones)
    opciones = opciones or {}

    local conn = abrir()
    if not conn then
        return {}
    end

    local sql = table.concat({
        "SELECT v.word, v.create_time, v.due_time, v.review_count, v.streak_count,",
        "       v.highlight, v.prev_context, v.next_context, t.name AS libro",
        "FROM vocabulary v",
        "LEFT JOIN title t ON t.id = v.title_id",
        -- Respetamos el filtro por libro del Vocabulary Builder: si el usuario
        -- ocultó un libro, sus palabras no deberían aparecer.
        "WHERE (t.filter IS NULL OR t.filter != 0)",
    }, "\n")

    if opciones.soloPendientes then
        sql = sql .. "\nAND v.due_time <= " .. os.time()
    end

    sql = sql .. "\nORDER BY v.due_time ASC"

    local ok, resultados = pcall(function()
        return conn:exec(sql)
    end)
    pcall(conn.close, conn)

    if not ok or not resultados or not resultados.word then
        return {}
    end

    local lista = {}
    -- conn:exec devuelve columnas como arrays: resultados.word[i], resultados.libro[i]...
    for i = 1, #resultados.word do
        table.insert(lista, {
            palabra = resultados.word[i],
            creada = tonumber(resultados.create_time[i]),
            vence = tonumber(resultados.due_time[i]),
            repasos = tonumber(resultados.review_count[i]) or 0,
            racha = tonumber(resultados.streak_count[i]) or 0,
            libro = resultados.libro[i],
            resaltado = resultados.highlight[i],
            antes = resultados.prev_context[i],
            despues = resultados.next_context[i],
        })
    end

    return lista
end

return Vocabulario
