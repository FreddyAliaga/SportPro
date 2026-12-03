package pe.edu.esan.sportpro.data.remote

import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.MetadataChanges
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.Source
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import pe.edu.esan.sportpro.data.model.Attendance
import pe.edu.esan.sportpro.data.model.EXERCISE_CATEGORIES
import pe.edu.esan.sportpro.data.model.Exercise
import pe.edu.esan.sportpro.data.model.ExerciseForm
import pe.edu.esan.sportpro.data.model.Player
import pe.edu.esan.sportpro.data.model.Training
import pe.edu.esan.sportpro.data.model.TrainingExercise
import pe.edu.esan.sportpro.data.model.TrainingForm
import pe.edu.esan.sportpro.data.model.TrainingStatus
import pe.edu.esan.sportpro.data.model.UserProfile
import pe.edu.esan.sportpro.data.model.trainingStartsAt
import java.util.Date

// US-005 · Biblioteca de ejercicios, sesiones de entrenamiento y asistencia.
// - Ejercicios y sesiones: transacciones con await() y Result (sin internet fallan de inmediato), como MatchRepository.
// - Asistencia: EXCEPCIÓN acordada (igual que los eventos de la US-008): se escribe con set() SIN esperar al servidor,
//   para que funcione sin conexión. Queda en la caché del teléfono ("Pendiente de sincronizar", hasPendingWrites) y
//   se envía sola al recuperar la conexión. Si la regla la rechaza (por ejemplo, fuera de la ventana de RN-007),
//   se avisa con addOnFailureListener.
object TrainingRepository {

    private val firestore = FirebaseFirestore.getInstance()

    private val trainingsRef = firestore.collection("trainings")
    private fun trainingRef(trainingId: String) = trainingsRef.document(trainingId)
    private fun attendanceRef(trainingId: String) = trainingRef(trainingId).collection(ATTENDANCE)
    private fun exercisesRef(academyId: String) =
        firestore.collection("academies").document(academyId).collection("exercises")
    private fun teamRef(academyId: String, teamId: String) =
        firestore.collection("academies").document(academyId).collection("teams").document(teamId)

    private const val ATTENDANCE = "attendance"

    const val TRAINING_CLOSED_MESSAGE = "Esta sesión ya empezó o fue cancelada: ya no se puede cambiar."
    const val ATTENDANCE_REJECTED_MESSAGE =
        "No se pudo guardar una asistencia: la sesión fue cancelada o ya pasó el plazo para marcarla."

    // ---------------------------------------------------------------- Lecturas (listeners)

    // Biblioteca de la academia (DT y ADM). La app la ordena por categoría y nombre.
    fun exercisesFlow(academyId: String): Flow<Result<List<Exercise>>> =
        queryFlow(exercisesRef(academyId)) { it.toExercise() }

    // Sesiones de un equipo (todos los miembros). Dos filtros de igualdad: sin índice compuesto.
    fun teamTrainingsFlow(academyId: String, teamId: String): Flow<Result<List<Training>>> =
        queryFlow(trainingsRef.whereEqualTo("academyId", academyId).whereEqualTo("teamId", teamId)) { it.toTraining() }

    // Todas las sesiones de la academia (ADM, solo lectura)
    fun academyTrainingsFlow(academyId: String): Flow<Result<List<Training>>> =
        queryFlow(trainingsRef.whereEqualTo("academyId", academyId)) { it.toTraining() }

    fun trainingFlow(trainingId: String): Flow<Result<Training>> =
        documentFlow(trainingRef(trainingId), "No encontramos esta sesión.") { it.toTraining() }

    // Asistencia completa de UNA sesión (solo el DT del equipo y el ADM). Con MetadataChanges.INCLUDE también avisa
    // cuando un registro pendiente llega al servidor (así desaparece "Pendiente de sincronizar").
    fun sessionAttendanceFlow(trainingId: String): Flow<Result<List<Attendance>>> =
        pendingAwareFlow(attendanceRef(trainingId))

    // La asistencia de UN jugador en una sesión, leída por ID (apoderado o jugador mayor). null = no se marcó.
    fun playerSessionAttendanceFlow(trainingId: String, playerId: String): Flow<Result<Attendance?>> =
        optionalDocumentFlow(attendanceRef(trainingId).document(playerId)) { it.toAttendance() }

