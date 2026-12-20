package dev.ldv

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import java.io.File
import java.util.Locale
import java.util.concurrent.Executors

class Telegram(context: Context, private val emit: (Screen) -> Unit) {
    private val app = context.applicationContext as android.app.Application
    private val prefs = app.getSharedPreferences("telegram", Context.MODE_PRIVATE)
    private val main = Handler(Looper.getMainLooper())
    private val directory = File(app.noBackupFilesDir, "telegram")
    private var screen = Screen()
    private var client: Client? = null
    private var generation = 0
    private var auth: TdApi.AuthorizationState? = null
    private var apiId = 0
    private var apiHash = ""
    private var chatId = 0L
    private var signingOut = false
    private var loading = false
    private var historyVersion = 0L
    private val messages = mutableMapOf<Long, TdApi.Message>()
    private val paths = mutableMapOf<Int, String>()
    private val downloads = mutableSetOf<Int>()
    private val failedDownloads = mutableSetOf<Int>()
    private var submittedCard: Long? = null
    private var submittedMessage: Long? = null
    private var submittedFile: File? = null
    private var submittedError: String? = null
    private val mediaIo = Executors.newSingleThreadExecutor()
    private var sending = false
    private var dirty = false
    private var cardReady = false
    private var displayedFiles = emptyList<Int>()

    private val publishUpdate = Runnable {
        dirty = false
        showCard()
    }

    init {
        main.post {
            val id = prefs.getInt("api_id", 0)
            val hash = prefs.getString("api_hash", "").orEmpty()
            if (id > 0 && hash.isNotBlank()) start(id, hash)
        }
    }

    fun login(id: Int, hash: String) {
        main.post {
            if (screen.step != "keys" || screen.busy) return@post
            val key = hash.trim()
            if (id <= 0 || !key.matches(Regex("[0-9a-fA-F]{32}"))) {
                publish(screen.copy(error = "Введите API ID и API Hash из my.telegram.org."))
                return@post
            }
            val active = client
            if (active == null) {
                start(id, key)
            } else if (auth is TdApi.AuthorizationStateWaitTdlibParameters) {
                apiId = id
                apiHash = key
                configure()
            }
        }
    }

    fun answer(value: String) {
        main.post {
            if (screen.busy || value.isBlank()) return@post
            val state = auth
            val request = when (state) {
                is TdApi.AuthorizationStateWaitPhoneNumber ->
                    TdApi.SetAuthenticationPhoneNumber(value.trim(), null)
                is TdApi.AuthorizationStateWaitCode -> TdApi.CheckAuthenticationCode(value.trim())
                is TdApi.AuthorizationStateWaitPassword -> TdApi.CheckAuthenticationPassword(value)
                is TdApi.AuthorizationStateWaitEmailAddress -> TdApi.SetAuthenticationEmailAddress(value.trim())
                is TdApi.AuthorizationStateWaitEmailCode ->
                    TdApi.CheckAuthenticationEmailCode(TdApi.EmailAddressAuthenticationCode(value.trim()))
                else -> return@post
            }
            publish(screen.copy(busy = true, error = ""))
            request(request) { result ->
                if (state === auth && result is TdApi.Error) {
                    publish(screen.copy(busy = false, error = message(result)))
                }
            }
        }
    }

    fun refresh() {
        main.post {
            if (auth !is TdApi.AuthorizationStateReady || loading || signingOut || sending) return@post
            failedDownloads.clear()
            loadHistory()
        }
    }

    fun send(value: String, expected: Long) {
        main.post {
            val card = actionCard(expected) ?: return@post
            if (value.isBlank() || value.length > 4096 ||
                (card.swipe && value !in card.buttons) || (card.id == 0L && value != "/start")
            ) return@post
            submit(TdApi.InputMessageText(TdApi.FormattedText(value, emptyArray()), null, false), expected)
        }
    }

