package com.antuanetho.toolbox

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Los colores y las medidas salen de toolbox/web/index.html. La app nativa no
// inventa un lenguaje visual nuevo: es la misma pantalla, con dedo.
internal val Fondo = Color(0xFFF6F6F4)
internal val Tinta = Color(0xFF141414)
internal val Tenue = Color(0xFF6B6B6B)
internal val Linea = Color(0xFFE2E2DE)
internal val Acento = Color(0xFF2563EB)
internal val Rojo = Color(0xFFB42318)

internal val Forma = RoundedCornerShape(20.dp)
internal val FormaBoton = RoundedCornerShape(14.dp)

private val Esquema = androidx.compose.material3.lightColorScheme(
    primary = Tinta,
    onPrimary = Color.White,
    secondary = Acento,
    onSecondary = Color.White,
    background = Fondo,
    onBackground = Tinta,
    surface = Color.White,
    onSurface = Tinta,
    error = Rojo,
    outline = Linea,
)

@Composable
fun ToolboxApp(vm: RepasoViewModel, pedirPermisoRed: () -> Unit) {
    MaterialTheme(colorScheme = Esquema) {
        Surface(modifier = Modifier.fillMaxSize(), color = Fondo) {
            Box(modifier = Modifier.fillMaxSize().safeDrawingPadding()) {
                // En la web existe el botón "atrás" del navegador; acá el gesto
                // del sistema hace lo mismo. En el PIN se deja libre para que
                // el gesto cierre la app.
                BackHandler(enabled = vm.pantalla != Pantalla.PIN) {
                    vm.atras()
                }

                when (vm.pantalla) {
                    Pantalla.PIN -> PantallaPin(vm, pedirPermisoRed)
                    Pantalla.INICIO -> PantallaInicio(vm)
                    Pantalla.REPASO -> PantallaRepaso(vm)
                    Pantalla.ENTRE_TANDAS -> PantallaEntreTandas(vm)
                    Pantalla.FIN -> PantallaFin(vm)
                    Pantalla.AJUSTES -> PantallaAjustes(vm)
                    Pantalla.MAZOS -> PantallaMazos(vm)
                    Pantalla.PALABRAS -> PantallaPalabras(vm)
                }
            }
        }
    }
}

// --- 1. conectar ---------------------------------------------------------

@Composable
private fun PantallaPin(vm: RepasoViewModel, pedirPermiso: () -> Unit) {
    // La dirección manual queda escondida: el camino normal es solo el PIN.
    var manual by rememberSaveable { mutableStateOf(false) }
    val foco = remember { FocusRequester() }

    // El PIN es lo único que hay que escribir: el cursor ya está puesto.
    LaunchedEffect(Unit) { foco.requestFocus() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Spacer(Modifier.height(40.dp))
        Titulo("Conectar")

        EstadoBusqueda(vm, pedirPermiso)

        OutlinedTextField(
            value = vm.pin,
            onValueChange = vm::escribirPin,
            modifier = Modifier.fillMaxWidth().focusRequester(foco),
            label = { Text("PIN del Kindle") },
            placeholder = { Text("000000") },
            singleLine = true,
            enabled = !vm.conectando,
            textStyle = MaterialTheme.typography.titleLarge.copy(
                textAlign = TextAlign.Center,
                letterSpacing = 8.sp,
            ),
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Number,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onDone = { vm.conectar() }),
            shape = FormaBoton,
            colors = coloresDeCampo(),
            isError = vm.errorPin != null,
        )
        vm.errorPin?.let { TextoError(it) }

        Boton(
            texto = if (vm.conectando) "Conectando…" else "Entrar",
            habilitado = vm.pin.length == 6 && !vm.conectando,
            onClick = { vm.conectar() },
        )

        if (vm.hayDatos) {
            BotonSecundario("Entrar sin conexión", onClick = vm::entrarSinConexion)
            Texto(
                "Ya hay palabras guardadas en el teléfono: podés repasar sin " +
                    "encender el Kindle. Conectalo cuando quieras pasar palabras nuevas.",
                tamano = 13.sp,
            )
        }

        Texto(
            "El PIN aparece al abrir Flashcards en el Kindle. La dirección se " +
                "busca sola: los dos tienen que estar en la misma red WiFi.",
            tamano = 13.sp,
        )

        if (manual) {
            OutlinedTextField(
                value = vm.direccionManual,
                onValueChange = vm::cambiarDireccion,
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Dirección del Kindle") },
                placeholder = { Text("192.168.1.20:8899") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Uri,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(onDone = { vm.conectarManual() }),
                shape = FormaBoton,
                colors = coloresDeCampo(),
                isError = vm.errorDireccion != null,
            )
            vm.errorDireccion?.let { TextoError(it) }
            BotonSecundario("Usar esta dirección", onClick = vm::conectarManual)
        }

        TextButton(onClick = { manual = !manual }) {
            Text(
                text = if (manual) {
                    "Ocultar la dirección manual"
                } else {
                    "Escribir la dirección a mano"
                },
                fontSize = 14.sp,
                color = Tenue,
            )
        }

        Spacer(Modifier.height(40.dp))
    }
}

