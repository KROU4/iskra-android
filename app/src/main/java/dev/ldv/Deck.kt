package dev.ldv

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

private val deckBackground = Color(0xFFFFF8F5)
private val deckInk = Color(0xFF251D28)
private val deckCoral = Color(0xFFF34D68)
private val deckWine = Color(0xFF75283C)
private val deckShape = RoundedCornerShape(28.dp)
private val videoExtensions = setOf("mp4", "webm", "mov", "m4v", "3gp", "mkv")

private enum class DeckIcon(val label: String) {
    Cross("Пропустить"), Letter("Отправить сообщение"), Heart("Нравится"),
    Pause("Пауза"), Star("Действие со звёздами"), More("Другие действия"),
    Previous("Предыдущий файл"), Next("Следующий файл")
}

private data class LikeRequest(val action: String, val fromSwipe: Boolean)

private fun String.isDeckPaid() = '⭐' in this || "🌟" in this

private fun String.deckIcon(): DeckIcon? = when (trim().replace("\uFE0F", "")) {
    "👎" -> DeckIcon.Cross
    "💌 📹 🎤" -> DeckIcon.Letter
    "❤" -> DeckIcon.Heart
    "💤" -> DeckIcon.Pause
    else -> if (isDeckPaid()) DeckIcon.Star else null
}

