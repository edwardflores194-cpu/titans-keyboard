package com.titanskeyboard.keyboard

import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.sqrt

/**
 * v1.0.1: una esquina redondeada de la pantalla vista desde la ventana del teclado.
 *
 * [radio]: radio de la esquina. [centroX]: distancia del centro del círculo al borde lateral de la vista
 * (izquierdo para la esquina de abajo a la izquierda, derecho para la de la derecha). [centroY]: distancia
 * del centro al borde de abajo de la vista. Todo en píxeles. En un teléfono normal, con el teclado pegado
 * abajo, el centro queda a (radio, radio).
 */
internal data class EsquinaRedonda(val radio: Float, val centroX: Float, val centroY: Float) {
    /** 1.5.0: la misma esquina para una tecla de puntas redondeadas ([radioTecla]): su redondez ayuda a caber. */
    fun conTecla(radioTecla: Int) =
        if (radioTecla <= 0) this else EsquinaRedonda(radio - radioTecla, centroX - radioTecla, centroY - radioTecla)
}

/** v1.0.1: un rectángulo en píxeles de la ventana (como android.graphics.Rect, pero sin Android, para probarlo). */
internal data class CajaVentana(val izquierda: Int, val arriba: Int, val derecha: Int, val abajo: Int)

/** v1.0.1: cuánto tapa el corte de la cámara cada lado del teclado (píxeles; 0 si no cae encima). */
internal data class CortesVista(val izquierdo: Int, val derecho: Int, val inferior: Int)

/**
 * v1.0.1: margen que se suma al teclado para que nada quede debajo de la barra de gestos o de los
 * botones de Android, ni cortado por las esquinas redondeadas de la pantalla.
 *
 * [inferior]: espacio de abajo (barra de Android incluida). [izquierdo] y [derecho]: espacio extra solo para
 * la fila de abajo (y los paneles que ocupan el lugar de las teclas), cuando una esquina lo pide.
 */
