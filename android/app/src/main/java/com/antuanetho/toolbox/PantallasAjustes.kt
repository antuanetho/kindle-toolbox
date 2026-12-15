package com.antuanetho.toolbox

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Ajustes, mazos, lista de palabras y la evaluación entre tandas.
 *
 * Todo lo que se ve acá sale del estado de [RepasoViewModel]; este archivo no
 * habla con la red ni decide nada: solo pinta y llama acciones.
 */

// --- evaluación entre tandas ---------------------------------------------

@Composable
internal fun PantallaEntreTandas(vm: RepasoViewModel) {
    val estado = vm.repaso

    val desde = estado.inicioTanda.coerceIn(0, estado.decisiones.size)
    val hasta = estado.finTanda.coerceIn(desde, estado.decisiones.size)
    val decisiones = estado.decisiones.subList(desde, hasta)
    val sabidas = decisiones.count { it == true }
    val falladas = decisiones.count { it == false }
    val quedan = (estado.total - hasta).coerceAtLeast(0)
    val tandaActual = if (estado.tamanoTanda > 0) {
        (hasta + estado.tamanoTanda - 1) / estado.tamanoTanda
    } else {
        1
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Titulo("Tanda $tandaActual de ${estado.totalTandas}")
        Texto("Van $hasta de ${estado.total} palabras de la ronda.")

        Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
            Cifra(sabidas, "sabidas")
            Cifra(falladas, "a repasar")
        }

        Texto(
            if (falladas == 0) {
                "Tanda perfecta. Si seguís, las de esta tanda ya quedaron registradas."
            } else {
                "Podés repetir solo las que fallaste antes de seguir."
            },
        )
        Avisos(vm)

        if (quedan > 0) {
            Boton(
                texto = "Seguir con ${if (quedan == 1) "la última palabra" else "las $quedan que faltan"}",
                colorFondo = Acento,
                onClick = vm::seguirTanda,
            )
        } else {
            Boton(
                texto = "Terminar la ronda",
                colorFondo = Acento,
                onClick = vm::terminarRonda,
            )
        }

        if (falladas > 0) {
            BotonSecundario(
                texto = "Repetir las falladas de esta tanda",
                onClick = vm::repetirTanda,
            )
        }

        if (quedan > 0) {
            BotonSecundario("Terminar la ronda", onClick = vm::terminarRonda)
        }

        TextButton(onClick = vm::ultimaTarjeta) {
            Text("Volver a la última tarjeta", fontSize = 14.sp, color = Tenue)
        }
    }
}

// --- ajustes --------------------------------------------------------------

