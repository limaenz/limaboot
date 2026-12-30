package dev.lima.limaboot

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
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
internal fun Connections(panel: Panel, close: () -> Unit, enableUpdates: () -> Unit) {
    var values by remember { mutableStateOf(panel.config) }
    var host by remember { mutableStateOf(panel.hostName) }
    var expanded by remember { mutableStateOf<Role?>(null) }
    var error by remember { mutableStateOf("") }
    // Resizing moves the pairing form between layouts without losing what was typed.
    val pairing = remember(panel) { movableContentOf { Pairing(panel) } }
    // No backdrop: this page is all text and fields.
    Frame(false, { BackTitle("Connections", close) }, side = {
        pairing()
        Section("DEX GAMING")
        val context = androidx.compose.ui.platform.LocalContext.current
        DependencyStatus()
        if (!Installer.running && !context.managesClient()) {
            LinkButton("Enable automatic Nightjar updates", click = enableUpdates)
        }
        if (!context.canFillDisplay()) Text(
            "Nightjar opens in a window. Automatic full screen needs a one-time setup from a computer.",
            color = ash, fontSize = 15.sp)
        OutlinedTextField(host, { host = it.take(128) }, Modifier.fillMaxWidth(),
            label = { Text("Paired PC name") }, singleLine = true,
            supportingText = { Text("Use the PC name paired in Nightjar.") })
        if (error.isNotBlank()) Note(error, Tone.ATTENTION)
        MainButton("Save and connect", false) {
            val invalid = values.entries.firstOrNull { !it.value.valid() }
            when {
                invalid != null -> {
                    expanded = invalid.key
                    error = "Check the URL and key for " + invalid.key.title + "."
                }
                panel.save(values, host) -> close()
                else -> error = "Could not save keys."
            }
        }
        ActivityReport()
    }) {
        Section("SERVICES")
        Text("Enter the private Tailscale Serve URL and key for each service.", color = ash, fontSize = 15.sp)
        Role.entries.filter { it != Role.PLUGS || it in values }.forEach { role ->
            val access = values[role] ?: Access()
            val open = expanded == role
            Column(Modifier.fillMaxWidth().glass()) {
                val toggle = { expanded = if (open) null else role }
                Row(Modifier.fillMaxWidth().focusRing(RoundedCornerShape(22.dp)).padSelect(toggle)
                    .clickable(onClick = toggle).padding(18.dp),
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
                        if (access != Access()) LinkButton("Clear fields") { values = values - role }
                    }
                }
            }
        }
    }
}
