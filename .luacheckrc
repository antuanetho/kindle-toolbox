std = "lua51"

-- KOReader no impone límite de largo de línea; tampoco nosotros.
max_line_length = false

ignore = {
    -- 2xx: variables y argumentos sin usar.
    -- Hay casos deliberados: `local ok = pcall(...)` cuando el error no nos
    -- interesa, o `ctx` en herramientas que no lo necesitan. Las advertencias
    -- de verdad (globales indefinidos, código inalcanzable, comparaciones
    -- sospechosas) siguen activas.
    "21",
    "22",
    "23",
}

-- Variables globales que expone KOReader.
globals = {
    "G_reader_settings",
    "G_defaults",
}
