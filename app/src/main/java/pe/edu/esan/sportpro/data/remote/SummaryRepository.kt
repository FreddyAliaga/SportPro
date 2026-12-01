package pe.edu.esan.sportpro.data.remote

import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.APINotConfiguredException
import com.google.firebase.ai.type.GenerativeBackend
import com.google.firebase.ai.type.InvalidAPIKeyException
import com.google.firebase.ai.type.PermissionMissingException
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServiceDisabledException
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.remoteconfig.remoteConfig
import com.google.firebase.remoteconfig.remoteConfigSettings
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import pe.edu.esan.sportpro.BuildVariantSettings
import pe.edu.esan.sportpro.data.model.GeneratedSummary
import pe.edu.esan.sportpro.data.model.Match
import pe.edu.esan.sportpro.data.model.MatchSummary
import pe.edu.esan.sportpro.data.model.SUMMARY_BAD_FORMAT_MESSAGE
import pe.edu.esan.sportpro.data.model.SUMMARY_DEFAULT_MODEL
import pe.edu.esan.sportpro.data.model.SUMMARY_FAILED_MESSAGE
import pe.edu.esan.sportpro.data.model.SUMMARY_MAX_GENERATIONS
import pe.edu.esan.sportpro.data.model.SUMMARY_PROMPT_VERSION
import pe.edu.esan.sportpro.data.model.SUMMARY_REVIEW_TEXT_MAX
import pe.edu.esan.sportpro.data.model.SUMMARY_TEXT_MAX
import pe.edu.esan.sportpro.data.model.SUMMARY_TIMEOUT_MS
import pe.edu.esan.sportpro.data.model.SummaryEvent
import pe.edu.esan.sportpro.data.model.SummaryFact
import pe.edu.esan.sportpro.data.model.SummaryInput
import pe.edu.esan.sportpro.data.model.SummaryPrep
import pe.edu.esan.sportpro.data.model.SummaryReview
import pe.edu.esan.sportpro.data.model.SummaryReviewForm
import pe.edu.esan.sportpro.data.model.SummaryStatus
import pe.edu.esan.sportpro.data.model.UserProfile
import pe.edu.esan.sportpro.data.model.effectiveMaxGenerations
import pe.edu.esan.sportpro.data.model.parseSummaryResponse
import pe.edu.esan.sportpro.data.model.summaryLimitMessage
import pe.edu.esan.sportpro.data.model.summaryPrompt
import pe.edu.esan.sportpro.data.model.toText

// US-015 · Resumen del partido con IA:
// - matches/{matchId}/summaries/{n}: texto editable / aprobado, nombres cortos, estado y aprobación
//   (el PUBLICADO lo leen los miembros de la academia)
// - matches/{matchId}/summaryDrafts/{n}: lo que generó Gemini (solo DT del equipo y ADM; nunca cambia)
// - matches/{matchId}/summaryReviews/{n}: evaluación del DT (solo DT del equipo y ADM)
//
// - La IA se llama con Firebase AI Logic y el proveedor Gemini Developer API (plan gratuito Spark). La app NO tiene
//   ninguna clave: la protege App Check (proveedor de depuración en los emuladores; ver AppCheckSetup.kt).
// - Modelo y máximo de generaciones desde Remote Config ("summary_model" y "summary_max_generations"), con valores
//   por defecto en la app. El máximo siempre queda entre 1 y 5 (las reglas tampoco dejan crear un sexto).
// - Plantilla de prompt VERSIONADA en la app (SUMMARY_PROMPT_VERSION); cada generación guarda el modelo y la versión.
// - Salida estructurada (JSON con responseSchema) y temperatura baja, para que copie los datos sin inventar.
// - Tiempo límite de 30 s; si falla o tarda, se muestra un mensaje y se puede reintentar.
// - Exige conexión (ConnectionChecker). Solo se cuenta como generación la que se GUARDA: una respuesta descartada por
//   formato o un error no gastan una de las 5 (límite aceptado: sí gastan cuota del nivel gratuito de Gemini).
// - Al modelo NUNCA van nombres, observaciones, playerId, createdBy, createdByName ni academyId (ver Summary.kt).
object SummaryRepository {

    private val firestore = FirebaseFirestore.getInstance()

