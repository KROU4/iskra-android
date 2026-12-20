package dev.ldv

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.view.Surface
import android.view.TextureView
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private val Cream = Color(0xFFFFF8F5)
private val Paper = Color.White
private val Ink = Color(0xFF251D28)
private val Muted = Color(0xFF705D67)
private val Coral = Color(0xFFF34D68)
private val DeepCoral = Color(0xFFA52D4B)
private val Peach = Color(0xFFFFE7EC)
private val Line = Color(0xFFF1DCE2)
private const val BotUrl = "https://t.me/leomatchbot"
private val palette = lightColorScheme(
    primary = DeepCoral, onPrimary = Color.White, primaryContainer = Peach, onPrimaryContainer = Ink,
    secondary = Muted, background = Cream, onBackground = Ink, surface = Paper, onSurface = Ink,
    surfaceVariant = Peach, onSurfaceVariant = Muted, outline = Muted, outlineVariant = Line
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val settings = IskraPreferences(this)
        var preferences by mutableStateOf(settings.load())
        applyPrivacy(preferences.secureScreen)
        Session.init(applicationContext)
        setContent {
            MaterialTheme(colorScheme = palette) {
                val screen by Session.state
                IskraApp(screen, preferences) { updated ->
                    settings.save(updated)
                    applyPrivacy(updated.secureScreen)
                    preferences = updated
                }
            }
        }
    }

    private fun applyPrivacy(secure: Boolean) {
        val flag = WindowManager.LayoutParams.FLAG_SECURE
        if (secure) window.addFlags(flag) else window.clearFlags(flag)
    }
}

@Composable
private fun IskraApp(screen: Screen, preferences: Preferences, onPreferencesChanged: (Preferences) -> Unit) {
    val context = LocalContext.current
    val telegram = Session.tg
    val openBot = { context.openLink(BotUrl) }
    var showLogout by remember { mutableStateOf(false) }
    var showSettings by rememberSaveable { mutableStateOf(false) }
    var showUpdates by rememberSaveable { mutableStateOf(false) }

    Surface(color = Cream, modifier = Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().imePadding(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            AppHeader(
                screen, telegram::refresh, openBot,
                onSettings = { showSettings = true },
                onLogout = { showLogout = true },
                onUpdates = { showUpdates = true }
            )
            UpdateBanner(showUpdates, onVisibility = { showUpdates = it })
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                if (screen.step == "ready") {
                    Feed(screen, preferences, openBot, telegram::send)
                } else {
                    key(screen.step) { Login(screen, telegram::login, telegram::answer) }
                }
            }
        }
    }

    if (showSettings) {
        SettingsDialog(preferences, onPreferencesChanged, onDismiss = { showSettings = false })
    }

    if (showLogout && screen.step != "keys") {
        val signedIn = screen.step == "ready"
        AlertDialog(
            onDismissRequest = { showLogout = false },
            title = { Text(if (signedIn) "Выйти из аккаунта?" else "Сменить API-ключи?") },
            text = {
                Text(if (signedIn) "При следующем входе потребуется снова подтвердить аккаунт Telegram."
                else "Вы вернётесь к вводу API ID и API Hash.")
            },
            confirmButton = {
                TextButton(onClick = { showLogout = false; telegram.logout() }) { Text(if (signedIn) "Выйти" else "Сменить ключи") }
            },
            dismissButton = { TextButton(onClick = { showLogout = false }) { Text("Отмена") } }
        )
    }
}

@Composable
private fun AppHeader(
    screen: Screen,
    refresh: () -> Unit,
    openBot: () -> Unit,
    onSettings: () -> Unit,
    onLogout: () -> Unit,
    onUpdates: () -> Unit
) {
    var expanded by remember(screen.step) { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().height(58.dp).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        SparkMark(Modifier.size(32.dp))
        Text("Искра", color = Ink, fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Black, fontSize = 25.sp)
        Spacer(Modifier.weight(1f))
        val signedIn = screen.step == "ready"
        if (!signedIn && screen.step != "keys") {
            TextButton(onClick = onLogout, enabled = !screen.busy) { Text("Сменить API-ключи", color = DeepCoral) }
        }
        Box {
            IconButton(onClick = { expanded = true }) {
                Canvas(Modifier.size(24.dp).semantics { contentDescription = "Ещё действия" }) {
                    for (position in listOf(.24f, .5f, .76f)) {
                        drawCircle(Ink, 1.65.dp.toPx(), Offset(size.width * position, size.height / 2))
                    }
                }
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                if (signedIn) {
                    DropdownMenuItem(text = { Text("Обновить анкеты") }, enabled = !screen.busy, onClick = {
                        expanded = false
                        refresh()
                    })
                    DropdownMenuItem(text = { Text("Открыть Telegram") }, onClick = {
                        expanded = false
                        openBot()
                    })
                }
                DropdownMenuItem(text = { Text("Настройки") }, onClick = {
                    expanded = false
                    onSettings()
                })
                UpdateMenuItem(closeMenu = { expanded = false }, onOpen = onUpdates)
                if (signedIn) {
                    DropdownMenuItem(text = { Text("Выйти", color = DeepCoral) }, enabled = !screen.busy, onClick = {
                        expanded = false
                        onLogout()
                    })
                }
            }
        }
    }
}

