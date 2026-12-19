package com.titanskeyboard.app

import android.os.Bundle
import android.widget.CheckBox
import com.titanskeyboard.keyboard.guia.AjustesGuia

/**
 * v0.2.12 · Guía de pantalla · Aviso a pantalla completa para encender el Modo abierto (decisión de producto:
 * apagado de fábrica; quien quiera lo enciende sabiendo los riesgos). En español o inglés según el idioma
 * del teléfono (recursos `values` / `values-en`). Dos pasos: marcar «Entiendo y acepto el riesgo» y tocar
 * «Encender Modo abierto». Los botones ignoran toques si otra app dibuja encima (contra trampas de toques).
 * La guía nunca lee esta pantalla (PoliticaPantalla: la propia app siempre queda fuera).
 */
class ModoAbiertoActivity : PantallaTeclado() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val raiz = montar(R.string.tkv_riesgo_titulo)
        // 1.2.0: este aviso sigue completo y a la vista (no se pliega ni va detrás de un «?»).
        raiz.textoFijo(R.string.tkv_riesgo_intro)
        raiz.textoFijo(R.string.tkv_riesgo_1)
        raiz.textoFijo(R.string.tkv_riesgo_2)
        raiz.textoFijo(R.string.tkv_riesgo_3)
        raiz.textoFijo(R.string.tkv_riesgo_siempre)
        val acepto = CheckBox(this).apply {
            setText(R.string.tkv_riesgo_acepto)
            textSize = 17f
            minHeight = dp(52)
            filterTouchesWhenObscured = true
        }
        raiz.addView(acepto)
        val encender = raiz.accion(R.string.tkv_riesgo_encender, principal = true) {
            if (!acepto.isChecked) return@accion
            AjustesGuia(this).encenderModoAbierto(AjustesGuia.versionApp(this))
            setResult(RESULT_OK)
            finish()
        }.apply {
            filterTouchesWhenObscured = true
            isEnabled = false
            alpha = 0.45f
        }
        acepto.setOnCheckedChangeListener { _, marcado ->
            encender.isEnabled = marcado
            encender.alpha = if (marcado) 1f else 0.45f
        }
        raiz.accion(R.string.tkv_riesgo_volver) {
            setResult(RESULT_CANCELED)
            finish()
        }
    }
}