@Composable
internal fun PantallaAjustes(vm: RepasoViewModel) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        TextButton(onClick = vm::atras) {
            Text("← Inicio", fontSize = 14.sp, color = Tenue)
        }
        Titulo("Ajustes")
        Avisos(vm)

        Texto("Tamaño de tanda del repaso", tamano = 13.sp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            tamanosDeTanda.forEach { tamano ->
                Chip(
                    texto = etiquetaTanda(tamano),
                    seleccionado = vm.tamanoTanda == tamano,
                    onClick = { vm.cambiarTamanoTanda(tamano) },
                )
            }
        }
        Texto(
            "Con tandas, al terminar cada grupo ves la evaluación y elegís si " +
                "seguir o repetir solo lo que fallaste. Sin repartir, el mazo " +
                "entero es una sola tanda.",
            tamano = 13.sp,
        )

        Separador()

        Texto("Sin conexión", tamano = 13.sp)
        when {
            vm.sincronizando -> Texto("Sincronizando con el Kindle…", tamano = 13.sp)
            vm.conectado -> Texto(
                "Kindle conectado · sincronizado ${hace(vm.ultimaSync)}.",
                tamano = 13.sp,
            )
            vm.hayDatos -> Texto(
                "Todo lo guardado está en el teléfono: podés repasar sin el " +
                    "Kindle. Última sincronización: ${hace(vm.ultimaSync)}.",
                tamano = 13.sp,
            )
            else -> Texto(
                "Todavía no hay una copia de las palabras en el teléfono.",
                tamano = 13.sp,
            )
        }
        if (vm.pendientes > 0) {
            Texto(
                if (vm.pendientes == 1) {
                    "1 respuesta esperando para enviarse al Kindle."
                } else {
                    "${vm.pendientes} respuestas esperando para enviarse al Kindle."
                },
                tamano = 13.sp,
            )
        }
        vm.versionKindle?.let { Texto("Plugin del Kindle: v$it", tamano = 12.sp) }

        BotonSecundario(
            texto = if (vm.sincronizando) "Sincronizando…" else "Sincronizar ahora",
            habilitado = !vm.sincronizando,
            onClick = { vm.sincronizar() },
        )

        BotonSecundario(
            texto = if (vm.bajandoDefiniciones) {
                "Detener la descarga de definiciones"
            } else {
                "Descargar definiciones para usar sin conexión"
            },
            onClick = {
                if (vm.bajandoDefiniciones) vm.detenerDefiniciones() else vm.descargarDefiniciones()
            },
        )
        Texto(
            if (vm.bajandoDefiniciones) {
                "Bajando definiciones: ${vm.definicionesHechas}. Faltan " +
                    "${vm.definicionesFaltantes}. Podés detener y seguir después."
            } else {
                "Definiciones guardadas: ${vm.definicionesGuardadas} · " +
                    "sin guardar: ${vm.definicionesFaltantes}."
            },
            tamano = 13.sp,
        )

        Separador()

        Texto("Palabras y mazos", tamano = 13.sp)
        BotonSecundario("Mazos guardados") { vm.abrirMazos() }
        BotonSecundario("Ver todas las palabras") { vm.abrirPalabras("todas") }
        BotonSecundario("Ver mis errores") { vm.abrirPalabras("errores") }
        Texto(
            "En Mazos podés crear uno con las palabras que fallaste o con las " +
                "de un libro, cambiarle el tamaño de tanda, renombrarlo o borrarlo.",
            tamano = 13.sp,
        )

        Separador()

        BotonSecundario("Cambiar de Kindle", onClick = vm::pedirPin)
    }
}

// --- mazos ----------------------------------------------------------------

