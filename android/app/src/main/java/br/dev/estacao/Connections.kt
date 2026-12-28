package br.dev.estacao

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
fun Connections(panel: Panel, close: () -> Unit) {
    var values by remember { mutableStateOf(panel.config) }
    var host by remember { mutableStateOf(panel.hostName) }
    var expanded by remember { mutableStateOf<Role?>(null) }
    var error by remember { mutableStateOf("") }
    Box(Modifier.fillMaxSize().safeDrawingPadding().imePadding(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 560.dp).fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(horizontal = 22.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                RoundControl(Symbol.Back, "Voltar", click = close)
                Text("Conexões", fontSize = 24.sp, fontWeight = FontWeight.Medium)
            }
            Spacer(Modifier.height(6.dp))
            Section("SERVIÇOS")
            Text("Use o endereço HTTPS do Tailscale Serve e a chave de cada agente.", color = ash, fontSize = 15.sp)
            Role.entries.forEach { role ->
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
                                Modifier.fillMaxWidth(), label = { Text("Endereço HTTPS") }, singleLine = true,
                                placeholder = { Text("https://pc.rede.ts.net:8443") },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                            OutlinedTextField(access.key, { values = values + (role to access.copy(key = it.trim())) },
                                Modifier.fillMaxWidth(), label = { Text("Chave do serviço") }, singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                            if (access != Access()) TextButton({ values = values - role }) { Text("Limpar campos") }
                        }
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Section("NIGHTJAR")
            OutlinedTextField(host, { host = it.take(128) }, Modifier.fillMaxWidth(),
                label = { Text("Nome do PC pareado") }, singleLine = true,
                supportingText = { Text("Deixe em branco para abrir a biblioteca.") })
            if (error.isNotBlank()) Text(error)
            Button({
                val invalid = values.entries.firstOrNull { !it.value.valid() }
                when {
                    invalid != null -> {
                        expanded = invalid.key
                        error = "Revise o endereço e a chave de " + invalid.key.title + "."
                    }
                    panel.save(values, host) -> close()
                    else -> error = "Falha ao salvar as chaves."
                }
            }, Modifier.fillMaxWidth().heightIn(min = 52.dp)) { Text("Salvar e consultar", fontSize = 16.sp) }
        }
    }
}
