std = "lua51"

-- KOReader no impone límite de largo de línea; tampoco nosotros.
max_line_length = false

ignore = {
    "212", -- argumento sin usar: las herramientas reciben ctx aunque no lo usen
}

-- Variables globales que expone KOReader.
globals = {
    "G_reader_settings",
    "G_defaults",
}
