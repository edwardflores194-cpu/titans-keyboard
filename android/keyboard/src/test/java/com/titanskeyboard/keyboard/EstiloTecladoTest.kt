package com.titanskeyboard.keyboard

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 1.3.0: estilos, migración del ajuste viejo, medidas por postura, tamaño y subir/bajar, sin teléfono. */
class EstiloTecladoTest {
    // Pantallas de referencia (dp): teléfono cerrado alargado, Fold abierto, Fold abierto apaisado,
    // Pixel Fold y OnePlus Open abiertos (más anchos que altos), y un teléfono apaisado.
    private val cerrado = 412 to 915
    private val fold = 673 to 841
    private val foldApaisado = 841 to 620
    private val pixelFold = 930 to 740
    private val telefonoApaisado = 915 to 380

    private fun geo(forma: FormaTeclado, pantalla: Pair<Int, Int>, tamano: TamanoTeclas = TamanoTeclas()) =
        GeometriaTeclado.calcular(forma, pantalla.first, pantalla.second, tamano)

    // ---------- Migración y valor de fábrica ----------

    @Test fun sinNadaGuardadoEsAutomaticoComoAntes() {
        assertEquals(EstiloTeclado.AUTOMATICO, EstiloTeclado.de(null, null))
        assertEquals(EstiloTeclado.AUTOMATICO, EstiloTeclado.de("raro", "raro"))
    }

    @Test fun elAjusteViejoSeMigra() {
        assertEquals(EstiloTeclado.AUTOMATICO, EstiloTeclado.de(null, "AUTOMATICO"))
        assertEquals(EstiloTeclado.SEPARADO, EstiloTeclado.de(null, "SIEMPRE"))
        assertEquals(EstiloTeclado.CLASICO, EstiloTeclado.de(null, "NUNCA"))
    }

    @Test fun loEscogidoGanaAlAjusteViejo() {
        assertEquals(EstiloTeclado.LIMPIO, EstiloTeclado.de("LIMPIO", "SIEMPRE"))
        assertEquals(EstiloTeclado.ERGONOMICO, EstiloTeclado.de("ERGONOMICO", "NUNCA"))
    }

    @Test fun leerYGuardarConPreferencias() {
        val prefs = PreferenciasDePrueba()
        prefs.edit().putString(ModoDividido.CLAVE, "SIEMPRE").apply()
        assertEquals(EstiloTeclado.SEPARADO, EstiloTeclado.leer(prefs))
        EstiloTeclado.LIMPIO.guardar(prefs)
        assertEquals(EstiloTeclado.LIMPIO, EstiloTeclado.leer(prefs))
        // El ajuste viejo no se borra (volver a una versión anterior lo deja igual).
        assertEquals("SIEMPRE", prefs.getString(ModoDividido.CLAVE, null))
        assertEquals("estilo_teclado", EstiloTeclado.CLAVE)
    }

    // ---------- Qué forma se dibuja ----------

    @Test fun automaticoDivideSoloConPantallaAncha() {
        assertEquals(FormaTeclado.CLASICO, EstiloTeclado.AUTOMATICO.forma(412))
        assertEquals(FormaTeclado.CLASICO, EstiloTeclado.AUTOMATICO.forma(0))
        assertEquals(FormaTeclado.CLASICO, EstiloTeclado.AUTOMATICO.forma(599))
        assertEquals(FormaTeclado.SEPARADO, EstiloTeclado.AUTOMATICO.forma(600))
        assertEquals(FormaTeclado.SEPARADO, EstiloTeclado.AUTOMATICO.forma(930))
    }

    @Test fun unDivididoEnPantallaAngostaSeMuestraComoLimpio() {
        for (estilo in listOf(EstiloTeclado.SEPARADO, EstiloTeclado.ERGONOMICO)) {
            assertEquals(FormaTeclado.LIMPIO, estilo.forma(412))
            assertEquals(FormaTeclado.LIMPIO, estilo.forma(499))
            assertTrue(estilo.forma(500).dividida)
            assertTrue(estilo.forma(841).dividida)
        }
        assertEquals(FormaTeclado.ERGONOMICO, EstiloTeclado.ERGONOMICO.forma(673))
    }