internal data class MargenSeguro(val inferior: Int, val izquierdo: Int, val derecho: Int) {
    companion object {
        /**
         * Cálculo puro, sin Android, en píxeles.
         *
         * [barraInferior]: lo que tapa Android abajo (barra de gestos, botones o el corte de la cámara); 0 si
         * Android ya dejó el teclado por encima. [base]: espacio mínimo de siempre debajo de las teclas.
         * [margenIzquierdo] y [margenDerecho]: margen lateral que ya tiene el teclado. [holgura]: se pide que el
         * borde de las teclas quede un poco adentro de la curva, no justo encima. [maximoLateral]: lo más que
         * se estrecha la fila de abajo; si con eso no basta, se sube la fila.
         */
        fun calcular(
            barraInferior: Int,
            base: Int,
            margenIzquierdo: Int,
            margenDerecho: Int,
            esquinaIzquierda: EsquinaRedonda?,
            esquinaDerecha: EsquinaRedonda?,
            holgura: Float,
            maximoLateral: Int,
        ): MargenSeguro {
            var inferior = barraInferior.coerceAtLeast(0) + base.coerceAtLeast(0)
            val tope = maximoLateral.coerceAtLeast(0)
            // Primera vuelta: si alguna esquina pide más de lo que se puede estrechar, la fila sube.
            for ((esquina, margen) in listOf(esquinaIzquierda to margenIzquierdo, esquinaDerecha to margenDerecho)) {
                esquina ?: continue
                if (lateralNecesario(esquina, margen, inferior, holgura) > tope) {
                    inferior = max(inferior, alturaNecesaria(esquina, margen + tope, holgura))
                }
            }
            // Segunda vuelta: con la altura final, cada lado se estrecha solo lo que su esquina pide.
            val izquierdo = esquinaIzquierda?.let { lateralNecesario(it, margenIzquierdo, inferior, holgura) } ?: 0
            val derecho = esquinaDerecha?.let { lateralNecesario(it, margenDerecho, inferior, holgura) } ?: 0
            return MargenSeguro(inferior, izquierdo.coerceIn(0, tope), derecho.coerceIn(0, tope))
        }

        /**
         * Esquina de abajo a la izquierda vista desde el teclado: Android da el centro en píxeles de la
         * ventana; aquí se pasa a distancias desde el borde izquierdo y el de abajo de la vista.
         */
        fun esquinaIzquierda(radio: Int, centroX: Int, centroY: Int, vista: CajaVentana) =
            EsquinaRedonda(radio.toFloat(), (centroX - vista.izquierda).toFloat(), (vista.abajo - centroY).toFloat())

        /** Igual para la esquina de abajo a la derecha: distancias desde el borde derecho y el de abajo. */
        fun esquinaDerecha(radio: Int, centroX: Int, centroY: Int, vista: CajaVentana) =
            EsquinaRedonda(radio.toFloat(), (vista.derecha - centroX).toFloat(), (vista.abajo - centroY).toFloat())

        /**
         * Reparte los cortes de la cámara ([cortes], en píxeles de la ventana) entre los lados de la [vista]:
         * cada corte que cae encima del teclado cuenta para el borde que tenga más cerca. Los que no lo tocan
         * (la cámara de arriba con el teléfono vertical) no cuentan.
         */
        fun clasificarCortes(vista: CajaVentana, cortes: List<CajaVentana>): CortesVista {
            var izquierdo = 0
            var derecho = 0
            var inferior = 0
            for (corte in cortes) {
                if (corte.derecha <= vista.izquierda || corte.izquierda >= vista.derecha ||
                    corte.abajo <= vista.arriba || corte.arriba >= vista.abajo) continue
                val alIzquierdo = corte.izquierda - vista.izquierda
                val alDerecho = vista.derecha - corte.derecha
                val alInferior = vista.abajo - corte.abajo
                when (minOf(alIzquierdo, alDerecho, alInferior)) {
                    alIzquierdo -> izquierdo = maxOf(izquierdo, corte.derecha - vista.izquierda)
                    alDerecho -> derecho = maxOf(derecho, vista.derecha - corte.izquierda)
                    else -> inferior = maxOf(inferior, vista.abajo - corte.arriba)
                }
            }
            return CortesVista(izquierdo, derecho, inferior)
        }

        /** Señal de «de lado no se arregla»: siempre mayor que cualquier tope. */
        private const val IMPOSIBLE = Int.MAX_VALUE / 2

        /** Radio útil: la curva menos la holgura. Sin radio útil la esquina no molesta. */
        private fun radioUtil(esquina: EsquinaRedonda, holgura: Float): Float = esquina.radio - holgura.coerceAtLeast(0f)

        /**
         * Cuánto hay que correr hacia adentro el borde de abajo de la fila (que está a [margen] del lado y a
         * [inferior] del borde de abajo) para que quede dentro de la curva. 0 si ya cabe; un número enorme
         * si correrla de lado no basta (hay que subirla).
         */
        fun lateralNecesario(esquina: EsquinaRedonda, margen: Int, inferior: Int, holgura: Float): Int {
            val radio = radioUtil(esquina, holgura)
            if (radio <= 0f) return 0
            val dy = esquina.centroY - inferior
            // Por encima del centro del círculo la curva ya no estorba.
            if (dy <= 0f) return 0
            // Más abajo que la curva: correr la fila hacia adentro no basta; hay que subirla.
            if (dy > radio) return IMPOSIBLE
            val x = esquina.centroX - sqrt(radio * radio - dy * dy)
            return ceil(x - margen).toInt().coerceAtLeast(0)
        }

        /**
         * Cuánto espacio de abajo hace falta para que un borde que está a [lado] del lado quede dentro
         * de la curva.
         */
        fun alturaNecesaria(esquina: EsquinaRedonda, lado: Int, holgura: Float): Int {
            val radio = radioUtil(esquina, holgura)
            if (radio <= 0f) return 0
            val dx = (esquina.centroX - lado).coerceAtLeast(0f)
            if (dx >= radio) return ceil(esquina.centroY).toInt()
            return ceil(esquina.centroY - sqrt(radio * radio - dx * dx)).toInt().coerceAtLeast(0)
        }
    }
}
