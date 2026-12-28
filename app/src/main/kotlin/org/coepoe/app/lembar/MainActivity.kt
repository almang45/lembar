package org.coepoe.app.lembar

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.runtime.Composable
import androidx.fragment.app.FragmentActivity
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import dagger.hilt.android.AndroidEntryPoint
import org.coepoe.app.lembar.source.scan.ScanScheduler
import org.coepoe.app.lembar.ui.BookRoute
import org.coepoe.app.lembar.ui.EditBookRoute
import org.coepoe.app.lembar.ui.HomeRoute
import org.coepoe.app.lembar.ui.LibraryRoute
import org.coepoe.app.lembar.ui.ReaderRoute
import org.coepoe.app.lembar.ui.SeriesRoute
import org.coepoe.app.lembar.ui.SettingsRoute
import org.coepoe.app.lembar.ui.SourcesRoute
import org.coepoe.app.lembar.ui.common.LembarNavigationBar
import org.coepoe.app.lembar.ui.common.TopScreen
import org.coepoe.app.lembar.ui.detail.BookScreen
import org.coepoe.app.lembar.ui.detail.EditBookScreen
import org.coepoe.app.lembar.ui.detail.SeriesScreen
import org.coepoe.app.lembar.ui.home.HomeScreen
import org.coepoe.app.lembar.ui.library.LibraryScreen
import org.coepoe.app.lembar.ui.reader.ReaderScreen
import org.coepoe.app.lembar.ui.reader.onCreateWithoutNavigators
import org.coepoe.app.lembar.ui.settings.SettingsScreen
import org.coepoe.app.lembar.ui.sources.SourcesScreen
import org.coepoe.app.lembar.ui.theme.LembarTheme
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : FragmentActivity() {
    @Inject
    lateinit var scans: ScanScheduler

    override fun onStart() {
        super.onStart()
        scans.scanIfStale()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        supportFragmentManager.onCreateWithoutNavigators { super.onCreate(savedInstanceState) }
        enableEdgeToEdge()
        setContent {
            LembarTheme {
                val navController = rememberNavController()
                LembarNavHost(navController)
            }
        }
    }
}

@Composable
private fun LembarNavHost(navController: NavHostController) {
    fun open(route: Any) = navController.navigate(route) { launchSingleTop = true }

    NavHost(
        navController = navController,
        startDestination = HomeRoute,
        enterTransition = { EnterTransition.None },
        exitTransition = { ExitTransition.None },
        popEnterTransition = { EnterTransition.None },
        popExitTransition = { ExitTransition.None },
        // The back gesture has its own defaults, which do not follow the ones above.
        predictivePopEnterTransition = { EnterTransition.None },
        predictivePopExitTransition = { ExitTransition.None },
    ) {
        composable<HomeRoute> {
            HomeScreen(
                onOpenBook = { open(BookRoute(it)) },
                onOpenSources = { open(SourcesRoute) },
                bottomBar = { LembarNavigationBar(TopScreen.HOME, navController::openTop) },
            )
        }
        composable<LibraryRoute> {
            LibraryScreen(
                onRead = { id, title, locatorJson -> open(ReaderRoute(id, title, locatorJson)) },
                onOpenDetails = { open(BookRoute(it)) },
                bottomBar = { LembarNavigationBar(TopScreen.LIBRARY, navController::openTop) },
            )
        }
        composable<SettingsRoute> {
            SettingsScreen(
                onOpenSources = { open(SourcesRoute) },
                bottomBar = { LembarNavigationBar(TopScreen.SETTINGS, navController::openTop) },
            )
        }
        composable<BookRoute> {
            BookScreen(
                onBack = { navController.popBackStack<BookRoute>(inclusive = true) },
                onEdit = { open(EditBookRoute(it)) },
                onRead = { id, title -> open(ReaderRoute(id, title)) },
                onOpenSeries = { id, name -> open(SeriesRoute(id, name)) },
            )
        }
        composable<ReaderRoute> {
            ReaderScreen(
                onBack = { navController.popBackStack<ReaderRoute>(inclusive = true) },
                // Back from the sources leads to the book, where reading starts anew.
                onOpenSources = {
                    navController.navigate(SourcesRoute) { popUpTo<ReaderRoute> { inclusive = true } }
                },
            )
        }
        composable<EditBookRoute> {
            EditBookScreen(onBack = { navController.popBackStack<EditBookRoute>(inclusive = true) })
        }
        composable<SeriesRoute> {
            SeriesScreen(
                onBack = { navController.popBackStack<SeriesRoute>(inclusive = true) },
                onOpenBook = { open(BookRoute(it)) },
            )
        }
        composable<SourcesRoute> {
            SourcesScreen(onBack = { navController.popBackStack<SourcesRoute>(inclusive = true) })
        }
    }
}

/** Each keeps its place, and back leads home. */
private fun NavHostController.openTop(screen: TopScreen) =
    navigate(screen.route) {
        popUpTo<HomeRoute> { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
