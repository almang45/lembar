package org.coepoe.app.lembar.ui.common

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.RequestPermission
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.coepoe.app.lembar.R

private const val MIN_REFRESH_MS = 500L

/** A null [onBack] leaves out the back button. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LembarTopBar(
    title: String,
    onBack: (() -> Unit)?,
    backFocus: FocusRequester = FocusRequester.Default,
    actions: @Composable RowScope.() -> Unit = {},
) {
    TopAppBar(
        title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        navigationIcon = {
            if (onBack != null) {
                IconButton(onClick = onBack, modifier = Modifier.focusRequester(backFocus)) {
                    Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.back))
                }
            }
        },
        actions = actions,
    )
}

@Composable
fun ScanButton(
    scanning: Boolean,
    onScan: () -> Unit,
) {
    // Denied, a scan only runs without its progress notification.
    val notificationPermission = rememberLauncherForActivityResult(RequestPermission()) {}
    TextButton(
        onClick = {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
            onScan()
        },
        enabled = !scanning,
    ) {
        Text(stringResource(if (scanning) R.string.scan_running else R.string.scan_now))
    }
}

/** Pulling down starts a scan. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScanRefreshBox(
    scanning: Boolean,
    onScan: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    // The indicator only hides when isRefreshing turns false, and a scan may end before it ever showed as true.
    var pulled by remember { mutableStateOf(false) }
    LaunchedEffect(pulled) {
        if (pulled) {
            delay(MIN_REFRESH_MS)
            pulled = false
        }
    }
    PullToRefreshBox(
        isRefreshing = scanning || pulled,
        onRefresh = {
            pulled = true
            onScan()
        },
        modifier = modifier.fillMaxSize(),
        content = content,
    )
}

/** Shows the string resource [message] once. */
@Composable
fun ShowMessage(
    message: Int?,
    snackbar: SnackbarHostState,
    onShown: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val text = message?.let { stringResource(it) } ?: return
    LaunchedEffect(message) {
        // Marked first: leaving the screen cancels the snackbar, and the message would show again on return.
        onShown()
        scope.launch { snackbar.showSnackbar(text) }
    }
}
