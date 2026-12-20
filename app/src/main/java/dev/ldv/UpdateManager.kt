package dev.ldv

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.URI
import java.net.URL
import java.security.MessageDigest
import java.util.UUID
import javax.net.ssl.HttpsURLConnection

internal data class UpdateState(
    val phase: String = "idle",
    val current: String = "",
    val latest: String = "",
    val notes: String = "",
    val bytes: Long = 0,
    val size: Long = 0,
    val error: String = ""
)

internal object UpdateManager {
    private const val RELEASE_URL = "https://api.github.com/repos/KROU4/iskra-android/releases/latest"
    private const val CHECK_INTERVAL_MS = 6L * 60 * 60 * 1000
    private const val CHECK_TIMEOUT_MS = 30_000L
    private const val DOWNLOAD_TIMEOUT_MS = 15L * 60 * 1000
    private const val MAX_RELEASE_BYTES = 1024 * 1024
    private const val APK_MIME = "application/vnd.android.package-archive"
    private val redirectCodes = setOf(301, 302, 303, 307, 308)
    private val cachePrefix = "iskra-${UUID.randomUUID()}-"
    private val cacheName = Regex("iskra-[0-9a-f-]{36}-[0-9a-f-]{36}\\.apk")

    private val scope = CoroutineScope(Dispatchers.Main)
    private val status = mutableStateOf(UpdateState())
    val state: State<UpdateState> = status
    private var operation: Job? = null
    private var release: Release? = null
    private var downloaded: File? = null
    private var restored = false

    private data class Release(val version: String, val url: String, val digest: String, val size: Long, val notes: String)
    private class UpdateException(message: String) : IOException(message)

    fun check(context: Context, manual: Boolean) {
        if (operation?.isActive == true) return
        val app = context.applicationContext
        val current = status.value.current.ifEmpty {
            runCatching { installedPackage(app).versionName.orEmpty() }.getOrDefault("")
        }
        val preferences = preferences(app)
        if (!restored && current.isNotEmpty()) restore(app, preferences, current)
        if (!manual && status.value.phase == "ready") return
        val now = System.currentTimeMillis()
        val lastCheck = preferences.getLong("last_check_ms", 0)
        status.value = status.value.copy(current = current)
        if (!manual && now - lastCheck in 0L until CHECK_INTERVAL_MS) return
        preferences.edit().putLong("last_check_ms", now).apply()

        val previous = status.value
        status.value = previous.copy(phase = "checking", error = "")
        operation = scope.launch {
            try {
                val latest = withContext(Dispatchers.IO) { findRelease(current) }
                if (latest?.copy(notes = "") != release?.copy(notes = "")) {
                    downloaded?.delete()
                    downloaded = null
                }
                release = latest
                status.value = if (latest == null) UpdateState(phase = "current", current = current)
                    else releaseState(current, latest)
                save(preferences)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                status.value = previous.copy(
                    phase = if (downloaded?.isFile == true) "ready" else "error",
                    error = error.messageForUser("Не удалось проверить обновление.")
                )
            }
        }
    }