/**
 * Lo que está pasando en la red, en una línea: buscando, conectando, listo o
 * el motivo por el que no se encontró el lector.
 */
@Composable
private fun EstadoBusqueda(vm: RepasoViewModel, pedirPermiso: () -> Unit) {
    if (vm.permisoDenegado) {
        TextoError(
            "Android bloqueó el acceso a la red local y sin eso Toolbox no " +
                "puede encontrar el Kindle. Concedé el permiso (Dispositivos " +
                "cercanos) o tocá el botón.",
        )
        BotonSecundario("Permitir acceso a la red", onClick = pedirPermiso)
        return
    }

    if (vm.buscando) {
        FilaBusqueda("Buscando el Kindle en la red…")
        return
    }

    if (vm.conectando) {
        FilaBusqueda("Conectando con el Kindle…")
        return
    }

    val error = vm.errorConexion
    if (error != null) {
        TextoError(error)
        BotonSecundario("Buscar de nuevo", onClick = vm::buscar)
        return
    }

    val kindle = vm.kindle
    if (kindle != null) {
        val nombre = kindle.dispositivo ?: "Kindle"
        Texto("Encontrado: $nombre · ${kindle.texto}", tamano = 14.sp)
        return
    }

    // Primer instante, antes de que arranque la búsqueda o el permiso.
    FilaBusqueda("Buscando el Kindle en la red…")
}

@Composable
private fun FilaBusqueda(texto: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(18.dp),
            strokeWidth = 2.dp,
            color = Acento,
        )
        Texto(texto, tamano = 14.sp)
    }
}

// --- 2. inicio -----------------------------------------------------------

