package org.coepoe.app.lembar

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.serialization.Serializable
import org.coepoe.app.lembar.spike.WebtoonMode
import org.coepoe.app.lembar.spike.WebtoonSpikeScreen
import org.coepoe.app.lembar.ui.theme.LembarTheme

@Serializable
private data object Home

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Spike C: `am start -n <pkg>/org.coepoe.app.lembar.MainActivity --es spike LIST`.
        val spike = intent.getStringExtra("spike")?.let(WebtoonMode::valueOf)
        if (spike != null) {
            setContent { WebtoonSpikeScreen(spike) }
            return
        }
        setContent {
            LembarTheme {
                val navController = rememberNavController()
                NavHost(navController = navController, startDestination = Home) {
                    composable<Home> { HomeScreen() }
                }
            }
        }
    }
}

@Composable
private fun HomeScreen() {
    Surface(modifier = Modifier.fillMaxSize()) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.headlineMedium,
            )
        }
    }
}
