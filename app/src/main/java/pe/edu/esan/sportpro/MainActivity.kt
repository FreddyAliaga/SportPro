package pe.edu.esan.sportpro

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import pe.edu.esan.sportpro.data.remote.ConnectionChecker
import pe.edu.esan.sportpro.presentation.navigation.AppNavGraph
import pe.edu.esan.sportpro.ui.theme.SportProTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // US-015 · App Check antes de usar Firebase AI Logic (depuración en debug, Play Integrity en release)
        AppCheckSetup.install()
        ConnectionChecker.init(this)   // aviso inmediato cuando no hay internet
        enableEdgeToEdge()
        setContent {
            SportProTheme {
                AppNavGraph()
            }
        }
    }
}