@Composable
private fun PantallaInicio(vm: RepasoViewModel) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Titulo("Flashcards", modifier = Modifier.weight(1f))
            TextButton(onClick = vm::abrirAjustes) {
                Text("⚙ Ajustes", fontSize = 14.sp, color = Tenue)
            }
        }

        Texto(vm.resumen)
        EstadoConexion(vm)
        vm.kindle?.let { kindle ->
            val nombre = kindle.dispositivo ?: "Kindle"
            Texto("$nombre · ${kindle.texto}", tamano = 13.sp)
        }
        Avisos(vm)

        if (!vm.conectado && vm.kindle != null) {
            BotonSecundario(
                texto = if (vm.sincronizando) "Sincronizando…" else "Conectar y sincronizar",
                habilitado = !vm.sincronizando,
                onClick = { vm.sincronizar() },
            )
        }

        if (vm.mazos.size > 1) {
            Texto("Mazo para repasar", tamano = 13.sp)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                vm.mazos.forEach { mazo ->
                    Chip(
                        texto = mazo.nombre,
                        seleccionado = mazo.id == vm.mazoSeleccionado,
                        onClick = { vm.elegirMazo(mazo.id) },
                    )
                }
            }
        }

        Texto("Tandas", tamano = 13.sp)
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
        if (vm.tamanoTanda > 0) {
            Texto(
                "Si el mazo tiene más palabras, al terminar cada tanda ves cómo " +
                    "te fue y podés repetir solo las falladas.",
                tamano = 13.sp,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(
                checked = vm.soloPendientes,
                onCheckedChange = vm::cambiarSoloPendientes,
                colors = CheckboxDefaults.colors(
                    checkedColor = Acento,
                    uncheckedColor = Tenue,
                    checkmarkColor = Color.White,
                ),
            )
            Texto(
                "Solo las que tocan hoy",
                tamano = 15.sp,
                modifier = Modifier.clickable { vm.cambiarSoloPendientes(!vm.soloPendientes) },
            )
        }

        Boton(
            texto = if (vm.cargandoMazo) "Cargando…" else "Empezar",
            habilitado = vm.total > 0 && !vm.cargandoMazo,
            onClick = vm::empezar,
        )
        BotonSecundario("Cambiar de Kindle", onClick = vm::pedirPin)
    }
}

// --- 3. repaso -----------------------------------------------------------

/**
 * En una línea: si hay Kindle, si se está sincronizando y cuándo fue la
 * última vez. Sin conexión se ve en rojo suave, sin dramatizar: repasar
 * igual funciona.
 */
@Composable
private fun EstadoConexion(vm: RepasoViewModel) {
    val texto = when {
        vm.sincronizando -> "Sincronizando con el Kindle…"
        vm.conectado -> "Kindle conectado · sincronizado ${hace(vm.ultimaSync)}"
        vm.hayDatos && vm.ultimaSync != null ->
            "Sin conexión · última sincronización ${hace(vm.ultimaSync)}"
        vm.hayDatos -> "Sin conexión · usando la copia del teléfono"
        else -> return
    }

    Text(
        text = texto,
        fontSize = 13.sp,
        lineHeight = 19.sp,
        color = if (vm.conectado || vm.sincronizando) Tenue else Rojo,
    )
}

@Composable
private fun PantallaRepaso(vm: RepasoViewModel) {
    val estado = vm.repaso
    val carta = estado.carta ?: return

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 20.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val tandaActual = if (estado.tamanoTanda > 0) {
                estado.indice / estado.tamanoTanda + 1
            } else {
                1
            }
            Text(
                text = if (estado.enTandas) {
                    "Tanda $tandaActual/${estado.totalTandas} · " +
                        "${estado.indice + 1} / ${estado.cartas.size}"
                } else {
                    "${estado.indice + 1} / ${estado.cartas.size}"
                },
                fontSize = 13.sp,
                color = Tenue,
            )
            Spacer(Modifier.width(12.dp))
            Barra(
                progreso = estado.indice.toFloat() / estado.cartas.size.coerceAtLeast(1),
                modifier = Modifier.weight(1f),
            )
        }

        Tarjeta(
            carta = carta,
            volteada = estado.volteada,
            modifier = Modifier.weight(1f),
            onVoltear = vm::voltear,
        )

        if (estado.volteada) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                BotonSecundario(
                    texto = "No la sabía",
                    modifier = Modifier.weight(1f),
                    colorTexto = Rojo,
                    onClick = { vm.responder(false) },
                )
                Boton(
                    texto = "La sabía",
                    modifier = Modifier.weight(1f),
                    colorFondo = Acento,
                    onClick = { vm.responder(true) },
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(
                onClick = vm::anterior,
                enabled = estado.indice > 0,
            ) {
                Text(
                    text = "← Anterior",
                    fontSize = 14.sp,
                    color = if (estado.indice > 0) Acento else Linea,
                )
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = vm::volverInicio) {
                Text("Salir", fontSize = 14.sp, color = Tenue)
            }
        }
    }
}

