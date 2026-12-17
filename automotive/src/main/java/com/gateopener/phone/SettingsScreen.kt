package com.gateopener.phone

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.gateopener.R
import com.gateopener.data.normalizeBaseUrl

@Composable
fun SettingsScreen(model: GateViewModel, savedUrl: String) {
    var url by rememberSaveable { mutableStateOf(savedUrl) }
    // Never put this value in saved instance state or load the saved secret back into a text field.
    val tokenState = remember { TextFieldState() }
    val token = tokenState.text.toString()
    LaunchedEffect(token) { model.resetFeedback() }
    var replace by remember { mutableStateOf(false) }
    var disconnect by remember { mutableStateOf(false) }
    val configured = savedUrl.isNotEmpty()
    val newServer = configured && runCatching { normalizeBaseUrl(url) }.getOrNull() != savedUrl
    val enabled = !model.working
    val valid = url.isNotBlank() && (token.isNotBlank() || (configured && !newServer))
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            stringResource(R.string.settings_home_assistant),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )
        Text(
            stringResource(R.string.settings_server_hint),
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        OutlinedTextField(
            url, { url = it; model.resetFeedback() },
            Modifier.fillMaxWidth().testTag("server"),
            enabled = enabled,
            label = { Text(stringResource(R.string.settings_server)) },
            placeholder = { Text(stringResource(R.string.settings_server_example)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next)
        )
        OutlinedSecureTextField(
            state = tokenState,
            modifier = Modifier.fillMaxWidth().testTag("token"),
            enabled = enabled,
            label = { Text(stringResource(if (configured) R.string.settings_new_token else R.string.settings_token)) },
            textObfuscationMode = TextObfuscationMode.Hidden,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done)
        )
        val hint = when {
            newServer -> R.string.settings_new_server_hint
            configured -> R.string.settings_saved_token_hint
            else -> R.string.settings_token_hint
        }
        Text(
            stringResource(hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (model.verified) Text(stringResource(R.string.settings_success), color = MaterialTheme.colorScheme.primary)
        model.formError?.let { ErrorText(it.resolve(LocalContext.current)) }
        if (!enabled) LinearProgressIndicator(Modifier.fillMaxWidth())
        OutlinedButton(
            { model.configure(url, token, save = false) },
            Modifier.fillMaxWidth().heightIn(min = 50.dp),
            enabled = enabled && valid
        ) { Text(stringResource(R.string.settings_test)) }
        Button(
            { if (newServer) replace = true else model.configure(url, token, save = true) },
            Modifier.fillMaxWidth().heightIn(min = 50.dp),
            enabled = enabled && valid
        ) { Text(stringResource(R.string.settings_save)) }
        if (configured) {
            TextButton({ disconnect = true }, Modifier.fillMaxWidth(), enabled = enabled) {
                Text(stringResource(R.string.settings_remove), color = MaterialTheme.colorScheme.error)
            }
        }
    }
    if (replace) ConfirmDialog(
        stringResource(R.string.settings_change_title),
        stringResource(R.string.settings_change_description),
        stringResource(R.string.settings_change),
        { replace = false }, { model.configure(url, token, save = true, replace = true) }
    )
    if (disconnect) ConfirmDialog(
        stringResource(R.string.settings_remove_title),
        stringResource(R.string.settings_remove_description),
        stringResource(R.string.remove),
        { disconnect = false }, model::disconnect
    )
}
