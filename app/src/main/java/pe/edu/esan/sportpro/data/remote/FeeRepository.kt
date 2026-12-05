package pe.edu.esan.sportpro.data.remote

import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Source
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.tasks.await
import pe.edu.esan.sportpro.data.model.FEE_BATCH_SIZE
import pe.edu.esan.sportpro.data.model.Fee
import pe.edu.esan.sportpro.data.model.FeeStatus
import pe.edu.esan.sportpro.data.model.Player
import pe.edu.esan.sportpro.data.model.UserProfile
import pe.edu.esan.sportpro.data.model.feeIdOf
import pe.edu.esan.sportpro.data.model.periodOf
import pe.edu.esan.sportpro.data.model.playersToGenerate
import pe.edu.esan.sportpro.data.model.toStartOfDayDate
import java.time.LocalDate
import java.time.YearMonth

// US-004 · Registro SIMULADO de mensualidades: fees/{playerId}_{AAAA-MM}. No hay pasarela de pago (RN-023).
// Generar y marcar como pagada exigen conexión (ConnectionChecker) y esperan al servidor (await + Result).
// Lecturas: el ADM SIEMPRE filtra por academyId; la familia consulta una vez por jugador con where playerId == X
// (nunca whereIn: la regla revisa al jugador real). Sin orderBy: se ordena en el teléfono, así no hace falta índice.
object FeeRepository {

    private val firestore = FirebaseFirestore.getInstance()
    private val feesRef = firestore.collection("fees")

    const val ALREADY_PAID_MESSAGE = "Esta mensualidad ya figura como pagada."

    // ---------------------------------------------------------------- Lecturas (listeners)

    // Mensualidades de la academia en un mes (ADM). Dos filtros de igualdad: sin índice compuesto.
    // La pantalla muestra las del equipo elegido.
    fun academyMonthFeesFlow(academyId: String, period: String): Flow<Result<List<Fee>>> =
        queryFlow(feesRef.whereEqualTo("academyId", academyId).whereEqualTo("period", period)) { it.toFee() }

    // Mensualidades de UN jugador (apoderado o jugador mayor)
    fun playerFeesFlow(playerId: String): Flow<Result<List<Fee>>> =
        queryFlow(feesRef.whereEqualTo("playerId", playerId)) { it.toFee() }

    // ---------------------------------------------------------------- Escrituras (ADM)

    // "Generar mensualidades" de un equipo y mes. Primero lee en el SERVIDOR las que ya existen en la academia para ese
    // mes (también las de jugadores trasladados) y crea solo las que faltan, en lotes de 15 (límite de lecturas de
    // las reglas). Generar dos veces no da error: la segunda vez no crea ninguna. Devuelve cuántas creó.
    suspend fun generate(
        adm: UserProfile,
        teamId: String,
        month: YearMonth,
        players: List<Player>,
        amount: Double,
        dueDay: LocalDate
    ): Result<Int> {
        if (!ConnectionChecker.isOnline()) return ConnectionChecker.noConnection()
        return try {
            val period = periodOf(month)
            val existing = feesRef.whereEqualTo("academyId", adm.academyId).whereEqualTo("period", period)
                .get(Source.SERVER).await().documents.map { it.id }.toSet()
            val toCreate = playersToGenerate(players, teamId, period, existing)
            val dueDate = Timestamp(dueDay.toStartOfDayDate())
            toCreate.chunked(FEE_BATCH_SIZE).forEach { chunk ->
                val batch = firestore.batch()
                chunk.forEach { player ->
                    batch.set(
                        feesRef.document(feeIdOf(player.id, period)),
                        mapOf(
                            "academyId" to adm.academyId,
                            "teamId" to teamId,
                            "playerId" to player.id,
                            "playerName" to player.shortName,
                            "period" to period,
                            "amount" to amount,
                            "dueDate" to dueDate,
                            "status" to FeeStatus.PENDING,
                            "createdBy" to adm.uid,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
                batch.commit().await()
            }
            Result.success(toCreate.size)
        } catch (e: Exception) {
            Result.failure(Exception(friendly(e)))
        }
    }

    // "Marcar como pagada" con la fecha (no futura) y el medio referencial. En transacción: si ya estaba pagada, avisa.
    suspend fun markPaid(feeId: String, paidDay: LocalDate, method: String, by: UserProfile): Result<Unit> {
        if (!ConnectionChecker.isOnline()) return ConnectionChecker.noConnection()
        return try {
            val ref = feesRef.document(feeId)
            firestore.runTransaction { transaction ->
                val snapshot = transaction.get(ref)
                if (!snapshot.exists()) throw IllegalStateException("No encontramos esta mensualidad.")
                if (snapshot.getString("status") != FeeStatus.PENDING) throw IllegalStateException(ALREADY_PAID_MESSAGE)
                transaction.update(
                    ref,
                    mapOf(
                        "status" to FeeStatus.PAID,
                        "paidAt" to Timestamp(paidDay.toStartOfDayDate()),
                        "paidMethod" to method,
                        "paidBy" to by.uid,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }.await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(Exception(friendly(e)))
        }
    }

    // Los errores propios (IllegalStateException) ya están en español
    private fun friendly(e: Exception): String =
        if (e is IllegalStateException) e.message ?: "Ocurrió un error. Inténtalo de nuevo."
        else (e.cause as? IllegalStateException)?.message ?: FirebaseAuthManager.friendlyMessage(e)

    private fun DocumentSnapshot.toFee() = Fee(
        id = id,
        academyId = getString("academyId") ?: "",
        teamId = getString("teamId") ?: "",
        playerId = getString("playerId") ?: "",
        playerName = getString("playerName") ?: "",
        period = getString("period") ?: "",
        amount = getDouble("amount") ?: 0.0,
        dueDate = getTimestamp("dueDate")?.toDate(),
        status = getString("status") ?: FeeStatus.PENDING,
        paidAt = getTimestamp("paidAt")?.toDate(),
        paidMethod = getString("paidMethod") ?: ""
    )
}
