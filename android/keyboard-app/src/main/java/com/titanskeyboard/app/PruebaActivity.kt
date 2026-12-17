package com.titanskeyboard.app

import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.LinearLayout
import com.titanskeyboard.keyboard.CapturasPantalla

class PruebaActivity : PantallaTeclado() {
    private lateinit var editor: EditorDePrueba

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CapturasPantalla.aplicar(window, this)
        val prueba = montar(R.string.tka_prueba)
        prueba.descripcion(R.string.tka_prueba_info)
        editor = EditorDePrueba(this).apply {
            setHint(R.string.tka_prueba_hint)
            setTextColor(getColor(R.color.tka_texto))
            setHintTextColor(getColor(R.color.tka_secundario))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            imeOptions = EditorInfo.IME_ACTION_NONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI
            gravity = Gravity.TOP or Gravity.START
            minLines = 4
            maxLines = 8
            isSaveEnabled = false
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            importantForContentCapture = View.IMPORTANT_FOR_CONTENT_CAPTURE_NO
        }
        prueba.addView(editor, LinearLayout.LayoutParams(-1, -2))
        val volver = prueba.accion(R.string.tka_volver_cursor) { editor.volverAlCursor() }
        volver.visibility = View.GONE
        editor.alCambiarLectura = { leyendo ->
            volver.visibility = if (leyendo) View.VISIBLE else View.GONE
        }
        editor.requestFocus()
    }

    override fun onResume() {
        super.onResume()
        CapturasPantalla.aplicar(window, this)
    }

    override fun onStop() {
        editor.setText("")
        editor.volverAlCursor()
        super.onStop()
    }
}
