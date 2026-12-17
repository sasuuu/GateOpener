package com.gateopener.phone

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.gateopener.R
import com.gateopener.data.GateState
import com.gateopener.model.Device
import com.gateopener.model.HomeEntity

@Composable
fun DevicesScreen(model: GateViewModel, state: GateState) {
    val configured = state.baseUrl.isNotEmpty()
    val devices = state.devices
    var pending by remember { mutableStateOf<Device?>(null) }
    Column(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (devices.isEmpty()) {
                item {
                    Welcome(configured) {
                        model.navigate(if (configured) Page.Editor(null) else Page.Settings)
                    }
                }
            } else {
                item {
                    Text(
                        stringResource(R.string.my_devices),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        stringResource(R.string.android_auto_count, devices.count { it.showInAndroidAuto }, devices.size),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 6.dp)
                    )
                }
            }
            model.catalogError?.let { message ->
                item {
                    ErrorText(message.resolve(LocalContext.current))
                    TextButton(model::refresh) { Text(stringResource(R.string.retry)) }
                }
            }
            itemsIndexed(devices, key = { _, device -> device.id }) { index, device ->
                DeviceCard(
                    device, model.catalog[device.entityId],
                    busy = device.entityId in state.busy,
                    canMoveUp = index > 0,
                    canMoveDown = index < devices.lastIndex,
                    move = { model.move(device, it) },
                    edit = { model.navigate(Page.Editor(device)) },
                    execute = { pending = device }
                )
            }
        }
        if (devices.isNotEmpty()) {
            Button(
                { model.navigate(Page.Editor(null)) },
                Modifier.padding(18.dp).fillMaxWidth().heightIn(min = 52.dp)
            ) {
                Icon(Icons.Default.Add, null)
                Spacer(Modifier.width(8.dp))
                Text(stringResource(R.string.add_device))
            }
        }
    }
    pending?.let { device ->
        val action = stringResource(device.action.labelRes)
        ConfirmDialog(
            device.name, stringResource(R.string.confirm_command, action),
            action, { pending = null }, { model.execute(device) }
        )
    }
}

@Composable
private fun Welcome(configured: Boolean, start: () -> Unit) {
    Surface(shape = RoundedCornerShape(28.dp), color = Color(0xFF073F35)) {
        Column {
            Image(
                painterResource(R.drawable.driveway), null,
                modifier = Modifier.fillMaxWidth().aspectRatio(1.7f),
                contentScale = ContentScale.FillWidth
            )
            Column(
                Modifier.padding(start = 24.dp, end = 24.dp, bottom = 26.dp, top = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    stringResource(if (configured) R.string.first_device_title else R.string.welcome_title),
                    style = MaterialTheme.typography.headlineMedium.copy(lineBreak = LineBreak.Heading),
                    fontWeight = FontWeight.Bold, color = Color.White
                )
                Text(
                    stringResource(if (configured) R.string.first_device_description else R.string.welcome_description),
                    color = Color(0xFFD6EEE4)
                )
                Button(
                    start, Modifier.padding(top = 8.dp).fillMaxWidth().heightIn(min = 52.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFC0F5D6), contentColor = Color(0xFF003A2D)
                    )
                ) {
                    Text(
                        stringResource(if (configured) R.string.add_device else R.string.connect_home_assistant),
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun DeviceCard(
    device: Device, entity: HomeEntity?, busy: Boolean,
    canMoveUp: Boolean, canMoveDown: Boolean, move: (Int) -> Unit, edit: () -> Unit, execute: () -> Unit
) {
    var menu by remember { mutableStateOf(false) }
    Surface(shape = RoundedCornerShape(22.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                    Icon(painterResource(device.icon.drawable), null, Modifier.padding(12.dp).size(28.dp))
                }
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(device.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        entity?.stateLabel() ?: stringResource(R.string.state_no_data),
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Box {
                    IconButton({ menu = true }) {
                        Icon(Icons.Default.MoreVert, stringResource(R.string.device_options, device.name))
                    }
                    DropdownMenu(menu, { menu = false }) {
                        DropdownMenuItem({ Text(stringResource(R.string.edit)) }, { menu = false; edit() })
                        DropdownMenuItem(
                            { Text(stringResource(R.string.move_up)) }, { menu = false; move(-1) }, enabled = canMoveUp
                        )
                        DropdownMenuItem(
                            { Text(stringResource(R.string.move_down)) }, { menu = false; move(1) }, enabled = canMoveDown
                        )
                    }
                }
            }
            Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(if (device.showInAndroidAuto) R.string.android_auto else R.string.phone_only),
                    Modifier.weight(1f), style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, overflow = TextOverflow.Ellipsis
                )
                FilledTonalButton(
                    execute, enabled = !busy && entity?.state != "unavailable" &&
                        (entity == null || device.action in entity.actions)
                ) {
                    if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    else Text(stringResource(device.action.labelRes))
                }
            }
        }
    }
}

@Composable
private fun HomeEntity.stateLabel(): String {
    val label = when (state) {
        "closed" -> R.string.state_closed
        "open" -> R.string.state_open
        "opening" -> R.string.state_opening
        "closing" -> R.string.state_closing
        "on" -> R.string.device_state_on
        "off" -> R.string.device_state_off
        "unavailable" -> R.string.state_unavailable
        "unknown" -> R.string.state_unknown
        else -> if (entityId.startsWith("button.") || entityId.startsWith("scene.")) R.string.device_action else return state
    }
    return stringResource(label)
}
