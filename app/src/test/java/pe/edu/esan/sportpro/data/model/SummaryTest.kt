package pe.edu.esan.sportpro.data.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Date

// US-015 · Pruebas del resumen con IA: entrada anónima, formato, verificación, nombres y 'Desactualizado'.
// Datos ficticios. Se corren con: gradlew testDebugUnitTest
class SummaryTest {

    // ---------------------------------------------------------------- Datos de prueba

    private val match = Match(id = "m1", teamId = "t1", teamName = "Sub-12", rival = "Real Centro", status = MatchStatus.FINISHED)

    private val players = listOf(
        Player(id = "beto", name = "Alberto Ramírez Soto", dorsal = 7),
        Player(id = "carla", name = "Carla Suárez Paz", dorsal = 10),
        Player(id = "dani", name = "Daniela Torres", dorsal = null),       // sin dorsal
        Player(id = "eli", name = "Elías Quispe", dorsal = 4),
        Player(id = "fer", name = "Fernanda Ruiz", dorsal = 4)              // dorsal repetido con Elías
    )
    private val dorsals = uniqueDorsals(players)

    private fun event(
        id: String,
        minute: Int,
        typeId: String = "gol",
        typeName: String = "Gol",
        side: String = EventSide.LOCAL,
        playerId: String = "",
        playerName: String = "",
        rivalNumber: Int? = null,
        affectsScore: Boolean = typeId == "gol",
        status: String = EventStatus.VALID,
        version: Int = 1,
        playerOutId: String = "",
        playerOutName: String = "",
        hasNote: Boolean = false
    ) = MatchEvent(
        id = id, typeId = typeId, typeName = typeName, affectsScore = affectsScore, minute = minute, side = side,
        playerId = playerId, playerName = playerName, rivalNumber = rivalNumber, playerOutId = playerOutId,
        playerOutName = playerOutName, hasNote = hasNote, status = status, version = version,
        createdBy = "uid-operador", createdByName = "Operador Ficticio Completo", clientCreatedAt = Date(minute * 60_000L)
    )

    // Partido simulado vs Real Centro: 1–1, con un gol anulado y un evento corregido
    private val events = listOf(
        event("ini", 1, typeId = START_EVENT_ID, typeName = "Inicio", side = EventSide.NONE),
        event("g1", 23, playerId = "beto", playerName = "Beto R.", version = 2, hasNote = true),  // corregido (minuto)
        event("g2", 30, side = EventSide.RIVAL, rivalNumber = 9),
        event("g3", 40, playerId = "carla", playerName = "Carla S.", status = EventStatus.VOIDED, version = 2), // anulado
        event("ta", 55, typeId = "tarjeta_amarilla", typeName = "Tarjeta amarilla", side = EventSide.RIVAL, rivalNumber = 5),
        event("cb", 60, typeId = CHANGE_EVENT_ID, typeName = "Cambio", playerId = "carla", playerName = "Carla S.",
            playerOutId = "beto", playerOutName = "Beto R."),
        event("fin", 90, typeId = END_EVENT_ID, typeName = "Fin", side = EventSide.NONE)
    )

    private val prep = buildSummaryInput(match, events, dorsals)
    private val input = prep.input

    // Hecho correcto del evento de entrada con ese ref
    private fun factOf(ref: String, text: String = "Texto"): SummaryFact {
        val e = input.events.first { it.ref == ref }
        return SummaryFact(ref, e.minute, e.type, e.team, e.dorsal, text)
    }

    private fun refOf(eventId: String) = prep.refs.entries.first { it.value == eventId }.key

    // ---------------------------------------------------------------- Entrada anónima

    @Test
    fun entrada_soloVigentesSinInicioNiFin_yAnuladosFuera() {
        assertEquals(listOf("g1", "g2", "ta", "cb"), prep.refs.values.toList())
        assertEquals(listOf("E1", "E2", "E3", "E4"), input.events.map { it.ref })
    }

    @Test
    fun entrada_marcadorFinalCuentaSoloVigentes() {
        assertEquals(1, input.scoreOurs)
        assertEquals(1, input.scoreRival)
    }

    @Test
    fun entrada_sinNombresNiObservacionesNiIds() {
        val json = input.toJson()
        val prompt = summaryPrompt(input)
        listOf("Beto", "Carla", "Alberto", "Ramírez", "Operador", "uid-operador", "beto", "carla", "g1", "m1").forEach {
            assertFalse("No debe enviarse «$it»", json.contains(it))
            assertFalse("No debe enviarse «$it»", prompt.contains(it))
        }
        assertTrue(json.contains("\"equipo\":\"Sub-12\""))
        assertTrue(json.contains("\"rival\":\"Real Centro\""))
    }