    @Test fun clasicoYLimpioSiempreSonLoQueSeEscogio() {
        for (ancho in listOf(0, 360, 412, 673, 930, 1280)) {
            assertEquals(FormaTeclado.CLASICO, EstiloTeclado.CLASICO.forma(ancho))
            assertEquals(FormaTeclado.LIMPIO, EstiloTeclado.LIMPIO.forma(ancho))
        }
    }

    // ---------- Medidas ----------

    @Test fun elTecladoNormalYaNoSeQuedaEn740EnElMedio() {
        for (pantalla in listOf(foldApaisado, pixelFold, telefonoApaisado)) {
            for (forma in listOf(FormaTeclado.CLASICO, FormaTeclado.LIMPIO)) {
                val g = geo(forma, pantalla)
                assertTrue("$forma $pantalla", g.anchoMaximoDp >= pantalla.first)
            }
        }
    }

    @Test fun cerradoAlargadoTieneTeclasMasAltasQueAntes() {
        val antes = ProporcionesTeclado.para(cerrado.first, cerrado.second)
        val clasico = geo(FormaTeclado.CLASICO, cerrado)
        assertTrue("clasico=${clasico.medidas.altura} antes=${antes.altura}", clasico.medidas.altura > antes.altura)
        assertTrue(clasico.medidas.altura <= 50)
        // Una pantalla que no es alargada queda igual que antes.
        val normal = ProporcionesTeclado.para(673, 841)
        assertEquals(normal.altura, geo(FormaTeclado.CLASICO, fold).medidas.altura)
    }

    @Test fun limpioTieneTeclasMasGrandesBarraDelgadaYSinFilas() {
        val clasico = geo(FormaTeclado.CLASICO, cerrado)
        val limpio = geo(FormaTeclado.LIMPIO, cerrado)
        assertTrue(limpio.medidas.altura > clasico.medidas.altura)
        assertTrue(limpio.medidas.separacionVertical > clasico.medidas.separacionVertical)
        assertTrue(limpio.medidas.separacion > clasico.medidas.separacion)
        assertTrue(limpio.medidas.altoBarra < clasico.medidas.altoBarra)
        assertEquals(10, limpio.medidas.radio)
        assertFalse(limpio.numeros)
        assertTrue(clasico.numeros)
        // Con la casilla vuelve la fila de números.
        assertTrue(geo(FormaTeclado.LIMPIO, cerrado, TamanoTeclas(limpioNumeros = true)).numeros)
    }

    @Test fun conSimbolosLaFilaDeNumerosSiempreSale() {
        assertTrue(GeometriaTeclado.filaNumerosVisible(numeros = false, simbolos = true))
        assertFalse(GeometriaTeclado.filaNumerosVisible(numeros = false, simbolos = false))
        assertTrue(GeometriaTeclado.filaNumerosVisible(numeros = true, simbolos = false))
    }

    @Test fun separadoUsa38PorCientoPegadoALosBordes() {
        val g = geo(FormaTeclado.SEPARADO, fold)
        assertEquals((673 * .38f).toInt().toFloat(), g.anchoMitadDp.toFloat(), 1f)
        assertEquals(14, g.margenBordeDp)
        assertEquals(0f, g.inclinacion, 0f)
        assertEquals(0, g.holguraInferiorDp)
        assertTrue(g.numeros)
    }

    @Test fun ergonomicoEsMasPequenoInclinadoYCabeSinSalirse() {
        for (pantalla in listOf(fold, foldApaisado, pixelFold, 500 to 900)) {
            val g = geo(FormaTeclado.ERGONOMICO, pantalla)
            assertEquals(6f, g.inclinacion, 0f)
            assertTrue(g.anchoMitadDp <= (pantalla.first * .32f).toInt() + 1)
            // Lo que baja el lado de adentro cabe en la holgura de abajo.
            val baja = g.anchoMitadDp * kotlin.math.sin(Math.toRadians(6.0))
            assertTrue("$pantalla holgura=${g.holguraInferiorDp} baja=$baja", g.holguraInferiorDp >= baja)
            // La esquina de abajo-afuera no se sale de la pantalla: el margen al borde la cubre.
            val altoMitad = g.altoTeclasDp - g.holguraInferiorDp
            assertTrue("$pantalla margen=${g.margenBordeDp}", g.margenBordeDp >= GeometriaTeclado.salidaLateral(altoMitad))
            // Las dos mitades, los márgenes y el centro caben en el ancho.
            assertTrue(2 * g.anchoMitadDp + 2 * g.margenBordeDp + TecladoDividido.ANCHO_CENTRO_DP <= pantalla.first)
        }
    }

