package pe.edu.esan.sportpro.data.remote

import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.WriteBatch
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import pe.edu.esan.sportpro.data.model.CHANGE_NEEDS_CONNECTION_MESSAGE
import pe.edu.esan.sportpro.data.model.CORRECTION_CONFLICT_MESSAGE
import pe.edu.esan.sportpro.data.model.ChangeAction
import pe.edu.esan.sportpro.data.model.EVENT_NOTE_MAX
import pe.edu.esan.sportpro.data.model.EventChange
import pe.edu.esan.sportpro.data.model.EventDraft
import pe.edu.esan.sportpro.data.model.EventFields
import pe.edu.esan.sportpro.data.model.EventNote
import pe.edu.esan.sportpro.data.model.EventSide
import pe.edu.esan.sportpro.data.model.EventStatus
import pe.edu.esan.sportpro.data.model.EventType
import pe.edu.esan.sportpro.data.model.MAX_CLOCK_MS
import pe.edu.esan.sportpro.data.model.Match
import pe.edu.esan.sportpro.data.model.MatchEvent
import pe.edu.esan.sportpro.data.model.MatchStatus
import pe.edu.esan.sportpro.data.model.UserProfile
import pe.edu.esan.sportpro.data.model.VOID_REASON_MAX
import pe.edu.esan.sportpro.data.model.fields
import pe.edu.esan.sportpro.data.model.pendingIdentificationOf
import java.util.Date
import java.util.UUID