@Composable
internal fun Deck(card: Card, busy: Boolean, preferences: Preferences, onSend: (String) -> Unit, onPaid: () -> Unit) {
    key(card.id) {
        DeckCard(card, busy, preferences, onSend, onPaid)
    }
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun DeckCard(card: Card, busy: Boolean, preferences: Preferences, onSend: (String) -> Unit, onPaid: () -> Unit) {
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    val latestBusy by rememberUpdatedState(busy)
    val latestButtons by rememberUpdatedState(card.buttons)
    val latestSend by rememberUpdatedState(onSend)
    val latestPreferences by rememberUpdatedState(preferences)
    val motion = remember { Animatable(0f) }
    val entrance = remember { Animatable(0f) }
    var width by remember { mutableFloatStateOf(0f) }
    var drag by remember { mutableFloatStateOf(0f) }
    var locked by remember { mutableStateOf(false) }
    var flying by remember { mutableStateOf(false) }
    var selected by remember { mutableIntStateOf(0) }
    var expanded by remember { mutableStateOf(false) }
    var captionSheet by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var pendingLike by remember { mutableStateOf<LikeRequest?>(null) }
    val index = selected.coerceIn(0, card.media.lastIndex.coerceAtLeast(0))
    val path = card.media.getOrNull(index)
    val video = path?.substringAfterLast('.', "")?.lowercase() in videoExtensions
    val caption = remember(card.text) { splitCaption(card.text) }
    val canSwipe = swipeAction(width, width, card.buttons) != null ||
        swipeAction(-width, width, card.buttons) != null
    val offset = if (locked && drag == 0f) motion.value else drag
    val fraction = if (width > 0f) offset / width else 0f

    LaunchedEffect(Unit) { entrance.animateTo(1f, tween(240, easing = FastOutSlowInEasing)) }

    fun selectMedia(target: Int) {
        if (!locked && target in card.media.indices) selected = target
    }

    fun react(requested: String?, fromSwipe: Boolean = false) {
        if (locked) return
        val action = requested?.takeIf { !latestBusy && it in latestButtons }
        if (action?.isDeckPaid() == true) {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            onPaid()
            return
        }
        if (drag == 0f && action == null) return
        locked = true
        val icon = action?.deckIcon()
        flying = icon == DeckIcon.Cross || icon == DeckIcon.Heart
        scope.launch {
            motion.snapTo(drag)
            drag = 0f
            try {
                if (action != null) {
                    if (!fromSwipe || latestPreferences.swipeHaptics) {
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    }
                    if (flying) {
                        val direction = if (icon == DeckIcon.Cross) -1 else 1
                        motion.animateTo(width * 1.24f * direction, tween(220, easing = FastOutSlowInEasing))
                    }
                    if (!latestBusy && action in latestButtons) {
                        latestSend(action)
                        val started = withTimeoutOrNull(600) { snapshotFlow { latestBusy }.first { it } }
                        if (started == true) snapshotFlow { latestBusy }.first { !it }
                    }
                }
                flying = false
                motion.animateTo(0f, spring(dampingRatio = .71f, stiffness = Spring.StiffnessMediumLow))
            } finally {
                locked = false
                flying = false
            }
        }
    }

    fun requestReaction(requested: String?, fromSwipe: Boolean = false) {
        if (locked || pendingLike != null) return
        if (requested != null && !latestBusy && requested in latestButtons &&
            requested.deckIcon() == DeckIcon.Heart && latestPreferences.confirmLikes
        ) {
            drag = 0f
            pendingLike = LikeRequest(requested, fromSwipe)
        } else {
            react(requested, fromSwipe)
        }
    }

    LaunchedEffect(busy, card.buttons) {
        if (busy || pendingLike?.action?.let { it !in card.buttons } == true) pendingLike = null
        if (busy) react(null)
    }

    val actionOrder = listOf(DeckIcon.Cross, DeckIcon.Letter, DeckIcon.Heart, DeckIcon.Star, DeckIcon.Pause)
    val actions = remember(card.buttons) {
        actionOrder.mapNotNull { icon -> card.buttons.firstOrNull { it.deckIcon() == icon }?.let { icon to it } }
    }
    val extras = remember(card.buttons) { card.buttons.filter { button -> actions.none { it.second == button } }.distinct() }
    val controlsEnabled = !busy && !locked && pendingLike == null

    Column(Modifier.fillMaxSize().background(deckBackground).clipToBounds()) {
        BoxWithConstraints(
            Modifier.weight(1f).fillMaxWidth().padding(horizontal = 10.dp).padding(top = 4.dp)
                .onSizeChanged { width = it.width.toFloat() }
                .graphicsLayer {
                    translationX = offset
                    translationY = (1f - entrance.value) * 14.dp.toPx()
                    rotationZ = fraction.coerceIn(-1f, 1f) * 15f
                    alpha = entrance.value * if (flying) (1.45f - abs(fraction)).coerceIn(0f, 1f) else 1f
                }
                .shadow(8.dp, deckShape, ambientColor = deckWine, spotColor = deckWine)
                .clip(deckShape)
                .background(deckInk)
                .pointerInput(card.id, canSwipe, busy) {
                    if (!canSwipe || busy) return@pointerInput
                    detectHorizontalDragGestures(
                        onDragCancel = { react(null) },
                        onDragEnd = { requestReaction(swipeAction(drag, width, latestButtons), fromSwipe = true) }
                    ) { change, amount ->
                        if (!locked && pendingLike == null) {
                            change.consume()
                            drag = (drag + amount).coerceIn(-width, width)
                        }
                    }
                }
                .then(
                    if (card.media.size > 1 && !video) Modifier.pointerInput(index, card.media.size) {
                        detectTapGestures { point ->
                            selectMedia(index + if (point.x < size.width / 2f) -1 else 1)
                        }
                    } else Modifier
                )
        ) {
            if (path != null) {
                val description = "${index + 1} из ${card.media.size}"
                key(path, index) {
                    if (video) VideoMedia(path, description, Modifier.matchParentSize())
                    else PhotoMedia(path, description, Modifier.matchParentSize())
                }
            }
            if (card.media.size > 1) {
                Row(
                    Modifier.align(Alignment.TopCenter).fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = .37f), Color.Transparent)))
                        .padding(horizontal = 16.dp, vertical = 13.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    for (item in card.media.indices) {
                        Spacer(Modifier.weight(1f).height(3.dp).clip(CircleShape)
                            .background(Color.White.copy(alpha = if (index == item) 1f else .43f)))
                    }
                }
                if (video && index > 0) {
                    MediaArrow(DeckIcon.Previous, Modifier.align(Alignment.CenterStart)) { selectMedia(index - 1) }
                }
                if (video && index < card.media.lastIndex) {
                    MediaArrow(DeckIcon.Next, Modifier.align(Alignment.CenterEnd)) { selectMedia(index + 1) }
                }
            }
            if (caption[0].isNotEmpty()) {
                val videoTextHeight = (maxHeight / 2 - 128.dp).coerceIn(0.dp, 120.dp)
                val compactVideo = video && videoTextHeight < 110.dp
                DeckCaption(
                    caption, expanded && !compactVideo, video, videoTextHeight, compactVideo,
                    modifier = Modifier.align(Alignment.BottomCenter),
                    onToggle = {
                        if (compactVideo) captionSheet = true
                        else expanded = !expanded
                    }
                )
            }
            if (extras.isNotEmpty()) {
                Box(Modifier.align(Alignment.TopEnd).padding(top = 22.dp, end = 12.dp)) {
                    DeckButton(DeckIcon.More, 44.dp, controlsEnabled, Color.Black.copy(alpha = .44f), Color.White) {
                        menuOpen = true
                    }
                    DropdownMenu(expanded = menuOpen && controlsEnabled, onDismissRequest = { menuOpen = false }) {
                        for (action in extras) {
                            DropdownMenuItem(text = { Text(action) }, onClick = {
                                menuOpen = false
                                requestReaction(action)
                            })
                        }
                    }
                }
            }

            val hint = when {
                fraction > .035f && swipeAction(width, width, card.buttons) != null -> DeckIcon.Heart
                fraction < -.035f && swipeAction(-width, width, card.buttons) != null -> DeckIcon.Cross
                else -> null
            }
            if (hint != null) {
                val like = hint == DeckIcon.Heart
                Box(
                    Modifier.align(if (like) Alignment.TopStart else Alignment.TopEnd)
                        .padding(horizontal = 22.dp, vertical = 54.dp)
                        .graphicsLayer {
                            alpha = (abs(fraction) * 4f).coerceIn(0f, 1f)
                            rotationZ = if (like) -12f else 12f
                        }
                        .size(68.dp).clip(CircleShape)
                        .background(if (like) deckCoral else deckInk.copy(alpha = .82f))
                        .border(2.dp, Color.White, CircleShape)
                        .semantics { contentDescription = hint.label },
                    contentAlignment = Alignment.Center
                ) {
                    DeckGlyph(hint, Color.White, Modifier.size(34.dp))
                }
            }
        }

        BoxWithConstraints(
            Modifier.fillMaxWidth().height(88.dp).padding(horizontal = 12.dp),
            contentAlignment = Alignment.Center
        ) {
            val primaryCount = actions.count { it.first == DeckIcon.Heart || it.first == DeckIcon.Cross }
            val spacing = if (maxWidth < 320.dp) 6.dp else 12.dp
            val small = if (actions.isEmpty()) 48.dp else minOf(
                48.dp, (maxWidth - spacing * (actions.size - 1) - 13.dp * primaryCount) / actions.size
            )
            Row(horizontalArrangement = Arrangement.spacedBy(spacing), verticalAlignment = Alignment.CenterVertically) {
                for ((icon, action) in actions) {
                    val primary = icon == DeckIcon.Heart || icon == DeckIcon.Cross
                    DeckButton(
                        icon, if (primary) small + 13.dp else small, controlsEnabled,
                        when (icon) {
                            DeckIcon.Heart -> deckCoral
                            DeckIcon.Cross -> Color.White
                            else -> Color(0xFFFFEFEC)
                        },
                        if (icon == DeckIcon.Heart) Color.White else deckWine
                    ) { requestReaction(action) }
                }
            }
        }
    }
    val like = pendingLike
    if (like != null) {
        AlertDialog(
            onDismissRequest = { pendingLike = null },
            title = { Text("Отправить лайк?") },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    if (pendingLike == like) {
                        pendingLike = null
                        react(like.action, fromSwipe = like.fromSwipe)
                    }
                }) { Text("Отправить") }
            },
            dismissButton = { TextButton(onClick = { pendingLike = null }) { Text("Отмена") } }
        )
    }
    if (captionSheet) {
        ModalBottomSheet(
            onDismissRequest = { captionSheet = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
            containerColor = deckBackground
        ) {
            Column(
                Modifier.fillMaxWidth().fillMaxHeight(.82f).verticalScroll(rememberScrollState())
                    .padding(start = 24.dp, end = 24.dp, bottom = 24.dp)
            ) {
                Text(caption[0], color = deckInk, fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold)
                if (caption[1].isNotEmpty()) {
                    Text(caption[1], Modifier.padding(top = 4.dp), color = deckWine, fontSize = 15.sp)
                }
                if (caption[2].isNotEmpty()) {
                    Text(caption[2], Modifier.padding(top = 12.dp), color = deckInk, fontSize = 16.sp, lineHeight = 24.sp)
                }
            }
        }
    }
}

