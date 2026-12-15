package com.antuanetho.toolbox

/**
 * "Hace cuánto" en palabras, para la línea de sincronización.
 *
 * Es una función suelta para poder probarla con una hora fija: el resto de la
 * app no necesita fechas absolutas.
 */
internal fun hace(cuando: Long?, ahora: Long = System.currentTimeMillis() / 1000): String {
    if (cuando == null || cuando <= 0) {
        return "nunca"
    }
    val segundos = (ahora - cuando).coerceAtLeast(0)
    return when {
        segundos < 60 -> "recién"
        segundos < 3_600 -> "hace ${segundos / 60} min"
        segundos < 86_400 -> "hace ${segundos / 3_600} h"
        segundos < 172_800 -> "ayer"
        else -> "hace ${segundos / 86_400} días"
    }
}
