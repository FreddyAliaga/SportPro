package pe.edu.esan.sportpro

import com.google.firebase.Firebase
import com.google.firebase.appcheck.appCheck
import com.google.firebase.appcheck.playintegrity.PlayIntegrityAppCheckProviderFactory

// US-015 · App Check en la versión final (release): Play Integrity.
// La versión de depuración usa el proveedor de depuración: ver src/debug/.../AppCheckSetup.kt.
object AppCheckSetup {
    fun install() {
        Firebase.appCheck.installAppCheckProviderFactory(PlayIntegrityAppCheckProviderFactory.getInstance())
    }
}
