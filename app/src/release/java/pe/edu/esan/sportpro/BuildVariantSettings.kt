package pe.edu.esan.sportpro

// US-015 · Ajustes de la versión final (release).
// Remote Config se vuelve a leer como mucho cada hora (lo recomendado; en debug son 60 s).
object BuildVariantSettings {
    const val REMOTE_CONFIG_FETCH_INTERVAL_SECONDS = 3600L
}
