package org.coepoe.app.lembar

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.serialization.Serializable
import org.coepoe.app.lembar.source.scan.ScanScheduler
import org.coepoe.app.lembar.ui.sources.SourcesScreen
import org.coepoe.app.lembar.ui.theme.LembarTheme
import javax.inject.Inject

@Serializable
private data object Home

@Serializable
private data object Sources

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    @Inject
    lateinit var scans: ScanScheduler

    override fun onStart() {
        super.onStart()
        scans.scanIfStale()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            LembarTheme {
                val navController = rememberNavController()
                NavHost(navController = navController, startDestination = Home) {
                    composable<Home> {
                        HomeScreen(onOpenSources = { navController.navigate(Sources) { launchSingleTop = true } })
                    }
                    composable<Sources> {
                        SourcesScreen(
                            onBack = { navController.popBackStack<Sources>(inclusive = true) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeScreen(onOpenSources: () -> Unit) {
    Surface(modifier = Modifier.fillMaxSize()) {
        Box(contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.headlineMedium,
                )
                TextButton(onClick = onOpenSources) { Text(stringResource(R.string.sources_title)) }
            }
        }
    }
}
