package dev.ldv

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.os.Looper
import android.os.SystemClock
import android.provider.OpenableColumns
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

@Composable
internal fun ServiceInputs(card: Card, kind: String, enabled: Boolean) {
    val context = LocalContext.current
    var attachment by remember { mutableStateOf<Uri?>(null) }
    var locationDialog by remember { mutableStateOf(false) }
    var gettingLocation by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf("") }
    val session = Session.tg
    val current = {
        val screen = Session.state.value
        screen.step == "ready" && screen.card?.id == card.id && !screen.busy
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && current()) attachment = uri
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (current()) {
            if (allowed) gettingLocation = true
            else problem = "Доступ к геопозиции не предоставлен. Введите город вручную."
        }
    }

    if (gettingLocation) {
        LaunchedEffect(card.id) {
            val location = currentCoarseLocation(context)
            gettingLocation = false
            if (current()) {
                if (location != null) session.sendLocation(location.latitude, location.longitude, card.id)
                else problem = "Не удалось получить геопозицию. Введите город вручную."
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
            Text("Определяем местоположение…", Modifier.weight(1f))
            TextButton(onClick = { gettingLocation = false }) { Text("Отмена") }
        }
    } else if (card.locationButton != null) {
        OutlinedButton(
            onClick = { problem = ""; locationDialog = true },
            enabled = enabled,
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
        ) { Text("Отправить геопозицию") }
    }

    if (kind in setOf("media", "message")) {
        val format = card.text.lowercase()
        val photo = "фото" in format
        val video = "видео" in format
        val audio = "аудио" in format || "голосов" in format
        val unspecified = kind == "media" && !photo && !video && !audio
        val types = buildList {
            if (photo || unspecified) add("image/*")
            if (video || unspecified) add("video/*")
            if (audio) {
                add("audio/*")
                add("application/ogg")
            }
        }
        val label = when {
            photo && video && audio -> "Выбрать фото, видео или аудио"
            video && audio -> "Выбрать видео или аудио"
            photo && audio -> "Выбрать фото или аудио"
            "image/*" in types && "video/*" in types -> "Выбрать фото или видео"
            "image/*" in types -> "Выбрать фото"
            "video/*" in types -> "Выбрать видео"
            else -> "Выбрать аудио"
        }
        if (types.isNotEmpty()) {
            val chooseFile: () -> Unit = {
                problem = ""
                runCatching { picker.launch(types.toTypedArray()) }
                    .onFailure { problem = "Не удалось открыть выбор файлов." }
            }
            val buttonEnabled = enabled && !gettingLocation
            val modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
            if (kind == "media") {
                Button(onClick = chooseFile, enabled = buttonEnabled, modifier = modifier) { Text(label) }
            } else {
                OutlinedButton(onClick = chooseFile, enabled = buttonEnabled, modifier = modifier) { Text(label) }
            }
        }
    }
    if (problem.isNotBlank()) {
        Surface(color = MaterialTheme.colorScheme.primaryContainer, shape = RoundedCornerShape(14.dp)) {
            Text(problem, Modifier.padding(12.dp), color = MaterialTheme.colorScheme.primary)
        }
    }

    if (locationDialog) {
        AlertDialog(
            onDismissRequest = { locationDialog = false },
            title = { Text("Отправить геопозицию?") },
            text = { Text("Приложение запросит примерное текущее местоположение и отправит координаты боту. Город также можно ввести вручную.") },
            confirmButton = {
                TextButton(enabled = enabled, onClick = {
                    locationDialog = false
                    if (context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                        gettingLocation = true
                    } else permission.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                }) { Text("Отправить") }
            },
            dismissButton = { TextButton(onClick = { locationDialog = false }) { Text("Отмена") } }
        )
    }

    attachment?.let { uri ->
        AttachmentPreview(uri, enabled, onCancel = { attachment = null }, onSend = {
            if (current()) {
                session.sendMedia(uri, card.id)
                attachment = null
            }
        })
    }
}

private data class AttachmentInfo(val name: String, val mime: String)