@Composable
private fun Tarjeta(
    carta: Carta,
    volteada: Boolean,
    onVoltear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // 350 ms, el mismo tiempo que la transición CSS de la web.
    val rotacion by animateFloatAsState(
        targetValue = if (volteada) 180f else 0f,
        animationSpec = tween(durationMillis = 350),
        label = "giro",
    )

    Box(
        modifier = modifier
            .graphicsLayer {
                rotationY = rotacion
                // Sin cámara cerca, el giro parece un estiramiento plano.
                cameraDistance = 12f
            }
            .clip(Forma)
            .clickable(onClick = onVoltear),
    ) {
        // En vez de dibujar las dos caras y tapar una, se compone solo la que
        // se ve. El cambio ocurre a los 90°, cuando la tarjeta está de canto.
        if (rotacion <= 90f) {
            CaraFrente(carta)
        } else {
            Box(Modifier.fillMaxSize().graphicsLayer { rotationY = 180f }) {
                CaraDorso(carta)
            }
        }
    }
}

@Composable
private fun CaraFrente(carta: Carta) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.White)
            .border(1.dp, Linea, Forma),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = carta.palabra.ifBlank { "—" },
                fontSize = 40.sp,
                lineHeight = 46.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-1).sp,
                color = Tinta,
                textAlign = TextAlign.Center,
            )
            Text(
                text = "tocá para dar vuelta",
                fontSize = 13.sp,
                color = Tenue,
            )
        }
    }
}

@Composable
private fun CaraDorso(carta: Carta) {
    val definicion = definicionDe(carta)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.White)
            .border(1.dp, Linea, Forma)
            .padding(22.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = definicion.texto,
                modifier = Modifier.fillMaxWidth(),
                fontSize = 16.sp,
                lineHeight = 24.sp,
                color = if (definicion.cargando) Tenue else Tinta,
                fontStyle = if (definicion.cargando) FontStyle.Italic else FontStyle.Normal,
            )

            Box(Modifier.fillMaxWidth().height(1.dp).background(Linea))

            Text(
                text = textoContexto(carta).ifEmpty { "Sin contexto guardado." },
                modifier = Modifier.fillMaxWidth(),
                fontSize = 15.sp,
                lineHeight = 22.sp,
                color = Tenue,
                fontStyle = FontStyle.Italic,
            )
        }

        Box(
            Modifier
                .fillMaxWidth()
                .padding(top = 16.dp)
                .height(1.dp)
                .background(Linea),
        )

        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = carta.libro?.let { recortar(it, 40) }.orEmpty(),
                modifier = Modifier.weight(1f, fill = false),
                fontSize = 13.sp,
                color = Tenue,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = fuenteDe(carta),
                fontSize = 13.sp,
                color = Tenue,
                textAlign = TextAlign.End,
            )
        }
    }
}

@Composable
private fun Barra(progreso: Float, modifier: Modifier = Modifier) {
    val ancho by animateFloatAsState(
        targetValue = progreso.coerceIn(0f, 1f),
        animationSpec = tween(durationMillis = 250),
        label = "barra",
    )

    Box(
        modifier
            .height(6.dp)
            .clip(RoundedCornerShape(99.dp))
            .background(Linea),
    ) {
        Box(
            Modifier
                .fillMaxHeight()
                .fillMaxWidth(ancho)
                .background(Acento),
        )
    }
}

// --- 4. fin --------------------------------------------------------------