    private fun summariesRef(matchId: String) = firestore.collection("matches").document(matchId).collection("summaries")
    // Lo que generó Gemini, APARTE: solo lo leen el DT del equipo y el ADM (nunca la familia ni el resto de la academia)
    private fun generatedRef(matchId: String) = firestore.collection("matches").document(matchId).collection("summaryDrafts")
    private fun reviewsRef(matchId: String) = firestore.collection("matches").document(matchId).collection("summaryReviews")

    // Claves de Remote Config
    private const val KEY_MODEL = "summary_model"
    private const val KEY_MAX_GENERATIONS = "summary_max_generations"
    private const val TEMPERATURE = 0.2f

    const val SIMULTANEOUS_MESSAGE =
        "Alguien más generó un resumen al mismo tiempo. Revisa la lista y vuelve a intentarlo."
    const val QUOTA_MESSAGE =
        "Por ahora se alcanzó el límite gratuito de la IA. Espera unos minutos e inténtalo de nuevo."
    const val APP_CHECK_MESSAGE =
        "No pudimos verificar esta app con Firebase (App Check). Si usas un emulador, revisa que su token de " +
            "depuración esté registrado en la consola."
    const val MODEL_NOT_FOUND_MESSAGE =
        "El modelo de IA configurado no existe o ya no está disponible. Revisa «summary_model» en Remote Config."
    const val AI_DISABLED_MESSAGE =
        "La IA no está habilitada en el proyecto de Firebase. Avísale a quien administra la app."
    const val APPROVE_DENIED_MESSAGE =
        "No pudimos publicar el resumen: puede que ya no seas el DT del equipo o que el resumen haya cambiado. " +
            "Revisa y vuelve a intentarlo."

    // ---------------------------------------------------------------- Remote Config

    data class Settings(val model: String = SUMMARY_DEFAULT_MODEL, val maxGenerations: Int = SUMMARY_MAX_GENERATIONS)

    // Lee el modelo y el máximo. Si no hay conexión o falla, usa lo último guardado o los valores por defecto.
    suspend fun settings(): Settings {
        val config = Firebase.remoteConfig
        return try {
            // 60 s en debug (para probar cambios de la consola) y 1 hora en release
            config.setConfigSettingsAsync(
                remoteConfigSettings { minimumFetchIntervalInSeconds = BuildVariantSettings.REMOTE_CONFIG_FETCH_INTERVAL_SECONDS }
            ).await()
            config.setDefaultsAsync(
                mapOf(KEY_MODEL to SUMMARY_DEFAULT_MODEL, KEY_MAX_GENERATIONS to SUMMARY_MAX_GENERATIONS.toLong())
            ).await()
            if (ConnectionChecker.isOnline()) config.fetchAndActivate().await()
            Settings(
                model = config.getString(KEY_MODEL).trim().ifEmpty { SUMMARY_DEFAULT_MODEL },
                maxGenerations = effectiveMaxGenerations(config.getLong(KEY_MAX_GENERATIONS))
            )
        } catch (e: Exception) {
            Log.w("SportPro", "Remote Config no respondió; se usan los valores por defecto: ${e.message}")
            Settings()
        }
    }

    // ---------------------------------------------------------------- Lecturas

    // DT del equipo y ADM: todos los resúmenes del partido (las reglas no dejan a nadie más)
    fun summariesFlow(matchId: String): Flow<Result<List<MatchSummary>>> =
        queryFlow(summariesRef(matchId)) { it.toSummary() }

    // Familia, jugadores y demás miembros: SOLO los publicados (la regla exige este filtro)
    fun publishedFlow(matchId: String): Flow<Result<List<MatchSummary>>> =
        queryFlow(summariesRef(matchId).whereEqualTo("status", SummaryStatus.PUBLISHED)) { it.toSummary() }

    // Versiones generadas por Gemini (solo DT del equipo y ADM)
    fun generatedFlow(matchId: String): Flow<Result<List<GeneratedSummary>>> =
        queryFlow(generatedRef(matchId)) { it.toGenerated() }

