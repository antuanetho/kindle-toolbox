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

-- Cuántas palabras entran en cada consulta `IN (...)`. Un pedido con 5000
-- palabras en un solo SQL anda, pero en un Kindle conviene partir el trabajo.
local LOTE_IN = 200

-- Órdenes permitidos. Es una lista blanca: el texto que llega por HTTP nunca
-- termina dentro del SQL.
local ORDENES = {
    vencimiento = "v.due_time ASC, v.word COLLATE NOCASE ASC",
    alfabetico = "v.word COLLATE NOCASE ASC",
    libro = "(t.name IS NULL), t.name COLLATE NOCASE ASC, v.word COLLATE NOCASE ASC",
    reciente = "v.create_time DESC, v.word COLLATE NOCASE ASC",
}

-- SQLite: dentro de una cadena entre comillas simples, la comilla simple se
-- escapa duplicándola.
local function citar(texto)
    return "'" .. tostring(texto):gsub("'", "''") .. "'"
end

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

-- Normaliza el orden que pide el cliente. Cualquier cosa rara cae al defecto.
function Vocabulario.orden(valor)
    if valor == "mazo" then
        -- Orden propio de un mazo guardado: no toca SQL, lo respeta la lista.
        return "mazo"
    end
    if type(valor) == "string" and ORDENES[valor] then
        return valor
    end
    return "vencimiento"
end

local function columnas()
    return table.concat({
        "SELECT v.word, v.create_time, v.due_time, v.review_count, v.streak_count,",
        "       v.highlight, v.prev_context, v.next_context, t.name AS libro",
        "FROM vocabulary v",
        "LEFT JOIN title t ON t.id = v.title_id",
        -- Respetamos el filtro por libro del Vocabulary Builder: si el usuario
        -- ocultó un libro, sus palabras no deberían aparecer.
        "WHERE (t.filter IS NULL OR t.filter != 0)",
    }, "\n")
end

-- Condiciones extra de filtrado, ya escapadas.
local function condiciones(opciones)
    local partes = {}

    if opciones.soloPendientes then
        table.insert(partes, "AND v.due_time <= " .. os.time())
    end

    if type(opciones.libro) == "string" and opciones.libro ~= "" then
        table.insert(partes, "AND t.name = " .. citar(opciones.libro))
    elseif opciones.sinLibro then
        table.insert(partes, "AND t.name IS NULL")
    end

    if #partes == 0 then
        return ""
    end
    return "\n" .. table.concat(partes, "\n")
end

local function filaDesde(resultados, i)
    return {
        palabra = resultados.word[i],
        creada = tonumber(resultados.create_time[i]),
        vence = tonumber(resultados.due_time[i]),
        repasos = tonumber(resultados.review_count[i]) or 0,
        racha = tonumber(resultados.streak_count[i]) or 0,
        libro = resultados.libro[i],
        resaltado = resultados.highlight[i],
        antes = resultados.prev_context[i],
        despues = resultados.next_context[i],
    }
end

local function minuscula(texto)
    return tostring(texto or ""):lower()
end

-- Ordena en Lua las listas que vienen de un mazo guardado (no hay SQL que
-- respete el orden del archivo).
local function ordenarEnLua(lista, orden)
    if orden == "mazo" then
        return lista
    end

    table.sort(lista, function(a, b)
        if orden == "alfabetico" then
            return minuscula(a.palabra) < minuscula(b.palabra)
        elseif orden == "libro" then
            if a.libro ~= b.libro then
                if a.libro == nil then
                    return false
                elseif b.libro == nil then
                    return true
                end
                return minuscula(a.libro) < minuscula(b.libro)
            end
            return minuscula(a.palabra) < minuscula(b.palabra)
        elseif orden == "reciente" then
            if (a.creada or 0) ~= (b.creada or 0) then
                return (a.creada or 0) > (b.creada or 0)
            end
            return minuscula(a.palabra) < minuscula(b.palabra)
        end
        -- vencimiento
        if (a.vence or 0) ~= (b.vence or 0) then
            return (a.vence or 0) < (b.vence or 0)
        end
        return minuscula(a.palabra) < minuscula(b.palabra)
    end)
    return lista
end