@Composable
private fun PantallaFin(vm: RepasoViewModel) {
    val estado = vm.repaso
    var guardandoMazo by rememberSaveable { mutableStateOf(false) }

    if (guardandoMazo) {
        DialogoNombreMazo(
            titulo = "Guardar las falladas",
            etiqueta = "Nombre del mazo",
            valorInicial = "Falladas de hoy",
            confirmar = "Crear mazo",
            onCancelar = { guardandoMazo = false },
            onConfirmar = { nombre ->
                guardandoMazo = false
                vm.crearMazoConFalladas(nombre)
            },
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Titulo("Ronda terminada")

        Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
            Cifra(estado.sabidas, "sabidas")
            Cifra(estado.falladas, "a repasar")
        }

        Texto(
            if (estado.falladas == 0) {
                "Ronda perfecta. Las palabras que sabías vuelven más adelante."
            } else {
                "Las que fallaste conviene verlas de nuevo hoy."
            },
        )

        if (estado.sinKindle > 0) {
            TextoError(avisoSinKindle(estado.sinKindle))
        }
        if (vm.pendientes > 0) {
            Texto(
                if (vm.pendientes == 1) {
                    "1 respuesta quedó guardada en el teléfono. Se envía al " +
                        "Kindle en la próxima sincronización."
                } else {
                    "${vm.pendientes} respuestas quedaron guardadas en el teléfono. " +
                        "Se envían al Kindle en la próxima sincronización."
                },
                tamano = 13.sp,
            )
        }
        Avisos(vm)

        if (estado.falladas > 0) {
            Boton(
                texto = "Repetir las falladas",
                colorFondo = Acento,
                onClick = vm::repetirFalladas,
            )
            BotonSecundario(
                texto = "Guardar las falladas en un mazo",
                onClick = { guardandoMazo = true },
            )
        }
        BotonSecundario(
            texto = if (estado.falladas > 0) "Otra ronda completa" else "Otra ronda",
            onClick = vm::otraRonda,
        )
        BotonSecundario("Volver", onClick = vm::volverInicio)
    }
}

// --- piezas --------------------------------------------------------------

@Composable
internal fun Titulo(texto: String, modifier: Modifier = Modifier) {
    Text(
        text = texto,
        modifier = modifier,
        fontSize = 26.sp,
        lineHeight = 32.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.5).sp,
        color = Tinta,
    )
}

@Composable
internal fun Texto(
    texto: String,
    modifier: Modifier = Modifier,
    tamano: androidx.compose.ui.unit.TextUnit = 15.sp,
) {
    Text(
        text = texto,
        modifier = modifier,
        fontSize = tamano,
        lineHeight = (tamano.value * 1.5f).sp,
        color = Tenue,
    )
}

@Composable
internal fun TextoError(texto: String) {
    Text(
        text = texto,
        fontSize = 14.sp,
        lineHeight = 20.sp,
        color = Rojo,
    )
}

@Composable
internal fun Cifra(valor: Int, etiqueta: String) {
    Column {
        Text(
            text = valor.toString(),
            fontSize = 32.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.5).sp,
            color = Tinta,
        )
        Text(
            text = etiqueta.uppercase(),
            fontSize = 12.sp,
            letterSpacing = 0.7.sp,
            color = Tenue,
        )
    }
}