@Composable
private fun DeckCaption(
    caption: List<String>,
    expanded: Boolean,
    video: Boolean,
    videoTextHeight: Dp,
    compactVideo: Boolean,
    modifier: Modifier,
    onToggle: () -> Unit
) {
    val hasMore = compactVideo || caption[2].isNotEmpty() ||
        (caption[1].isEmpty() && (caption[0].length > 32 || '\n' in caption[0]))
    Column(
        modifier.fillMaxWidth()
            .background(Brush.verticalGradient(
                listOf(Color.Transparent, deckInk.copy(alpha = .84f), deckInk.copy(alpha = .98f))
            ))
            // Оставляем свободными обе позиции штатной кнопки воспроизведения.
            .padding(
                start = if (compactVideo) 66.dp else 22.dp,
                top = 50.dp,
                end = 22.dp,
                bottom = if (video && !compactVideo) 66.dp else 14.dp
            )
            .then(if (hasMore && !compactVideo) Modifier.clickable(
                onClickLabel = if (expanded) "Свернуть описание" else "Показать описание полностью",
                onClick = onToggle
            ) else Modifier)
            .animateContentSize(tween(220, easing = FastOutSlowInEasing))
    ) {
        Column(Modifier.heightIn(max = when {
            compactVideo -> 42.dp
            video -> videoTextHeight
            else -> 220.dp
        })
            .then(if (expanded) Modifier.verticalScroll(rememberScrollState()) else Modifier)
        ) {
            Text(caption[0], color = Color.White,
                fontSize = if (compactVideo) 20.sp else 32.sp, lineHeight = if (compactVideo) 23.sp else 35.sp,
                fontWeight = FontWeight.Bold, maxLines = when {
                    expanded -> Int.MAX_VALUE
                    compactVideo -> 1
                    else -> 2
                }, overflow = TextOverflow.Ellipsis)
            if (caption[1].isNotEmpty()) {
                Text(caption[1], Modifier.padding(top = 4.dp), color = Color.White.copy(alpha = .88f),
                    fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium)
            }
            if (caption[2].isNotEmpty() && !compactVideo) {
                Text(caption[2], Modifier.padding(top = 8.dp), color = Color.White.copy(alpha = .91f),
                    fontSize = 14.sp, lineHeight = 20.sp,
                    maxLines = if (expanded) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis)
            }
        }
        if (hasMore) {
            Box(
                Modifier.align(Alignment.End).padding(top = 5.dp).size(28.dp).clip(CircleShape)
                    .background(Color.White.copy(alpha = .21f))
                    .then(if (compactVideo) Modifier.clickable(
                        onClickLabel = "Показать описание полностью",
                        role = Role.Button,
                        onClick = onToggle
                    ) else Modifier),
                contentAlignment = Alignment.Center
            ) {
                DeckGlyph(DeckIcon.Next, Color.White, Modifier.size(19.dp).graphicsLayer {
                    rotationZ = if (expanded) -90f else 90f
                })
            }
        }
    }
}