@Composable
private fun SparkMark(modifier: Modifier) {
    Canvas(modifier.clip(RoundedCornerShape(percent = 33)).background(Coral)) {
        fun spark(x: Float, y: Float, radius: Float): Path = Path().apply {
            moveTo(x, y - radius)
            quadraticTo(x + radius * .14f, y - radius * .15f, x + radius, y)
            quadraticTo(x + radius * .14f, y + radius * .15f, x, y + radius)
            quadraticTo(x - radius * .14f, y + radius * .15f, x - radius, y)
            quadraticTo(x - radius * .14f, y - radius * .15f, x, y - radius)
            close()
        }
        drawPath(spark(size.width * .43f, size.height * .56f, size.width * .29f), Cream)
        drawPath(spark(size.width * .74f, size.height * .27f, size.width * .12f), Peach)
    }
}

@Composable
private fun Login(screen: Screen, login: (Int, String) -> Unit, answer: (String) -> Unit) {
    val context = LocalContext.current
    var value by remember { mutableStateOf("") }
    var apiHash by remember { mutableStateOf("") }
    val keys = screen.step == "keys"
    val password = screen.step == "password"
    val apiId = value.trim().toIntOrNull()?.takeIf { it > 0 }
    val canSubmit = !screen.busy && if (keys) apiId != null && apiHash.isNotBlank() else value.isNotBlank()
    val submit = {
        if (canSubmit) {
            if (keys && apiId != null) login(apiId, apiHash.trim())
            else answer(if (password) value else value.trim())
        }
    }
    val (title, label, inputType) = when (screen.step) {
        "keys" -> Triple("Вход через Telegram", "API ID", KeyboardType.Number)
        "phone" -> Triple("Номер телефона", "Номер с кодом страны", KeyboardType.Phone)
        "code" -> Triple("Код подтверждения", "Код Telegram", KeyboardType.Number)
        "password" -> Triple("Облачный пароль", "Пароль Telegram", KeyboardType.Password)
        "email" -> Triple("Подтверждение почты", "Электронная почта", KeyboardType.Email)
        "emailCode" -> Triple("Код из письма", "Код подтверждения", KeyboardType.Ascii)
        else -> Triple("Подтвердите вход", "Ответ", KeyboardType.Text)
    }

    Column(
        Modifier.widthIn(max = 480.dp).fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 28.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(76.dp).clip(CircleShape).background(Peach), contentAlignment = Alignment.Center) {
                SparkMark(Modifier.size(46.dp))
            }
            Spacer(Modifier.height(6.dp))
            Text(title, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Black)
            val hint = screen.hint.ifBlank {
                when (screen.step) {
                    "keys" -> "Откройте API development tools и скопируйте API ID и API Hash своего приложения."
                    "phone" -> "Введите номер, привязанный к вашему аккаунту Telegram."
                    "code" -> "Введите код, который прислал Telegram."
                    "password" -> "Введите пароль двухэтапной проверки Telegram."
                    "email" -> "Укажите почту для подтверждения входа."
                    "emailCode" -> "Введите код, отправленный на вашу почту."
                    else -> "Следуйте инструкциям Telegram."
                }
            }
            Text(hint, style = MaterialTheme.typography.bodyLarge, color = Muted)
            if (keys) {
                TextButton(onClick = { context.openLink("https://my.telegram.org/") }, contentPadding = PaddingValues(end = 16.dp)) {
                    Text("Открыть my.telegram.org ↗")
                }
            }
        }
        if (screen.step == "unsupported") {
            if (screen.error.isNotBlank()) ErrorMessage(screen.error)
            return@Column
        }
        Surface(shape = RoundedCornerShape(24.dp), color = Paper, border = BorderStroke(1.dp, Line), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                OutlinedTextField(
                    value, { value = it }, Modifier.fillMaxWidth(),
                    label = { Text(label) }, singleLine = true, enabled = !screen.busy,
                    visualTransformation = if (password) PasswordVisualTransformation() else VisualTransformation.None,
                    keyboardOptions = KeyboardOptions(keyboardType = inputType, imeAction = if (keys) ImeAction.Next else ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { submit() })
                )
                if (keys) {
                    OutlinedTextField(
                        apiHash, { apiHash = it }, Modifier.fillMaxWidth(),
                        label = { Text("API Hash") }, singleLine = true, enabled = !screen.busy,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { submit() })
                    )
                }
                if (screen.error.isNotBlank()) ErrorMessage(screen.error)
                Button(onClick = submit, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp), enabled = canSubmit) {
                    if (screen.busy) CircularProgressIndicator(Modifier.size(20.dp), color = DeepCoral, strokeWidth = 2.dp)
                    else Text(if (keys) "Подключить Telegram" else "Продолжить", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun Feed(screen: Screen, preferences: Preferences, openBot: () -> Unit, send: (String, Long) -> Unit) {
    val card = screen.card
    var telegramAction by remember(card?.id) { mutableStateOf(false) }
    var telegramTarget by remember(card?.id) { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    var confirmation by remember(card?.id) { mutableStateOf<String?>(null) }
    val chooseAction: (String) -> Unit = { action ->
        if (card != null && !screen.busy) {
            val label = serviceLabel(card.text, action)
            when {
                action.isPaid() || label.isPaid() || requiresTelegram(label) -> {
                    telegramTarget = telegramLink(label)
                    telegramAction = true
                }
                changesProfileVisibility(label) -> confirmation = action
                else -> send(action, card.id)
            }
        }
    }

    when {
        card == null || card.isProfilePrelude() ||
            (card.swipe && (card.media.isEmpty() || card.buttons.isEmpty())) ||
            (card.id == 0L && card.buttons.isEmpty()) -> {
            WaitingForProfile(screen.error)
        }
        card.swipe -> {
            key(card.id) {
                Column(Modifier.fillMaxSize()) {
                    if (card.hasInline) TextButton(onClick = openBot, modifier = Modifier.align(Alignment.End)) {
                        Text("Действия в Telegram ↗")
                    }
                    Box(Modifier.weight(1f)) {
                        Deck(card, screen.busy, preferences, chooseAction, onPaid = {
                            telegramTarget = null
                            telegramAction = true
                        })
                        if (screen.error.isNotBlank()) {
                            Box(Modifier.align(Alignment.TopCenter).padding(12.dp)) { ErrorMessage(screen.error) }
                        }
                    }
                }
            }
        }
        else -> {
            key(card.id) { ResponseScreen(card, screen, openBot, chooseAction, send) }
        }
    }

    if (telegramAction) {
        AlertDialog(
            onDismissRequest = { telegramAction = false },
            title = { Text("Доступно в Telegram") },
            text = { Text("Продолжить это действие можно в боте.") },
            confirmButton = {
                TextButton(onClick = {
                    telegramAction = false
                    val target = telegramTarget
                    if (target != null) context.openLink(target) else openBot()
                }) { Text("Открыть Telegram") }
            },
            dismissButton = { TextButton(onClick = { telegramAction = false }) { Text("Отмена") } }
        )
    }

    val action = confirmation
    if (action != null && card != null) {
        AlertDialog(
            onDismissRequest = { confirmation = null },
            title = { Text("Подтвердите действие") },
            text = { Text(serviceLabel(card.text, action)) },
            confirmButton = {
                TextButton(enabled = !screen.busy, onClick = {
                    confirmation = null
                    send(action, card.id)
                }) { Text("Подтвердить") }
            },
            dismissButton = { TextButton(onClick = { confirmation = null }) { Text("Отмена") } }
        )
    }
}
private fun Card.isProfilePrelude(): Boolean {
    val marker = text.trim().filterNot { it.isWhitespace() || it == '\uFE0F' }
    return marker == "✨🔍"
}

@Composable
private fun WaitingForProfile(error: String) {
    val motion = rememberInfiniteTransition(label = "Новая анкета")
    val pulse by motion.animateFloat(
        initialValue = .88f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(tween(1000), RepeatMode.Reverse),
        label = "Пульсация искры"
    )
    Box(Modifier.fillMaxSize().padding(20.dp)) {
        Column(
            Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(Modifier.size(100.dp).clip(CircleShape).background(Peach), contentAlignment = Alignment.Center) {
                SparkMark(Modifier.size(54.dp).graphicsLayer {
                    scaleX = pulse
                    scaleY = pulse
                })
            }
            Text(
                "Ждём новую анкету", style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold, textAlign = TextAlign.Center
            )
            LinearProgressIndicator(
                Modifier.width(72.dp).clip(CircleShape),
                color = Coral,
                trackColor = Peach
            )
        }
        if (error.isNotBlank()) ErrorMessage(error)
    }
}

@Composable
private fun ResponseScreen(
    card: Card,
    screen: Screen,
    openBot: () -> Unit,
    chooseAction: (String) -> Unit,
    send: (String, Long) -> Unit
) {
    val kind = serviceKind(card.text)
    val context = LocalContext.current
    val profile = card.profileText.isNotBlank() || isProfileMenu(card.text)
    val home = kind == "home"
    val form = card.id != 0L && (card.locationButton != null || kind in setOf("age", "name", "city", "about"))
    val affinity = kind == "likes" || kind == "match"
    val actions = card.buttons.distinct().filter { it != card.locationButton }
    val message = serviceBody(card.text, actions)
    val menu = message != card.text.trim()
    val (name, city, bio) = splitCaption(card.profileText)
    val searchInvite = card.text.contains("рядом с тобой", ignoreCase = true) &&
        card.text.contains("показать", ignoreCase = true)
    val browse = if (home || searchInvite) actions.firstOrNull {
        serviceLabel(card.text, it).contains("смотреть анкеты", true)
    } else null
    val title = when {
        profile -> "Моя анкета"
        home || searchInvite -> "Знакомства"
        card.id == 0L -> "Знакомства"
        kind == "age" -> "Возраст"
        kind == "name" -> "Имя"
        kind == "city" -> "Город"
        kind == "gender" -> "Предпочтения"
        kind == "about" -> "О себе"
        kind == "media" -> "Медиа"
        kind == "likes" -> "Симпатии"
        kind == "match" -> "Взаимная симпатия"
        kind == "message" -> "Письмо"
        card.text.contains("настройки", true) -> "Настройки"
        else -> ""
    }
    val body = if (affinity) {
        message.lineSequence().filterNot { line ->
            line.trim().trimEnd('!', '.', '❤', '\uFE0F').trim().equals(title, ignoreCase = true)
        }.joinToString("\n").trim()
    } else message
    val enabled = !screen.busy
    val entrance = remember { Animatable(0f) }
    LaunchedEffect(Unit) { entrance.animateTo(1f, tween(230)) }

    Column(Modifier.widthIn(max = 540.dp).fillMaxSize()) {
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp)
                .graphicsLayer {
                    alpha = .5f + .5f * entrance.value
                    translationY = (1f - entrance.value) * 10.dp.toPx()
                },
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            if (screen.busy) LinearProgressIndicator(Modifier.fillMaxWidth().clip(CircleShape), trackColor = Peach)
            if (screen.error.isNotBlank()) ErrorMessage(screen.error)
            if (affinity) {
                AffinityTile(title)
            } else if (title.isNotBlank()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(
                        Modifier.size(42.dp).clip(RoundedCornerShape(14.dp)).background(Peach),
                        contentAlignment = Alignment.Center
                    ) {
                        ServiceGlyph(when (kind) {
                            "message" -> "letter"
                            "media" -> "photo"
                            "city" -> "location"
                            else -> "profile"
                        })
                    }
                    Text(title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Black)
                }
            }
            if (browse != null) {
                BrowseTile(browse, serviceLabel(card.text, browse).removePrefix("🚀").trim(), enabled, chooseAction)
            }
            if (card.media.isNotEmpty() || card.profileText.isNotBlank() || body.isNotBlank()) {
                Surface(
                    color = Paper,
                    shape = RoundedCornerShape(24.dp),
                    border = BorderStroke(1.dp, Line),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column {
                        if (card.media.isNotEmpty()) Album(card.media, name, city)
                        if (card.profileText.isNotBlank()) {
                            if (card.media.isEmpty()) {
                                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Black)
                                    if (city.isNotEmpty()) Text(city, color = DeepCoral, fontWeight = FontWeight.SemiBold)
                                }
                            }
                            if (bio.isNotEmpty()) Text(bio, Modifier.padding(18.dp))
                            if (body.isNotBlank() && body != card.profileText) HorizontalDivider(color = Line)
                        }
                        if (body.isNotBlank() && body != card.profileText) {
                            Text(body, Modifier.padding(18.dp), style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
            }
            if (form) {
                Composer(card, if (card.locationButton != null) "city" else kind, screen.busy, send, inline = true)
            }
            if (!profile) ServiceInputs(card, kind, enabled)
            ActionList(card.text, actions.filter { it != browse }, home, profile, enabled, chooseAction)
            if (card.hasInline || containsServiceLink(card.text)) {
                OutlinedButton(
                    onClick = {
                        val link = if (card.hasInline) null else telegramLink(card.text)
                        if (link != null) context.openLink(link) else openBot()
                    },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                ) {
                    Text("Открыть в Telegram ↗")
                }
            }
        }
        val genericAnswer = (kind == "other" || kind == "gender") && !profile && !menu && browse == null
        if (card.id != 0L && !form && (kind == "message" || genericAnswer)) {
            Composer(card, kind, screen.busy, send)
        }
    }
}

@Composable
private fun AffinityTile(title: String) {
    val motion = remember { Animatable(.8f) }
    LaunchedEffect(Unit) { motion.animateTo(1f, tween(360)) }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 132.dp).clip(RoundedCornerShape(26.dp))
            .background(Brush.linearGradient(listOf(DeepCoral, Coral)))
            .padding(start = 20.dp, end = 12.dp, top = 14.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, Modifier.weight(1f), color = Paper, fontWeight = FontWeight.Black, style = MaterialTheme.typography.headlineSmall)
        Box(Modifier.size(106.dp).graphicsLayer {
            scaleX = motion.value
            scaleY = motion.value
        }) {
            ServiceGlyph(
                "heart", Modifier.align(Alignment.TopStart).padding(top = 8.dp).size(58.dp)
                    .graphicsLayer { rotationZ = -16f },
                Peach.copy(alpha = .65f)
            )
            ServiceGlyph(
                "heart", Modifier.align(Alignment.BottomEnd).size(68.dp).graphicsLayer { rotationZ = 12f },
                Paper
            )
        }
    }
}