// US-008 · ÚNICO repositorio de los eventos del partido: matches/{matchId}/events/{eventId}
// (también lo usarán US-009 Corrección, US-010 Tiempo real y US-011 Estadísticas).
//
// ¿Por qué los EVENTOS no usan transacciones ni esperan al servidor (a diferencia de MatchRepository)?
// En la cancha la señal se cae. Una transacción sin internet falla; un set()/WriteBatch, en cambio, se guarda
// al instante en la caché de Firestore del teléfono, aparece en la cronología y se envía SOLO al reconectar.
// Por eso recordEvent NO espera al servidor (no hay await): devuelve apenas queda guardado en el teléfono.
// Si el servidor lo rechaza después (reglas), se avisa con onRejected.
//
// El CRONÓMETRO (iniciar, pausar, reanudar y finalizar) SÍ exige conexión (ConnectionChecker): la regla compara
// lo acumulado con la hora del servidor (request.time), y un cambio guardado sin conexión llegaría con una hora
// distinta a la del momento en que se tocó el botón. Se escribe igual con WriteBatch (con conexión llega en segundos).
//
// Casos sucios (sección 7.5 del documento de requisitos) y cómo se cubren:
// - Doble toque: el ViewModel pide confirmación si se registra el mismo tipo en menos de 3 s
//   ("¿Registrar otra vez «Gol»?").
// - Reintento / reconexión: cada evento tiene un UUID creado en el teléfono ANTES de guardarlo y se escribe con
//   set() en ese ID. Si Firestore reenvía la escritura al reconectar, escribe el MISMO documento: no se duplica (RN-013).
// - Sin conexión: el evento queda en la caché con hasPendingWrites = true; la pantalla muestra
//   "X eventos pendientes de sincronizar" y la etiqueta "Sin sincronizar" en cada uno. Al reconectar se envían
//   solos, en el mismo orden en que se registraron.
// - Evento sin conexión que llega DESPUÉS del 'fin': un operador registra sin señal mientras otro finaliza con
//   señal. Al reconectar, el partido ya está Finalizado; la regla lo acepta igual (sin "Inserción posterior")
//   si su hora del teléfono (clientCreatedAt) es anterior o igual a finishedAt, es decir, si ocurrió antes del 'fin'.
//   Si el reloj del teléfono está adelantado, puede ser rechazado: se avisa y se puede volver a registrar como
//   "Insertar evento omitido".
// - Minuto tarde: el minuto se propone con el cronómetro y es editable; si el usuario lo BAJA (minuto menor que el
//   propuesto), el evento queda con late = true ("Registrado tarde").
// - Sin jugador: el registro continúa; solo si el tipo exige jugador (requiresPlayer) queda con
//   pendingIdentification = true ("Pendiente de identificar").
// - Inserción posterior: después del 'fin' se registra con postInsert = true ("Inserción posterior").
// - Dos operadores a la vez: cada evento es un documento propio con su UUID, así que dos registros simultáneos
//   nunca se pisan; ambos aparecen en los dos teléfonos por el listener. 'inicio' y 'fin' van en un lote con el
//   cambio de estado (y startEventId / endEventId): si dos personas lo tocan a la vez, el segundo lote lo rechazan
//   las reglas (el partido ya no está en el estado anterior) y se avisa.
// - Observación: va en un documento aparte (eventNotes) en el MISMO lote, para que solo la lean el DT,
//   los operadores y el ADM.
//
// Límites conocidos (puntos 10 a 13 de la revisión, aceptados; no se corrigen en esta historia):
// - Copia del tipo: la regla NO compara typeName, typeIcon ni typeColor con el catálogo (solo affectsScore).
//   No se agrega para no rechazar eventos registrados sin conexión si el ADM edita el catálogo mientras tanto.
// - Hora del teléfono: el minuto se calcula con la hora del teléfono contra clockRunningSince (hora del servidor).
//   Un teléfono con la hora desfasada puede mostrar otro minuto y desordenar la cronología entre operadores
//   (que se ordena con clientCreatedAt dentro del mismo minuto).
// - createdByName: el nombre completo del operador (un adulto de la academia) va en el evento y lo pueden leer los
//   miembros de la academia; la vista "En vivo" lo oculta a quien no es DT, operador o ADM. Se acepta porque no
//   sale de la academia.
// - Mismo gol registrado por dos operadores: cuenta dos veces (el aviso de los 3 segundos es local, de cada
//   teléfono). Se corrige anulando uno de los dos con la US-009.
// - Dorsal del rival: para el rival, escribir el dorsal ES el paso "jugador", así que son 4 o 5 toques
//   (tipo, Rival, 1 o 2 dígitos, Guardar) en lugar de 3. Con "Sin dorsal" son 3 toques.
//
// US-009 · Corrección y anulación (RN-012). A diferencia del registro, SÍ exigen conexión y usan TRANSACCIÓN:
// - Corregir actualiza el MISMO documento con version + 1; anular deja status "ANULADO" (nunca se borra).
// - En la misma transacción se crea eventHistory/{nuevaVersion} con el autor, la hora del servidor y los 7 campos
//   antes y después (la regla los compara con el evento real). El texto de la observación no va al historial.
// - Dos personas a la vez: la transacción vuelve a leer el evento. Si su versión ya no es la que había cuando la
//   persona abrió el formulario (o ya está anulado), NO se aplica: "Tu corrección no se aplicó…". Esto importa porque
//   Firestore reintenta solo la transacción si el documento cambió: sin esta revisión, la segunda pisaría a la primera.
//   Además, la regla exige version == anterior + 1 y que eventHistory/{version} no exista todavía.
// - Un evento "Sin sincronizar" (aún no llega al servidor) no se corrige: la pantalla pide esperar.
// - Quién: el DT del equipo siempre; un operador, solo mientras el partido NO está Finalizado (regla canChangeEvents).
//
// Límites conocidos de la US-009 / US-011 (aceptados por el plan gratuito Spark, sin Cloud Functions):
// - Las reglas de la US-010 dejan leer los eventos a TODOS los miembros activos de la academia, también los anulados
//   y sus datos corregidos. Ocultar los anulados a la familia ("En vivo") y limitar las estadísticas individuales
//   (un apoderado solo ve las de sus jugadores) lo hace la APP, no las reglas. El historial (eventHistory) y las
//   observaciones (eventNotes) sí están cerrados por las reglas al DT, los operadores y el ADM.
// - noteChanged del historial no se verifica del todo: la regla solo exige que, si una corrección no cambia ningún
//   campo y dice noteChanged = true, la observación se haya escrito en esa misma operación.
object MatchEventRepository {

