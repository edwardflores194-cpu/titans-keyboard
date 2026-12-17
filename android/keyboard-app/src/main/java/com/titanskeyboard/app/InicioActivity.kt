package com.titanskeyboard.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.TextView

class InicioActivity : PantallaTeclado() {
    private lateinit var teclado: TextView
    private lateinit var microfono: TextView
    private lateinit var permisos: TextView
    private lateinit var permitir: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val inicio = montar(com.titanskeyboard.keyboard.R.string.tk_nombre, mostrarMarca = true)
        inicio.descripcion(R.string.tka_inicio_info)
        inicio.accion(R.string.tka_habilitar, principal = true) {
            abrirAndroid(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        }
        inicio.accion(R.string.tka_seleccionar) { gestorTeclados.showInputMethodPicker() }
        inicio.accion(R.string.tka_prueba) { startActivity(Intent(this, PruebaActivity::class.java)) }
        inicio.accion(R.string.tka_abrir_ajustes) { startActivity(Intent(this, PreferenciasActivity::class.java)) }

        inicio.accion(R.string.tka_memoria) {
            startActivity(Intent(this, com.titanskeyboard.keyboard.MemoriaActivity::class.java))
        }
        inicio.accion(R.string.tka_laboratorio) { startActivity(Intent(this, LaboratorioActivity::class.java)) }

        teclado = texto("")
        inicio.seccion(R.string.tka_estado_titulo).addView(teclado)
        microfono = texto("")
        permisos = texto("")
        inicio.seccion(R.string.tka_micro_titulo).apply {
            addView(microfono)
        }
        inicio.seccion(R.string.tka_permisos_titulo).apply {
            addView(permisos)
            permitir = accion(R.string.tka_permitir_microfono) {
                if (microfonoPermitido()) permisosAndroid()
                else requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), SOLICITUD_MICROFONO)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        actualizar()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) actualizar()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == SOLICITUD_MICROFONO) actualizar()
    }

    private fun actualizar() {
        if (!::teclado.isInitialized) return
        val habilitado = gestorTeclados.enabledInputMethodList.any { it.packageName == packageName }
        teclado.setText(when {
            !habilitado -> R.string.tka_estado_no_habilitado
            tecladoSeleccionado() -> R.string.tka_estado_seleccionado
            else -> R.string.tka_estado_habilitado
        })
        val autorizado = microfonoPermitido()
        microfono.setText(when {
            !packageManager.hasSystemFeature(PackageManager.FEATURE_MICROPHONE) -> R.string.tka_micro_ausente
            !autorizado -> R.string.tka_micro_sin_permiso
            getSystemService(AudioManager::class.java).isMicrophoneMute -> R.string.tka_micro_silenciado
            else -> R.string.tka_micro_presente
        })
        val vibra = checkSelfPermission(Manifest.permission.VIBRATE) == PackageManager.PERMISSION_GRANTED
        fun estadoPermiso(permitido: Boolean) = getString(
            if (permitido) R.string.tka_permiso_concedido else R.string.tka_permiso_sin_conceder,
        )
        permisos.text = getString(R.string.tka_permisos_estado, estadoPermiso(autorizado), estadoPermiso(vibra))
        permitir.setText(if (autorizado) R.string.tka_permisos_android else R.string.tka_permitir_microfono)
    }

    private companion object { const val SOLICITUD_MICROFONO = 7 }
}
