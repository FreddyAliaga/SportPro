package pe.edu.esan.sportpro

import com.google.firebase.Firebase
import com.google.firebase.appcheck.appCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory

// US-015 · App Check en la versión de DEPURACIÓN (emuladores).
// Al abrir la app, Logcat muestra "Enter this debug secret into the allow list…" con un token: se agrega en la
// consola de Firebase (App Check → Apps → Administrar tokens de depuración). El token NUNCA se sube al repositorio.
// La versión final (release) usa Play Integrity: ver src/release/.../AppCheckSetup.kt.
object AppCheckSetup {
    fun install() {
        Firebase.appCheck.installAppCheckProviderFactory(DebugAppCheckProviderFactory.getInstance())
    }
}
