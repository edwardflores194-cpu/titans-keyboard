package com.titanskeyboard.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.5.0: los 19 estilos en cualquier teléfono, normal o plegable. El diseño solo mira los dp disponibles; los
 * equipos de abajo son ejemplos con su resolución publicada, probados con muchas densidades (tamaño de pantalla de Android).
 */
class TamanosDePantallaTest {
    /** Píxeles publicados por los fabricantes o fichas técnicas (vertical). */
    private val equipos = mapOf(
        "Z Fold7 fuera" to (1080 to 2520), "Z Fold7 dentro" to (1968 to 2184),
        "Z Fold8 fuera" to (1248 to 1972), "Z Fold8 dentro" to (1848 to 2448),
        "Z Fold8 Ultra fuera" to (1080 to 2520), "Z Fold8 Ultra dentro" to (2256 to 2504),
        "S26" to (1080 to 2340), "Motorola Edge 70" to (1220 to 2712), "Motorola Razr 2026" to (1080 to 2640),
        "Motorola Razr Fold fuera" to (1080 to 2520), "Motorola Razr Fold dentro" to (2232 to 2484),
        "OnePlus Open fuera" to (1116 to 2484), "OnePlus Open dentro" to (2268 to 2440),
        "Pixel 10 Pro Fold fuera" to (1080 to 2424), "Pixel 10 Pro Fold dentro" to (2076 to 2152),
    )
    private val tamanos = listOf(TamanoTeclas(), TamanoTeclas(80, 50), TamanoTeclas(130, 150), TamanoTeclas(130, 150, disenoNumeros = true))
    private val esteticas = listOf(Idioma.ES to false, Idioma.EN to false, Idioma.ES to true)

    private fun filas(idioma: Idioma, simbolos: Boolean) = Teclas().apply {
        elegirIdioma(idioma)
        if (simbolos != this.simbolos) cambiarSimbolos()
    }.filasBase()

    /** [tapa]: barra de gestos o de botones, abajo (vertical) o al lado (apaisado). */
    private fun revisar(anchoPantalla: Int, alto: Int, tapa: Int, combinaciones: List<TamanoTeclas> = tamanos) {
        val ancho = anchoPantalla - if (anchoPantalla > alto) tapa else 0
        val abajo = if (anchoPantalla > alto) 0 else tapa
        val abierta = EstiloPorPantalla.esAbierta(ancho, alto)
        for (d in DisenoTeclado.entries) if (d.abierto == abierta) for (t in combinaciones) for ((idioma, simbolos) in esteticas) {
            val f = filas(idioma, simbolos)
            val barras = 14 + ProporcionesTeclado.para(ancho, alto).altoBarra + 3 + abajo
            val base = TableroCalculado.calcular(d, ancho - 12f, alto, t, f, simbolos)
            val limite = DesplazamientoTeclado.limite(alto, barras + base.alto.toInt())
            for (crecer in setOf(0, limite)) {
                val caso = "${d.marca} ${anchoPantalla}x$alto tapa=$tapa $t $idioma simbolos=$simbolos crecer=$crecer"
                val b = if (crecer == 0) base else TableroCalculado.calcular(d, ancho - 12f, alto, t, f, simbolos, crecer)
                for (k in b.teclas) {
                    assertTrue("$caso $k", k.esquinas().all { (x, y) -> x >= -.05f && x <= b.ancho + .05f && y >= -.05f && y <= b.alto + .05f })
                    // En vertical, como mínimo 22 x 24 dp (la coma, el punto y el globo, 18); en apaisado bajo se aplana, pero sigue siendo tocable.
                    val signo = k.pieza is PiezaDividida.Punto || k.pieza is PiezaDividida.Coma || k.pieza is PiezaDividida.Globo
                    val (minimoAncho, minimoAlto) = if (alto >= 560) (if (signo) 18f else 22f) to (if (signo) 18f else 24f) else 17f to 17f
                    assertTrue("$caso $k", k.ancho >= minimoAncho && k.alto >= minimoAlto)
                }
                for (i in b.teclas.indices) for (j in 0 until i)
                    assertTrue("$caso ${b.teclas[i]} ${b.teclas[j]}", TableroCalculado.separacion(b.teclas[i], b.teclas[j]) > -.3f)
                // Siempre queda pantalla para la app: al crecer con la barrita, 220 dp; si no, casi la cuarta parte (en pantallitas de menos de 430 dp de alto, la quinta).
                val libre = alto - barras - b.alto
                assertTrue("$caso libre=$libre", if (crecer > 0) libre >= 215 else libre >= alto * if (alto < 430) .2f else .24f)
            }
        }
    }

    @Test fun barridoVerticalYApaisado() {
        for (ancho in 320..1000 step 20) for (alto in listOf(320, 360, 412, 480, 568, 640, 740, 800, 915, 1100, 1400))
            revisar(ancho, alto, if (ancho % 40 == 0) 24 else 48, listOf(TamanoTeclas(), TamanoTeclas(130, 150, disenoNumeros = true)))
    }

    @Test fun losEquiposConCualquierTamanoDePantallaDeAndroid() {
        for ((_, px) in equipos.entries.distinctBy { it.value }) for (dpi in 360..640 step 40) {
            val corto = px.first * 160 / dpi
            val largo = px.second * 160 / dpi
            if (corto < 320) continue
            for (tapa in listOf(0, 48)) {
                revisar(corto, largo, tapa, listOf(TamanoTeclas()))
                revisar(largo, corto, tapa, listOf(TamanoTeclas()))
            }
        }
    }

