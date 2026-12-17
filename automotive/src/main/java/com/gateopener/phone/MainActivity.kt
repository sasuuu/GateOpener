package com.gateopener.phone

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.gateopener.GateOpenerApplication
import com.gateopener.R

class MainActivity : ComponentActivity() {
    private val model by viewModels<GateViewModel> {
        viewModelFactory { initializer { GateViewModel((application as GateOpenerApplication).repository) } }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { GateApp(model) }
    }
}

private val light = lightColorScheme(
    primary = Color(0xFF006453),
    primaryContainer = Color(0xFFC9F3E2),
    onPrimaryContainer = Color(0xFF004D3F),
    secondaryContainer = Color(0xFFDCEAE3),
    onSecondaryContainer = Color(0xFF163F35),
    onBackground = Color(0xFF102E28),
    background = Color(0xFFF4F7F5),
    surface = Color.White,
    onSurface = Color(0xFF102E28),
    surfaceVariant = Color(0xFFE6EEE9),
    onSurfaceVariant = Color(0xFF4A625B),
    outline = Color(0xFF71837E),
    outlineVariant = Color(0xFFD1DFD8)
)

private val dark = darkColorScheme(
    primary = Color(0xFF7CDDBF),
    onPrimary = Color(0xFF00382D),
    primaryContainer = Color(0xFF124C40),
    onPrimaryContainer = Color(0xFFB8FBE3),
    secondaryContainer = Color(0xFF2C493F),
    onSecondaryContainer = Color(0xFFCAF4E6),
    background = Color(0xFF0D1916),
    onBackground = Color(0xFFEEF8F4),
    surface = Color(0xFF192723),
    onSurface = Color(0xFFEEF8F4),
    surfaceVariant = Color(0xFF263B34),
    onSurfaceVariant = Color(0xFFB9C9C2),
    outline = Color(0xFF8DA39B),
    outlineVariant = Color(0xFF314A42)
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GateApp(model: GateViewModel) {
    val state by model.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val page = model.page
    LaunchedEffect(model, context) {
        model.messages.collect { snackbar.showSnackbar(it.resolve(context)) }
    }
    if (state.baseUrl.isNotEmpty()) {
        LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
            if (!model.loading) model.refresh()
        }
    }
    BackHandler(enabled = page != Page.Home) { model.navigate(Page.Home) }
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) dark else light) {
        Scaffold(
            modifier = Modifier.imePadding(),
            snackbarHost = { SnackbarHost(snackbar) },
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                    title = {
                        val title = when (page) {
                            Page.Home -> R.string.app_name
                            Page.Settings -> R.string.settings_connection
                            is Page.Editor -> if (page.original == null) R.string.add_device else R.string.edit_device
                        }
                        Text(stringResource(title), fontWeight = FontWeight.Bold)
                    },
                    navigationIcon = {
                        if (page != Page.Home) {
                            IconButton({ model.navigate(Page.Home) }, enabled = !model.working) {
                                Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.settings_back))
                            }
                        }
                    },
                    actions = {
                        if (state.baseUrl.isNotEmpty() && page != Page.Settings) {
                            IconButton(model::refresh, enabled = !model.loading) {
                                if (model.loading) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                                else Icon(Icons.Default.Refresh, stringResource(R.string.refresh))
                            }
                        }
                        if (page == Page.Home && state.loaded && state.error == null) {
                            IconButton({ model.navigate(Page.Settings) }) {
                                Icon(Icons.Default.Settings, stringResource(R.string.settings))
                            }
                        }
                    }
                )
            }
        ) { insets ->
            Box(Modifier.padding(insets).fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                Box(Modifier.widthIn(max = 640.dp).fillMaxHeight()) {
                    when {
                        !state.loaded -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                        state.error != null -> Column(Modifier.padding(24.dp)) {
                            Text(state.error?.resolve(context).orEmpty())
                            TextButton(model::retryLoad) { Text(stringResource(R.string.retry)) }
                        }
                        page == Page.Home -> DevicesScreen(model, state)
                        page == Page.Settings -> SettingsScreen(model, state.baseUrl)
                        page is Page.Editor -> DeviceEditor(model, page.original)
                    }
                }
            }
        }
    }
}

@Composable
fun ConfirmDialog(title: String, description: String, action: String, dismiss: () -> Unit, confirm: () -> Unit) {
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(title) },
        text = { Text(description) },
        dismissButton = { TextButton(dismiss) { Text(stringResource(R.string.cancel)) } },
        confirmButton = { Button({ dismiss(); confirm() }) { Text(action) } }
    )
}

@Composable
fun ErrorText(message: String) {
    Text(message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
}