@Composable
internal fun PantallaMazos(vm: RepasoViewModel) {
    var nuevo by rememberSaveable { mutableStateOf(false) }
    var renombrarId by rememberSaveable { mutableStateOf("") }
    var tamanoId by rememberSaveable { mutableStateOf("") }
    var borrarId by rememberSaveable { mutableStateOf("") }

    if (nuevo) {
        DialogoNuevoMazo(vm, onCerrar = { nuevo = false })
    }

    val renombrar = vm.mazos.firstOrNull { it.id == renombrarId }
    if (renombrar != null) {
        DialogoNombreMazo(
            titulo = "Renombrar mazo",
            etiqueta = "Nombre",
            valorInicial = renombrar.nombre,
            confirmar = "Guardar",
            onCancelar = { renombrarId = "" },
            onConfirmar = { nombre ->
                renombrarId = ""
                vm.renombrarMazo(renombrar.id, nombre)
            },
        )
    }

    val tamano = vm.mazos.firstOrNull { it.id == tamanoId }
    if (tamano != null) {
        DialogoTamano(
            mazo = tamano,
            onCancelar = { tamanoId = "" },
            onConfirmar = { valor ->
                tamanoId = ""
                vm.cambiarTamanoDeMazo(tamano.id, valor)
            },
        )
    }

    val borrar = vm.mazos.firstOrNull { it.id == borrarId }
    if (borrar != null) {
        AlertDialog(
            onDismissRequest = { borrarId = "" },
            title = { Text("Eliminar «${borrar.nombre}»") },
            text = {
                Text(
                    "El mazo guardado se borra. Las palabras siguen en el " +
                        "Vocabulary Builder del Kindle.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    borrarId = ""
                    vm.borrarMazo(borrar.id)
                }) {
                    Text("Eliminar", color = Rojo)
                }
            },
            dismissButton = {
                TextButton(onClick = { borrarId = "" }) {
                    Text("Cancelar", color = Tenue)
                }
            },
            containerColor = Color.White,
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        TextButton(onClick = vm::atras) {
            Text("← Ajustes", fontSize = 14.sp, color = Tenue)
        }
        Titulo("Mazos")
        Avisos(vm)

        Texto(
            "Un mazo guarda una foto de palabras: aunque después borres una del " +
                "Vocabulary Builder, el mazo la conserva. «Todas las palabras» y " +
                "«Mis errores» se arman solos y no se editan.",
            tamano = 13.sp,
        )

        Boton("Nuevo mazo") { nuevo = true }

        if (vm.cargandoMazo) {
            Texto("Cargando el mazo…", tamano = 13.sp)
        }
        if (vm.mazos.isEmpty()) {
            Texto("No hay mazos todavía.", tamano = 14.sp)
        }

        vm.mazos.forEach { mazo ->
            TarjetaMazo(
                mazo = mazo,
                onRepasar = { vm.repasarMazo(mazo.id) },
                onVer = { vm.abrirPalabras(mazo.id) },
                onRenombrar = { renombrarId = mazo.id },
                onTamano = { tamanoId = mazo.id },
                onBorrar = { borrarId = mazo.id },
            )
        }
    }
}

@Composable
private fun TarjetaMazo(
    mazo: MazoResumen,
    onRepasar: () -> Unit,
    onVer: () -> Unit,
    onRenombrar: () -> Unit,
    onTamano: () -> Unit,
    onBorrar: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(Forma)
            .background(Color.White)
            .border(1.dp, Linea, Forma)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = mazo.nombre,
                modifier = Modifier.weight(1f),
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = Tinta,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (mazo.fijo) {
                Text("fijo", fontSize = 11.sp, color = Tenue)
            }
        }

        Texto(mazo.detalle, tamano = 13.sp)
        Texto(etiquetaTanda(mazo.tamano), tamano = 12.sp)

        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            Enlace("Repasar", onClick = onRepasar)
            Enlace("Ver", color = Tinta, onClick = onVer)
        }

        if (!mazo.fijo) {
            Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                Enlace("Renombrar", color = Tinta, onClick = onRenombrar)
                Enlace("Tanda", color = Tinta, onClick = onTamano)
                Enlace("Eliminar", color = Rojo, onClick = onBorrar)
            }
        }
    }
}

