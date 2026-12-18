package com.titanskeyboard.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * v1.0.1: margen de abajo y de los lados para que la barra de Android y las esquinas redondeadas no
 * tapen el teclado (Pixel Fold cerrado). Medidas en píxeles con densidad 2.625 (420 dpi) salvo que se diga.
 */
class MargenSeguroTest {
    private val densidad = 2.625f
    private fun px(dp: Int) = (dp * densidad).roundToInt()
    private val base = px(3)
    private val holgura = px(2).toFloat()
    private val tope = px(12)
    private val margenAngosto = px(7) // ProporcionesTeclado.para(360, 800).margen
    private fun esquina(radioDp: Int) = px(radioDp).toFloat().let { EsquinaRedonda(it, it, it) }

    private fun calcular(
        barra: Int, margen: Int = margenAngosto, izquierda: EsquinaRedonda? = null, derecha: EsquinaRedonda? = null,
    ) = MargenSeguro.calcular(barra, base, margen, margen, izquierda, derecha, holgura, tope)

    /** El borde de abajo de la fila queda dentro de la curva (con la holgura), con 1 px de redondeo. */
    private fun dentro(e: EsquinaRedonda, lado: Int, inferior: Int): Boolean {
        val r = e.radio - holgura
        // Sin curva útil, o por encima o por dentro del centro: ahí el borde de la pantalla es recto.
        if (r <= 0f || inferior >= e.centroY || lado >= e.centroX) return true
        val dx = e.centroX - lado
        val dy = e.centroY - inferior
        return dx * dx + dy * dy <= (r + 1f) * (r + 1f)
    }

    @Test fun barraDeGestosConEsquinasDeFoldCerradoSoloSubeLoDeLaBarra() {
        // Barra de gestos de 24 dp y esquinas de 40 dp: con la fila encima de la barra, las esquinas ya no la tocan.
        val m = calcular(px(24), izquierda = esquina(40), derecha = esquina(40))
        assertEquals(MargenSeguro(px(24) + base, 0, 0), m)
    }

    @Test fun tresBotonesDejaElAltoDeLaBarraSinHuecoExtra() {
        val m = calcular(px(48), izquierda = esquina(40), derecha = esquina(40))
        assertEquals(MargenSeguro(px(48) + base, 0, 0), m)
    }

    @Test fun sinEsquinasNiBarraQuedaComoAntes() {
        assertEquals(MargenSeguro(base, 0, 0), calcular(0))
        assertEquals(MargenSeguro(base, 0, 0), calcular(0, izquierda = EsquinaRedonda(0f, 0f, 0f), derecha = null))
    }

    @Test fun esquinasGrandesSinBarraEstrechanUnPocoYSubenLaFila() {
        // Barra escondida (pantalla completa) y esquinas de 40 dp: no basta con 12 dp de lado; la fila sube.
        val e = esquina(40)
        val m = calcular(0, izquierda = e, derecha = e)
        assertEquals(tope, m.izquierdo)
        assertEquals(tope, m.derecho)
        assertTrue("inferior=${m.inferior}", m.inferior > base && m.inferior < px(12))
        assertTrue(dentro(e, margenAngosto + m.izquierdo, m.inferior))
    }

    @Test fun esquinasPequenasSoloEstrechanDeLado() {
        val e = esquina(16)
        val m = calcular(0, izquierda = e, derecha = e)
        assertEquals(base, m.inferior)
        assertTrue(m.izquierdo in 1..tope)
        assertTrue(dentro(e, margenAngosto + m.izquierdo, m.inferior))
    }

    @Test fun pantallaAnchaConElTecladoCentradoNoNecesitaNada() {
        // Tableta o plegable abierto: el teclado normal de 740 dp queda centrado, lejos de las esquinas.
        val m = calcular(px(24), margen = px(200), izquierda = esquina(40), derecha = esquina(40))
        assertEquals(MargenSeguro(px(24) + base, 0, 0), m)
    }

    @Test fun cadaLadoSeEstrechaSegunSuEsquina() {
        val m = calcular(0, izquierda = esquina(16), derecha = null)
        assertTrue(m.izquierdo > 0)
        assertEquals(0, m.derecho)
    }

    @Test fun esquinaLejosDelBordeDeLaVistaNoEstorba() {
        // Si Android ya dejó el teclado encima de la barra, el centro de la esquina queda por debajo de la vista.
        val radio = px(40).toFloat()
        val m = calcular(0, izquierda = EsquinaRedonda(radio, radio, radio - px(48)))
        assertEquals(MargenSeguro(base, 0, 0), m)
    }

    @Test fun nuncaQuedaFueraDeLaCurvaNiPasaDelTope() {
        val azar = Random(101)
        repeat(2000) {
            val radio = azar.nextInt(0, px(70)).toFloat()
            val e = EsquinaRedonda(radio, radio, radio)
            val barra = if (azar.nextBoolean()) 0 else azar.nextInt(0, px(56))
            val margen = azar.nextInt(0, px(20))
            val m = MargenSeguro.calcular(barra, base, margen, margen, e, e, holgura, tope)
            assertTrue(m.inferior >= barra + base)
            assertTrue(m.izquierdo in 0..tope && m.derecho in 0..tope)
            assertTrue("radio=$radio barra=$barra margen=$margen -> $m", dentro(e, margen + m.izquierdo, m.inferior))
            // Sin hueco exagerado: nunca sube más que la barra más el radio de la esquina.
            assertTrue(m.inferior <= barra + base + radio.toInt() + 1)
        }
    }

    @Test fun tecladoNoTapaMediaPantallaEnPantallasObjetivo() {
        // (ancho, alto) en dp: Pixel/Galaxy normal, OnePlus, Fold cerrado, Fold abierto vertical y horizontal,
        // tableta acostada. Teléfono horizontal (alto <= 430) usa las medidas compactas de siempre.
        val pantallas = listOf(360 to 800, 412 to 915, 344 to 882, 673 to 841, 841 to 673, 1280 to 800, 800 to 390)
        for ((ancho, alto) in pantallas) {
            val m = ProporcionesTeclado.para(ancho, alto)
            val total = m.altoBarra + ModoVoz.alturaEstimada(m)
            val limite = if (alto <= 430) .62 else .45
            assertTrue("$ancho x $alto: $total dp", total <= limite * alto)
            assertTrue(m.altura >= 34)
        }
        // En los teléfonos verticales manda el ancho, igual que antes de la v1.0.1.
        assertEquals(34, ProporcionesTeclado.para(360, 800).altura)
        assertEquals(39, ProporcionesTeclado.para(412, 915).altura)
        // El plegable abierto en horizontal ya no usa la tecla de 53 dp.
        assertEquals(40, ProporcionesTeclado.para(841, 673).altura)
        assertEquals(50, ProporcionesTeclado.para(673, 841).altura)
    }
}
