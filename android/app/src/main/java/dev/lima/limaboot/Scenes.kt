package dev.lima.limaboot

import android.app.Activity
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.edit

private const val BIND = 5410
private const val CONFIGURE = 5411
private const val NONE = AppWidgetManager.INVALID_APPWIDGET_ID
private const val SCENES = "com.thingclips.smart.scene.widget.SceneAppWidget"

internal fun sceneProvider(app: String, receiver: String): Boolean =
    app in setOf("com.tuya.smartlife", "com.tuya.smart") && receiver == SCENES

class Scenes(private val activity: Activity) {
    private val manager = AppWidgetManager.getInstance(activity)
    private val prefs = activity.getSharedPreferences("scenes", 0)
    private val host = AppWidgetHost(activity, 541)
    private var id by mutableIntStateOf(prefs.getInt("widget", NONE))
    private var pending = prefs.getInt("pending", NONE)
    private var error by mutableStateOf("")
    var visible by mutableStateOf(false)
        private set

    private fun allowed(component: ComponentName) = sceneProvider(component.packageName, component.className)

    private fun info(widget: Int): AppWidgetProviderInfo? =
        if (widget == NONE) null else manager.getAppWidgetInfo(widget)?.takeIf { allowed(it.provider) }

    private fun discard(widget: Int) {
        if (widget != NONE) runCatching { host.deleteAppWidgetId(widget) }
    }

    private fun finishBinding(success: Boolean) {
        if (success && info(pending) != null) {
            discard(id)
            id = pending
            error = ""
        } else {
            discard(pending)
            error = "Widget setup canceled or unavailable."
        }
        pending = NONE
        prefs.edit { putInt("widget", id); remove("pending") }
        visible = true
    }

    private fun configure() {
        val provider = info(pending) ?: return finishBinding(false)
        if (provider.configure == null) finishBinding(true)
        else host.startAppWidgetConfigureActivityForResult(activity, pending, 0, CONFIGURE, null)
    }

    fun result(request: Int, code: Int) {
        if (pending == NONE || request !in listOf(BIND, CONFIGURE)) return
        runCatching {
            if (code != Activity.RESULT_OK) finishBinding(false)
            else if (request == BIND) configure()
            else finishBinding(true)
        }.onFailure { finishBinding(false) }
    }

    private fun bind() {
        runCatching {
            val provider = manager.installedProviders.filter { allowed(it.provider) }
                .minByOrNull { if (it.provider.packageName == "com.tuya.smartlife") 0 else 1 }
            if (provider == null) {
                error = "No supported scene widget found. Use Smart Life instead."
                return
            }
            discard(pending)
            pending = host.allocateAppWidgetId()
            prefs.edit { putInt("pending", pending) }
            val options = Bundle().apply {
                putInt(AppWidgetManager.OPTION_APPWIDGET_HOST_CATEGORY, AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN)
            }
            // Ask Android to authorize this one widget. No privileged binding permission.
            activity.startActivityForResult(Intent(AppWidgetManager.ACTION_APPWIDGET_BIND).apply {
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, pending)
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, provider.provider)
                putExtra(AppWidgetManager.EXTRA_APPWIDGET_OPTIONS, options)
            }, BIND)
        }.onFailure { finishBinding(false) }
    }

    fun open() {
        error = ""
        visible = true
    }

    fun start() {
        runCatching { host.startListening() }.onFailure { error = "Widget service unavailable." }
    }

    fun stop() {
        runCatching { host.stopListening() }
        visible = false
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    fun Sheet(openSmartLife: () -> Unit) {
        if (!visible) return
        val provider = info(id)
        ModalBottomSheet(onDismissRequest = { visible = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Tap-to-Run", style = MaterialTheme.typography.headlineSmall)
                if (provider == null) {
                    Text("In Smart Life, create one ON scene for each room. Never use OFF or toggle for the PC.", color = ash)
                    Button(::bind, Modifier.fillMaxWidth().heightIn(min = 48.dp)) { Text("Add scene widget") }
                } else {
                    Text("Smart Life runs scenes immediately. Check the room and use ON only.", color = ash)
                    val density = LocalDensity.current
                    val height = with(density) { provider.minHeight.toDp().coerceAtLeast(152.dp) }
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val width = maxWidth
                        AndroidView(factory = { context -> host.createView(context, id, provider) },
                            modifier = Modifier.fillMaxWidth().height(height),
                            update = { view ->
                                @Suppress("DEPRECATION")
                                view.updateAppWidgetSize(null, width.value.toInt(), height.value.toInt(),
                                    width.value.toInt(), height.value.toInt())
                            })
                    }
                }
                if (error.isNotEmpty()) Text(error)
                FlowRow {
                    TextButton({ visible = false; openSmartLife() }) { Text("Smart Life") }
                    if (id != NONE) TextButton({
                        discard(id)
                        id = NONE
                        prefs.edit { remove("widget") }
                    }) { Text("Remove widget") }
                    TextButton({ visible = false }) { Text("Close") }
                }
            }
        }
    }
}
