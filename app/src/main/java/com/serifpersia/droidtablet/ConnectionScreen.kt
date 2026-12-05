package com.serifpersia.droidtablet

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel

@Composable
fun ConnectionScreen(mainViewModel: MainViewModel = viewModel()) {
    val ui = mainViewModel.uiState.collectAsState().value
    var ip by remember(ui.udpIp) { mutableStateOf(ui.udpIp) }
    var port by remember(ui.udpPort) { mutableStateOf(ui.udpPort.toString()) }
    val field = OutlinedTextFieldDefaults.colors(
        focusedTextColor = DT.Text, unfocusedTextColor = DT.Text,
        focusedBorderColor = DT.Pink, unfocusedBorderColor = DT.Border,
        focusedLabelColor = DT.Pink, unfocusedLabelColor = DT.Muted,
        cursorColor = DT.Pink,
        focusedContainerColor = DT.Surface, unfocusedContainerColor = DT.Surface,
    )
    val btn = ButtonDefaults.buttonColors(containerColor = DT.SurfaceHigh, contentColor = DT.Text)
    val btnOn = ButtonDefaults.buttonColors(containerColor = DT.PinkDeep, contentColor = DT.Text)
    val btnAccent = ButtonDefaults.buttonColors(containerColor = DT.Pink, contentColor = DT.Text)
    val insets = WindowInsets.safeDrawing.asPaddingValues()

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(DT.Bg).padding(insets).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { Text("DroidTablet \u2661", color = DT.Pink, fontSize = 28.sp) }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { mainViewModel.setMode(InputMode.UDP) }, colors = if (ui.mode == InputMode.UDP) btnOn else btn) { Text("UDP") }
                Button(onClick = { mainViewModel.setMode(InputMode.USB) }, colors = if (ui.mode == InputMode.USB) btnOn else btn) { Text("USB HID") }
                Spacer(Modifier.weight(1f))
                Button(onClick = { mainViewModel.openPad() }, colors = btnAccent) { Text("Open Pad") }
            }
        }

        if (ui.mode == InputMode.UDP) {
            item { Text(ui.udpStatus, color = DT.Muted) }
            item { OutlinedTextField(value = ip, onValueChange = { ip = it }, label = { Text("PC IP") }, singleLine = true, modifier = Modifier.fillMaxWidth(), colors = field) }
            item { OutlinedTextField(value = port, onValueChange = { port = it }, label = { Text("Port") }, singleLine = true, modifier = Modifier.fillMaxWidth(), colors = field) }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { mainViewModel.connectUdp(ip.trim(), port.toIntOrNull() ?: 3333) }, colors = btnOn) { Text(if (ui.udpConnected) "Reconnect" else "Connect") }
                    if (ui.udpConnected) Button(onClick = { mainViewModel.toggleUdp() }, colors = btn) { Text("Disconnect") }
                }
            }
            item { Text("Found servers", color = DT.PinkSoft, fontSize = 18.sp) }
            if (ui.discoveredServers.isEmpty()) {
                item { Text("Searching for server beacons on :33334...", color = DT.Muted) }
            } else {
                items(ui.discoveredServers) { server ->
                    Card(
                        colors = CardDefaults.cardColors(containerColor = DT.Surface),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth().border(1.dp, DT.Border, RoundedCornerShape(16.dp)).clickable {
                            ip = server.ip; port = server.port.toString(); mainViewModel.connectUdp(server.ip, server.port)
                        }
                    ) {
                        Column(Modifier.padding(12.dp)) {
                            Text(server.host, color = DT.Text)
                            Text("${server.ip}:${server.port}", color = DT.Muted, fontSize = 12.sp)
                        }
                    }
                }
            }
        } else {
            val hidStatus = when {
                ui.isCharacterDevicePermissionsBroken != null -> "USB HID: permission issue"
                ui.missingCharacterDevice -> ui.hidStatus
                ui.isDeviceUnplugged -> "USB HID: disconnected"
                else -> ui.hidStatus
            }
            item { Text(hidStatus, color = DT.Muted) }
            if (ui.isCharacterDevicePermissionsBroken != null) {
                item {
                    Button(onClick = { mainViewModel.fixCharacterDevicePermissions(ui.isCharacterDevicePermissionsBroken) }, colors = btnOn) { Text("Fix permissions") }
                }
            }
            item { Text("Open Pad uses /dev/hidg1 absolute tablet.", color = DT.Muted, fontSize = 12.sp) }
        }
        item { Spacer(Modifier.height(8.dp)) }
    }
}