    // Historial de asistencia de un equipo (DT del equipo y ADM): estadísticas y perfil del jugador.
    // Índice de GRUPO DE COLECCIONES attendance: academyId ↑, teamId ↑, trainingStartsAt ↓ (ver README).
    fun teamAttendanceFlow(academyId: String, teamId: String): Flow<Result<List<Attendance>>> =
        pendingAwareFlow(
            firestore.collectionGroup(ATTENDANCE)
                .whereEqualTo("academyId", academyId)
                .whereEqualTo("teamId", teamId)
                .orderBy("trainingStartsAt", Query.Direction.DESCENDING)
        )

    // Historial de UN jugador (apoderado o jugador mayor). La regla revisa con el jugador real (isFamily).
    // Índice de GRUPO DE COLECCIONES attendance: playerId ↑, trainingStartsAt ↓ (ver README).
    fun playerAttendanceFlow(playerId: String): Flow<Result<List<Attendance>>> =
        queryFlow(
            firestore.collectionGroup(ATTENDANCE)
                .whereEqualTo("playerId", playerId)
                .orderBy("trainingStartsAt", Query.Direction.DESCENDING)
        ) { it.toAttendance() }

    private fun pendingAwareFlow(query: Query): Flow<Result<List<Attendance>>> = callbackFlow {
        val registration = query.addSnapshotListener(MetadataChanges.INCLUDE) { snapshot, error ->
            when {
                error != null -> {
                    android.util.Log.w("SportPro", "Error en una consulta de asistencia: ${error.message}")
                    trySend(Result.failure(Exception(FirebaseAuthManager.friendlyMessage(error))))
                }
                snapshot != null -> trySend(Result.success(snapshot.documents.map { it.toAttendance() }))
            }
        }
        awaitClose { registration.remove() }
    }

    // ---------------------------------------------------------------- Biblioteca (DT y ADM)