@Composable
private fun BrowseTile(action: String, label: String, enabled: Boolean, onAction: (String) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 150.dp).clip(RoundedCornerShape(26.dp))
            .graphicsLayer { alpha = if (enabled) 1f else .7f }
            .background(Brush.linearGradient(listOf(DeepCoral, Coral)))
            .clickable(enabled = enabled, role = Role.Button, onClick = { onAction(action) })
            .padding(start = 20.dp, end = 8.dp, top = 14.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(label, color = Color.White, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.headlineSmall)
            Box(Modifier.size(34.dp).clip(CircleShape).background(Color.White), contentAlignment = Alignment.Center) {
                MenuChevron(DeepCoral)
            }
        }
        BrowseArtwork(Modifier.size(112.dp))
    }
}

@Composable
private fun ActionList(
    text: String,
    actions: List<String>,
    home: Boolean,
    profile: Boolean,
    enabled: Boolean,
    onAction: (String) -> Unit
) {
    if (actions.isEmpty()) return
    Surface(color = Paper, shape = RoundedCornerShape(22.dp), border = BorderStroke(1.dp, Line)) {
        Column(Modifier.fillMaxWidth()) {
            actions.forEachIndexed { index, action ->
                val rawLabel = serviceLabel(text, action)
                val menuAction = serviceMenuAction(rawLabel, home, profile)
                val label = menuAction?.label ?: when (action.trim().replace("\uFE0F", "")) {
                    "/start" -> "Начать знакомства"
                    "❤" -> "Нравится"
                    "👎" -> "Пропустить"
                    "💤" -> "Вернуться в меню"
                    "💌" -> "Написать письмо"
                    else -> rawLabel
                }
                val glyph = menuAction?.glyph ?: when {
                    action.isPaid() || requiresTelegram(label) -> "star"
                    changesProfileVisibility(label) -> "pause"
                    label.contains("анкет", true) -> "profile"
                    label.contains("симпати", true) || label == "Нравится" -> "heart"
                    label.contains("письмо", true) -> "letter"
                    else -> ""
                }
                if (index > 0) HorizontalDivider(Modifier.padding(start = 68.dp, end = 16.dp), color = Line)
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 60.dp)
                        .clickable(enabled = enabled, role = Role.Button, onClick = { onAction(action) })
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(
                        Modifier.size(40.dp).clip(RoundedCornerShape(13.dp)).background(Peach),
                        contentAlignment = Alignment.Center
                    ) {
                        ServiceGlyph(glyph)
                    }
                    Text(label, Modifier.weight(1f), color = if (enabled) Ink else Muted, fontWeight = FontWeight.SemiBold)
                    if (glyph.isNotEmpty()) MenuChevron(Muted)
                }
            }
        }
    }
}
@Composable
private fun BrowseArtwork(modifier: Modifier) {
    Canvas(modifier) {
        val unit = size.minDimension / 112f
        fun point(x: Float, y: Float) = Offset(x * unit, y * unit)
        val cardSize = Size(55 * unit, 73 * unit)
        val corners = CornerRadius(10 * unit)
        rotate(-16f, point(43f, 51f)) {
            drawRoundRect(Color(0xFFFFB8C8), point(16f, 15f), cardSize, corners)
            drawRoundRect(Color.White.copy(alpha = .62f), point(16f, 15f), cardSize, corners, style = Stroke(unit))
        }
        rotate(13f, point(68f, 59f)) {
            drawRoundRect(Color(0xFF842443).copy(alpha = .26f), point(43f, 26f), cardSize, corners)
            drawRoundRect(Color(0xFFFFF3F4), point(40f, 21f), cardSize, corners)
            drawPath(Path().apply {
                moveTo(67 * unit, 37 * unit)
                quadraticTo(70 * unit, 53 * unit, 83 * unit, 56 * unit)
                quadraticTo(70 * unit, 59 * unit, 67 * unit, 75 * unit)
                quadraticTo(64 * unit, 59 * unit, 51 * unit, 56 * unit)
                quadraticTo(64 * unit, 53 * unit, 67 * unit, 37 * unit)
                close()
            }, Coral)
        }
    }
}