    /**
     * Revisión 1.3.0: la esquina de abajo-afuera de una mitad inclinada tiene que caber en el relleno del
     * cuerpo (margen al borde menos el margen del teclado), porque la fila de teclas recorta lo que se sale de
     * ese cuerpo: lo recortado ni se ve ni recibe el dedo. Con Grande o Altura 130 % antes se recortaba.
     */
    @Test fun ergonomicoNoSeRecortaNiConTeclasGrandes() {
        for (pantalla in listOf(fold, foldApaisado, pixelFold, 500 to 900, 600 to 960, 1280 to 800)) {
            for (altura in listOf(80, 100, 115, 130)) for (separacion in listOf(50, 100, 150)) {
                val g = geo(FormaTeclado.ERGONOMICO, pantalla, TamanoTeclas(altura, separacion))
                val altoMitad = g.altoTeclasDp - g.holguraInferiorDp
                val relleno = g.margenBordeDp - g.medidas.margen
                assertTrue("$pantalla $altura/$separacion relleno=$relleno salida=${GeometriaTeclado.salidaLateral(altoMitad)}",
                    relleno >= GeometriaTeclado.salidaLateral(altoMitad))
                assertTrue(g.holguraInferiorDp >= g.anchoMitadDp * kotlin.math.sin(Math.toRadians(6.0)))
                assertTrue(2 * g.anchoMitadDp + 2 * g.margenBordeDp + TecladoDividido.ANCHO_CENTRO_DP <= pantalla.first)
            }
        }
    }

    @Test fun lasMitadesNuncaTapanElCentroNiSeVuelvenGigantes() {
        assertEquals(GeometriaTeclado.MITAD_MAXIMA_DP, GeometriaTeclado.anchoMitad(1600, .38f, 14))
        val justo = GeometriaTeclado.anchoMitad(500, .38f, 14)
        assertTrue(2 * justo + 28 + TecladoDividido.ANCHO_CENTRO_DP <= 500)
        assertEquals(0, GeometriaTeclado.anchoMitad(50, .38f, 14))
    }

    @Test fun losDivididosLlevanLasCuatroHerramientasEnElCentroYNoArriba() {
        for (accion in TecladoDividido.CENTRO) {
            assertFalse(GeometriaTeclado.herramientaArriba(accion, centroVisible = true))
            assertTrue(GeometriaTeclado.herramientaArriba(accion, centroVisible = false))
        }
        assertTrue(GeometriaTeclado.herramientaArriba(AccionTeclado.AJUSTES, centroVisible = true))
        assertTrue(GeometriaTeclado.herramientaArriba(AccionTeclado.TRADUCIR, centroVisible = true))
        assertEquals(listOf(AccionTeclado.IA, AccionTeclado.EMOJI, AccionTeclado.ESCUCHAR, AccionTeclado.DICTAR),
            TecladoDividido.CENTRO)
    }

    @Test fun elCentroDeLosDivididosDaParaCuatroBotonesDe48() {
        for (forma in listOf(FormaTeclado.SEPARADO, FormaTeclado.ERGONOMICO)) {
            val g = geo(forma, fold)
            assertTrue(g.altoTeclasDp >= 4 * TecladoDividido.ALTO_MINIMO_BOTON_DP)
        }
    }

    // ---------- Tamaño ----------

    @Test fun atajosDeTamano() {
        assertEquals(TamanoAtajo.NORMAL, TamanoAtajo.de(100))
        assertEquals(TamanoAtajo.PEQUENO, TamanoAtajo.de(88))
        assertEquals(TamanoAtajo.GRANDE, TamanoAtajo.de(115))
        assertNull(TamanoAtajo.de(107))
        assertTrue(TamanoAtajo.entries.all { it.altura in TamanoTeclas.ALTURA_MINIMA..TamanoTeclas.ALTURA_MAXIMA })
    }

