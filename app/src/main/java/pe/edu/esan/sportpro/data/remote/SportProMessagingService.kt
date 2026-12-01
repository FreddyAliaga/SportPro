package pe.edu.esan.sportpro.data.remote

import android.Manifest
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import pe.edu.esan.sportpro.MainActivity
import pe.edu.esan.sportpro.R

// US-012 (criterio 4) · Recibe los push enviados desde la consola de Firebase.
// - Con la app CERRADA o en segundo plano, Android muestra el push solo (canal por defecto del manifiesto).
// - Con la app ABIERTA, Firebase llama a onMessageReceived y aquí se muestra la notificación.
// No se exporta (exported=false): solo Firebase lo usa.
class SportProMessagingService : FirebaseMessagingService() {

    // Firebase entregó un token nuevo: si hay sesión, se guarda en el perfil
    override fun onNewToken(token: String) {
        FirebaseAuth.getInstance().currentUser?.uid?.let { PushTokenRepository.save(it, token) }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val notification = message.notification ?: return
        // Android 13+: sin el permiso POST_NOTIFICATIONS no se muestra (la bandeja de la app sigue funcionando)
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        PushTokenRepository.createChannel(this)
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val built = NotificationCompat.Builder(this, PushTokenRepository.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_sportpro)
            .setContentTitle(notification.title ?: "SportPro")
            .setContentText(notification.body.orEmpty())
            .setStyle(NotificationCompat.BigTextStyle().bigText(notification.body.orEmpty()))
            .setContentIntent(openApp)
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(this).notify(System.currentTimeMillis().toInt(), built)
    }
}