@Composable
private fun MediaArrow(icon: DeckIcon, modifier: Modifier, onClick: () -> Unit) {
    Box(modifier.padding(4.dp), contentAlignment = Alignment.Center) {
        DeckButton(icon, 44.dp, true, Color.Black.copy(alpha = .53f), Color.White, onClick)
    }
}

@Composable
private fun DeckButton(
    icon: DeckIcon,
    diameter: Dp,
    enabled: Boolean,
    background: Color,
    foreground: Color,
    onClick: () -> Unit
) {
    Box(
        Modifier.size(diameter)
            .graphicsLayer { alpha = if (enabled) 1f else .52f }
            .shadow(if (diameter > 52.dp) 5.dp else 2.dp, CircleShape)
            .clip(CircleShape).background(background)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = icon.label },
        contentAlignment = Alignment.Center
    ) {
        DeckGlyph(icon, foreground, Modifier.size(if (diameter > 52.dp) 29.dp else 22.dp))
    }
}

@Composable
private fun DeckGlyph(icon: DeckIcon, color: Color, modifier: Modifier) {
    Canvas(modifier) {
        val unit = size.minDimension / 24f
        fun point(x: Float, y: Float) = Offset(x * unit, y * unit)
        fun line(x1: Float, y1: Float, x2: Float, y2: Float) {
            drawLine(color, point(x1, y1), point(x2, y2), 2.2f * unit, StrokeCap.Round)
        }
        when (icon) {
            DeckIcon.Cross -> {
                line(6f, 6f, 18f, 18f)
                line(18f, 6f, 6f, 18f)
            }
            DeckIcon.Heart -> drawPath(
                Path().apply {
                    moveTo(12f * unit, 21f * unit)
                    cubicTo(9f * unit, 18.5f * unit, 2f * unit, 13.7f * unit, 2f * unit, 8.5f * unit)
                    cubicTo(2f * unit, 3f * unit, 9.1f * unit, 1f * unit, 12f * unit, 6f * unit)
                    cubicTo(14.9f * unit, 1f * unit, 22f * unit, 3f * unit, 22f * unit, 8.5f * unit)
                    cubicTo(22f * unit, 13.7f * unit, 15f * unit, 18.5f * unit, 12f * unit, 21f * unit)
                    close()
                }, color
            )
            DeckIcon.Letter -> {
                drawRoundRect(
                    color, topLeft = point(2.5f, 5f), size = androidx.compose.ui.geometry.Size(19f * unit, 14f * unit),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(2f * unit),
                    style = Stroke(width = 1.8f * unit, join = StrokeJoin.Round)
                )
                line(3.5f, 6.5f, 12f, 13f)
                line(12f, 13f, 20.5f, 6.5f)
            }
            DeckIcon.Star -> drawPath(Path().apply {
                for (vertex in 0 until 10) {
                    val angle = -Math.PI / 2 + vertex * Math.PI / 5
                    val radius = if (vertex % 2 == 0) 10f else 4.65f
                    val x = (12f + cos(angle).toFloat() * radius) * unit
                    val y = (12f + sin(angle).toFloat() * radius) * unit
                    if (vertex == 0) moveTo(x, y) else lineTo(x, y)
                }
                close()
            }, color)
            DeckIcon.Pause -> {
                line(9f, 5f, 9f, 19f)
                line(15f, 5f, 15f, 19f)
            }
            DeckIcon.More -> for (x in listOf(5f, 12f, 19f)) drawCircle(color, 1.5f * unit, point(x, 12f))
            DeckIcon.Previous -> {
                line(14f, 6f, 8f, 12f)
                line(8f, 12f, 14f, 18f)
            }
            DeckIcon.Next -> {
                line(10f, 6f, 16f, 12f)
                line(16f, 12f, 10f, 18f)
            }
        }
    }
}