    fun download(context: Context) {
        val target = release ?: return
        val previous = status.value
        if (operation?.isActive == true || previous.phase !in setOf("available", "error")) return
        val app = context.applicationContext
        val directory = File(app.cacheDir, "updates")
        val temporary = File(directory, "$cachePrefix${UUID.randomUUID()}.apk")
        status.value = previous.copy(phase = "downloading", bytes = 0, error = "")
        operation = scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    if (!directory.isDirectory && !directory.mkdirs() && !directory.isDirectory) {
                        throw UpdateException("Не удалось создать папку для обновления.")
                    }
                    directory.listFiles { _, name -> cacheName.matches(name) && !name.startsWith(cachePrefix) }
                        ?.forEach { it.delete() }
                    downloadApk(target, temporary) { bytes ->
                        withContext(Dispatchers.Main) { status.value = status.value.copy(bytes = bytes) }
                    }
                    verifyArchive(app, target, temporary)
                }
                downloaded = temporary
                status.value = releaseState(previous.current, target)
                save(preferences(app))
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                status.value = previous.copy(
                    phase = "error",
                    bytes = 0,
                    error = error.messageForUser("Не удалось скачать обновление.")
                )
            } finally {
                if (downloaded != temporary) {
                    withContext(NonCancellable + Dispatchers.IO) { temporary.delete() }
                }
            }
        }
    }

    fun cancel() {
        if (status.value.phase != "downloading") return
        operation?.cancel()
        status.value = status.value.copy(phase = "available", bytes = 0, error = "")
    }

    fun install(activity: Activity) {
        val target = release ?: return
        val apk = downloaded ?: return
        if (operation?.isActive == true || status.value.phase != "ready") return
        status.value = status.value.copy(error = "")
        operation = scope.launch {
            try {
                if (!activity.packageManager.canRequestPackageInstalls()) {
                    activity.startActivity(
                        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.fromParts("package", activity.packageName, null))
                    )
                    return@launch
                }
                try {
                    withContext(Dispatchers.IO) {
                        verifyDigest(target, apk)
                        verifyArchive(activity.applicationContext, target, apk)
                    }
                } catch (error: CancellationException) {
                    throw error
                } catch (error: Exception) {
                    downloaded = null
                    apk.delete()
                    status.value = status.value.copy(
                        phase = "error", bytes = 0,
                        error = error.messageForUser("Не удалось проверить скачанный APK. Скачайте его снова.")
                    )
                    save(preferences(activity))
                    return@launch
                }
                if (activity.isFinishing || activity.isDestroyed) return@launch
                val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.updates", apk)
                activity.startActivity(
                    Intent(Intent.ACTION_VIEW).setDataAndType(uri, APK_MIME)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                )
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                status.value = status.value.copy(error = "Не удалось открыть системный установщик или настройки.")
            }
        }
    }

    private suspend fun findRelease(current: String): Release? {
        val deadline = SystemClock.elapsedRealtime() + CHECK_TIMEOUT_MS
        val connection = connect(RELEASE_URL)
        val body = try {
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            connection.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            requireOk(connection.responseCode)
            connection.inputStream.use { input ->
                val buffer = ByteArray(8192)
                val output = ByteArrayOutputStream()
                while (true) {
                    checkDeadline(deadline)
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (output.size() + count > MAX_RELEASE_BYTES) {
                        throw UpdateException("GitHub вернул слишком большой ответ.")
                    }
                    output.write(buffer, 0, count)
                }
                output.toString(Charsets.UTF_8.name())
            }
        } finally {
            connection.disconnect()
        }
        val metadata = JSONObject(body)
        val tag = metadata.optString("tag_name")
        val version = tag.removePrefix("v")
        if (metadata.optBoolean("draft", true) || metadata.optBoolean("prerelease", true) ||
            !tag.startsWith("v") || !isStableVersion(version) || !isStableVersion(current)
        ) {
            throw UpdateException("GitHub вернул неподдерживаемую версию обновления.")
        }
        if (!isNewerVersion(tag, current)) return null
        val assets = metadata.optJSONArray("assets") ?: throw UpdateException("В релизе отсутствует APK Искры.")
        for (index in 0 until assets.length()) {
            val asset = assets.optJSONObject(index) ?: continue
            val name = asset.optString("name")
            if (name != "Iskra-$version.apk") continue
            val url = asset.optString("browser_download_url")
            val digest = asset.optString("digest")
            val size = asset.optLong("size")
            if (!validAsset(tag, name, url, digest, size)) {
                throw UpdateException("GitHub вернул неверные данные APK или контрольную сумму.")
            }
            val notes = if (metadata.isNull("body")) "" else metadata.optString("body").take(12_000)
            return Release(version, url, digest.lowercase(), size, notes)
        }
        throw UpdateException("В релизе отсутствует APK Искры.")
    }

    private suspend fun downloadApk(target: Release, file: File, progress: suspend (Long) -> Unit) {
        val deadline = SystemClock.elapsedRealtime() + DOWNLOAD_TIMEOUT_MS
        var url = target.url
        repeat(6) {
            checkDeadline(deadline)
            if (!trustedDownloadUrl(url)) throw UpdateException("GitHub перенаправил скачивание на недоверенный адрес.")
            val connection = connect(url)
            try {
                val response = connection.responseCode
                if (response in redirectCodes) {
                    val location = connection.getHeaderField("Location")
                        ?: throw UpdateException("GitHub не указал адрес для скачивания.")
                    url = URI(url).resolve(location).toString()
                    return@repeat
                }
                requireOk(response)
                if (connection.contentLengthLong >= 0 && connection.contentLengthLong != target.size) {
                    throw UpdateException("Размер APK отличается от указанного в релизе.")
                }
                val digest = MessageDigest.getInstance("SHA-256")
                var bytes = 0L
                var lastProgress = 0L
                connection.inputStream.use { input ->
                    file.outputStream().buffered().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            checkDeadline(deadline)
                            val count = input.read(buffer)
                            if (count < 0) break
                            bytes += count
                            if (bytes > target.size) throw UpdateException("Размер APK превышает указанный в релизе.")
                            digest.update(buffer, 0, count)
                            output.write(buffer, 0, count)
                            val now = SystemClock.elapsedRealtime()
                            if (now - lastProgress >= 100 || bytes == target.size) {
                                progress(bytes)
                                lastProgress = now
                            }
                        }
                    }
                }
                if (bytes != target.size) throw UpdateException("APK скачался не полностью.")
                requireDigest(target, digest)
                return
            } finally {
                connection.disconnect()
            }
        }
        throw UpdateException("GitHub выполнил слишком много перенаправлений.")
    }

    private suspend fun verifyDigest(target: Release, file: File) {
        if (!file.isFile || file.length() != target.size) {
            throw UpdateException("Файл обновления отсутствует или повреждён. Скачайте его снова.")
        }
        val digest = MessageDigest.getInstance("SHA-256")
        val coroutine = currentCoroutineContext()
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                coroutine.ensureActive()
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
            }
        }
        requireDigest(target, digest)
    }

    private fun requireDigest(target: Release, digest: MessageDigest) {
        if (!digest.digest().hex().equals(target.digest.removePrefix("sha256:"), ignoreCase = true)) {
            throw UpdateException("Контрольная сумма APK не совпадает. Скачайте обновление снова.")
        }
    }

    @Suppress("DEPRECATION")
    private fun verifyArchive(context: Context, target: Release, file: File) {
        val installed = installedPackage(context)
        val candidate = context.packageManager.getPackageArchiveInfo(file.absolutePath, signingFlags())
            ?: throw UpdateException("Android не смог прочитать скачанный APK.")
        if (candidate.versionName != target.version || !validUpgrade(
                installed.packageName, candidate.packageName, installed.code(), candidate.code(),
                installed.signers(), candidate.signers()
            )
        ) {
            throw UpdateException("Имя пакета, версия или подпись APK не подходят для обновления.")
        }
    }

    @Suppress("DEPRECATION")
    private fun installedPackage(context: Context): PackageInfo =
        context.packageManager.getPackageInfo(context.packageName, signingFlags())

    @Suppress("DEPRECATION")
    private fun signingFlags(): Int = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        PackageManager.GET_SIGNING_CERTIFICATES
    } else {
        PackageManager.GET_SIGNATURES
    }

    @Suppress("DEPRECATION")
    private fun PackageInfo.code(): Long =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) longVersionCode else versionCode.toLong()

    @Suppress("DEPRECATION")
    private fun PackageInfo.signers(): Set<String> {
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            signingInfo?.apkContentsSigners
        } else {
            this.signatures
        }
        val digest = MessageDigest.getInstance("SHA-256")
        return signatures.orEmpty().map { digest.digest(it.toByteArray()).hex() }.toSet()
    }

    private fun ByteArray.hex(): String = joinToString("") { "%02x".format(it.toInt() and 0xff) }

    private fun connect(url: String): HttpsURLConnection = (URL(url).openConnection() as HttpsURLConnection).apply {
        instanceFollowRedirects = false
        connectTimeout = 10_000
        readTimeout = 15_000
        useCaches = false
        setRequestProperty("Accept-Encoding", "identity")
        setRequestProperty("User-Agent", "Iskra-Android")
    }

    private suspend fun checkDeadline(deadline: Long) {
        currentCoroutineContext().ensureActive()
        if (SystemClock.elapsedRealtime() >= deadline) throw UpdateException("Истекло время ожидания ответа GitHub.")
    }

    private fun requireOk(code: Int) {
        when (code) {
            200 -> return
            403, 429 -> throw UpdateException("GitHub ограничил запросы. Повторите попытку позже.")
            else -> throw UpdateException("GitHub вернул ошибку HTTP $code.")
        }
    }

    private fun preferences(context: Context): SharedPreferences =
        context.getSharedPreferences("updates", Context.MODE_PRIVATE)

    private fun restore(context: Context, preferences: SharedPreferences, current: String) {
        restored = true
        val cached = preferences.getString("release", null)?.let { json ->
            runCatching {
                val metadata = JSONObject(json)
                Release(
                    metadata.getString("version"), metadata.getString("url"), metadata.getString("digest"),
                    metadata.getLong("size"), metadata.getString("notes")
                )
            }.getOrNull()
        }?.takeIf {
            validAsset("v${it.version}", "Iskra-${it.version}.apk", it.url, it.digest, it.size)
        }
        val apk = preferences.getString("ready_file", null)?.takeIf { cacheName.matches(it) }?.let {
            File(File(context.cacheDir, "updates"), it)
        }
        if (cached != null && isNewerVersion("v${cached.version}", current)) {
            release = cached
            downloaded = apk?.takeIf { it.isFile && it.length() == cached.size }
            if (apk != downloaded) apk?.delete()
            status.value = releaseState(current, cached)
        } else {
            apk?.delete()
            val phase = if (cached?.version == current || preferences.getString("checked_current", null) == current) {
                "current"
            } else {
                "idle"
            }
            status.value = UpdateState(phase = phase, current = current)
        }
        save(preferences)
    }

    private fun save(preferences: SharedPreferences) {
        val metadata = release?.let {
            JSONObject().put("version", it.version).put("url", it.url).put("digest", it.digest)
                .put("size", it.size).put("notes", it.notes).toString()
        }
        preferences.edit().putString("release", metadata).putString("ready_file", downloaded?.name)
            .putString("checked_current", status.value.current.takeIf { status.value.phase == "current" }).apply()
    }

    private fun releaseState(current: String, latest: Release): UpdateState {
        val ready = downloaded?.isFile == true
        return UpdateState(
            phase = if (ready) "ready" else "available", current = current, latest = latest.version,
            notes = latest.notes, bytes = if (ready) latest.size else 0, size = latest.size
        )
    }

    private fun Exception.messageForUser(fallback: String): String = when (this) {
        is UpdateException -> message ?: fallback
        is java.net.SocketTimeoutException -> "Истекло время ожидания ответа GitHub."
        is java.net.UnknownHostException, is java.net.ConnectException -> "Не удалось подключиться к GitHub."
        else -> fallback
    }
}
