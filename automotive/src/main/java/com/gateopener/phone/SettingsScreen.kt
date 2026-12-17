package com.gateopener.phone

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.gateopener.data.normalizeBaseUrl

@Composable
fun SettingsScreen(model: GateViewModel, savedUrl: String) {
    var url by rememberSaveable { mutableStateOf(savedUrl) }
    // Never put this value in saved instance state or load the saved secret back into a text field.
    var token by remember { mutableStateOf("") }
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
        Text("Home Assistant", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text(
            "Wpisz adres HTTPS, z którego korzystasz również poza domową siecią Wi-Fi. Pomiń końcówkę /api/.",
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        OutlinedTextField(
            url, { url = it; model.resetFeedback() },
            Modifier.fillMaxWidth().testTag("server"),
            enabled = enabled,
            label = { Text("Adres serwera") },
            placeholder = { Text("https://ha.example.com") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next)
        )
        OutlinedTextField(
            token, { token = it; model.resetFeedback() },
            Modifier.fillMaxWidth().testTag("token"),
            enabled = enabled,
            label = { Text(if (configured) "Nowy token" else "Token dostępu") },
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            singleLine = true
        )
        Text(
            when {
                newServer -> "Zmiana serwera wymaga nowego tokena i usunie dotychczasowe skróty."
                configured -> "Zostaw puste pole, aby użyć zapisanego tokena."
                else -> "W Home Assistant otwórz profil → Bezpieczeństwo i utwórz długoterminowy token dostępu dla GateOpener."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (model.verified) Text("Połączenie działa", color = MaterialTheme.colorScheme.primary)
        model.formError?.let { ErrorText(it) }
        if (!enabled) LinearProgressIndicator(Modifier.fillMaxWidth())
        OutlinedButton(
            { model.configure(url, token, save = false) },
            Modifier.fillMaxWidth().heightIn(min = 50.dp),
            enabled = enabled && valid
        ) { Text("Testuj połączenie") }
        Button(
            { if (newServer) replace = true else model.configure(url, token, save = true) },
            Modifier.fillMaxWidth().heightIn(min = 50.dp),
            enabled = enabled && valid
        ) { Text("Sprawdź i zapisz") }
        if (configured) {
            TextButton({ disconnect = true }, Modifier.fillMaxWidth(), enabled = enabled) {
                Text("Usuń połączenie", color = MaterialTheme.colorScheme.error)
            }
        }
    }
    if (replace) ConfirmDialog(
        "Zmienić serwer?", "Po poprawnym połączeniu aplikacja zastąpi token i usunie wszystkie skróty ze starego serwera.",
        "Zmień serwer", { replace = false }, { model.configure(url, token, save = true, replace = true) }
    )
    if (disconnect) ConfirmDialog(
        "Usunąć połączenie?", "Usuniesz z telefonu token i wszystkie skróty. Urządzenia w Home Assistant pozostaną bez zmian.",
        "Usuń", { disconnect = false }, model::disconnect
    )
}
