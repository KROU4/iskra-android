package dev.ldv

data class Entry(
    val id: Long,
    val text: String,
    val files: List<Int>,
    val buttons: List<String>,
    val outgoing: Boolean,
    val album: Long = 0,
    val locationButton: String? = null,
    val hasInline: Boolean = false,
    val keyboardChanged: Boolean = buttons.isNotEmpty() || locationButton != null,
)

data class Parsed(
    val id: Long,
    val text: String,
    val files: List<Int>,
    val buttons: List<String>,
    val swipe: Boolean,
    val locationButton: String? = null,
    val hasInline: Boolean = false,
    val profileText: String = "",
)

internal fun isProfileMenu(text: String): Boolean =
    text.contains("заполнить анкету заново", true) &&
        (text.contains("изменить фото", true) || text.contains("изменить текст анкеты", true))

fun parseHistory(messages: List<Entry>): Parsed? {
    val ordered = messages.sortedByDescending { it.id }
    val last = ordered.firstOrNull()?.takeUnless { it.outgoing } ?: return null
    // У личной анкеты меню приходит следом за альбомом. Не ищем фото за границей диалога.
    val profileMenu = isProfileMenu(last.text)
    val profileKeyboard = ordered.asSequence().drop(1).takeWhile { !it.outgoing }
        .firstOrNull { it.keyboardChanged }
    val previous = ordered.getOrNull(1)?.takeIf {
        profileMenu && last.files.isEmpty() && !it.outgoing && it.files.isNotEmpty() &&
            profileKeyboard?.buttons?.contains("👎") != true
    }
    val head = previous ?: last
    val group = if (head.album == 0L) listOf(head) else
        ordered.drop(if (previous == null) 0 else 1)
            .takeWhile { !it.outgoing && it.album == head.album }.asReversed()
    val mediaText = group.firstOrNull { it.text.isNotBlank() }?.text.orEmpty()
    val caption = if (previous != null) last.text else mediaText
    val files = group.flatMap { it.files }.distinct()
    // Бот может выдать клавиатуру отдельным сообщением перед фото.
    val keyboard = ordered.firstOrNull { !it.outgoing && it.keyboardChanged }
    val buttons = keyboard?.buttons.orEmpty()
    val swipe = !profileMenu && files.isNotEmpty() && caption.isNotBlank() &&
        buttons.any { it == "❤️" || it == "❤" } && "👎" in buttons
    return Parsed(last.id, caption, files, buttons, swipe, keyboard?.locationButton,
        last.hasInline, if (previous != null) mediaText else "")
}