    private val firestore = FirebaseFirestore.getInstance()

    private fun matchRef(matchId: String) = firestore.collection("matches").document(matchId)
    private fun eventsRef(matchId: String) = matchRef(matchId).collection("events")
    private fun notesRef(matchId: String) = matchRef(matchId).collection("eventNotes")
    private fun historyRef(matchId: String, eventId: String) = eventsRef(matchId).document(eventId).collection(HISTORY)

    // Nombre de la subcolección del historial. No se llama "history" porque players/{id}/history ya existe y la
    // consulta del ADM (collectionGroup) mezclaría los dos.
    private const val HISTORY = "eventHistory"

    const val REJECTED_MESSAGE =
        "El servidor no aceptó un registro: puede que el partido haya cambiado de estado o que ya no seas operador."
    const val CLOCK_NEEDS_CONNECTION_MESSAGE =
        "Para iniciar, pausar, reanudar o finalizar se necesita conexión. Los eventos sí puedes registrarlos sin conexión."

    // ID del evento: se crea ANTES de guardar (si se reintenta, se usa el mismo)
    fun newEventId(): String = UUID.randomUUID().toString()

    // ---------------------------------------------------------------- Lecturas (listeners)

    // Eventos del partido en tiempo real (US-010). Con MetadataChanges.INCLUDE también avisa cuando un evento
    // pendiente llega al servidor, para que el contador "pendientes de sincronizar" baje solo.
    // Sin internet sigue entregando lo último que tiene la caché (último estado conocido).
    fun eventsFlow(matchId: String): Flow<Result<List<MatchEvent>>> = callbackFlow {
        val registration = eventsRef(matchId).addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, error ->
            when {
                error != null -> trySend(Result.failure(Exception(FirebaseAuthManager.friendlyMessage(error))))
                snapshot != null -> trySend(Result.success(snapshot.documents.map { it.toEvent() }))
            }
        }
        awaitClose { registration.remove() }
    }

    // US-011 · Eventos de un partido, una sola vez (estadísticas). Sin conexión responde con la caché.
    suspend fun events(matchId: String): Result<List<MatchEvent>> =
        try {
            Result.success(eventsRef(matchId).get().await().documents.map { it.toEvent() })
        } catch (e: Exception) {
            Result.failure(Exception(FirebaseAuthManager.friendlyMessage(e)))
        }

    // Observaciones (solo DT del equipo, operadores y ADM: las reglas no dejan leerlas a nadie más)
    fun notesFlow(matchId: String): Flow<Result<List<EventNote>>> =
        queryFlow(notesRef(matchId)) {
            EventNote(eventId = it.id, note = it.getString("note") ?: "", createdBy = it.getString("createdBy") ?: "")
        }

    // US-009 · Historial de UN evento (DT del equipo, operadores y ADM), de la versión más antigua a la más nueva
    fun historyFlow(matchId: String, eventId: String): Flow<Result<List<EventChange>>> =
        queryFlow(historyRef(matchId, eventId).orderBy("version")) { it.toChange() }

    // US-009 · "Correcciones y anulaciones" del ADM: todas las de la academia desde `since` (últimos 30 días),
    // de la más nueva a la más antigua. Necesita un índice compuesto de GRUPO DE COLECCIONES en la consola
    // (eventHistory: academyId ascendente + changedAt descendente); si falta, el enlace para crearlo queda en Logcat.
    fun academyChangesFlow(academyId: String, since: Date): Flow<Result<List<EventChange>>> =
        queryFlow(
            firestore.collectionGroup(HISTORY)
                .whereEqualTo("academyId", academyId)
                .whereGreaterThanOrEqualTo("changedAt", Timestamp(since))
                .orderBy("changedAt", Query.Direction.DESCENDING)
        ) { it.toChange() }

    // ---------------------------------------------------------------- Eventos (funcionan sin conexión)

    // Registra un evento del catálogo (no 'inicio' ni 'fin')
    fun recordEvent(
        match: Match,
        draft: EventDraft,
        by: UserProfile,
        eventId: String,
        onRejected: (String) -> Unit
    ): Result<Unit> = write(onRejected) { batch ->
        val note = draft.note.trim().take(EVENT_NOTE_MAX)
        batch.set(eventsRef(match.id).document(eventId), eventData(draft, by, note.isNotEmpty()))
        if (note.isNotEmpty()) batch.set(notesRef(match.id).document(eventId), noteData(note, by))
    }

    // ---------------------------------------------------------------- Corrección y anulación (US-009, necesitan conexión)

    // "Guardar corrección": minuto, equipo, jugador (o dorsal del rival) y observación.
    // original = el evento tal como estaba cuando se abrió el formulario (su versión decide si se aplica).
    // draft.type.requiresPlayer decide si queda "Pendiente de identificar".
    suspend fun correctEvent(match: Match, original: MatchEvent, draft: EventDraft, by: UserProfile): Result<Unit> {
        if (!ConnectionChecker.isOnline()) return Result.failure(Exception(CHANGE_NEEDS_CONNECTION_MESSAGE))
        return try {
            val eventRef = eventsRef(match.id).document(original.id)
            val noteRef = notesRef(match.id).document(original.id)
            val after = draft.fields()
            val note = draft.note.trim().take(EVENT_NOTE_MAX)
            firestore.runTransaction { transaction ->
                // En una transacción primero se lee todo y después se escribe
                val current = checkUnchanged(transaction.get(eventRef), original)
                val noteSnapshot = transaction.get(noteRef)
                val noteBefore = if (noteSnapshot.exists()) noteSnapshot.getString("note").orEmpty().trim() else ""
                val noteChanged = note != noteBefore   // los dos lados sin espacios de más
                val version = current.version + 1
                transaction.update(
                    eventRef,
                    fieldsData(after) + mapOf(
                        "hasNote" to note.isNotEmpty(),
                        "pendingIdentification" to pendingIdentificationOf(draft.type.requiresPlayer, current.typeId, after),
                        "version" to version.toLong()
                    )
                )
                // Observación: se actualiza (o se vacía) si ya existía; se crea si no existía y ahora hay texto
                if (noteChanged) {
                    if (noteSnapshot.exists()) {
                        transaction.update(
                            noteRef,
                            mapOf("note" to note, "updatedBy" to by.uid, "updatedAt" to FieldValue.serverTimestamp())
                        )
                    } else {
                        transaction.set(noteRef, noteData(note, by))
                    }
                }
                transaction.set(
                    historyRef(match.id, original.id).document(version.toString()),
                    historyData(match, current, version, ChangeAction.CORRECTION, by, after, "", noteChanged)
                )
            }.await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(Exception(changeError(e)))
        }
    }

    // "Anular": status "ANULADO" con motivo obligatorio. Nada más cambia y no se puede deshacer.
    suspend fun voidEvent(match: Match, original: MatchEvent, reason: String, by: UserProfile): Result<Unit> {
        if (!ConnectionChecker.isOnline()) return Result.failure(Exception(CHANGE_NEEDS_CONNECTION_MESSAGE))
        return try {
            val eventRef = eventsRef(match.id).document(original.id)
            firestore.runTransaction { transaction ->
                val current = checkUnchanged(transaction.get(eventRef), original)
                val version = current.version + 1
                transaction.update(eventRef, mapOf("status" to EventStatus.VOIDED, "version" to version.toLong()))
                transaction.set(
                    historyRef(match.id, original.id).document(version.toString()),
                    historyData(
                        match, current, version, ChangeAction.VOID, by, current.fields(),
                        reason.trim().take(VOID_REASON_MAX), noteChanged = false
                    )
                )
            }.await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(Exception(changeError(e)))
        }
    }

    // El evento sigue igual que cuando se abrió el formulario (misma versión y vigente); si no, no se aplica
    private fun checkUnchanged(snapshot: DocumentSnapshot, original: MatchEvent): MatchEvent {
        if (!snapshot.exists()) throw IllegalStateException("No encontramos este evento.")
        val current = snapshot.toEvent()
        if (current.version != original.version || !current.isValid) throw IllegalStateException(CORRECTION_CONFLICT_MESSAGE)
        if (!current.canBeChanged) throw IllegalStateException("'Inicio' y 'Fin' no se pueden corregir ni anular.")
        return current
    }

    private fun changeError(e: Exception): String {
        val own = e as? IllegalStateException ?: e.cause as? IllegalStateException
        if (own != null) return own.message ?: CORRECTION_CONFLICT_MESSAGE
        val code = (e as? FirebaseFirestoreException ?: e.cause as? FirebaseFirestoreException)?.code
        return if (code == FirebaseFirestoreException.Code.PERMISSION_DENIED) CHANGE_DENIED_MESSAGE
        else FirebaseAuthManager.friendlyMessage(e)
    }

    const val CHANGE_DENIED_MESSAGE =
        "No pudimos guardar el cambio: puede que ya no seas el DT del equipo ni operador de este partido, " +
            "o que alguien más haya cambiado este evento. Revisa y vuelve a intentarlo."

    // Los 7 campos corregibles (los mismos que compara la regla en before / after)
    private fun fieldsData(fields: EventFields): Map<String, Any?> = mapOf(
        "minute" to fields.minute.toLong(),
        "side" to fields.side,
        "playerId" to fields.playerId,
        "playerName" to fields.playerName,
        "rivalNumber" to fields.rivalNumber?.toLong(),
        "playerOutId" to fields.playerOutId,
        "playerOutName" to fields.playerOutName
    )

    // Entrada del historial. changedByName = nombre del perfil real (la regla lo compara). Sin texto de observación.
    private fun historyData(
        match: Match,
        current: MatchEvent,
        version: Int,
        action: String,
        by: UserProfile,
        after: EventFields,
        reason: String,
        noteChanged: Boolean
    ): Map<String, Any?> = mapOf(
        "version" to version.toLong(),
        "action" to action,
        "changedBy" to by.uid,
        "changedByName" to by.name,
        "changedAt" to FieldValue.serverTimestamp(),
        "academyId" to match.academyId,
        "teamId" to match.teamId,
        "matchId" to match.id,
        "eventId" to current.id,
        "typeId" to current.typeId,
        "typeName" to current.typeName,
        "reason" to reason,
        "noteChanged" to noteChanged,
        "before" to fieldsData(current.fields()),
        "after" to fieldsData(after)
    )

    // ---------------------------------------------------------------- Cronómetro (necesita conexión)

    // 'Inicio': el partido pasa a "En curso" y el cronómetro arranca, en el MISMO lote que el evento
    fun startMatch(match: Match, startType: EventType, by: UserProfile, eventId: String, onRejected: (String) -> Unit): Result<Unit> {
        if (!ConnectionChecker.isOnline()) return Result.failure(Exception(CLOCK_NEEDS_CONNECTION_MESSAGE))
        return write(onRejected) { batch ->
            batch.set(
                eventsRef(match.id).document(eventId),
                eventData(EventDraft(type = startType, minute = 1, proposedMinute = 1), by, false)
            )
            batch.update(
                matchRef(match.id),
                mapOf(
                    "status" to MatchStatus.LIVE,
                    "clockRunning" to true,
                    "clockRunningSince" to FieldValue.serverTimestamp(),
                    "clockElapsedMs" to 0L,
                    "startedAt" to FieldValue.serverTimestamp(),
                    "startEventId" to eventId,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
        }
    }

    // 'Fin': el partido pasa a "Finalizado" y el cronómetro se detiene, en el MISMO lote que el evento
    fun finishMatch(match: Match, endType: EventType, by: UserProfile, eventId: String, onRejected: (String) -> Unit): Result<Unit> {
        if (!ConnectionChecker.isOnline()) return Result.failure(Exception(CLOCK_NEEDS_CONNECTION_MESSAGE))
        return write(onRejected) { batch ->
            val now = System.currentTimeMillis()
            val minute = match.currentMinute(now)
            batch.set(
                eventsRef(match.id).document(eventId),
                eventData(EventDraft(type = endType, minute = minute, proposedMinute = minute), by, false)
            )
            batch.update(
                matchRef(match.id),
                mapOf(
                    "status" to MatchStatus.FINISHED,
                    "clockRunning" to false,
                    "clockRunningSince" to null,
                    "clockElapsedMs" to minOf(match.clockMs(now), MAX_CLOCK_MS),
                    "finishedAt" to FieldValue.serverTimestamp(),
                    "endEventId" to eventId,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
        }
    }

    // Pausar: se guarda lo acumulado y el cronómetro queda detenido
    fun pauseClock(match: Match, onRejected: (String) -> Unit): Result<Unit> {
        if (!ConnectionChecker.isOnline()) return Result.failure(Exception(CLOCK_NEEDS_CONNECTION_MESSAGE))
        return write(onRejected) { batch ->
            batch.update(
                matchRef(match.id),
                mapOf(
                    "clockRunning" to false,
                    "clockRunningSince" to null,
                    "clockElapsedMs" to minOf(match.clockMs(System.currentTimeMillis()), MAX_CLOCK_MS),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
        }
    }

    // Reanudar: sigue contando desde lo acumulado (no cambia), con la hora del servidor
    fun resumeClock(match: Match, onRejected: (String) -> Unit): Result<Unit> {
        if (!ConnectionChecker.isOnline()) return Result.failure(Exception(CLOCK_NEEDS_CONNECTION_MESSAGE))
        return write(onRejected) { batch ->
            batch.update(
                matchRef(match.id),
                mapOf(
                    "clockRunning" to true,
                    "clockRunningSince" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
        }
    }

    // Arma el lote y lo envía SIN esperar al servidor: queda en la caché al instante y se sincroniza solo.
    // Si las reglas lo rechazan (al instante o al reconectar), Firestore lo quita de la caché y se avisa.
    private fun write(onRejected: (String) -> Unit, build: (WriteBatch) -> Unit): Result<Unit> =
        try {
            val batch = firestore.batch()
            build(batch)
            batch.commit().addOnFailureListener { e -> onRejected(rejectedMessage(e)) }
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(Exception(FirebaseAuthManager.friendlyMessage(e)))
        }

    private fun rejectedMessage(e: Exception): String =
        if ((e as? FirebaseFirestoreException)?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) REJECTED_MESSAGE
        else FirebaseAuthManager.friendlyMessage(e)

    // Campos del evento (los mismos que valida firestore.rules)
    private fun eventData(draft: EventDraft, by: UserProfile, hasNote: Boolean): Map<String, Any?> {
        val type = draft.type
        // Equipo, jugador (nombre corto), dorsal y jugador que sale según el tipo (data/model: EventDraft.fields)
        val fields = draft.fields()
        return mapOf(
            "typeId" to type.id,
            "typeName" to type.name,
            "typeIcon" to type.icon,
            "typeColor" to type.color,
            "affectsScore" to type.affectsScore
        ) + fieldsData(fields) + mapOf(
            "hasNote" to hasNote,
            // Pendiente de identificar: el tipo pide jugador y no se eligió (en un cambio, falta quien entra o quien sale)
            "pendingIdentification" to pendingIdentificationOf(type.requiresPlayer, type.id, fields),
            // "Registrado tarde": solo si el usuario BAJÓ el minuto que propuso el cronómetro
            "late" to (!draft.postInsert && draft.minute < draft.proposedMinute),
            "postInsert" to draft.postInsert,
            "status" to EventStatus.VALID,
            "version" to 1L,
            "createdBy" to by.uid,
            // Igual al nombre del perfil (la regla lo compara con users/{uid}.name): no se recorta
            "createdByName" to by.name,
            "createdAt" to FieldValue.serverTimestamp(),
            "clientCreatedAt" to Date()
        )
    }

    private fun noteData(note: String, by: UserProfile): Map<String, Any> = mapOf(
        "note" to note,
        "createdBy" to by.uid,
        "createdAt" to FieldValue.serverTimestamp()
    )

    // ---------------------------------------------------------------- Conversión

    private fun DocumentSnapshot.toEvent() = MatchEvent(
        id = id,
        typeId = getString("typeId") ?: "",
        typeName = getString("typeName") ?: "",
        typeIcon = getString("typeIcon") ?: "",
        typeColor = getString("typeColor") ?: "",
        affectsScore = getBoolean("affectsScore") ?: false,
        minute = getLong("minute")?.toInt() ?: 1,
        side = getString("side") ?: EventSide.NONE,
        playerId = getString("playerId") ?: "",
        playerName = getString("playerName") ?: "",
        rivalNumber = getLong("rivalNumber")?.toInt(),
        playerOutId = getString("playerOutId") ?: "",
        playerOutName = getString("playerOutName") ?: "",
        hasNote = getBoolean("hasNote") ?: false,
        pendingIdentification = getBoolean("pendingIdentification") ?: false,
        late = getBoolean("late") ?: false,
        postInsert = getBoolean("postInsert") ?: false,
        status = getString("status") ?: EventStatus.VALID,
        version = getLong("version")?.toInt() ?: 1,
        createdBy = getString("createdBy") ?: "",
        createdByName = getString("createdByName") ?: "",
        // ESTIMATE: mientras no llega al servidor se usa la hora estimada del teléfono
        createdAt = getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate(),
        clientCreatedAt = getTimestamp("clientCreatedAt")?.toDate(),
        hasPendingWrites = metadata.hasPendingWrites()
    )

    private fun DocumentSnapshot.toChange() = EventChange(
        id = id,
        version = getLong("version")?.toInt() ?: 0,
        action = getString("action") ?: ChangeAction.CORRECTION,
        changedBy = getString("changedBy") ?: "",
        changedByName = getString("changedByName") ?: "",
        changedAt = getTimestamp("changedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate(),
        academyId = getString("academyId") ?: "",
        teamId = getString("teamId") ?: "",
        matchId = getString("matchId") ?: "",
        eventId = getString("eventId") ?: "",
        typeId = getString("typeId") ?: "",
        typeName = getString("typeName") ?: "",
        reason = getString("reason") ?: "",
        noteChanged = getBoolean("noteChanged") ?: false,
        before = (get("before") as? Map<*, *>).toFields(),
        after = (get("after") as? Map<*, *>).toFields()
    )

    private fun Map<*, *>?.toFields() = EventFields(
        minute = (this?.get("minute") as? Number)?.toInt() ?: 1,
        side = this?.get("side") as? String ?: EventSide.NONE,
        playerId = this?.get("playerId") as? String ?: "",
        playerName = this?.get("playerName") as? String ?: "",
        rivalNumber = (this?.get("rivalNumber") as? Number)?.toInt(),
        playerOutId = this?.get("playerOutId") as? String ?: "",
        playerOutName = this?.get("playerOutName") as? String ?: ""
    )
}
