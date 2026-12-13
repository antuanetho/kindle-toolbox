// Versiones: se suben de a una y se compila. No hay catálogo todavía a
// propósito: son tres y se leen de un vistazo.
//
// Desde AGP 9 el plugin de Kotlin viene incluido: ya no se aplica
// `org.jetbrains.kotlin.android`. La versión de Kotlin la fija el plugin de
// Compose (2.5.0), que es con el que tiene que coincidir.
plugins {
    id("com.android.application") version "9.5.3" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.5.0" apply false
}