@Composable
private fun MenuChevron(color: Color) {
    Canvas(Modifier.size(18.dp)) {
        val start = size.width * .38f
        val end = size.width * .63f
        val mid = Offset(end, size.height * .5f)
        drawLine(color, Offset(start, size.height * .25f), mid, 1.8.dp.toPx(), StrokeCap.Round)
        drawLine(color, mid, Offset(start, size.height * .75f), 1.8.dp.toPx(), StrokeCap.Round)
    }
}

@Composable
private fun ServiceGlyph(glyph: String, modifier: Modifier = Modifier.size(22.dp), tint: Color = DeepCoral) {
    val existing = when (glyph) {
        "profile" -> 2
        "pause" -> 3
        "star" -> 4
        else -> null
    }
    if (existing != null || glyph.isBlank()) {
        MenuGlyph(existing)
        return
    }
    Canvas(modifier) {
        val scale = size.width / 22f
        val stroke = Stroke(width = 1.65.dp.toPx(), cap = StrokeCap.Round)
        fun p(x: Float, y: Float) = Offset(x * scale, y * scale)
        when (glyph) {
            "heart" -> {
                drawPath(Path().apply {
                    moveTo(11 * scale, 19 * scale)
                    cubicTo(-6 * scale, 8 * scale, 5 * scale, 0f, 11 * scale, 7 * scale)
                    cubicTo(17 * scale, 0f, 28 * scale, 8 * scale, 11 * scale, 19 * scale)
                    close()
                }, tint, style = stroke)
            }
            "location" -> {
                drawPath(Path().apply {
                    moveTo(11 * scale, 20 * scale)
                    cubicTo(8 * scale, 16 * scale, 4 * scale, 13 * scale, 4 * scale, 9 * scale)
                    cubicTo(4 * scale, 0f, 18 * scale, 0f, 18 * scale, 9 * scale)
                    cubicTo(18 * scale, 13 * scale, 14 * scale, 16 * scale, 11 * scale, 20 * scale)
                    close()
                }, DeepCoral, style = stroke)
                drawCircle(DeepCoral, 2 * scale, p(11f, 9f))
            }
            else -> {
                drawRoundRect(DeepCoral, p(2f, 5f), Size(18 * scale, 13 * scale), CornerRadius(2 * scale), style = stroke)
                if (glyph == "letter") {
                    drawLine(DeepCoral, p(3f, 7f), p(11f, 12f), stroke.width, StrokeCap.Round)
                    drawLine(DeepCoral, p(11f, 12f), p(19f, 7f), stroke.width, StrokeCap.Round)
                } else {
                    drawCircle(DeepCoral, 1.5f * scale, p(7f, 9f))
                    drawLine(DeepCoral, p(6f, 17f), p(13f, 11f), stroke.width, StrokeCap.Round)
                    drawLine(DeepCoral, p(13f, 11f), p(19f, 16f), stroke.width, StrokeCap.Round)
                }
            }
        }
    }
}