    @Test fun elTamanoSeAplicaALosCuatroEstilosYEnOrden() {
        for (forma in FormaTeclado.entries) {
            val pequeno = geo(forma, fold, TamanoTeclas(altura = 88)).medidas.altura
            val normal = geo(forma, fold).medidas.altura
            val grande = geo(forma, fold, TamanoTeclas(altura = 115)).medidas.altura
            assertTrue("$forma $pequeno $normal $grande", pequeno < normal && normal < grande)
            val juntas = geo(forma, fold, TamanoTeclas(separacion = 50)).medidas.separacion
            val separadas = geo(forma, fold, TamanoTeclas(separacion = 150)).medidas.separacion
            assertTrue(juntas < separadas)
        }
    }

    @Test fun elTamanoSeLimitaYSeGuarda() {
        assertEquals(80, TamanoTeclas.limitarAltura(10))
        assertEquals(130, TamanoTeclas.limitarAltura(400))
        assertEquals(50, TamanoTeclas.limitarSeparacion(0))
        assertEquals(150, TamanoTeclas.limitarSeparacion(999))
        val prefs = PreferenciasDePrueba()
        assertEquals(TamanoTeclas(), TamanoTeclas.leer(prefs))
        TamanoTeclas(altura = 500, separacion = 20, limpioNumeros = true).guardar(prefs)
        assertEquals(TamanoTeclas(altura = 130, separacion = 50, limpioNumeros = true), TamanoTeclas.leer(prefs))
    }

    @Test fun conGrandeYApaisadoLasTeclasNoPasanDeLaMitadDelAlto() {
        val grande = TamanoTeclas(altura = 130, separacion = 150, limpioNumeros = true)
        for (forma in FormaTeclado.entries) {
            val g = geo(forma, telefonoApaisado, grande)
            assertTrue("$forma alto=${g.altoTeclasDp}", g.altoTeclasDp <= telefonoApaisado.second / 2 + 2)
        }
    }

    // ---------- Subir y bajar ----------

    @Test fun posturas() {
        assertEquals(DesplazamientoTeclado.Postura.CERRADO, DesplazamientoTeclado.postura(412, 915))
        assertEquals(DesplazamientoTeclado.Postura.HORIZONTAL, DesplazamientoTeclado.postura(915, 380))
        assertEquals(DesplazamientoTeclado.Postura.HORIZONTAL, DesplazamientoTeclado.postura(560, 380))
        assertEquals(DesplazamientoTeclado.Postura.ABIERTO, DesplazamientoTeclado.postura(673, 841))
        assertEquals(DesplazamientoTeclado.Postura.ABIERTO, DesplazamientoTeclado.postura(930, 740))
        assertEquals(DesplazamientoTeclado.Postura.HORIZONTAL, DesplazamientoTeclado.postura(1100, 620))
        assertEquals(DesplazamientoTeclado.Postura.CERRADO, DesplazamientoTeclado.postura(412, 0))
        assertEquals(setOf("crecimiento_cerrado", "crecimiento_abierto", "crecimiento_horizontal"),
            DesplazamientoTeclado.CLAVES)
    }

    @Test fun limitesDelDesplazamiento() {
        // Teléfono alto: hasta 160 dp.
        assertEquals(160, DesplazamientoTeclado.limite(915, 320))
        // Apaisado: la app necesita su espacio; no se puede subir.
        assertEquals(0, DesplazamientoTeclado.limite(380, 250))
        // Algo intermedio: lo que deja 220 dp a la app.
        assertEquals(40, DesplazamientoTeclado.limite(600, 340))
        assertEquals(0, DesplazamientoTeclado.limite(0, 300))
        assertEquals(0, DesplazamientoTeclado.limitar(-30, 915, 320))
        assertEquals(160, DesplazamientoTeclado.limitar(999, 915, 320))
    }

    @Test fun arrastrarHaciaArribaSubeYNuncaSePasa() {
        assertEquals(50, DesplazamientoTeclado.arrastrar(0, 700f, 650f, 915, 320))
        assertEquals(30, DesplazamientoTeclado.arrastrar(50, 700f, 720f, 915, 320))
        assertEquals(0, DesplazamientoTeclado.arrastrar(20, 700f, 900f, 915, 320))
        assertEquals(160, DesplazamientoTeclado.arrastrar(100, 700f, 100f, 915, 320))
    }