@Composable
private fun DialogoNuevoMazo(vm: RepasoViewModel, onCerrar: () -> Unit) {
    var nombre by rememberSaveable { mutableStateOf("") }
    var origen by rememberSaveable { mutableStateOf("errores") }
    var libro by rememberSaveable { mutableStateOf("") }

    val libros = vm.librosTodos

    AlertDialog(
        onDismissRequest = onCerrar,
        title = { Text("Nuevo mazo") },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    value = nombre,
                    onValueChange = { nombre = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Nombre del mazo") },
                    singleLine = true,
                    shape = FormaBoton,
                    colors = coloresDeCampo(),
                )

                Text("Palabras del mazo", fontSize = 13.sp, color = Tenue)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Chip(
                        texto = "Mis errores",
                        seleccionado = origen == "errores",
                        onClick = {
                            origen = "errores"
                            libro = ""
                        },
                    )
                    Chip(
                        texto = "Todas",
                        seleccionado = origen == "todas",
                        onClick = {
                            origen = "todas"
                            libro = ""
                        },
                    )
                }

                if (libros.isNotEmpty()) {
                    Text("O las de un libro", fontSize = 13.sp, color = Tenue)
                    Column(
                        modifier = Modifier.heightIn(max = 220.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        libros.forEach { cada ->
                            val nombreLibro = cada.nombre
                            if (nombreLibro == null) {
                                Texto(
                                    "Sin libro (${cada.total}) no se puede elegir acá.",
                                    tamano = 12.sp,
                                )
                            } else {
                                Chip(
                                    texto = "${recortar(nombreLibro, 28)} (${cada.total})",
                                    seleccionado = origen == "libro" && libro == nombreLibro,
                                    modifier = Modifier.fillMaxWidth(),
                                    onClick = {
                                        origen = "libro"
                                        libro = nombreLibro
                                    },
                                )
                            }
                        }
                    }
                } else {
                    Texto(
                        "No se pudieron leer los libros. Igual podés crear el mazo " +
                            "con mis errores.",
                        tamano = 12.sp,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = nombre.isNotBlank() && !vm.trabajando &&
                    (origen != "libro" || libro.isNotBlank()),
                onClick = {
                    onCerrar()
                    when (origen) {
                        "todas" -> vm.crearMazoConTodas(nombre)
                        "libro" -> vm.crearMazoDeLibro(nombre, libro)
                        else -> vm.crearMazoConErrores(nombre)
                    }
                },
            ) {
                Text(if (vm.trabajando) "Creando…" else "Crear", color = Acento)
            }
        },
        dismissButton = {
            TextButton(onClick = onCerrar) {
                Text("Cancelar", color = Tenue)
            }
        },
        containerColor = Color.White,
    )
}

@Composable
private fun DialogoTamano(
    mazo: MazoResumen,
    onCancelar: () -> Unit,
    onConfirmar: (Int) -> Unit,
) {
    var tamano by rememberSaveable { mutableStateOf(mazo.tamano) }

    AlertDialog(
        onDismissRequest = onCancelar,
        title = { Text("Tanda de «${mazo.nombre}»") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "Se guarda en el mazo y se usa cuando lo repases desde la app.",
                    fontSize = 14.sp,
                    color = Tenue,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    tamanosDeTanda.forEach { valor ->
                        Chip(
                            texto = etiquetaTanda(valor),
                            seleccionado = tamano == valor,
                            onClick = { tamano = valor },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirmar(tamano) }) {
                Text("Guardar", color = Acento)
            }
        },
        dismissButton = {
            TextButton(onClick = onCancelar) {
                Text("Cancelar", color = Tenue)
            }
        },
        containerColor = Color.White,
    )
}

/** Diálogo de un solo campo, para nombrar o renombrar un mazo. */
@Composable
internal fun DialogoNombreMazo(
    titulo: String,
    etiqueta: String,
    valorInicial: String,
    confirmar: String,
    onCancelar: () -> Unit,
    onConfirmar: (String) -> Unit,
) {
    var nombre by rememberSaveable(valorInicial) { mutableStateOf(valorInicial) }

    AlertDialog(
        onDismissRequest = onCancelar,
        title = { Text(titulo) },
        text = {
            OutlinedTextField(
                value = nombre,
                onValueChange = { nombre = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(etiqueta) },
                singleLine = true,
                shape = FormaBoton,
                colors = coloresDeCampo(),
            )
        },
        confirmButton = {
            TextButton(
                enabled = nombre.isNotBlank(),
                onClick = { onConfirmar(nombre) },
            ) {
                Text(confirmar, color = Acento)
            }
        },
        dismissButton = {
            TextButton(onClick = onCancelar) {
                Text("Cancelar", color = Tenue)
            }
        },
        containerColor = Color.White,
    )
}

// --- lista de palabras ----------------------------------------------------

private val ordenes = listOf(
    "vencimiento" to "Vencimiento",
    "alfabetico" to "A-Z",
    "libro" to "Libro",
    "reciente" to "Reciente",
)