@Composable
private fun MenuGlyph(number: Int?) {
    if (number == null) {
        MenuChevron(DeepCoral)
        return
    }
    Canvas(Modifier.size(22.dp)) {
        val unit = size.width / 22f
        val stroke = 1.7.dp.toPx()
        fun point(x: Float, y: Float) = Offset(x * unit, y * unit)
        when (number) {
            2 -> {
                drawCircle(DeepCoral, 3.3f * unit, point(11f, 6.5f), style = Stroke(stroke))
                drawArc(
                    DeepCoral, 180f, 180f, false, point(4.5f, 12.5f), Size(13 * unit, 10 * unit),
                    style = Stroke(stroke, cap = StrokeCap.Round)
                )
            }
            3 -> {
                drawLine(DeepCoral, point(8f, 5f), point(8f, 17f), 2.5.dp.toPx(), StrokeCap.Round)
                drawLine(DeepCoral, point(14f, 5f), point(14f, 17f), 2.5.dp.toPx(), StrokeCap.Round)
            }
            4 -> {
                drawPath(Path().apply {
                    moveTo(11 * unit, 2 * unit)
                    quadraticTo(12.5f * unit, 9.5f * unit, 20 * unit, 11 * unit)
                    quadraticTo(12.5f * unit, 12.5f * unit, 11 * unit, 20 * unit)
                    quadraticTo(9.5f * unit, 12.5f * unit, 2 * unit, 11 * unit)
                    quadraticTo(9.5f * unit, 9.5f * unit, 11 * unit, 2 * unit)
                    close()
                }, DeepCoral)
            }
        }
    }
}