@Composable
private fun AttachmentPreview(uri: Uri, enabled: Boolean, onCancel: () -> Unit, onSend: () -> Unit) {
    val context = LocalContext.current
    val info by produceState<AttachmentInfo?>(null, uri) {
        value = withContext(Dispatchers.IO) {
            val resolver = context.contentResolver
            val name = runCatching {
                resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                    if (it.moveToFirst()) it.getString(0) else null
                }
            }.getOrNull().orEmpty().ifBlank { "Выбранный файл" }
            AttachmentInfo(name, runCatching { resolver.getType(uri) }.getOrNull().orEmpty())
        }
    }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Отправить файл?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val file = info
                if (file == null) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                } else {
                    val extension = file.name.substringAfterLast('.', "").lowercase()
                    val preview = Modifier.fillMaxWidth().height(170.dp).clip(RoundedCornerShape(14.dp))
                    when {
                        file.mime.startsWith("image/") || extension in setOf("jpg", "jpeg", "png", "webp", "heic") ->
                            PhotoMedia("", file.name, preview, uri)
                        file.mime.startsWith("video/") || extension in setOf("mp4", "webm", "mov", "m4v") ->
                            VideoMedia("", file.name, preview, uri)
                        file.mime.startsWith("audio/") || file.mime == "application/ogg" ||
                            extension in setOf("ogg", "opus", "mp3", "m4a", "aac", "wav", "flac") ->
                            AudioPreview(uri)
                    }
                    Text(file.name)
                }
            }
        },
        confirmButton = { TextButton(onClick = onSend, enabled = enabled && info != null) { Text("Отправить") } },
        dismissButton = { TextButton(onClick = onCancel) { Text("Отмена") } }
    )
}

@Composable
private fun AudioPreview(uri: Uri) {
    val context = LocalContext.current
    val lifecycle = (LocalActivity.current as? androidx.lifecycle.LifecycleOwner)?.lifecycle
    var player by remember(uri) { mutableStateOf<MediaPlayer?>(null) }
    var playing by remember(uri) { mutableStateOf(false) }
    var failed by remember(uri) { mutableStateOf(false) }
    DisposableEffect(uri, lifecycle) {
        val media = MediaPlayer()
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE && playing) {
                media.pause()
                playing = false
            }
        }
        lifecycle?.addObserver(observer)
        runCatching {
            media.setDataSource(context, uri)
            media.setOnPreparedListener { player = it }
            media.setOnCompletionListener { playing = false }
            media.setOnErrorListener { _, _, _ ->
                failed = true
                playing = false
                player = null
                true
            }
            media.prepareAsync()
        }.onFailure { failed = true }
        onDispose {
            lifecycle?.removeObserver(observer)
            media.release()
        }
    }

    when {
        failed -> Text("Предпросмотр аудио недоступен")
        player == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
        else -> OutlinedButton(onClick = {
            player?.let {
                if (playing) it.pause() else it.start()
                playing = !playing
            }
        }) { Text(if (playing) "Пауза" else "Прослушать") }
    }
}

@SuppressLint("MissingPermission")
@Suppress("DEPRECATION")
private suspend fun currentCoarseLocation(context: Context): Location? {
    if (context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) != PackageManager.PERMISSION_GRANTED) return null
    val manager = context.getSystemService(LocationManager::class.java) ?: return null
    val provider = listOf("fused", LocationManager.NETWORK_PROVIDER).firstOrNull {
        runCatching { manager.isProviderEnabled(it) }.getOrDefault(false)
    } ?: return null
    return withTimeoutOrNull(12_000) {
        suspendCancellableCoroutine { continuation ->
            val listener = object : LocationListener {
                override fun onLocationChanged(location: Location) {
                    runCatching { manager.removeUpdates(this) }
                    val age = SystemClock.elapsedRealtimeNanos() - location.elapsedRealtimeNanos
                    if (continuation.isActive) continuation.resume(location.takeIf { age in 0..30_000_000_000L })
                }

                @Deprecated("Required by LocationListener on Android 8 and 9")
                override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
                override fun onProviderEnabled(provider: String) = Unit
                override fun onProviderDisabled(provider: String) {
                    runCatching { manager.removeUpdates(this) }
                    if (continuation.isActive) continuation.resume(null)
                }
            }
            continuation.invokeOnCancellation { runCatching { manager.removeUpdates(listener) } }
            runCatching { manager.requestSingleUpdate(provider, listener, Looper.getMainLooper()) }
                .onFailure { if (continuation.isActive) continuation.resume(null) }
        }
    }
}
