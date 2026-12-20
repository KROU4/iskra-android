package dev.ldv

import android.content.Context
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import java.text.NumberFormat
import java.util.Locale

@Composable
internal fun UpdateMenuItem(closeMenu: () -> Unit, onOpen: () -> Unit) {
    val context = LocalContext.current
    val version = remember(context) { installedVersion(context) }
    DropdownMenuItem(
        text = { Text("Обновления") },
        trailingIcon = {
            Text(version, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        },
        onClick = {
            closeMenu()
            onOpen()
        }
    )
}

@Composable
internal fun UpdateBanner(showUpdates: Boolean, onVisibility: (Boolean) -> Unit) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val state by UpdateManager.state
    var dismissedVersion by rememberSaveable { mutableStateOf("") }
    var canInstall by remember(context) { mutableStateOf(context.packageManager.canRequestPackageInstalls()) }

    DisposableEffect(activity, context) {
        val lifecycle = (activity as? LifecycleOwner)?.lifecycle
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                canInstall = context.packageManager.canRequestPackageInstalls()
                UpdateManager.check(context, manual = false)
            }
        }
        lifecycle?.addObserver(observer)
        onDispose { lifecycle?.removeObserver(observer) }
    }

    val bannerTitle = when (state.phase) {
        "available" -> "Доступно обновление"
        "downloading" -> "Скачивается обновление"
        "ready" -> "Обновление готово"
        else -> null
    }
    if (bannerTitle != null && state.latest.isNotBlank() && state.latest != dismissedVersion) {
        Surface(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.primaryContainer
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(
                    Modifier.weight(1f)
                        .clickable(role = Role.Button, onClickLabel = "Открыть обновления") { onVisibility(true) }
                        .defaultMinSize(minHeight = 48.dp)
                        .padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    UpdateMark(32)
                    Column {
                        Text(bannerTitle, style = MaterialTheme.typography.labelLarge)
                        Text(
                            "Версия ${state.latest}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                CloseUpdateButton("Скрыть уведомление об обновлении") { dismissedVersion = state.latest }
            }
        }
    }

    if (showUpdates) {
        val installed = remember(context) { installedVersion(context) }
        val current = state.current.ifBlank { installed }
        val notes = remember(state.notes) { readableNotes(state.notes) }
        val maxHeight = (LocalConfiguration.current.screenHeightDp - 48).coerceAtLeast(160).dp
        Dialog(onDismissRequest = { onVisibility(false) }) {
            Surface(shape = RoundedCornerShape(26.dp), color = MaterialTheme.colorScheme.surface) {
                Column(
                    Modifier.fillMaxWidth().heightIn(max = maxHeight)
                        .verticalScroll(rememberScrollState()).padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        UpdateMark(40)
                        Column(Modifier.weight(1f)) {
                            Text("Обновления", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                            Text(
                                "Установлена версия $current",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        CloseUpdateButton("Закрыть обновления") { onVisibility(false) }
                    }

                    if (state.latest.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text("Версия ${state.latest}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                                if (state.size > 0) {
                                    Text(formatUpdateSize(state.size), style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                        if (notes.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                Text("Что нового", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                                notes.forEach { line -> Text(line, style = MaterialTheme.typography.bodyMedium) }
                            }
                        }
                    }

                    when (state.phase) {
                        "checking" -> {
                            Text("Проверяем обновления…", style = MaterialTheme.typography.bodyMedium)
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                        }
                        "current" -> Text("У вас последняя версия", style = MaterialTheme.typography.bodyMedium)
                        "downloading" -> DownloadProgress(state)
                        "ready" -> Text(
                            if (canInstall) "Обновление скачано. Можно установить."
                            else "Разрешите установку приложений из этого источника в настройках Android. Затем вернитесь в Искру и нажмите «Установить».",
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                    if (state.error.isNotBlank()) {
                        Text(state.error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (state.phase == "available" || (state.phase == "error" && state.latest.isNotBlank())) {
                            Button(
                                onClick = { UpdateManager.download(context) },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text(if (state.phase == "error") "Скачать заново" else "Скачать обновление") }
                        }
                        when (state.phase) {
                            "downloading" -> OutlinedButton(
                                onClick = UpdateManager::cancel,
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Отменить скачивание") }
                            "ready" -> Button(
                                onClick = { activity?.let(UpdateManager::install) },
                                enabled = activity != null,
                                modifier = Modifier.fillMaxWidth()
                            ) { Text(if (canInstall) "Установить" else "Открыть настройки Android") }
                        }
                        TextButton(
                            onClick = { UpdateManager.check(context, manual = true) },
                            enabled = state.phase != "checking" && state.phase != "downloading",
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Проверить обновления") }
                    }
                }
            }
        }
    }
}

@Composable
private fun DownloadProgress(state: UpdateState) {
    if (state.size > 0) {
        val fraction = (state.bytes.toDouble() / state.size).coerceIn(0.0, 1.0)
        LinearProgressIndicator(progress = { fraction.toFloat() }, modifier = Modifier.fillMaxWidth())
        Text(
            "Скачано ${formatUpdateSize(state.bytes)} из ${formatUpdateSize(state.size)}",
            style = MaterialTheme.typography.bodyMedium
        )
    } else {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        Text("Скачиваем обновление…", style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun UpdateMark(diameter: Int) {
    val palette = MaterialTheme.colorScheme
    Canvas(Modifier.size(diameter.dp).clip(CircleShape).background(palette.primary)) {
        val stroke = 1.7.dp.toPx()
        val center = size.width * .5f
        val top = size.height * .29f
        val tip = size.height * .64f
        val bottom = size.height * .73f
        val left = size.width * .32f
        val right = size.width * .68f
        drawLine(palette.onPrimary, Offset(center, top), Offset(center, tip), stroke, StrokeCap.Round)
        drawLine(palette.onPrimary, Offset(left + stroke, tip - stroke * 1.5f), Offset(center, tip), stroke, StrokeCap.Round)
        drawLine(palette.onPrimary, Offset(right - stroke, tip - stroke * 1.5f), Offset(center, tip), stroke, StrokeCap.Round)
        drawLine(palette.onPrimary, Offset(left, bottom), Offset(right, bottom), stroke, StrokeCap.Round)
    }
}

@Composable
private fun CloseUpdateButton(label: String, onClose: () -> Unit) {
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    IconButton(onClick = onClose, modifier = Modifier.semantics { contentDescription = label }) {
        Canvas(Modifier.size(12.dp)) {
            val stroke = 1.6.dp.toPx()
            drawLine(color, Offset.Zero, Offset(size.width, size.height), stroke, StrokeCap.Round)
            drawLine(color, Offset(size.width, 0f), Offset(0f, size.height), stroke, StrokeCap.Round)
        }
    }
}

@Suppress("DEPRECATION")
private fun installedVersion(context: Context): String =
    context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()

private fun formatUpdateSize(bytes: Long): String {
    val size = NumberFormat.getNumberInstance(Locale.forLanguageTag("ru")).apply { maximumFractionDigits = 1 }
    if (bytes < 1024L * 1024) return "${size.format(bytes / 1024.0)} КБ"
    return "${size.format(bytes / (1024.0 * 1024))} МБ"
}

private val installationHeading = Regex("^#{1,6}\\s+Установка\\b", RegexOption.IGNORE_CASE)
private val changesHeading = Regex("^#{1,6}\\s+Что нового\\s*#*$", RegexOption.IGNORE_CASE)
private val markdownLink = Regex("!?\\[([^]]*)]\\([^)]*\\)")
private val bareLink = Regex("<?https?://[^\\s>]+>?")
private val markdownHeading = Regex("^#{1,6}\\s+")
private val markdownBullet = Regex("^[-*+]\\s+")

private fun readableNotes(notes: String): List<String> = notes.lineSequence()
    .map(String::trim)
    .takeWhile { !installationHeading.containsMatchIn(it) && !it.startsWith("**Full Changelog**") }
    .filterNot { changesHeading.matches(it) || it.startsWith("```") }
    .map {
        it.replace(markdownLink, "$1")
            .replace(bareLink, "")
            .replace(markdownHeading, "")
            .replace(markdownBullet, "• ")
            .replace("**", "")
            .replace("__", "")
            .replace("`", "")
            .trim()
    }
    .filter { it.isNotBlank() && it != "•" }
    .take(5)
    .joinToString("\n")
    .let { preview -> if (preview.length > 400) preview.take(399).trimEnd() + "…" else preview }
    .lines()
    .filter(String::isNotBlank)
