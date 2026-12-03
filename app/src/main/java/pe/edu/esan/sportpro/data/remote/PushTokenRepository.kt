package pe.edu.esan.sportpro.data.remote

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ApplicationInfo
import android.util.Log
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.messaging.FirebaseMessaging

// US-012 (criterio 4) · Token de Firebase Cloud Messaging de este teléfono: users/{uid}/fcmTokens/{token}.
// Los push se envían DESDE LA CONSOLA de Firebase (el envío automático necesita un servidor con Cloud Functions,
// que no está en el plan Spark). Solo la propia persona guarda, lee y borra su token (firestore.rules).
// - Se guarda al iniciar sesión (y cuando Firebase entrega un token nuevo: SportProMessagingService.onNewToken).
// - Al cerrar sesión se borra el documento y el token del teléfono: ese teléfono deja de recibir los push de esa cuenta.
// - En la versión de depuración (debug) el token se escribe en Logcat para probar un envío desde la consola.
// Se escribe sin esperar al servidor (como la ficha del directorio, AcademyRepository.publishMyMemberEntry).
object PushTokenRepository {

    const val CHANNEL_ID = "sportpro_avisos"
    private const val CHANNEL_NAME = "Avisos de SportPro"
    private const val TAG = "SportProPush"

    private val firestore = FirebaseFirestore.getInstance()
    private var currentToken: String? = null

    private fun tokenRef(uid: String, token: String) =
        firestore.collection("users").document(uid).collection("fcmTokens").document(token)

    // Canal de notificaciones de Android (obligatorio para mostrar push). Crearlo varias veces no cambia nada.
    fun createChannel(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val channel = NotificationChannel(CHANNEL_ID, CHANNEL_NAME, NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "Anuncios, convocatorias y cambios de partidos y entrenamientos."
        }
        manager.createNotificationChannel(channel)
    }

    // Al iniciar sesión: pide el token a Firebase y lo guarda en el perfil del usuario
    fun register(uid: String) {
        if (uid.isEmpty()) return
        val context = FirebaseApp.getInstance().applicationContext
        createChannel(context)
        FirebaseMessaging.getInstance().token
            .addOnSuccessListener { token -> save(uid, token) }
            .addOnFailureListener { Log.w(TAG, "No se pudo obtener el token de FCM", it) }
    }

    // Guarda (o actualiza) el token. También lo llama el servicio cuando Firebase cambia el token.
    fun save(uid: String, token: String) {
        if (uid.isEmpty() || token.isEmpty()) return
        currentToken = token
        if (isDebuggable()) Log.d(TAG, "Token de FCM de este teléfono (solo para pruebas): $token")
        tokenRef(uid, token).set(
            mapOf("token" to token, "platform" to "android", "updatedAt" to FieldValue.serverTimestamp())
        ).addOnFailureListener { Log.w(TAG, "No se pudo guardar el token de FCM", it) }
    }

    // Al cerrar sesión (ANTES de salir de Firebase Auth): borra el documento y el token del teléfono.
    // Si el borrado del documento no llega (sin conexión), igual el token queda inválido con deleteToken().
    fun unregister() {
        val uid = FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
        val token = currentToken
        currentToken = null
        if (uid.isNotEmpty() && token != null) {
            tokenRef(uid, token).delete().addOnFailureListener { Log.w(TAG, "No se pudo borrar el token de FCM", it) }
        }
        FirebaseMessaging.getInstance().deleteToken()
            .addOnFailureListener { Log.w(TAG, "No se pudo invalidar el token de FCM", it) }
    }

    // El token se muestra en Logcat solo en la versión de depuración
    private fun isDebuggable(): Boolean =
        (FirebaseApp.getInstance().applicationContext.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
}