-- Filas completas de una lista de palabras, en el orden que se pida.
-- Las palabras que ya no están en el Vocabulary Builder se descartan.
local function porPalabras(palabras, orden)
    local conn = abrir()
    if not conn then
        return {}
    end

    local encontradas = {}
    local i = 1
    while i <= #palabras do
        local lote = {}
        local ultimo = math.min(i + LOTE_IN - 1, #palabras)
        for j = i, ultimo do
            table.insert(lote, citar(palabras[j]))
        end

        local sql = columnas() .. "\nAND v.word IN (" .. table.concat(lote, ",") .. ")"
        local ok, resultados = pcall(function()
            return conn:exec(sql)
        end)

        if ok and resultados and resultados.word then
            for k = 1, #resultados.word do
                local fila = filaDesde(resultados, k)
                encontradas[fila.palabra] = fila
            end
        end

        i = ultimo + 1
    end

    pcall(conn.close, conn)

    local lista = {}
    for _, palabra in ipairs(palabras) do
        if encontradas[palabra] then
            table.insert(lista, encontradas[palabra])
        end
    end

    return ordenarEnLua(lista, orden)
end

--[[--
Lista de palabras.

Opciones:
  * soloPendientes: solo las que vencen hoy o antes.
  * orden: "vencimiento" (defecto), "alfabetico", "libro", "reciente" o
    "mazo" (el orden en que vienen en `palabras`).
  * libro: nombre exacto del libro.
  * sinLibro: solo las que no tienen libro asociado.
  * palabras: lista cerrada de palabras (mazos guardados). Si viene, se
    ignoran `libro`/`sinLibro` salvo que también estén.
  * limite / desplazamiento: paginado.
--]]
function Vocabulario.listar(opciones)
    opciones = opciones or {}
    local orden = Vocabulario.orden(opciones.orden)

    if type(opciones.palabras) == "table" then
        local lista = porPalabras(opciones.palabras, orden)

        -- El filtro por libro también vale dentro de un mazo guardado.
        if type(opciones.libro) == "string" and opciones.libro ~= "" then
            local filtrada = {}
            for _, fila in ipairs(lista) do
                if fila.libro == opciones.libro then
                    table.insert(filtrada, fila)
                end
            end
            lista = filtrada
        elseif opciones.sinLibro then
            local filtrada = {}
            for _, fila in ipairs(lista) do
                if fila.libro == nil then
                    table.insert(filtrada, fila)
                end
            end
            lista = filtrada
        end

        if opciones.limite then
            local desde = (tonumber(opciones.desplazamiento) or 0) + 1
            local hasta = desde + (tonumber(opciones.limite) or #lista) - 1
            local pagina = {}
            for i = desde, math.min(hasta, #lista) do
                table.insert(pagina, lista[i])
            end
            lista = pagina
        end

        return lista
    end

    local conn = abrir()
    if not conn then
        return {}
    end

    local sql = columnas() .. condiciones(opciones)
        .. "\nORDER BY " .. (ORDENES[orden] or ORDENES.vencimiento)

    if opciones.limite then
        sql = sql .. string.format("\nLIMIT %d OFFSET %d",
            math.max(0, tonumber(opciones.limite) or 0),
            math.max(0, tonumber(opciones.desplazamiento) or 0))
    end

    local ok, resultados = pcall(function()
        return conn:exec(sql)
    end)
    pcall(conn.close, conn)

    if not ok or not resultados or not resultados.word then
        return {}
    end

    local lista = {}
    for i = 1, #resultados.word do
        table.insert(lista, filaDesde(resultados, i))
    end

    return lista
end

-- Cuántas palabras hay con los mismos filtros de [Vocabulario.listar], sin
-- traerlas. Para el paginado del celular.
function Vocabulario.total(opciones)
    opciones = opciones or {}

    local conn = abrir()
    if not conn then
        return 0
    end

    local sql
    if type(opciones.palabras) == "table" then
        conn:close()
        -- Los mazos guardados son chicos: contar la lista alcanza y evita
        -- duplicar la lógica de filtros. Se cuenta el mazo completo, sin la
        -- página que haya pedido el cliente.
        local todas = {
            palabras = opciones.palabras,
            libro = opciones.libro,
            sinLibro = opciones.sinLibro,
            orden = opciones.orden,
        }
        return #Vocabulario.listar(todas)
    end

    sql = "SELECT count(0) FROM vocabulary v "
        .. "LEFT JOIN title t ON t.id = v.title_id "
        .. "WHERE (t.filter IS NULL OR t.filter != 0)" .. condiciones(opciones)

    local ok, total = pcall(function()
        return conn:rowexec(sql)
    end)
    pcall(conn.close, conn)

    if not ok then
        return 0
    end
    return tonumber(total) or 0
end

-- Libros con palabras, para el filtro del celular. `nombre = nil` es el grupo
-- de palabras sin libro; el cliente lo muestra como "Sin libro".
function Vocabulario.libros()
    local conn = abrir()
    if not conn then
        return {}
    end

    local ok, resultados = pcall(function()
        return conn:exec(table.concat({
            "SELECT t.name AS libro, count(0) AS total",
            "FROM vocabulary v",
            "LEFT JOIN title t ON t.id = v.title_id",
            "WHERE (t.filter IS NULL OR t.filter != 0)",
            "GROUP BY t.name",
            "ORDER BY count(0) DESC, t.name COLLATE NOCASE ASC",
        }, "\n"))
    end)
    pcall(conn.close, conn)

    if not ok or not resultados or not resultados.total then
        return {}
    end

    local lista = {}
    for i = 1, #resultados.total do
        table.insert(lista, {
            nombre = resultados.libro[i],
            total = tonumber(resultados.total[i]) or 0,
        })
    end

    return lista
end

return Vocabulario