    @Test
    fun entrada_corregidoVaConSuDatoNuevo() {
        val corrected = buildSummaryInput(match, events.map { if (it.id == "g1") it.copy(minute = 25, version = 3) else it }, dorsals)
        assertEquals(25, corrected.input.events.first { corrected.refs[it.ref] == "g1" }.minute)
    }

    @Test
    fun entrada_dorsalesDeNosotrosYDelRival() {
        assertEquals(7, input.events[0].dorsal)                // Jugador #7
        assertEquals("Nosotros", input.events[0].team)
        assertEquals(9, input.events[1].dorsal)                // Rival #9
        assertEquals("Rival", input.events[1].team)
        val change = input.events[3]
        assertEquals(10, change.dorsal)                        // entra Carla (#10)
        assertEquals(7, change.dorsalOut)                      // sale Beto (#7)
        assertTrue(input.toJson().contains("\"dorsalSale\":7"))
    }

    @Test
    fun entrada_sinDorsalRepetidoOFueraDelPlantel_esJugadorSN() {
        val extra = events + listOf(
            event("x1", 70, typeId = "falta", typeName = "Falta", playerId = "dani", playerName = "Dani T."),
            event("x2", 71, typeId = "falta", typeName = "Falta", playerId = "eli", playerName = "Eli Q."),
            event("x3", 72, typeId = "falta", typeName = "Falta", playerId = "trasladado", playerName = "Tras L.")
        )
        val p = buildSummaryInput(match, extra, dorsals)
        p.input.events.takeLast(3).forEach { assertNull(it.dorsal) }
        // Sin dorsal no hay nombre que reemplazar
        assertFalse(p.names.values.any { it in listOf("Dani T.", "Eli Q.", "Tras L.") })
    }

    @Test
    fun nombres_salenDelNombreCortoDelEvento() {
        assertEquals("Beto R.", prep.names["Jugador #7"])
        assertEquals("Carla S.", prep.names["Jugador #10"])
        assertFalse(prep.names.values.any { it.contains("Ramírez") })
    }

    // ---------------------------------------------------------------- Formato

    private val validJson = """
        {"hechos":[{"eventId":"E1","minuto":23,"tipo":"Gol","equipo":"Nosotros","dorsal":7,"texto":"Gol de Jugador #7 en el 23'."}],
         "lectura":"Partido parejo que terminó 1-1."}
    """.trimIndent()

    @Test
    fun formato_valido() {
        val draft = parseSummaryResponse(validJson)
        assertNotNull(draft)
        assertEquals(1, draft!!.facts.size)
        assertEquals(SummaryFact("E1", 23, "Gol", "Nosotros", 7, "Gol de Jugador #7 en el 23'."), draft.facts[0])
    }

    @Test
    fun formato_conBloqueDeCodigoSeAcepta() {
        assertNotNull(parseSummaryResponse("```json\n$validJson\n```"))
    }

    @Test
    fun formato_invalidoSeDescarta() {
        assertNull(parseSummaryResponse("Aquí tienes el resumen: el equipo jugó bien."))
        assertNull(parseSummaryResponse("""{"hechos":[]}"""))                                   // sin lectura
        assertNull(parseSummaryResponse("""{"lectura":"ok"}"""))                                // sin hechos
        assertNull(parseSummaryResponse("""{"hechos":[{"eventId":"E1"}],"lectura":"ok"}"""))  // hecho incompleto
        assertNull(parseSummaryResponse("""{"hechos":[{"eventId":"E1","minuto":"23","tipo":"Gol","equipo":"Nosotros","dorsal":7,"texto":"x"}],"lectura":"ok"}"""))
        assertNull(parseSummaryResponse("""{"hechos":[{"eventId":"E1","minuto":23.5,"tipo":"Gol","equipo":"Nosotros","dorsal":7,"texto":"x"}],"lectura":"ok"}"""))
        assertNull(parseSummaryResponse("""{"hechos":[],"lectura":"ok"} sobra"""))
    }

    // ---------------------------------------------------------------- No respaldado

    @Test
    fun hechosCorrectos_sinAlertas() {
        val facts = input.events.map { factOf(it.ref) }
        assertTrue(verifySummary(input, SummaryDraft(facts, "Empate 1-1 con gol de Jugador #7 en el 23'.")).isEmpty())
    }

