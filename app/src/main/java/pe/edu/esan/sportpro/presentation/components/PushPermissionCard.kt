package pe.edu.esan.sportpro.presentation.components

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import pe.edu.esan.sportpro.ui.theme.TextoPrincipal
import pe.edu.esan.sportpro.ui.theme.TextoSecundario
import pe.edu.esan.sportpro.ui.theme.Turquesa

// US-012 (criterio 4) · Antes de pedir el permiso de notificaciones de Android 13+ (POST_NOTIFICATIONS) se explica
// para qué sirve. Si la persona dice "Ahora no" (o no lo da), no se vuelve a preguntar en este teléfono: lo puede
// activar después en los ajustes de Android. La bandeja dentro de la app funciona igual sin este permiso.
// Solo guarda en el teléfono si ya se preguntó (una preferencia local, no un dato de la persona).
@Composable
fun PushPermissionCard() {
    val context = LocalContext.current
    var hidden by remember { mutableStateOf(granted(context) || alreadyAsked(context)) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        markAsked(context)
        hidden = true
    }
    if (hidden) return

    SportProCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Outlined.NotificationsActive, contentDescription = null, tint = Turquesa)
            Spacer(Modifier.width(10.dp))
            Text("¿Te avisamos al instante?", fontWeight = FontWeight.Black, fontSize = 17.sp, color = TextoPrincipal)
        }
        Text(
            "Activa los avisos para enterarte de anuncios, convocatorias y cambios de entrenamientos aunque no tengas la app abierta. Nunca incluyen datos sensibles.",
            color = TextoSecundario,
            fontSize = 14.sp
        )
        PrimaryButton("Activar avisos", onClick = { launcher.launch(Manifest.permission.POST_NOTIFICATIONS) })
        TextLink("Ahora no", color = TextoSecundario) {
            markAsked(context)
            hidden = true
        }
    }
}

private const val PREFS = "sportpro_push"
private const val ASKED = "permission_asked"

private fun granted(context: Context): Boolean =
    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

private fun alreadyAsked(context: Context): Boolean =
    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(ASKED, false)

private fun markAsked(context: Context) {
    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(ASKED, true).apply()
}
