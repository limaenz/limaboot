package dev.lima.limaboot

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// Only the short-lived approval ticket is rendered. Session credentials stay in Vault.
private fun temporaryQr(context: Context, ticket: String): Uri {
    require(Build.VERSION.SDK_INT >= 29)
    val matrix = QRCodeWriter().encode("tuyaSmart--qrLogin?token=$ticket", BarcodeFormat.QR_CODE, 512, 512)
    val pixels = IntArray(512 * 512) { if (matrix[it % 512, it / 512]) -16777216 else -1 }
    val image = Bitmap.createBitmap(pixels, 512, 512, Bitmap.Config.ARGB_8888)
    val resolver = context.contentResolver
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, "limaboot-pairing.png")
        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
        put(MediaStore.Images.Media.IS_PENDING, 1)
    }
    val uri = requireNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values))
    try {
        requireNotNull(resolver.openOutputStream(uri)).use { check(image.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        values.clear()
        values.put(MediaStore.Images.Media.IS_PENDING, 0)
        check(resolver.update(uri, values, null, null) == 1)
        return uri
    } catch (e: Exception) {
        resolver.delete(uri, null, null)
        throw e
    }
}

@Composable
internal fun Pairing(panel: Panel) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf("") }
    var ticket by remember { mutableStateOf("") }
    var qr by remember { mutableStateOf<Uri?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var choices by remember { mutableStateOf(emptyMap<String, String>()) }
    var selected by remember { mutableStateOf(panel.ids) }
    var confirm by remember { mutableStateOf(false) }
    val api = panel.outlets.api
    fun runTask(message: String, job: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = ""
        scope.launch {
            try { job() }
            catch (e: kotlinx.coroutines.CancellationException) { throw e }
            catch (_: Exception) { error = message }
            finally { busy = false }
        }
    }
    DisposableEffect(qr) {
        val uri = qr
        onDispose { if (uri != null) runCatching { context.contentResolver.delete(uri, null, null) } }
    }
    LaunchedEffect(qr) {
        if (qr != null) {
            delay(150_000)
            ticket = ""
            qr = null
            error = "Code expired. Try again."
        }
    }
    Section("OUTLETS")
    when {
        panel.ids.isNotEmpty() -> {
            Text("Office and living room linked")
            TextButton({ confirm = true }) { Text("Unlink outlets") }
        }
        panel.linked -> {
            if (choices.isEmpty()) {
                OutlinedButton({ runTask("Could not load outlets.") {
                    choices = withContext(Dispatchers.IO) { panel.outlets.discover() }
                    if (choices.size < 2) error = "Two compatible outlets required."
                } }, enabled = !busy) { Text("Find outlets") }
            } else {
                rooms.forEach { room ->
                    Text(roomTitle(room))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        choices.forEach { (id, name) ->
                            FilterChip(selected[room] == id, { selected = selected + (room to id) },
                                label = { Text(name) }, enabled = !busy)
                        }
                    }
                }
                Button({ runTask("Check outlet compatibility and connection.") {
                    withContext(Dispatchers.IO) { panel.outlets.bind(selected) }
                    panel.reloadLink()
                } }, enabled = validRooms(selected) && !busy) { Text("Link outlets") }
            }
            TextButton({ confirm = true }, enabled = !busy) { Text("Forget account") }
        }
        Build.VERSION.SDK_INT < 29 -> Text("Outlet pairing requires Android 10 or later.")
        qr == null -> {
            Text("Use your Smart Life user code. Tuya lists this account-wide link as Home Assistant.", color = ash)
            OutlinedTextField(code, { code = it.trim().take(64) }, Modifier.fillMaxWidth(),
                singleLine = true, label = { Text("User code") }, enabled = !busy,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                visualTransformation = PasswordVisualTransformation())
            OutlinedButton({ runTask("Check your code and connection.") {
                ticket = withContext(Dispatchers.IO) { api.begin(code) }
                var created: Uri? = null
                try {
                    withContext(Dispatchers.IO) { created = temporaryQr(context, ticket) }
                    qr = created
                } finally {
                    // Cancellation can race with returning a newly published image.
                    if (qr == null) created?.let { uri -> runCatching { context.contentResolver.delete(uri, null, null) } }
                }
            } }, enabled = !busy && code.isNotBlank()) { Text("Save temporary QR to gallery") }
        }
        else -> {
            Text("In Smart Life, tap + → Scan → Album. Select the latest QR and approve the login. Return here to finish.")
            Button({ runTask("Approval pending or expired. Check Smart Life.") {
                withContext(Dispatchers.IO) { api.finish(code, ticket) }
                qr = null
                code = ""
                ticket = ""
                panel.reloadLink()
            } }, enabled = !busy) { Text("Finish pairing") }
            TextButton({ qr = null; ticket = "" }, enabled = !busy) { Text("Cancel") }
        }
    }
    if (busy) LinearProgressIndicator()
    if (error.isNotEmpty()) Text(error)
    if (confirm) AlertDialog(onDismissRequest = { confirm = false },
        title = { Text("Forget outlets?") },
        text = { Text("This clears the link on this phone. Revoke the login in Smart Life to end access at Tuya.") },
        confirmButton = { Button({
            confirm = false
            runTask("Could not remove link.") {
                withContext(Dispatchers.IO) { api.unlink() }
                choices = emptyMap()
                selected = emptyMap()
                panel.reloadLink()
            }
        }) { Text("Forget") } },
        dismissButton = { TextButton({ confirm = false }) { Text("Cancel") } })
}