    @Test
    fun noRespaldado_eventoInexistente() {
        val alerts = verifyFacts(input, input.events.map { factOf(it.ref) } + SummaryFact("E99", 80, "Gol", "Nosotros", 7, "Gol"))
        assertEquals(1, alerts.size)
        assertEquals(SummaryAlertKind.NOT_SUPPORTED, alerts[0].kind)
    }

    @Test
    fun noRespaldado_minutoTipoEquipoODorsalDistinto() {
        val base = input.events.map { factOf(it.ref) }
        val e1 = refOf("g1")
        listOf(
            factOf(e1).copy(minute = 24) to "minuto",
            factOf(e1).copy(type = "Penal") to "tipo",
            factOf(e1).copy(team = "Rival") to "equipo",
            factOf(e1).copy(dorsal = 70) to "dorsal"
        ).forEach { (wrong, field) ->
            val alerts = verifyFacts(input, base.map { if (it.ref == e1) wrong else it })
            assertEquals(1, alerts.size)
            assertEquals(SummaryAlertKind.NOT_SUPPORTED, alerts[0].kind)
            assertTrue(alerts[0].message.contains(field))
            assertEquals(e1, alerts[0].ref)
        }
    }

    @Test
    fun cambio_aceptaDorsalDelQueSale() {
        val cb = refOf("cb")
        val facts = input.events.map { if (it.ref == cb) factOf(cb).copy(dorsal = 7) else factOf(it.ref) }
        assertTrue(verifyFacts(input, facts).isEmpty())
    }

    @Test
    fun noRespaldado_numerosDeLaLectura() {
        val alerts = verifyText(input, "Jugador #8 marcó en el 50' y Rival #3 empató.")
        assertEquals(3, alerts.size)
        assertTrue(alerts.all { it.kind == SummaryAlertKind.NOT_SUPPORTED })
    }

    @Test
    fun lectura_bordeDePalabra_y_marcadorNoDaAlerta() {
        // #7 existe; #70 no (no se confunde con #7). "1-1" y "1–1" no son minutos.
        assertTrue(verifyText(input, "Jugador #7 abrió el marcador; terminó 1-1 (1–1).").isEmpty())
        assertEquals(1, verifyText(input, "Jugador #70 no jugó.").size)
        assertEquals(1, verifyText(input, "Rival #9 y Rival #90.").size)
        assertTrue(verifyText(input, "Jugador s/n y Rival s/n.").isEmpty())
        assertTrue(verifyText(input, "Gol en el 23’ con apóstrofo tipográfico.").isEmpty())
    }

    @Test
    fun textoDeUnHecho_tambienSeVerifica() {
        val facts = input.events.map { factOf(it.ref) }.toMutableList()
        facts[0] = facts[0].copy(text = "Gol de Jugador #11 en el 23'.")
        assertEquals(1, verifySummary(input, SummaryDraft(facts, "Empate 1-1.")).size)
    }

    @Test
    fun textoEditado_seVerifica() {
        assertTrue(verifyText(input, "• Gol de Jugador #7 en el 23'.\n\nEmpate 1-1.").isEmpty())
        assertEquals(1, verifyText(input, "• Gol de Jugador #7 en el 85'.").size)
    }

    // ---------------------------------------------------------------- Omisión

    @Test
    fun omision_golQueNoAparece() {
        val facts = input.events.filter { it.ref != refOf("g2") }.map { factOf(it.ref) }
        val alerts = verifyFacts(input, facts)
        assertEquals(1, alerts.size)
        assertEquals(SummaryAlertKind.OMISSION, alerts[0].kind)
        assertEquals(refOf("g2"), alerts[0].ref)
    }

    @Test
    fun omision_noAplicaAEventosQueNoAfectanElMarcador() {
        val facts = input.events.filter { it.affectsScore }.map { factOf(it.ref) }
        assertTrue(verifyFacts(input, facts).isEmpty())
    }

    // ---------------------------------------------------------------- Nombres al mostrar

    @Test
    fun reemplazo_soloJugadorConNombre() {
        val shown = withNames("Jugador #7 y Jugador #10 ante Rival #9; Jugador #70, Jugador #4 y Jugador s/n.", prep.names)
        assertEquals("Beto R. y Carla S. ante Rival #9; Jugador #70, Jugador #4 y Jugador s/n.", shown)
    }