    fun sendLocation(latitude: Double, longitude: Double, expected: Long) {
        main.post {
            val card = actionCard(expected) ?: return@post
            if (card.id == 0L || card.swipe || card.locationButton == null) return@post
            if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0) {
                showCard("Не удалось получить корректные координаты.")
                return@post
            }
            val location = TdApi.Location(latitude, longitude, 0.0)
            submit(TdApi.InputMessageLocation(location), expected, "Не удалось отправить геопозицию.")
        }
    }

    fun sendMedia(uri: Uri, expected: Long) {
        main.post {
            val card = actionCard(expected) ?: return@post
            if (card.id == 0L || card.swipe) return@post
            if (uri.scheme != "content") {
                showCard("Выберите файл через системное окно Android.")
                return@post
            }
            val current = generation
            val version = historyVersion
            sending = true
            showCard("")
            mediaIo.execute {
                val prepared: Result<PreparedMedia> = try {
                    Result.success(prepareMedia(uri))
                } catch (error: Exception) {
                    Result.failure(error)
                }
                main.post ready@{
                    val media = prepared.getOrNull()
                    if (current != generation) {
                        deleteMedia(media?.file)
                        return@ready
                    }
                    sending = false
                    if (version != historyVersion || actionCard(expected)?.swipe != false) {
                        deleteMedia(media?.file)
                        showCard("Сообщение бота изменилось. Выберите файл заново.")
                    } else if (media == null) {
                        val error = prepared.exceptionOrNull() as? MediaError
                        showCard(error?.message ?: "Не удалось прочитать выбранный файл.")
                    } else {
                        submittedFile = media.file
                        submit(media.content, expected, "Не удалось отправить медиа в Telegram.")
                    }
                }
            }
        }
    }

    private fun actionCard(expected: Long): Card? {
        if (auth !is TdApi.AuthorizationStateReady || chatId == 0L || loading ||
            dirty || signingOut || sending || submittedCard == expected ||
            submittedMessage != null || !cardReady
        ) return null
        return screen.card?.takeIf { it.id == expected }
    }

    private fun submit(content: TdApi.InputMessageContent, expected: Long, error: String? = null) {
        submittedCard = expected
        submittedError = error
        sending = true
        showCard("")
        request(TdApi.SendMessage(chatId, null, null, null, null, content)) { result ->
            sending = false
            when (result) {
                is TdApi.Message -> {
                    if (result.sendingState is TdApi.MessageSendingStateFailed) {
                        submissionFailed(error ?: "Не удалось отправить сообщение.")
                    } else {
                        if (result.sendingState != null) {
                            submittedMessage = result.id
                        } else {
                            submittedError = null
                            releaseSubmittedFile()
                            track(result)
                        }
                        showCard()
                    }
                }
                is TdApi.Error -> submissionFailed(error ?: message(result))
                else -> submissionFailed(error ?: "Не удалось отправить сообщение.")
            }
        }
    }

    private fun prepareMedia(uri: Uri): PreparedMedia {
        val resolver = app.contentResolver
        val reportedType = resolver.getType(uri)?.lowercase(Locale.ROOT)
        val mimeTypes = MimeTypeMap.getSingleton()
        val mime = if (reportedType.isNullOrBlank() || reportedType == "application/octet-stream") {
            resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (!it.moveToFirst()) null else {
                    val extension = it.getString(0).orEmpty().substringAfterLast('.', "").lowercase(Locale.ROOT)
                    mimeTypes.getMimeTypeFromExtension(extension)
                }
            }.orEmpty()
        } else reportedType
        val photo = mime.startsWith("image/")
        val video = mime.startsWith("video/")
        val audio = mime.startsWith("audio/") || mime == "application/ogg"
        if (!photo && !video && !audio) throw MediaError("Выберите фото, видео или аудиофайл.")
        val extension = when (mime) {
            "audio/mp4", "audio/x-m4a" -> "m4a"
            "application/ogg", "audio/ogg", "audio/opus" -> "ogg"
            else -> mimeTypes.getExtensionFromMimeType(mime) ?: "bin"
        }
        val input = File.createTempFile("iskra-media-", ".$extension", app.cacheDir)
        var keepInput = false
        try {
            resolver.openInputStream(uri)?.use { source ->
                input.outputStream().use { output ->
                    val limit = if (photo) MAX_PHOTO_BYTES else MAX_MEDIA_BYTES
                    val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                    var size = 0L
                    while (true) {
                        val read = source.read(buffer)
                        if (read < 0) break
                        size += read
                        if (size > limit) {
                            val limitMb = limit / (1024 * 1024)
                            throw MediaError("Размер файла превышает $limitMb МБ.")
                        }
                        output.write(buffer, 0, read)
                    }
                    if (size == 0L) throw MediaError("Выбранный файл пуст.")
                }
            } ?: throw MediaError("Не удалось открыть выбранный файл.")
            if (photo) return preparePhoto(input)
            return PreparedMedia(input, prepareRecording(input, video)).also { keepInput = true }
        } finally {
            if (!keepInput) input.delete()
        }
    }

    private fun preparePhoto(input: File): PreparedMedia {
        val bitmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(input)) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.setTargetSampleSize(photoSample(info.size.width, info.size.height))
            }
        } else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(input.path, bounds)
            BitmapFactory.decodeFile(input.path, BitmapFactory.Options().apply {
                inSampleSize = photoSample(bounds.outWidth, bounds.outHeight)
            }) ?: throw MediaError("Не удалось открыть изображение.")
        }
        try {
            if (maxOf(bitmap.width, bitmap.height) > minOf(bitmap.width, bitmap.height) * 20L) {
                throw MediaError("Выберите фото с соотношением сторон до 20:1.")
            }
            val output = File.createTempFile("iskra-photo-", ".jpg", app.cacheDir)
            var keepOutput = false
            try {
                val encoded = output.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 90, it) }
                if (!encoded || output.length() > MAX_PHOTO_BYTES) {
                    throw MediaError("Не удалось подготовить фото для Telegram.")
                }
                val photo = TdApi.InputPhoto(TdApi.InputFileLocal(output.path), null, null, intArrayOf(),
                    bitmap.width, bitmap.height)
                return PreparedMedia(output, TdApi.InputMessagePhoto(photo, null, false, null, false))
                    .also { keepOutput = true }
            } finally {
                if (!keepOutput) output.delete()
            }
        } finally {
            bitmap.recycle()
        }
    }

    private fun photoSample(width: Int, height: Int): Int {
        var sample = 1
        while (maxOf(width, height) / sample > MAX_PHOTO_SIDE) sample *= 2
        return sample
    }

    private fun prepareRecording(input: File, video: Boolean): TdApi.InputMessageContent {
        val header = ByteArray(8)
        input.inputStream().use { it.read(header) }
        val format = MediaExtractor()
        try {
            format.setDataSource(input.path)
            val tracks = (0 until format.trackCount).map(format::getTrackFormat)
            val videoTrack = tracks.firstOrNull { it.getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true }
            val track = if (video) videoTrack else
                tracks.firstOrNull { it.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
            if (track == null || (!video && videoTrack != null)) throw MediaError("Формат файла не совпадает с выбранным типом медиа.")
            val codec = track.getString(MediaFormat.KEY_MIME)
            val seconds = if (track.containsKey(MediaFormat.KEY_DURATION)) {
                (track.getLong(MediaFormat.KEY_DURATION) / 1_000_000L).coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
            } else 0
            val file = TdApi.InputFileLocal(input.path)
            if (video) {
                if (header.decodeToString(4, 8) != "ftyp" || codec != MediaFormat.MIMETYPE_VIDEO_AVC) {
                    throw MediaError("Выберите видео в формате MP4 с кодеком H.264.")
                }
                val width = track.getInteger(MediaFormat.KEY_WIDTH)
                val height = track.getInteger(MediaFormat.KEY_HEIGHT)
                val rotation = if (track.containsKey(MediaFormat.KEY_ROTATION)) track.getInteger(MediaFormat.KEY_ROTATION) else 0
                val rotated = rotation % 180 != 0
                val recording = TdApi.InputVideo(file, null, null, 0, intArrayOf(), seconds,
                    if (rotated) height else width, if (rotated) width else height, false)
                return TdApi.InputMessageVideo(recording, null, false, null, false)
            }
            val monoOpus = header.decodeToString(0, 4) == "OggS" && codec == MediaFormat.MIMETYPE_AUDIO_OPUS &&
                track.containsKey(MediaFormat.KEY_CHANNEL_COUNT) && track.getInteger(MediaFormat.KEY_CHANNEL_COUNT) == 1
            return if (monoOpus) {
                TdApi.InputMessageVoiceNote(TdApi.InputVoiceNote(file, seconds, byteArrayOf()), null, null)
            } else {
                TdApi.InputMessageAudio(TdApi.InputAudio(file, null, seconds, "", ""), null)
            }
        } finally {
            format.release()
        }
    }

    fun logout() {
        main.post {
            if (signingOut || client == null) return@post
            signingOut = true
            val state = auth
            publish(screen.copy(busy = true, error = ""))
            val command = if (state is TdApi.AuthorizationStateWaitTdlibParameters) TdApi.Close() else TdApi.LogOut()
            request(command) { result ->
                if (result is TdApi.Error) {
                    signingOut = false
                    publish(screen.copy(busy = false, error = message(result)))
                }
            }
        }
    }

    private fun start(id: Int, hash: String) {
        apiId = id
        apiHash = hash
        val current = ++generation
        publish(Screen(busy = true, hint = "Подключение к Telegram…"))
        try {
            Client.execute(TdApi.SetLogVerbosityLevel(0))
            Client.execute(TdApi.SetLogStream(TdApi.LogStreamEmpty()))
            client = Client.create({ update ->
                main.post { if (generation == current) handle(update) }
            }, null, null)
        } catch (_: LinkageError) {
            publish(Screen(error = "TDLib недоступна на этом устройстве."))
        } catch (_: Exception) {
            publish(Screen(error = "Не удалось запустить TDLib."))
        }
    }

    private fun configure() {
        publish(Screen(busy = true, hint = "Подключение к Telegram…"))
        val language = Locale.getDefault().language.ifBlank { "ru" }
        request(TdApi.SetTdlibParameters(
            false, directory.absolutePath, "", byteArrayOf(),
            true, true, true, false, apiId, apiHash,
            language, Build.MODEL, Build.VERSION.RELEASE, "1.0"
        )) { result ->
            when (result) {
                is TdApi.Ok -> if (!signingOut) {
                    prefs.edit().putInt("api_id", apiId).putString("api_hash", apiHash).apply()
                }
                is TdApi.Error -> publish(Screen(error = message(result)))
            }
        }
    }

    private fun handle(update: TdApi.Object) {
        when (update) {
            is TdApi.UpdateAuthorizationState -> authorization(update.authorizationState)
            is TdApi.UpdateNewMessage -> track(update.message)
            is TdApi.UpdateMessageContent -> if (update.chatId == chatId) {
                messages[update.messageId]?.let { it.content = update.newContent }
                changed()
            }
            is TdApi.UpdateMessageEdited -> if (update.chatId == chatId) {
                messages[update.messageId]?.let { it.replyMarkup = update.replyMarkup }
                changed()
            }
            is TdApi.UpdateDeleteMessages -> if (update.chatId == chatId && !update.fromCache) {
                update.messageIds.forEach { messages.remove(it) }
                changed()
            }
            is TdApi.UpdateMessageSendSucceeded -> if (update.message.chatId == chatId) {
                messages.remove(update.oldMessageId)
                if (submittedMessage == update.oldMessageId) {
                    submittedMessage = null
                    submittedError = null
                    releaseSubmittedFile()
                }
                track(update.message)
            }
            is TdApi.UpdateMessageSendFailed -> if (update.message.chatId == chatId) {
                messages.remove(update.oldMessageId)
                if (submittedMessage == update.oldMessageId) {
                    submissionFailed(submittedError ?: message(update.error))
                }
            }
            is TdApi.UpdateFile -> if (update.file.id in displayedFiles && rememberPath(update.file)) {
                failedDownloads.remove(update.file.id)
                showCard()
            }
        }
    }

    private fun authorization(state: TdApi.AuthorizationState) {
        auth = state
        when (state) {
            is TdApi.AuthorizationStateWaitTdlibParameters -> configure()
            is TdApi.AuthorizationStateWaitPhoneNumber -> publish(Screen(step = "phone", hint = "Номер телефона с кодом страны"))
            is TdApi.AuthorizationStateWaitCode -> publish(Screen(step = "code", hint = "Код подтверждения Telegram"))
            is TdApi.AuthorizationStateWaitPassword -> publish(Screen(step = "password", hint = state.passwordHint.orEmpty()))
            is TdApi.AuthorizationStateWaitEmailAddress -> publish(Screen(step = "email", hint = "Адрес электронной почты"))
            is TdApi.AuthorizationStateWaitEmailCode -> publish(Screen(step = "emailCode", hint = "Код из письма Telegram"))
            is TdApi.AuthorizationStateReady -> loadHistory()
            is TdApi.AuthorizationStateLoggingOut, is TdApi.AuthorizationStateClosing -> {
                publish(screen.copy(busy = true))
            }
            is TdApi.AuthorizationStateClosed -> reset()
            else -> publish(Screen(step = "unsupported", error = "Этот способ входа откройте в официальном Telegram."))
        }
    }

    private fun reset() {
        generation += 1
        client = null
        auth = null
        if (signingOut) prefs.edit().remove("api_id").remove("api_hash").apply()
        apiId = 0
        apiHash = ""
        chatId = 0
        signingOut = false
        loading = false
        sending = false
        submittedCard = null
        submittedMessage = null
        submittedError = null
        releaseSubmittedFile()
        dirty = false
        cardReady = false
        displayedFiles = emptyList()
        main.removeCallbacks(publishUpdate)
        messages.clear()
        downloads.clear()
        failedDownloads.clear()
        paths.clear()
        publish(Screen())
    }

    private fun loadHistory() {
        loading = true
        showCard()
        if (chatId != 0L) {
            history(chatId, historyVersion)
            return
        }
        request(TdApi.SearchPublicChat("leomatchbot")) { result ->
            if (result is TdApi.Chat && result.type is TdApi.ChatTypePrivate) {
                chatId = result.id
                history(chatId, historyVersion)
            } else {
                finishHistory(if (result is TdApi.Error) message(result) else "Чат @leomatchbot недоступен.")
            }
        }
    }

    private fun history(
        id: Long,
        version: Long,
        page: MutableMap<Long, TdApi.Message> = mutableMapOf(),
    ) {
        val from = page.keys.minOrNull() ?: 0L
        request(TdApi.GetChatHistory(id, from, 0, HISTORY_LIMIT, false)) { result ->
            when (result) {
                is TdApi.Messages -> {
                    if (historyVersion != version) {
                        history(id, historyVersion)
                    } else {
                        val size = page.size
                        result.messages.filter { it.chatId == id }.forEach { page[it.id] = it }
                        if (page.size > size && page.size < HISTORY_LIMIT && needsHistory(page.values)) {
                            history(id, version, page)
                        } else {
                            messages.clear()
                            page.values.sortedByDescending { it.id }.take(HISTORY_LIMIT)
                                .forEach { messages[it.id] = it }
                            finishHistory()
                        }
                    }
                }
                is TdApi.Error -> finishHistory(message(result))
                else -> finishHistory("Не удалось загрузить историю.")
            }
        }
    }

    private fun needsHistory(page: Collection<TdApi.Message>): Boolean {
        val ordered = page.filterNot { it.sendingState is TdApi.MessageSendingStateFailed }.sortedByDescending { it.id }
        val latest = ordered.firstOrNull() ?: return true
        if (latest.isOutgoing) return false
        if (latest.mediaAlbumId != 0L && page.minByOrNull { it.id }?.mediaAlbumId == latest.mediaAlbumId) return true
        val text = (latest.content as? TdApi.MessageText)?.text?.text.orEmpty()
        if (isProfileMenu(text)) {
            val oldest = ordered.last()
            val reachedRequest = ordered.any { it.isOutgoing }
            val mayHaveEarlierAlbumItems = oldest.mediaAlbumId != 0L
            if (!reachedRequest || mayHaveEarlierAlbumItems) return true
        }
        return ordered.none {
            !it.isOutgoing && (it.replyMarkup is TdApi.ReplyMarkupShowKeyboard ||
                it.replyMarkup is TdApi.ReplyMarkupRemoveKeyboard)
        }
    }

    private fun finishHistory(error: String = "") {
        loading = false
        dirty = false
        main.removeCallbacks(publishUpdate)
        showCard(error)
    }

    private fun track(message: TdApi.Message) {
        if (chatId == 0L || message.chatId != chatId || message.sendingState != null) return
        messages[message.id] = message
        if (messages.size > HISTORY_LIMIT) messages.keys.minOrNull()?.let { messages.remove(it) }
        changed()
    }

    private fun changed() {
        historyVersion += 1
        dirty = true
        if (screen.step == "ready" && !screen.busy) publish(screen.copy(busy = true))
        main.removeCallbacks(publishUpdate)
        main.postDelayed(publishUpdate, 250)
    }

    private fun showCard(error: String? = null) {
        if (auth !is TdApi.AuthorizationStateReady || signingOut) return
        val entries = messages.values.sortedByDescending { it.id }.take(HISTORY_LIMIT)
            .filterNot { it.sendingState is TdApi.MessageSendingStateFailed }.map(::entry)
        val parsed = parseHistory(entries)
        displayedFiles = parsed?.files.orEmpty().distinct()
        cardReady = false
        val card = parsed?.let {
            val submitted = submittedCard == it.id
            val files = displayedFiles
            val media = files.mapNotNull { fileId ->
                paths[fileId]?.takeIf { path -> File(path).isFile } ?: run {
                    paths.remove(fileId)
                    null
                }
            }
            if (!loading) (files - paths.keys).forEach(::download)
            cardReady = media.size == files.size && !submitted
            Card(it.id, it.text, media, if (cardReady) it.buttons else emptyList(), it.swipe,
                locationButton = it.locationButton.takeIf { cardReady },
                hasInline = it.hasInline,
                profileText = it.profileText)
        } ?: if (!loading && chatId != 0L && entries.isEmpty() && error.isNullOrEmpty()) {
            cardReady = submittedCard != 0L
            Card(0L, "Откройте @leomatchbot", emptyList(),
                if (submittedCard == 0L) emptyList() else listOf("/start"), false)
        } else null
        val nextError = error ?: if (screen.step == "ready") screen.error else ""
        publish(Screen(step = "ready", hint = if (card == null && !loading) "Ожидаем сообщение от @leomatchbot" else "",
            busy = loading || sending || dirty || displayedFiles.any { it in downloads && it !in paths },
            error = nextError, card = card))
    }

    private fun entry(message: TdApi.Message): Entry {
        val (text, file) = when (val content = message.content) {
            is TdApi.MessageText -> content.text.text to null
            is TdApi.MessagePhoto -> content.caption.text to
                (content.video?.video ?: content.photo.sizes.maxByOrNull { it.width.toLong() * it.height }?.photo)
            is TdApi.MessageVideo -> content.caption.text to content.video.video
            is TdApi.MessageAnimation -> content.caption.text to content.animation.animation
            else -> "" to null
        }
        val markup = message.replyMarkup
        val keys = (markup as? TdApi.ReplyMarkupShowKeyboard)?.rows.orEmpty().flatMap { it.asList() }
        val buttons = keys.filter { it.type is TdApi.KeyboardButtonTypeText }.map { it.text }
        val locationButton = keys.firstOrNull { it.type is TdApi.KeyboardButtonTypeRequestLocation }?.text
        file?.let(::rememberPath)
        return Entry(message.id, text, listOfNotNull(file?.id), buttons, message.isOutgoing, message.mediaAlbumId,
            locationButton = locationButton,
            hasInline = markup is TdApi.ReplyMarkupInlineKeyboard && markup.rows.any { it.isNotEmpty() },
            keyboardChanged = markup is TdApi.ReplyMarkupShowKeyboard || markup is TdApi.ReplyMarkupRemoveKeyboard)
    }

    private fun download(id: Int) {
        if (id in failedDownloads || !downloads.add(id)) return
        request(TdApi.DownloadFile(id, 20, 0, 0, true)) { result ->
            downloads.remove(id)
            if (result is TdApi.File && (rememberPath(result) || id in paths)) {
                showCard()
            } else {
                failedDownloads.add(id)
                if (id in displayedFiles) {
                    val error = if (result is TdApi.Error) message(result) else "Не удалось загрузить медиа."
                    showCard(error)
                }
            }
        }
    }

    private fun rememberPath(file: TdApi.File): Boolean {
        val local = file.local ?: return false
        if (!local.isDownloadingCompleted || local.path.isBlank() || !File(local.path).isFile) return false
        return paths.put(file.id, local.path) != local.path
    }

    private fun submissionFailed(error: String) {
        submittedCard = null
        submittedMessage = null
        submittedError = null
        releaseSubmittedFile()
        showCard(error)
    }

    private fun releaseSubmittedFile() {
        deleteMedia(submittedFile)
        submittedFile = null
    }

    private fun deleteMedia(file: File?) {
        if (file != null) mediaIo.execute { file.delete() }
    }

    private fun request(query: TdApi.Function<*>, callback: (TdApi.Object) -> Unit) {
        val current = generation
        client?.send(query) { result ->
            main.post { if (current == generation) callback(result) }
        }
    }

    private fun publish(next: Screen) {
        if (screen == next) return
        screen = next
        emit(next)
    }

    private fun message(error: TdApi.Error): String = "Telegram: ${error.message} (${error.code})"

    private data class PreparedMedia(val file: File, val content: TdApi.InputMessageContent)

    private class MediaError(message: String) : Exception(message)

    private companion object {
        const val HISTORY_LIMIT = 40
        const val MAX_PHOTO_BYTES = 10L * 1024 * 1024
        const val MAX_MEDIA_BYTES = 100L * 1024 * 1024
        const val MAX_PHOTO_SIDE = 2048
    }
}
