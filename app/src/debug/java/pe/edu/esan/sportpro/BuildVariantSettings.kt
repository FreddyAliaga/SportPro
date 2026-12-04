package pe.edu.esan.sportpro

// US-015 · Ajustes de la versión de DEPURACIÓN.
// Remote Config se vuelve a leer como mucho cada 60 s, para probar cambios de la consola sin esperar una hora.
// La versión final (release) usa 1 hora: ver src/release/.../BuildVariantSettings.kt.
object BuildVariantSettings {
    const val REMOTE_CONFIG_FETCH_INTERVAL_SECONDS = 60L
}