@Composable
private fun Composer(
    card: Card,
    kind: String,
    busy: Boolean,
    send: (String, Long) -> Unit,
    inline: Boolean = false
) {
    var draft by remember(card.id) { mutableStateOf("") }
    val keyboard = LocalSoftwareKeyboardController.current
    val multiline = kind == "about" || kind == "message"
    val label = when (kind) {
        "age" -> "Возраст"
        "name" -> "Имя"
        "city" -> "Город вручную"
        "about" -> "О себе"
        "message" -> "Сообщение"
        else -> "Ваш ответ"
    }
    val ready = !busy && draft.isNotBlank() && (kind != "age" || draft.trim().all { it in '0'..'9' })
    val submit = {
        if (ready) {
            keyboard?.hide()
            send(draft.trim(), card.id)
        }
    }
    val field: @Composable (Modifier) -> Unit = { modifier ->
        OutlinedTextField(
            value = draft, onValueChange = { if (it.length <= 4096) draft = it }, modifier = modifier,
            label = { Text(label) }, singleLine = !multiline, maxLines = if (multiline) 4 else 1, enabled = !busy,
            shape = RoundedCornerShape(18.dp),
            keyboardOptions = KeyboardOptions(
                keyboardType = if (kind == "age") KeyboardType.Number else KeyboardType.Text,
                imeAction = if (multiline) ImeAction.Default else if (inline) ImeAction.Done else ImeAction.Send
            ),
            keyboardActions = KeyboardActions(onDone = { submit() }, onSend = { submit() })
        )
    }
    if (inline) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            field(Modifier.fillMaxWidth())
            Button(onClick = submit, enabled = ready, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                Text(if (kind == "about") "Отправить" else "Далее")
            }
        }
    } else {
        Column(Modifier.fillMaxWidth().background(Paper)) {
            HorizontalDivider(color = Line)
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically
            ) {
                field(Modifier.weight(1f))
                FilledIconButton(onClick = submit, enabled = ready, modifier = Modifier.size(48.dp)) {
                    Text("↑", modifier = Modifier.semantics { contentDescription = "Отправить сообщение" }, fontSize = 24.sp)
                }
            }
        }
    }
}
@Composable
private fun ErrorMessage(message: String) {
    Surface(color = Peach, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
        Text(message, Modifier.padding(12.dp), color = DeepCoral, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun Album(paths: List<String>, name: String, city: String) {
    var selected by remember { mutableIntStateOf(0) }
    val index = selected.coerceAtMost(paths.lastIndex)
    val path = paths[index]
    val description = "Файл ${index + 1} из ${paths.size}"
    Box(Modifier.fillMaxWidth().aspectRatio(.89f).background(Peach)) {
        key(path, index) {
            if (File(path).extension.lowercase() in setOf("mp4", "webm", "mov", "m4v", "3gp", "mkv")) {
                VideoMedia(path, description, Modifier.matchParentSize())
            } else {
                PhotoMedia(path, description, Modifier.matchParentSize())
            }
        }
        if (paths.size > 1) {
            Row(
                Modifier.align(Alignment.TopCenter).fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = .46f), Color.Transparent)))
                    .padding(horizontal = 12.dp, vertical = 13.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                for (item in paths.indices) {
                    Spacer(
                        Modifier.weight(1f).height(3.dp).clip(CircleShape)
                            .background(Color.White.copy(alpha = if (index == item) 1f else .42f))
                    )
                }
            }
            if (index > 0) AlbumArrow("‹", "Предыдущий файл", Modifier.align(Alignment.CenterStart).padding(8.dp)) { selected = index - 1 }
            if (index < paths.lastIndex) AlbumArrow("›", "Следующий файл", Modifier.align(Alignment.CenterEnd).padding(8.dp)) { selected = index + 1 }
            Text(
                "${index + 1} / ${paths.size}", color = Color.White, style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.align(if (name.isBlank()) Alignment.BottomEnd else Alignment.TopEnd)
                    .padding(top = 22.dp, end = 12.dp, bottom = 12.dp).clip(CircleShape)
                    .background(Color.Black.copy(alpha = .65f)).padding(horizontal = 10.dp, vertical = 5.dp)
            )
        }
        if (name.isNotBlank()) {
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Ink.copy(alpha = .94f))))
                    .padding(start = 16.dp, end = 16.dp, top = 36.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(name, color = Paper, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Black)
                if (city.isNotBlank()) Text(city, color = Paper)
            }
        }
    }
}