    // Evaluaciones (solo DT del equipo y ADM). La clave es el número del resumen.
    fun reviewsFlow(matchId: String): Flow<Result<List<Pair<String, SummaryReview>>>> =
        queryFlow(reviewsRef(matchId)) { doc ->
            doc.id to SummaryReview(
                usefulness = doc.getLong("usefulness")?.toInt() ?: 0,
                omissions = doc.getString("omissions").orEmpty(),
                errors = doc.getString("errors").orEmpty(),
                corrections = doc.getString("corrections").orEmpty(),
                reviewedBy = doc.getString("reviewedBy").orEmpty(),
                reviewedAt = doc.getTimestamp("reviewedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()
            )
        }

    // ---------------------------------------------------------------- Generar

    // "Generar resumen": llama a la IA, revisa el formato y guarda el borrador número `number`.
    // Devuelve el id del resumen guardado.
    suspend fun generate(match: Match, prep: SummaryPrep, number: Int, settings: Settings, by: UserProfile): Result<String> {
        if (number > settings.maxGenerations) return Result.failure(Exception(summaryLimitMessage(settings.maxGenerations)))
        if (!ConnectionChecker.isOnline()) return Result.failure(Exception(SUMMARY_FAILED_MESSAGE))

        // 1) Llamada a la IA (máximo 30 s)
        val raw = try {
            val model = Firebase.ai(backend = GenerativeBackend.googleAI()).generativeModel(
                modelName = settings.model,
                generationConfig = generationConfig {
                    temperature = TEMPERATURE
                    responseMimeType = "application/json"
                    responseSchema = RESPONSE_SCHEMA
                }
            )
            withTimeout(SUMMARY_TIMEOUT_MS) { model.generateContent(summaryPrompt(prep.input)) }.text.orEmpty()
        } catch (e: TimeoutCancellationException) {
            return Result.failure(Exception(SUMMARY_FAILED_MESSAGE))
        } catch (e: Exception) {
            Log.w("SportPro", "La IA no respondió: ${e.javaClass.simpleName}: ${e.message}")
            return Result.failure(Exception(aiError(e)))
        }

        // 2) Formato {"hechos":[...],"lectura":"..."}: si no lo cumple, se descarta (no se guarda ni se cuenta)
        val draft = parseSummaryResponse(raw) ?: return Result.failure(Exception(SUMMARY_BAD_FORMAT_MESSAGE))

        // 3) Se guardan DOS documentos en una transacción (si otro teléfono ya creó ese número, no se pisa):
        //    - summaries/{n}: texto editable (con identificadores), nombres cortos y estado BORRADOR
        //    - summaryDrafts/{n}: lo que generó Gemini (solo DT del equipo y ADM; nunca cambia)
        return try {
            val id = number.toString()
            val ref = summariesRef(match.id).document(id)
            firestore.runTransaction { transaction ->
                if (transaction.get(ref).exists()) throw IllegalStateException(SIMULTANEOUS_MESSAGE)
                transaction.set(
                    ref,
                    mapOf(
                        "number" to number.toLong(),
                        "status" to SummaryStatus.DRAFT,
                        "names" to prep.names,
                        "text" to draft.toText(),
                        "createdBy" to by.uid,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
                transaction.set(
                    generatedRef(match.id).document(id),
                    mapOf(
                        "number" to number.toLong(),
                        "input" to prep.input.toMap(),
                        "refs" to prep.refs,
                        "facts" to draft.facts.map { it.toMap() },
                        "reading" to draft.reading,
                        "model" to settings.model,
                        "promptVersion" to SUMMARY_PROMPT_VERSION.toLong(),
                        "createdBy" to by.uid,
                        "createdAt" to FieldValue.serverTimestamp()
                    )
                )
            }.await()
            Result.success(number.toString())
        } catch (e: Exception) {
            Result.failure(Exception(saveError(e)))
        }
    }

    // ---------------------------------------------------------------- Editar y aprobar

    // Guarda el texto editado del borrador (con identificadores "Jugador #7")
    suspend fun saveText(matchId: String, summaryId: String, text: String): Result<Unit> {
        if (!ConnectionChecker.isOnline()) return ConnectionChecker.noConnection()
        return try {
            summariesRef(matchId).document(summaryId).update(
                mapOf("text" to text.trim().take(SUMMARY_TEXT_MAX), "updatedAt" to FieldValue.serverTimestamp())
            ).await()
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(Exception(saveError(e)))
        }
    }

    // "Aprobar y publicar": en UN lote, el resumen pasa a PUBLICADO con el texto aprobado y la huella de los eventos,
    // se crea la evaluación (aparte, solo DT y ADM) y el publicado anterior (si hay) pasa a REEMPLAZADO.
    suspend fun approve(
        matchId: String,
        summary: MatchSummary,
        text: String,
        review: SummaryReviewForm,
        eventsFingerprint: String,
        previous: MatchSummary?,
        by: UserProfile
    ): Result<Unit> {
        if (!ConnectionChecker.isOnline()) return ConnectionChecker.noConnection()
        return try {
            val approved = text.trim().take(SUMMARY_TEXT_MAX)
            val batch = firestore.batch()
            batch.update(
                summariesRef(matchId).document(summary.id),
                mapOf(
                    "status" to SummaryStatus.PUBLISHED,
                    "text" to approved,
                    "approvedText" to approved,
                    "approvedBy" to by.uid,
                    "approvedAt" to FieldValue.serverTimestamp(),
                    "eventsFingerprint" to eventsFingerprint,
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            )
            batch.set(
                reviewsRef(matchId).document(summary.id),
                mapOf(
                    "usefulness" to (review.usefulness ?: 0).toLong(),
                    "omissions" to review.omissions.trim().take(SUMMARY_REVIEW_TEXT_MAX),
                    "errors" to review.errors.trim().take(SUMMARY_REVIEW_TEXT_MAX),
                    "corrections" to review.corrections.trim().take(SUMMARY_REVIEW_TEXT_MAX),
                    "reviewedBy" to by.uid,
                    "reviewedAt" to FieldValue.serverTimestamp()
                )
            )
            if (previous != null && previous.id != summary.id) {
                batch.update(
                    summariesRef(matchId).document(previous.id),
                    mapOf(
                        "status" to SummaryStatus.REPLACED,
                        "replacedBy" to summary.id,
                        "replacedAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                )
            }
            batch.commit().await()
            Result.success(Unit)
        } catch (e: Exception) {
            val denied = (e as? FirebaseFirestoreException)?.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
            Result.failure(Exception(if (denied) APPROVE_DENIED_MESSAGE else FirebaseAuthManager.friendlyMessage(e)))
        }
    }

    // ---------------------------------------------------------------- Errores

    // Mensajes en español para los errores de Firebase AI Logic (cuota 429, App Check, servicio apagado…)
    private fun aiError(e: Exception): String {
        val text = "${e.message} ${e.cause?.message}".lowercase()
        return when {
            e is QuotaExceededException || "429" in text || "resource_exhausted" in text || "quota" in text -> QUOTA_MESSAGE
            "app check" in text || "appcheck" in text || "app attestation" in text -> APP_CHECK_MESSAGE
            e is PermissionMissingException || e is InvalidAPIKeyException -> APP_CHECK_MESSAGE
            e is APINotConfiguredException || e is ServiceDisabledException -> AI_DISABLED_MESSAGE
            // 404: el nombre del modelo (Remote Config o el de la app) no existe o ya se retiró
            "404" in text || "not_found" in text || "not found" in text -> MODEL_NOT_FOUND_MESSAGE
            else -> SUMMARY_FAILED_MESSAGE
        }
    }

    private fun saveError(e: Exception): String {
        val own = e as? IllegalStateException ?: e.cause as? IllegalStateException
        if (own != null) return own.message ?: SIMULTANEOUS_MESSAGE
        val code = (e as? FirebaseFirestoreException ?: e.cause as? FirebaseFirestoreException)?.code
        // Si dos teléfonos crean el mismo número, el segundo llega como un cambio que las reglas no permiten
        return if (code == FirebaseFirestoreException.Code.PERMISSION_DENIED) SIMULTANEOUS_MESSAGE
        else FirebaseAuthManager.friendlyMessage(e)
    }

    // ---------------------------------------------------------------- Esquema de respuesta

    private val RESPONSE_SCHEMA: Schema = Schema.obj(
        mapOf(
            "hechos" to Schema.array(
                Schema.obj(
                    mapOf(
                        "eventId" to Schema.string(),
                        "minuto" to Schema.integer(),
                        "tipo" to Schema.string(),
                        "equipo" to Schema.string(),
                        "dorsal" to Schema.integer(nullable = true),
                        "texto" to Schema.string()
                    )
                )
            ),
            "lectura" to Schema.string()
        )
    )

    // ---------------------------------------------------------------- Conversión

    private fun SummaryInput.toMap(): Map<String, Any?> = mapOf(
        "teamName" to teamName,
        "rivalName" to rivalName,
        "scoreOurs" to scoreOurs.toLong(),
        "scoreRival" to scoreRival.toLong(),
        "events" to events.map {
            mapOf(
                "ref" to it.ref,
                "minute" to it.minute.toLong(),
                "type" to it.type,
                "team" to it.team,
                "dorsal" to it.dorsal?.toLong(),
                "dorsalOut" to it.dorsalOut?.toLong(),
                "affectsScore" to it.affectsScore
            )
        }
    )

    private fun SummaryFact.toMap(): Map<String, Any?> = mapOf(
        "eventId" to ref,
        "minuto" to minute.toLong(),
        "tipo" to type,
        "equipo" to team,
        "dorsal" to dorsal?.toLong(),
        "texto" to text
    )

    private fun DocumentSnapshot.toSummary() = MatchSummary(
        id = id,
        number = getLong("number")?.toInt() ?: id.toIntOrNull() ?: 0,
        status = getString("status") ?: SummaryStatus.DRAFT,
        names = (get("names") as? Map<*, *>).toStringMap(),
        text = getString("text").orEmpty(),
        createdBy = getString("createdBy").orEmpty(),
        createdAt = getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate(),
        updatedAt = getTimestamp("updatedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate(),
        approvedText = getString("approvedText").orEmpty(),
        approvedBy = getString("approvedBy").orEmpty(),
        approvedAt = getTimestamp("approvedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate(),
        eventsFingerprint = getString("eventsFingerprint").orEmpty(),
        replacedAt = getTimestamp("replacedAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()
    )

    private fun DocumentSnapshot.toGenerated(): GeneratedSummary {
        val input = get("input") as? Map<*, *>
        return GeneratedSummary(
            id = id,
            number = getLong("number")?.toInt() ?: id.toIntOrNull() ?: 0,
            input = SummaryInput(
                teamName = input?.get("teamName") as? String ?: "",
                rivalName = input?.get("rivalName") as? String ?: "",
                scoreOurs = (input?.get("scoreOurs") as? Number)?.toInt() ?: 0,
                scoreRival = (input?.get("scoreRival") as? Number)?.toInt() ?: 0,
                events = (input?.get("events") as? List<*>).orEmpty().mapNotNull { item ->
                    val e = item as? Map<*, *> ?: return@mapNotNull null
                    SummaryEvent(
                        ref = e["ref"] as? String ?: "",
                        minute = (e["minute"] as? Number)?.toInt() ?: 0,
                        type = e["type"] as? String ?: "",
                        team = e["team"] as? String ?: "",
                        dorsal = (e["dorsal"] as? Number)?.toInt(),
                        dorsalOut = (e["dorsalOut"] as? Number)?.toInt(),
                        affectsScore = e["affectsScore"] as? Boolean ?: false
                    )
                }
            ),
            refs = (get("refs") as? Map<*, *>).toStringMap(),
            facts =(get("facts") as? List<*>).orEmpty().mapNotNull { item ->
                val f = item as? Map<*, *> ?: return@mapNotNull null
                SummaryFact(
                    ref = f["eventId"] as? String ?: "",
                    minute = (f["minuto"] as? Number)?.toInt() ?: 0,
                    type = f["tipo"] as? String ?: "",
                    team = f["equipo"] as? String ?: "",
                    dorsal = (f["dorsal"] as? Number)?.toInt(),
                    text = f["texto"] as? String ?: ""
                )
            },
            reading = getString("reading").orEmpty(),
            model = getString("model").orEmpty(),
            promptVersion = getLong("promptVersion")?.toInt() ?: 0,
            createdBy = getString("createdBy").orEmpty(),
            createdAt = getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate()
        )
    }

    private fun Map<*, *>?.toStringMap(): Map<String, String> =
        this.orEmpty().mapNotNull { (k, v) -> (k as? String)?.let { key -> (v as? String)?.let { key to it } } }.toMap()
}