@Composable
internal fun PantallaPalabras(vm: RepasoViewModel) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        TextButton(onClick = vm::atras) {
            Text("← Atrás", fontSize = 14.sp, color = Tenue)
        }
        Titulo(vm.nombreLista)
        Texto(
            if (vm.totalLista == 1) "1 palabra" else "${vm.totalLista} palabras",
            tamano = 13.sp,
        )
        Avisos(vm)

        Texto("Ordenar por", tamano = 13.sp)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ordenes.forEach { (valor, etiqueta) ->
                Chip(
                    texto = etiqueta,
                    seleccionado = vm.ordenLista == valor,
                    onClick = { vm.cambiarOrdenLista(valor) },
                )
            }
        }

        if (vm.libros.isNotEmpty()) {
            Texto("Filtrar por libro", tamano = 13.sp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Chip(
                    texto = "Todos",
                    seleccionado = vm.libroFiltro == null && !vm.soloSinLibro,
                    onClick = { vm.filtrarLibro(null) },
                )
                vm.libros.forEach { libro ->
                    val nombre = libro.nombre
                    if (nombre == null) {
                        Chip(
                            texto = "Sin libro (${libro.total})",
                            seleccionado = vm.soloSinLibro,
                            onClick = vm::filtrarSinLibro,
                        )
                    } else {
                        Chip(
                            texto = "${recortar(nombre, 24)} (${libro.total})",
                            seleccionado = !vm.soloSinLibro && vm.libroFiltro == nombre,
                            onClick = { vm.filtrarLibro(nombre) },
                        )
                    }
                }
            }
        }

        Separador()

        if (vm.palabrasLista.isEmpty() && vm.cargandoLista) {
            Texto("Leyendo palabras…", tamano = 14.sp)
        }
        if (vm.palabrasLista.isEmpty() && !vm.cargandoLista) {
            Texto("No hay palabras con este filtro.", tamano = 14.sp)
        }

        vm.palabrasLista.forEach { palabra ->
            FilaPalabra(palabra)
        }

        if (vm.paginaLista < vm.paginasLista) {
            BotonSecundario(
                texto = if (vm.cargandoLista) "Cargando…" else "Ver más",
                habilitado = !vm.cargandoLista,
                onClick = vm::cargarMas,
            )
        }
    }
}

@Composable
private fun FilaPalabra(palabra: PalabraResumen) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = palabra.palabra,
                modifier = Modifier.weight(1f),
                fontSize = 15.sp,
                color = Tinta,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = if (palabra.repasos == 1) "1 repaso" else "${palabra.repasos} repasos",
                fontSize = 12.sp,
                color = Tenue,
            )
        }
        Text(
            text = palabra.libro ?: "Sin libro",
            fontSize = 12.sp,
            color = Tenue,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Box(Modifier.fillMaxWidth().height(1.dp).background(Linea))
    }
}

// --- piezas chicas --------------------------------------------------------

/**
 * Mensaje del último cambio (mazo creado, borrado...) o el error de la última
 * operación. Se puede cerrar para no arrastrarlo entre pantallas.
 */
@Composable
internal fun Avisos(vm: RepasoViewModel) {
    val mensaje = vm.mensaje
    val error = vm.errorAjustes
    if (mensaje == null && error == null) {
        return
    }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (error != null) {
            TextoError(error)
        }
        if (mensaje != null) {
            Text(mensaje, fontSize = 14.sp, color = Acento)
        }
        TextButton(
            onClick = vm::limpiarMensaje,
            contentPadding = PaddingValues(horizontal = 0.dp, vertical = 0.dp),
        ) {
            Text("Cerrar aviso", fontSize = 12.sp, color = Tenue)
        }
    }
}

@Composable
private fun Enlace(texto: String, color: Color = Acento, onClick: () -> Unit) {
    TextButton(
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
    ) {
        Text(texto, fontSize = 14.sp, color = color, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun Separador() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(Linea))
}
