package dev.lima.limaboot

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun Connections(panel: Panel, close: () -> Unit, enableUpdates: () -> Unit) {
    var values by remember { mutableStateOf(panel.config) }
    var host by remember { mutableStateOf(panel.hostName) }
    var title by remember { mutableStateOf(panel.gameTitle) }
    var expanded by remember { mutableStateOf<Role?>(null) }
    var error by remember { mutableStateOf("") }
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding().imePadding(), contentAlignment = Alignment.TopCenter) {
        val wide = useColumns(maxWidth.value, maxHeight.value)
        val services: @Composable ColumnScope.() -> Unit = {
            Section("SERVICES")
            Text("Enter the private Tailscale Serve URL and key for each service.", color = ash, fontSize = 15.sp)
            Role.entries.filter { it != Role.PLUGS || it in values }.forEach { role ->
                val access = values[role] ?: Access()
                val open = expanded == role
                Column(Modifier.fillMaxWidth().glass()) {
                    Row(Modifier.fillMaxWidth().clickable { expanded = if (open) null else role }.padding(18.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Glyph(if (role == Role.PLUGS) Symbol.Plug else Symbol.Monitor)
                        Column(Modifier.weight(1f)) {
                            Text(role.title, fontWeight = FontWeight.Medium, fontSize = 17.sp)
                            if (access.url.isNotBlank()) Text(access.url, color = ash, fontSize = 13.sp)
                        }
                        Box(Modifier.rotate(if (open) 180f else 0f)) { Glyph(Symbol.Down, 18, ash) }
                    }
                    if (open) {
                        Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(access.url, { values = values + (role to access.copy(url = it.trim())) },
                                Modifier.fillMaxWidth(), label = { Text("HTTPS address") }, singleLine = true,
                                placeholder = { Text("https://pc.example.ts.net:8443") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                            OutlinedTextField(access.key, { values = values + (role to access.copy(key = it.trim())) },
                                Modifier.fillMaxWidth(), label = { Text("Service key") }, singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                            if (access != Access()) TextButton({ values = values - role }) { Text("Clear fields") }
                        }
                    }
                }
            }
        }
        val pairing = remember(panel) { movableContentOf { Pairing(panel) } }
        val shortcuts: @Composable ColumnScope.() -> Unit = {
            pairing()
            Section("NIGHTJAR")
            val context = androidx.compose.ui.platform.LocalContext.current
            DependencyStatus()
            if (!Installer.running && !context.managesClient()) {
                TextButton(enableUpdates) { Text("Enable automatic Nightjar updates") }
            }
            OutlinedTextField(host, { host = it.take(128) }, Modifier.fillMaxWidth(),
                label = { Text("Paired PC name") }, singleLine = true,
                supportingText = { Text("Leave blank to open the library.") })
            if (host.isNotBlank()) OutlinedTextField(title, { title = it.take(128) }, Modifier.fillMaxWidth(),
                label = { Text("Launch title") }, placeholder = { Text("Desktop") }, singleLine = true,
                supportingText = { Text("Exact Nightjar library name. Defaults to Desktop.") })
            if (error.isNotBlank()) Text(error)
            Button({
                val invalid = values.entries.firstOrNull { !it.value.valid() }
                when {
                    invalid != null -> {
                        expanded = invalid.key
                        error = "Check the URL and key for " + invalid.key.title + "."
                    }
                    panel.save(values, host, if (host.isBlank()) "" else title) -> close()
                    else -> error = "Could not save keys."
                }
            }, Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("Save and connect", fontSize = 16.sp) }
        }
        Column(Modifier.widthIn(max = if (wide) 1060.dp else 560.dp).fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                RoundControl(Symbol.Back, "Back", click = close)
                Text("Connections", fontSize = 24.sp, fontWeight = FontWeight.Medium)
            }
            Spacer(Modifier.height(6.dp))
            if (wide) {
                Row(horizontalArrangement = Arrangement.spacedBy(28.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp), content = services)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp), content = shortcuts)
                }
            } else {
                services()
                shortcuts()
            }
        }
    }
}