    // ---------------------------------------------------------------- Desactualizado

    @Test
    fun desactualizado_alCorregirAnularOInsertar() {
        val print = eventsFingerprint(events)
        val summary = MatchSummary(status = SummaryStatus.PUBLISHED, eventsFingerprint = print)
        assertFalse(summary.isOutdated(events))
        assertFalse(summary.isOutdated(events.reversed()))   // el orden no importa
        assertTrue(summary.isOutdated(events.map { if (it.id == "g2") it.copy(version = 2) else it }))
        assertTrue(summary.isOutdated(events.map { if (it.id == "g2") it.copy(status = EventStatus.VOIDED, version = 2) else it }))
        assertTrue(summary.isOutdated(events + event("nuevo", 88, typeId = "falta", typeName = "Falta")))
        // Un borrador nunca sale 'Desactualizado'
        assertFalse(summary.copy(status = SummaryStatus.DRAFT).isOutdated(events + event("n", 88)))
    }

    // ---------------------------------------------------------------- Versión generada (documento aparte)

    private fun generatedOf(facts: List<SummaryFact>, reading: String) =
        GeneratedSummary(id = "1", number = 1, input = input, refs = prep.refs, facts = facts, reading = reading)

    @Test
    fun versionGenerada_alertasYEventoDeLaAlerta() {
        val generated = generatedOf(input.events.filter { it.ref != refOf("g2") }.map { factOf(it.ref) }, "Empate 1-1.")
        val alerts = generated.alerts()
        assertEquals(1, alerts.size)
        assertEquals(SummaryAlertKind.OMISSION, alerts[0].kind)
        assertEquals("g2", generated.eventIdOf(alerts[0].ref))
        assertNull(generated.eventIdOf(null))
        assertEquals(1, generated.textAlerts("Jugador #70 marcó.").size)
    }

    @Test
    fun privacidad_elResumenQueLeeLaAcademiaNoTieneLoQueGeneroGemini() {
        // summaries/{n} lo lee toda la academia al publicarse: no debe llevar entrada, hechos, lectura ni modelo
        val fields = MatchSummary::class.java.declaredFields.map { it.name }
        listOf("input", "refs", "facts", "reading", "model", "promptVersion").forEach {
            assertFalse("MatchSummary no debe tener «$it»", it in fields)
        }
        val generatedFields = GeneratedSummary::class.java.declaredFields.map { it.name }
        assertTrue(generatedFields.containsAll(listOf("input", "refs", "facts", "reading", "model", "promptVersion")))
    }

    // ---------------------------------------------------------------- Límites y evaluación

    @Test
    fun maximoDeGeneraciones_entre1y5() {
        assertEquals(5, effectiveMaxGenerations(5))
        assertEquals(3, effectiveMaxGenerations(3))
        assertEquals(5, effectiveMaxGenerations(50))
        assertEquals(1, effectiveMaxGenerations(0))
        assertEquals(1, effectiveMaxGenerations(-2))
    }

    @Test
    fun siguienteNumero_yUltimoPublicado() {
        val list = listOf(
            MatchSummary(id = "1", number = 1, status = SummaryStatus.REPLACED),
            MatchSummary(id = "2", number = 2, status = SummaryStatus.PUBLISHED),
            MatchSummary(id = "3", number = 3, status = SummaryStatus.DRAFT)
        )
        assertEquals(4, nextSummaryNumber(list))
        assertEquals(1, nextSummaryNumber(emptyList()))
        assertEquals("2", latestPublished(list)?.id)
    }

    @Test
    fun evaluacion_utilidadObligatoria() {
        assertNotNull(validateSummaryReview(SummaryReviewForm()))
        assertNotNull(validateSummaryReview(SummaryReviewForm(usefulness = 6)))
        assertNull(validateSummaryReview(SummaryReviewForm(usefulness = 4)))
        assertNotNull(validateSummaryReview(SummaryReviewForm(usefulness = 4, errors = "x".repeat(501))))
        assertNotNull(validateSummaryText("   "))
        assertNull(validateSummaryText("Buen partido."))
    }

    @Test
    fun json_escribeYLeeTextosConComillas() {
        val text = SummaryJson.write(mapOf("a" to "dijo \"hola\"\n", "b" to listOf(1, null, true)))
        val back = SummaryJson.parse(text).getOrNull() as Map<*, *>
        assertEquals("dijo \"hola\"\n", back["a"])
        assertEquals(listOf(1.0, null, true), back["b"])
    }
}