    @Test fun seGuardaPorPosturaYSeRestablece() {
        val prefs = PreferenciasDePrueba()
        DesplazamientoTeclado.guardar(prefs, DesplazamientoTeclado.Postura.CERRADO, 80)
        DesplazamientoTeclado.guardar(prefs, DesplazamientoTeclado.Postura.ABIERTO, 999)
        assertEquals(80, DesplazamientoTeclado.leer(prefs, DesplazamientoTeclado.Postura.CERRADO))
        assertEquals(160, DesplazamientoTeclado.leer(prefs, DesplazamientoTeclado.Postura.ABIERTO))
        assertEquals(0, DesplazamientoTeclado.leer(prefs, DesplazamientoTeclado.Postura.HORIZONTAL))
        DesplazamientoTeclado.restablecerTodo(prefs)
        for (postura in DesplazamientoTeclado.Postura.entries) assertEquals(0, DesplazamientoTeclado.leer(prefs, postura))
    }

    @Test fun loQueSeSubioEnLa050NoSeVuelveTeclasGigantes() {
        val prefs = PreferenciasDePrueba()
        prefs.edit().putInt("desplazamiento_cerrado", 24).putInt("desplazamiento_abierto", 150).apply()
        assertEquals(24, DesplazamientoTeclado.leer(prefs, DesplazamientoTeclado.Postura.CERRADO))
        assertEquals(40, DesplazamientoTeclado.leer(prefs, DesplazamientoTeclado.Postura.ABIERTO))
        // En cuanto se mueve la barrita vale lo nuevo; restablecer no hace volver lo viejo.
        DesplazamientoTeclado.guardar(prefs, DesplazamientoTeclado.Postura.ABIERTO, 90)
        assertEquals(90, DesplazamientoTeclado.leer(prefs, DesplazamientoTeclado.Postura.ABIERTO))
        DesplazamientoTeclado.restablecerTodo(prefs)
        for (postura in DesplazamientoTeclado.Postura.entries) assertEquals(0, DesplazamientoTeclado.leer(prefs, postura))
        assertEquals(150, prefs.getInt("desplazamiento_abierto", 0))
    }

    @Test fun alJalarLaBarritaCrecenLasTeclasDeLosEstilosDeAntes() {
        for (forma in FormaTeclado.entries) for (pantalla in listOf(cerrado, fold)) {
            val normal = geo(forma, pantalla)
            val alta = GeometriaTeclado.calcular(forma, pantalla.first, pantalla.second, TamanoTeclas(), 100)
            val filas = if (normal.numeros) 5 else 4
            assertEquals("$forma", normal.medidas.altura + 100 / filas, alta.medidas.altura)
            assertTrue("$forma", alta.altoTeclasDp - normal.altoTeclasDp in 95..100)
            assertEquals(normal.medidas.separacionVertical, alta.medidas.separacionVertical)
        }
    }

    // ---------- Gestos de la barrita ----------

    @Test fun pulsacionLargaSinMoverseEmpiezaElArrastre() {
        val g = GestoBarrita(holgura = 10f, dobleToqueMs = 300)
        g.bajar(0, 100f)
        g.mover(104f)
        assertTrue(g.cumplirEspera())
        assertTrue(g.arrastrando)
        assertFalse(g.cumplirEspera()) // una sola vez
        assertFalse(g.soltar(800)) // soltar tras arrastrar no cuenta como toque
        assertFalse(g.arrastrando)
    }

    @Test fun moverseAntesDeLaEsperaNoArrastra() {
        val g = GestoBarrita(holgura = 10f, dobleToqueMs = 300)
        g.bajar(0, 100f)
        g.mover(130f)
        assertTrue(g.cancelado)
        assertFalse(g.cumplirEspera())
        assertFalse(g.soltar(200))
    }

    @Test fun dobleToqueRestableceYUnoSoloNo() {
        val g = GestoBarrita(holgura = 10f, dobleToqueMs = 300)
        g.bajar(0, 100f)
        assertFalse(g.soltar(80))
        g.bajar(200, 100f)
        assertTrue(g.soltar(260))
        // Un tercer toque empieza de nuevo.
        g.bajar(400, 100f)
        assertFalse(g.soltar(450))
        // Dos toques muy separados no son doble toque.
        g.bajar(2000, 100f)
        assertFalse(g.soltar(2050))
    }

    @Test fun cancelarOlvidaElPrimerToque() {
        val g = GestoBarrita(holgura = 10f, dobleToqueMs = 300)
        g.bajar(0, 100f)
        g.soltar(50)
        g.cancelar()
        g.bajar(100, 100f)
        assertFalse(g.soltar(150))
    }
}