    @Test fun plegadoEsCerradoYDesplegadoEsAbierto() {
        for ((nombre, px) in equipos) for (dpi in 340..640 step 20) {
            val corto = px.first * 160 / dpi
            val largo = px.second * 160 / dpi
            // Por debajo de 500 dp de ancho no caben dos mitades cómodas aunque esté desplegado.
            if ("dentro" in nombre && corto >= 500) assertTrue("$nombre $dpi", EstiloPorPantalla.esAbierta(corto, largo))
            if ("dentro" !in nombre && corto < 600) assertFalse("$nombre $dpi $corto x $largo", EstiloPorPantalla.esAbierta(corto, largo))
        }
        assertTrue(EstiloPorPantalla.esAbierta(600, 1200))
        assertFalse(EstiloPorPantalla.esAbierta(599, 1200))
        assertFalse(EstiloPorPantalla.esAbierta(420, 424)) // pantallita de fuera de un Razr
        assertTrue(EstiloPorPantalla.esAbierta(583, 647))  // Z Fold7 desplegado con la pantalla muy agrandada
        assertEquals(DesplazamientoTeclado.Postura.ABIERTO, DesplazamientoTeclado.postura(583, 647))
    }

    @Test fun laLetraAgrandadaCabeEnLaTecla() {
        // Medidas de Roboto a 1 dp: «W» .89, «123» 1.69, «Español» 3.6.
        for (ancho in listOf(320, 360, 412, 475)) for (d in DisenoTeclado.entries.filter { !it.abierto }) {
            val b = TableroCalculado.calcular(d, ancho - 12f, 780, TamanoTeclas(), filas(Idioma.ES, false), false)
            for (k in b.teclas) {
                val porDp = when (k.pieza) { is PiezaDividida.Letra -> .89f; is PiezaDividida.Simbolos -> 1.69f; is PiezaDividida.Espacio -> 3.6f; else -> continue }
                val letra = minOf((if (k.pieza is PiezaDividida.Letra) 21f else 14f) * 2, TableroCalculado.letraMaxima(k.ancho, k.alto, porDp))
                assertTrue("${d.marca} $ancho $k", letra * porDp <= k.ancho - 3.9f && letra * 1.17f <= k.alto)
                if (ancho >= 360 && k.pieza is PiezaDividida.Letra) assertTrue("${d.marca} $ancho $letra", letra >= 21f)
            }
        }
    }

    @Test fun laFilaDeAbajoQuedaEncimaDeLaBarraYDentroDeLasEsquinas() {
        // Como en TecladoVista con un estilo nuevo: sin holgura, sin estrechar y con la redondez de la tecla. Si Android ya
        // apartó [apartado], el centro de la esquina queda esa distancia más abajo respecto a la vista.
        fun debajo(barra: Int, radio: Int, apartado: Int = 0, tecla: Int = 5): Int {
            val esquina = EsquinaRedonda(radio.toFloat(), radio.toFloat(), (radio - apartado).toFloat()).conTecla(tecla)
            val seguro = MargenSeguro.calcular(barra, 3, 6, 6, esquina, esquina, 0f, 0)
            assertEquals(0, seguro.izquierdo + seguro.derecho)
            return seguro.inferior
        }
        assertEquals(3, debajo(0, 0))
        assertEquals(27, debajo(24, 0))
        assertEquals(51, debajo(48, 40))
        // Sin barra visible y con esquinas de 40 dp, sube lo justo; si Android ya apartó la barra, no se suma dos veces.
        val solo = debajo(0, 40)
        assertTrue("$solo", solo in 12..22)
        assertEquals(3, debajo(0, 40, apartado = 24))
        // Una tecla ya redondeada cabe mejor.
        assertTrue(debajo(0, 40, tecla = 24) < solo)
        for (radio in 0..60) for (tecla in listOf(5, 12, 24, 36)) {
            val y = debajo(0, radio, tecla = tecla)
            val util = radio - tecla
            if (util > 6 && y < util) assertTrue("$radio $tecla", (util - 6) * (util - 6) + (util - y) * (util - y) <= util * util)
        }
    }

    @Test fun elToqueLlegaEnTodosLosTamanos() {
        for (ancho in 320..1000 step 40) for (alto in listOf(360, 640, 915)) for (d in DisenoTeclado.entries) {
            if (d.abierto != EstiloPorPantalla.esAbierta(ancho, alto)) continue
            val b = TableroCalculado.calcular(d, ancho - 12f, alto, TamanoTeclas(), filas(Idioma.ES, false), false)
            b.teclas.forEachIndexed { i, k -> assertNotNull(b.tocada(k.cx, k.cy)); assertEquals("${d.marca} $ancho", i, b.tocada(k.cx, k.cy)) }
        }
    }

    /** TecladoVista redibuja si el tablero calculado cambió: con lo mismo tiene que salir igual, o no pararía nunca. */
    @Test fun elMismoTecladoSeCalculaIgual() {
        for (d in DisenoTeclado.entries) for (simbolos in listOf(false, true)) {
            fun uno() = TableroCalculado.calcular(d, 400f, 800, TamanoTeclas(), filas(Idioma.ES, simbolos), simbolos)
            assertEquals(d.marca, uno(), uno())
        }
    }
}
