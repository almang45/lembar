package org.coepoe.app.lembar.ui.common

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import org.coepoe.app.lembar.R
import org.coepoe.app.lembar.ui.HomeRoute
import org.coepoe.app.lembar.ui.LibraryRoute
import org.coepoe.app.lembar.ui.SettingsRoute

/** The screens of the bottom bar. */
enum class TopScreen(
    val route: Any,
    @param:StringRes val label: Int,
    @param:DrawableRes val icon: Int,
) {
    HOME(HomeRoute, R.string.home_title, R.drawable.ic_home),
    LIBRARY(LibraryRoute, R.string.library_title, R.drawable.ic_library),
    SETTINGS(SettingsRoute, R.string.settings_title, R.drawable.ic_settings),
}

@Composable
fun LembarNavigationBar(
    current: TopScreen,
    onOpen: (TopScreen) -> Unit,
) {
    NavigationBar {
        TopScreen.entries.forEach { screen ->
            NavigationBarItem(
                selected = screen == current,
                onClick = { onOpen(screen) },
                // No description: the label is read.
                icon = { Icon(painterResource(screen.icon), contentDescription = null) },
                label = { Text(stringResource(screen.label)) },
            )
        }
    }
}