@Composable
private fun AlbumArrow(symbol: String, description: String, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier.size(48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center
    ) {
        Box(Modifier.size(34.dp).clip(CircleShape).background(Color.Black.copy(alpha = .65f)), contentAlignment = Alignment.Center) {
            Text(symbol, color = Color.White, fontSize = 25.sp, lineHeight = 25.sp)
        }
    }
}

@Composable
internal fun PhotoMedia(path: String, description: String, modifier: Modifier, uri: Uri? = null) {
    val resolver = LocalContext.current.contentResolver
    var loading by remember { mutableStateOf(true) }
    val bitmap by produceState<Bitmap?>(null, path, uri) {
        value = withContext(Dispatchers.IO) {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            fun decode(options: BitmapFactory.Options): Bitmap? = if (uri == null) {
                BitmapFactory.decodeFile(path, options)
            } else runCatching {
                resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
            }.getOrNull()
            decode(bounds)
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 1600) sample *= 2
            decode(BitmapFactory.Options().apply { inSampleSize = sample })
        }
        loading = false
    }
    val photo = bitmap
    if (photo != null) {
        Image(photo.asImageBitmap(), "Фото. $description", modifier, contentScale = ContentScale.Crop)
    } else {
        Box(modifier, contentAlignment = Alignment.Center) {
            if (loading) CircularProgressIndicator(Modifier.size(28.dp))
            else Text("Фото недоступно", color = Muted)
        }
    }
}

