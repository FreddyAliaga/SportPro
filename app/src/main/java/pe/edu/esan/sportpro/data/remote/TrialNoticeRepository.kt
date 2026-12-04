package pe.edu.esan.sportpro.data.remote

import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.tasks.await
import pe.edu.esan.sportpro.data.model.Academy
import pe.edu.esan.sportpro.data.model.ContentStatus
import pe.edu.esan.sportpro.data.model.TRIAL_QUERY_MARGIN_MS
import pe.edu.esan.sportpro.data.model.TrialForm
import pe.edu.esan.sportpro.data.model.TrialNotice
import pe.edu.esan.sportpro.data.model.UserProfile
import pe.edu.esan.sportpro.data.model.trialStartsAt
import pe.edu.esan.sportpro.data.model.trialValidUntil
import java.util.Date

// US-014 · Avisos de pruebas (RN-018). Los publican el ADM o el DT de una academia VERIFICADA; los ven los usuarios
// verificados de todas las academias mientras estén vigentes. La app no guarda datos de los interesados: se
// comunican por el correo institucional de la academia.
object TrialNoticeRepository {

    private val firestore = FirebaseFirestore.getInstance()
    private val noticesRef = firestore.collection("trialNotices")

    // Solo los VIGENTES: status == VISIBLE y validUntil > ahora (+ 5 min de margen por el reloj del teléfono).
    // Trae todos (sin paginar) y los filtros se aplican en el teléfono (filterTrials).
    // Índice compuesto: status ↑ + validUntil ↑ (ver README).
    fun activeNoticesFlow(now: Long = System.currentTimeMillis()): Flow<Result<List<TrialNotice>>> =
        queryFlow(
            noticesRef.whereEqualTo("status", ContentStatus.VISIBLE)
                .whereGreaterThan("validUntil", Timestamp(Date(now + TRIAL_QUERY_MARGIN_MS)))
                .orderBy("validUntil", Query.Direction.ASCENDING)
        ) { it.toNotice() }

    // Publicar (usar solo con el formulario ya validado). academy = la academia del perfil (con verified true).
    suspend fun publish(form: TrialForm, academy: Academy, profile: UserProfile): Result<Unit> {
        if (!ConnectionChecker.isOnline()) return ConnectionChecker.noConnection()
        val trialAt = trialStartsAt(form) ?: return Result.failure(Exception("Revisa la fecha y la hora de la prueba."))
        val validUntil = trialValidUntil(form) ?: return Result.failure(Exception("Revisa la fecha de vigencia."))
        return try {
            val ref = noticesRef.document()
            firestore.runTransaction { transaction ->
                transaction.set(ref, hashMapOf(
                    "academyId" to profile.academyId,
                    "academyName" to academy.name,
                    "title" to form.title.trim(),
                    "category" to form.category,
                    "positions" to form.positions.toList(),
                    "trialAt" to Timestamp(trialAt),
                    "place" to form.place.trim(),
                    "city" to form.city.trim(),
                    "district" to form.district.trim(),
                    "requirements" to form.requirements.trim(),
                    "contactEmail" to academy.institutionalEmail,
                    "validUntil" to Timestamp(validUntil),
                    "status" to ContentStatus.VISIBLE,
                    "reportCount" to 0,
                    "createdBy" to profile.uid,
                    "createdByName" to profile.name,
                    "createdByRole" to profile.role,
                    "createdAt" to FieldValue.serverTimestamp()
                ))
            }.await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(Exception(FirebaseAuthManager.friendlyMessage(e)))
        }
    }

    // Retirar un aviso propio (queda ELIMINADO; no se borra)
    suspend fun retire(noticeId: String): Result<Unit> {
        if (!ConnectionChecker.isOnline()) return ConnectionChecker.noConnection()
        return try {
            val ref = noticesRef.document(noticeId)
            firestore.runTransaction { transaction ->
                transaction.get(ref)
                transaction.update(ref, "status", ContentStatus.DELETED)
            }.await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(Exception(FirebaseAuthManager.friendlyMessage(e)))
        }
    }

    private fun DocumentSnapshot.toNotice() = TrialNotice(
        id = id,
        academyId = getString("academyId") ?: "",
        academyName = getString("academyName") ?: "",
        title = getString("title") ?: "",
        category = getString("category") ?: "",
        positions = (get("positions") as? List<*>)?.filterIsInstance<String>().orEmpty(),
        trialAt = getTimestamp("trialAt")?.toDate(),
        place = getString("place") ?: "",
        city = getString("city") ?: "",
        district = getString("district") ?: "",
        requirements = getString("requirements") ?: "",
        contactEmail = getString("contactEmail") ?: "",
        validUntil = getTimestamp("validUntil")?.toDate(),
        status = getString("status") ?: ContentStatus.VISIBLE,
        reportCount = (getLong("reportCount") ?: 0L).toInt(),
        createdBy = getString("createdBy") ?: "",
        createdByName = getString("createdByName") ?: "",
        createdByRole = getString("createdByRole") ?: "",
        createdAt = getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()
    )
}
