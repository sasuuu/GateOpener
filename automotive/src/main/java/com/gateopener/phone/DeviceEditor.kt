package com.gateopener.phone

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gateopener.R
import com.gateopener.model.Device
import com.gateopener.model.DeviceAction
import com.gateopener.model.DeviceIcon
import com.gateopener.model.HomeEntity
import java.util.UUID

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DeviceEditor(model: GateViewModel, original: Device?) {
    var selected by rememberSaveable { mutableStateOf(original?.entityId) }
    var name by rememberSaveable { mutableStateOf(original?.name.orEmpty()) }
    var action by rememberSaveable { mutableStateOf(original?.action) }
    var icon by rememberSaveable { mutableStateOf(original?.icon ?: DeviceIcon.GATE) }
    var visible by rememberSaveable { mutableStateOf(original?.showInAndroidAuto ?: true) }
    var picking by rememberSaveable { mutableStateOf(original == null) }
    var removing by remember { mutableStateOf(false) }
    val entity = model.catalog[selected]
    val actions = entity?.actions ?: listOfNotNull(original?.takeIf { it.entityId == selected }?.action)
    BackHandler(enabled = picking && selected != null) { picking = false }
    if (picking) {
        EntityPicker(model) { item ->
            if (item.entityId != selected) {
                selected = item.entityId
                name = item.name.take(40)
                icon = item.suggestedIcon
                action = item.actions.first()
            }
            picking = false
        }
        return
    }

    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(stringResource(R.string.device_entity), fontWeight = FontWeight.Bold)
        Surface(
            onClick = { picking = true }, shape = MaterialTheme.shapes.large,
            modifier = Modifier.fillMaxWidth(), enabled = !model.working
        ) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(selected.orEmpty(), Modifier.weight(1f))
                Text(stringResource(R.string.change_entity), color = MaterialTheme.colorScheme.primary)
            }
        }
        if (entity == null && !model.loading) {
            ErrorText(model.catalogError?.resolve(LocalContext.current) ?: stringResource(R.string.entity_missing))
        }
        OutlinedTextField(
            name, { name = it.take(40) }, Modifier.fillMaxWidth().testTag("deviceName"),
            label = { Text(stringResource(R.string.tile_name)) }, singleLine = true
        )
        Text(stringResource(R.string.device_action), fontWeight = FontWeight.Bold)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            actions.forEach { option ->
                FilterChip(action == option, { action = option }, { Text(stringResource(option.labelRes)) })
            }
        }
        if (action == DeviceAction.COVER_TOGGLE) {
            Text(stringResource(R.string.cover_toggle_warning), style = MaterialTheme.typography.bodyMedium)
        }
        if (entity != null && action !in actions) ErrorText(stringResource(R.string.choose_supported_action))
        Text(stringResource(R.string.device_icon, stringResource(icon.labelRes)), fontWeight = FontWeight.Bold)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            DeviceIcon.values().forEach { option ->
                FilledIconToggleButton(icon == option, { icon = option }) {
                    Icon(painterResource(option.drawable), stringResource(option.labelRes))
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().toggleable(visible, role = Role.Switch) { visible = it },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(stringResource(R.string.show_in_android_auto), Modifier.weight(1f))
            Switch(visible, null)
        }
        model.formError?.let { ErrorText(it.resolve(LocalContext.current)) }
        Button(
            {
                model.save(
                    Device(
                        original?.id ?: UUID.randomUUID().toString(),
                        name.trim(), requireNotNull(selected), requireNotNull(action), icon, visible
                    )
                )
            },
            Modifier.fillMaxWidth().heightIn(min = 52.dp),
            enabled = name.isNotBlank() && selected != null && action in actions && !model.working
        ) { Text(stringResource(R.string.save_device)) }
        if (original != null) {
            TextButton({ removing = true }, Modifier.fillMaxWidth(), enabled = !model.working) {
                Text(stringResource(R.string.remove_device), color = MaterialTheme.colorScheme.error)
            }
        }
    }
    if (removing && original != null) ConfirmDialog(
        stringResource(R.string.remove_device_title, original.name),
        stringResource(R.string.remove_device_description),
        stringResource(R.string.remove), { removing = false }, { model.remove(original) }
    )
}

@Composable
private fun EntityPicker(model: GateViewModel, choose: (HomeEntity) -> Unit) {
    var search by rememberSaveable { mutableStateOf("") }
    val results = remember(search, model.catalog) {
        val query = search.trim()
        model.catalog.values.filter {
            it.name.contains(query, ignoreCase = true) || it.entityId.contains(query, ignoreCase = true)
        }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
        OutlinedTextField(
            search, { search = it }, Modifier.fillMaxWidth().padding(vertical = 10.dp),
            label = { Text(stringResource(R.string.search_entities)) }, singleLine = true,
            leadingIcon = { Icon(Icons.Default.Search, null) }
        )
        val error = model.catalogError
        when {
            model.loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
            error != null -> {
                ErrorText(error.resolve(LocalContext.current))
                TextButton(model::refresh) { Text(stringResource(R.string.retry)) }
            }
            results.isEmpty() -> Text(
                stringResource(if (search.isBlank()) R.string.no_supported_entities else R.string.no_search_results)
            )
            else -> LazyColumn(
                contentPadding = PaddingValues(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                items(results, key = { it.entityId }) { item ->
                    Surface(shape = MaterialTheme.shapes.large) {
                        Row(
                            Modifier.fillMaxWidth().clickable { choose(item) }.padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(painterResource(item.suggestedIcon.drawable), null, tint = MaterialTheme.colorScheme.primary)
                            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                Text(item.name, fontWeight = FontWeight.SemiBold)
                                Text(item.entityId, style = MaterialTheme.typography.bodySmall,
                                    overflow = TextOverflow.Ellipsis, maxLines = 2)
                            }
                            if (item.state == "unavailable") {
                                Text(stringResource(R.string.entity_offline), color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
        }
    }
}