@Composable
internal fun VideoMedia(path: String, description: String, modifier: Modifier, uri: Uri? = null) {
    val lifecycle = (LocalActivity.current as? LifecycleOwner)?.lifecycle
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    var ready by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }

    fun release() {
        player?.release()
        player = null
        ready = false
        playing = false
    }

    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE && playing) {
                player?.pause()
                playing = false
            }
        }
        lifecycle?.addObserver(observer)
        onDispose {
            lifecycle?.removeObserver(observer)
            release()
        }
    }

    Box(modifier.background(Ink), contentAlignment = Alignment.Center) {
        AndroidView(
            factory = { context ->
                TextureView(context).also { textureView ->
                    fun crop(videoWidth: Int, videoHeight: Int) {
                        if (videoWidth <= 0 || videoHeight <= 0 || textureView.width <= 0 || textureView.height <= 0) return
                        val videoRatio = videoWidth.toFloat() / videoHeight
                        val viewRatio = textureView.width.toFloat() / textureView.height
                        textureView.setTransform(Matrix().apply {
                            setScale(
                                (videoRatio / viewRatio).coerceAtLeast(1f), (viewRatio / videoRatio).coerceAtLeast(1f),
                                textureView.width / 2f, textureView.height / 2f
                            )
                        })
                    }
                    textureView.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                        override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
                            release()
                            val media = MediaPlayer()
                            player = media
                            val surface = Surface(texture)
                            try {
                                if (uri == null) media.setDataSource(path)
                                else media.setDataSource(context, uri)
                                media.setSurface(surface)
                                media.setOnVideoSizeChangedListener { _, w, h -> crop(w, h) }
                                media.setOnPreparedListener {
                                    ready = true
                                    it.seekTo(1)
                                }
                                media.setOnCompletionListener { playing = false }
                                media.setOnErrorListener { _, _, _ ->
                                    failed = true
                                    release()
                                    true
                                }
                                media.prepareAsync()
                            } catch (_: Exception) {
                                failed = true
                                release()
                            } finally {
                                surface.release()
                            }
                        }

                        override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) {
                            player?.let { crop(it.videoWidth, it.videoHeight) }
                        }

                        override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
                            release()
                            return true
                        }

                        override fun onSurfaceTextureUpdated(texture: SurfaceTexture) = Unit
                    }
                }
            },
            modifier = Modifier.matchParentSize().semantics { contentDescription = "Видео. $description" }
        )
        when {
            failed -> Text("Видео недоступно", color = Cream)
            !ready -> CircularProgressIndicator(Modifier.size(28.dp), color = Cream)
            else -> {
                FilledIconButton(
                    onClick = {
                        player?.let {
                            if (playing) it.pause() else it.start()
                            playing = !playing
                        }
                    },
                    modifier = Modifier.align(if (playing) Alignment.BottomStart else Alignment.Center).padding(12.dp).size(48.dp)
                ) {
                    Text(
                        if (playing) "Ⅱ" else "▶",
                        modifier = Modifier.semantics { contentDescription = if (playing) "Приостановить" else "Воспроизвести" }
                    )
                }
            }
        }
    }
}

private fun String.isPaid(): Boolean = '⭐' in this || "🌟" in this

private fun Context.openLink(url: String) {
    runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
}