@Composable
internal fun Boton(
    texto: String,
    modifier: Modifier = Modifier,
    habilitado: Boolean = true,
    colorFondo: Color = Tinta,
    colorTexto: Color = Color.White,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().height(54.dp),
        enabled = habilitado,
        shape = FormaBoton,
        colors = ButtonDefaults.buttonColors(
            containerColor = colorFondo,
            contentColor = colorTexto,
            disabledContainerColor = Linea,
            disabledContentColor = Tenue,
        ),
    ) {
        Text(text = texto, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
internal fun BotonSecundario(
    texto: String,
    modifier: Modifier = Modifier,
    habilitado: Boolean = true,
    colorTexto: Color = Tinta,
    onClick: () -> Unit,
) {
    Button(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().height(54.dp),
        enabled = habilitado,
        shape = FormaBoton,
        border = androidx.compose.foundation.BorderStroke(1.dp, Linea),
        colors = ButtonDefaults.buttonColors(
            containerColor = Color.White,
            contentColor = colorTexto,
            disabledContainerColor = Color.White,
            disabledContentColor = Tenue,
        ),
    ) {
        Text(text = texto, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Opción compacta: mazos, orden de la lista, filtros y tamaño de tanda. */
@Composable
internal fun Chip(
    texto: String,
    seleccionado: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val forma = RoundedCornerShape(99.dp)
    Box(
        modifier = modifier
            .clip(forma)
            .background(if (seleccionado) Acento else Color.White)
            .border(1.dp, if (seleccionado) Acento else Linea, forma)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Text(
            text = texto,
            fontSize = 13.sp,
            color = if (seleccionado) Color.White else Tinta,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun coloresDeCampo() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = Acento,
    unfocusedBorderColor = Linea,
    focusedContainerColor = Color.White,
    unfocusedContainerColor = Color.White,
    cursorColor = Acento,
    focusedTextColor = Tinta,
    unfocusedTextColor = Tinta,
)

/** Los tamaños de tanda que ofrece la app. 0 = no repartir. */
internal val tamanosDeTanda = listOf(0, 10, 20, 50)

internal fun etiquetaTanda(tamano: Int): String =
    if (tamano <= 0) "Sin repartir" else "$tamano por tanda"

// --- texto ---------------------------------------------------------------

/** Igual que `recortar` de la web: una línea, sin espacios de más. */
internal fun recortar(texto: String, maximo: Int): String {
    val limpio = texto.trim().replace(Regex("\\s+"), " ")
    if (limpio.length <= maximo) {
        return limpio
    }
    return limpio.take(maximo - 1).trim() + "…"
}

/** Igual que `limitar`: respeta los saltos de línea de la definición. */
private fun limitar(texto: String, maximo: Int): String {
    val limpio = texto.replace("\r", "").replace(Regex("[ \t]+"), " ").trim()
    if (limpio.length <= maximo) {
        return limpio
    }
    return limpio.take(maximo - 1).trim() + "…"
}

private fun textoContexto(carta: Carta): String {
    val antes = carta.antes.orEmpty().trim()
    val despues = carta.despues.orEmpty().trim()

    if (antes.isEmpty() && despues.isEmpty()) {
        return recortar(carta.resaltado.orEmpty(), 240)
    }

    val oracion = (if (antes.isNotEmpty()) "$antes " else "") +
        "«${carta.palabra}»" +
        (if (despues.isNotEmpty()) " $despues" else "")

    return recortar(oracion, 260)
}

private data class TextoDefinicion(val texto: String, val cargando: Boolean)

private fun definicionDe(carta: Carta): TextoDefinicion = when {
    carta.definicion != null -> TextoDefinicion(limitar(carta.definicion, 1600), false)
    carta.sinResultado -> TextoDefinicion("Sin coincidencia en el diccionario.", true)
    carta.errorDefinicion == ErrorDefinicion.SIN_DICCIONARIOS ->
        TextoDefinicion("No hay diccionarios instalados en el Kindle.", true)
    carta.errorDefinicion == ErrorDefinicion.SIN_CONEXION ->
        TextoDefinicion(
            "Sin conexión: esta definición no está guardada en el teléfono. " +
                "Conectá el Kindle y descargá las definiciones desde Ajustes.",
            true,
        )
    carta.errorDefinicion == ErrorDefinicion.OTRO ->
        TextoDefinicion("No se pudo consultar el diccionario.", true)
    else -> TextoDefinicion("Buscando definición…", true)
}

private fun fuenteDe(carta: Carta): String = when {
    carta.definicion != null -> carta.diccionario.orEmpty()
    carta.sinResultado -> ""
    else -> "repasos ${carta.repasos}"
}

private fun avisoSinKindle(cantidad: Int): String = if (cantidad == 1) {
    "1 respuesta se guardó en Toolbox pero no llegó al Vocabulary Builder del Kindle."
} else {
    "$cantidad respuestas se guardaron en Toolbox pero no llegaron al Vocabulary Builder del Kindle."
}