    // "Nuevo ejercicio" o "Editar ejercicio" (el DT solo los que creó; la regla lo vuelve a revisar).
    // Usar con el formulario ya validado.
    suspend fun saveExercise(academyId: String, form: ExerciseForm, by: UserProfile): Result<Unit> {
        if (!ConnectionChecker.isOnline()) return ConnectionChecker.noConnection()
        return try {
            val data = mapOf(
                "name" to form.name.trim(),
                "objective" to form.objective.trim(),
                "description" to form.description.trim(),
                "durationMin" to (form.durationMin.toIntOrNull() ?: 0),
                "category" to form.category,
                "materials" to form.materials.trim(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            val ref = if (form.id.isEmpty()) exercisesRef(academyId).document() else exercisesRef(academyId).document(form.id)
            firestore.runTransaction { transaction ->
                if (form.id.isEmpty()) {
                    transaction.set(
                        ref,
                        data + mapOf(
                            "active" to true,
                            "createdBy" to by.uid,
                            "createdByName" to by.name,
                            "createdAt" to FieldValue.serverTimestamp()
                        )
                    )
                } else {
                    if (!transaction.get(ref).exists()) throw IllegalStateException("No encontramos este ejercicio.")
                    transaction.update(ref, data)
                }
            }.await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(Exception(friendly(e)))
        }
    }

    // "Desactivar" / "Reactivar": un ejercicio nunca se borra (las sesiones guardan su copia)
    suspend fun setExerciseActive(academyId: String, exerciseId: String, active: Boolean): Result<Unit> {
        if (!ConnectionChecker.isOnline()) return ConnectionChecker.noConnection()
        return try {
            val ref = exercisesRef(academyId).document(exerciseId)
            firestore.runTransaction { transaction ->
                transaction.get(ref)
                transaction.update(ref, mapOf("active" to active, "updatedAt" to FieldValue.serverTimestamp()))
            }.await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(Exception(friendly(e)))
        }
    }

    // ---------------------------------------------------------------- Sesiones (DT del equipo)

    // "Nueva sesión": empieza "Programada". El nombre del equipo se lee del equipo real (la regla lo compara).
    // La duración total NO se guarda. Devuelve la sesión guardada (para enviar los avisos). Formulario ya validado.
    suspend fun createTraining(dt: UserProfile, form: TrainingForm): Result<Training> {
        if (!ConnectionChecker.isOnline()) return ConnectionChecker.noConnection()
        return try {
            val startsAt = trainingStartsAt(form) ?: throw IllegalStateException("Revisa la fecha y la hora.")
            val ref = trainingsRef.document()
            var teamName = ""
            firestore.runTransaction { transaction ->
                val team = transaction.get(teamRef(dt.academyId, dt.teamId))
                if (team.getBoolean("active") != true) {
                    throw IllegalStateException("Tu equipo está desactivado. Pide ayuda a la administración.")
                }
                teamName = team.getString("name") ?: ""
                transaction.set(
                    ref,
                    hashMapOf(
                        "academyId" to dt.academyId,
                        "teamId" to dt.teamId,
                        "teamName" to teamName,
                        "startsAt" to Timestamp(startsAt),
                        "place" to form.place.trim(),
                        "objective" to form.objective.trim(),
                        "exercises" to exercisesData(form.exercises),
                        "status" to TrainingStatus.SCHEDULED,
                        "createdBy" to dt.uid,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }.await()
            Result.success(
                Training(
                    id = ref.id, academyId = dt.academyId, teamId = dt.teamId, teamName = teamName, startsAt = startsAt,
                    place = form.place.trim(), objective = form.objective.trim(), exercises = form.exercises,
                    createdBy = dt.uid
                )
            )
        } catch (e: Exception) {
            Result.failure(Exception(friendly(e)))
        }
    }

    // "Editar sesión" (solo antes del inicio). Devuelve la hora del cambio en el servidor (milisegundos): forma parte
    // del ID del aviso "Cambió el entrenamiento", así cada cambio de horario o lugar avisa una vez.
    suspend fun updateTraining(trainingId: String, form: TrainingForm): Result<Long> {
        if (!ConnectionChecker.isOnline()) return ConnectionChecker.noConnection()
        return try {
            val startsAt = trainingStartsAt(form) ?: throw IllegalStateException("Revisa la fecha y la hora.")
            firestore.runTransaction { transaction ->
                checkOpen(transaction.get(trainingRef(trainingId)))
                transaction.update(
                    trainingRef(trainingId),
                    mapOf(
                        "startsAt" to Timestamp(startsAt),
                        "place" to form.place.trim(),
                        "objective" to form.objective.trim(),
                        "exercises" to exercisesData(form.exercises),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }.await()
            Result.success(serverTime(trainingRef(trainingId), "updatedAt"))
        } catch (e: Exception) {
            Result.failure(Exception(friendly(e)))
        }
    }

    // "Cancelar sesión": status "CANCELADA" (antes del inicio). No se borra y no se puede deshacer.
    suspend fun cancelTraining(trainingId: String): Result<Unit> {
        if (!ConnectionChecker.isOnline()) return ConnectionChecker.noConnection()
        return try {
            firestore.runTransaction { transaction ->
                checkOpen(transaction.get(trainingRef(trainingId)))
                transaction.update(
                    trainingRef(trainingId),
                    mapOf(
                        "status" to TrainingStatus.CANCELLED,
                        "cancelledAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }.await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(Exception(friendly(e)))
        }
    }

    private fun checkOpen(snapshot: DocumentSnapshot) {
        if (!snapshot.exists() || !snapshot.toTraining().isOpen()) throw IllegalStateException(TRAINING_CLOSED_MESSAGE)
    }

    private fun exercisesData(exercises: List<TrainingExercise>): List<Map<String, Any>> =
        exercises.map { mapOf("exerciseId" to it.exerciseId, "name" to it.name, "durationMin" to it.durationMin) }

    // ---------------------------------------------------------------- Asistencia (DT del equipo, sin conexión)

    // Marca a UN jugador con un solo toque. Se guarda SIN esperar al servidor (set sin await): funciona sin conexión
    // y se sincroniza solo. clientMarkedAt = hora del teléfono (la regla revisa que esté en la ventana de RN-007);
    // markedAt = hora del servidor al llegar. La app solo lo llama dentro de la ventana y con la sesión no cancelada.
    fun markAttendance(
        training: Training,
        player: Player,
        status: String,
        by: UserProfile,
        onRejected: (String) -> Unit
    ): Result<Unit> =
        try {
            val startsAt = training.startsAt ?: throw IllegalStateException("La sesión no tiene fecha.")
            attendanceRef(training.id).document(player.id).set(
                mapOf(
                    "playerId" to player.id,
                    "playerName" to player.shortName,
                    "academyId" to training.academyId,
                    "teamId" to training.teamId,
                    "trainingStartsAt" to Timestamp(startsAt),
                    "status" to status,
                    "clientMarkedAt" to Timestamp(Date()),
                    "markedBy" to by.uid,
                    "markedAt" to FieldValue.serverTimestamp()
                )
            ).addOnFailureListener { e -> onRejected(rejectedMessage(e)) }
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(Exception(friendly(e)))
        }

    private fun rejectedMessage(e: Exception): String =
        if ((e as? FirebaseFirestoreException)?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) ATTENDANCE_REJECTED_MESSAGE
        else FirebaseAuthManager.friendlyMessage(e)

    // ---------------------------------------------------------------- Utilidades

    private suspend fun serverTime(ref: DocumentReference, field: String): Long =
        try {
            ref.get(Source.SERVER).await().getTimestamp(field)?.toDate()?.time ?: System.currentTimeMillis()
        } catch (_: Exception) {
            System.currentTimeMillis()
        }

    // Los errores propios (IllegalStateException) ya están en español
    private fun friendly(e: Exception): String =
        if (e is IllegalStateException) e.message ?: "Ocurrió un error. Inténtalo de nuevo."
        else (e.cause as? IllegalStateException)?.message ?: FirebaseAuthManager.friendlyMessage(e)

    // ---------------------------------------------------------------- Conversión de documentos

    // ESTIMATE: justo al guardar, la hora del servidor aún no llega; se usa la hora estimada del teléfono
    private fun DocumentSnapshot.time(field: String) =
        getTimestamp(field, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()

    private fun DocumentSnapshot.toExercise() = Exercise(
        id = id,
        name = getString("name") ?: "",
        objective = getString("objective") ?: "",
        description = getString("description") ?: "",
        durationMin = getLong("durationMin")?.toInt() ?: 0,
        category = getString("category") ?: EXERCISE_CATEGORIES.first(),
        materials = getString("materials") ?: "",
        active = getBoolean("active") ?: true,
        createdBy = getString("createdBy") ?: "",
        createdByName = getString("createdByName") ?: ""
    )

    @Suppress("UNCHECKED_CAST")
    private fun DocumentSnapshot.toTraining() = Training(
        id = id,
        academyId = getString("academyId") ?: "",
        teamId = getString("teamId") ?: "",
        teamName = getString("teamName") ?: "",
        startsAt = getTimestamp("startsAt")?.toDate(),
        place = getString("place") ?: "",
        objective = getString("objective") ?: "",
        exercises = (get("exercises") as? List<Map<String, Any?>>).orEmpty().map {
            TrainingExercise(
                exerciseId = it["exerciseId"] as? String ?: "",
                name = it["name"] as? String ?: "",
                durationMin = (it["durationMin"] as? Number)?.toInt() ?: 0
            )
        },
        status = getString("status") ?: TrainingStatus.SCHEDULED,
        createdBy = getString("createdBy") ?: ""
    )

    // La sesión es el documento padre: trainings/{trainingId}/attendance/{playerId}
    private fun DocumentSnapshot.toAttendance() = Attendance(
        trainingId = reference.parent.parent?.id.orEmpty(),
        playerId = getString("playerId") ?: id,
        playerName = getString("playerName") ?: "",
        academyId = getString("academyId") ?: "",
        teamId = getString("teamId") ?: "",
        trainingStartsAt = getTimestamp("trainingStartsAt")?.toDate(),
        status = getString("status") ?: "",
        markedAt = time("markedAt"),
        pending = metadata.hasPendingWrites()
    )
}
