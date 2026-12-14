package com.antuanetho.toolbox

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels

class MainActivity : ComponentActivity() {

    private val modelo: RepasoViewModel by viewModels()

    /**
     * Desde Android 17, y para apps que apuntan a la API 37, hablar con la red
     * local (incluida la difusión UDP del descubrimiento) exige este permiso
     * en tiempo de ejecución. Sin él las conexiones al Kindle ni siquiera
     * llegan a intentarse.
     */
    private val pedirRedLocal = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { concedido -> modelo.permisoRed(concedido) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Pantalla completa con barras transparentes. Los márgenes del sistema
        // se respetan dentro de Compose (safeDrawingPadding).
        enableEdgeToEdge()

        setContent {
            ToolboxApp(vm = modelo, pedirPermisoRed = ::solicitarRedLocal)
        }

        solicitarRedLocal()
    }

    private fun solicitarRedLocal() {
        if (Build.VERSION.SDK_INT < 37) {
            // En versiones anteriores el permiso no existe: INTERNET alcanza.
            modelo.permisoRed(true)
            return
        }
        if (checkSelfPermission(PERMISO_RED_LOCAL) == PackageManager.PERMISSION_GRANTED) {
            modelo.permisoRed(true)
            return
        }
        pedirRedLocal.launch(PERMISO_RED_LOCAL)
    }

    private companion object {
        // Se escribe literal para no depender de que el SDK traiga la constante.
        const val PERMISO_RED_LOCAL = "android.permission.ACCESS_LOCAL_NETWORK"
    }
}
