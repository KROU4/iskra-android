package dev.ldv

private val menuLine = Regex("""^\s*(\d{1,4})(?:[.)]|\s+[-–—])\s*(\S.*?)\s*$""")
private val numberedButton = Regex("""^(\d{1,4})(?=$|\s|[\p{So}\uFE0F])([^\p{L}\p{N}]*)$""")

internal fun serviceLabel(text: String, button: String): String {
    val number = numberedButton.matchEntire(button.trim())?.groupValues?.get(1)?.toInt() ?: return button
    return text.lineSequence().mapNotNull { menuLine.matchEntire(it) }
        .filter { it.groupValues[1].toInt() == number }
        .map { it.groupValues[2].trim().removeSuffix(".").ifBlank { button } }
        .toList().singleOrNull() ?: button
}

private val servicePatterns = listOf(
    "match" to """взаимн\p{L}* (?:симпати\p{L}*|лайк\p{L}*)|понравились друг другу|симпатия совпала""",
    "likes" to """(?:ты|вы|(?:твоя|ваша) анкета) (?:кому[-‑ ]то )?понравил\p{L}*|(?:кому[-‑ ]то|вас|тебя) (?:понравил\p{L}*|лайкнул\p{L}*)|кто (?:поставил лайк|тебя лайкнул)|(?:твои|ваши|новые|входящие) (?:симпатии|лайки)|(?:тобой|вами) заинтересовал\p{L}*""",
    "age" to """сколько (?:тебе|вам) лет|(?:напиши|укажи|введи|выбери)\p{L}* (?:свой |свой настоящий |твой |ваш )?возраст""",
    "name" to """как (?:тебя|вас) зовут|(?:напиши|укажи|введи)\p{L}* (?:своё |свое |твоё |ваше )?имя""",
    "city" to """(?:из |с |в )како(?:го|м) (?:ты |вы )?город\p{L}*|город\p{L}* (?:ты|вы) жив\p{L}*|(?:напиши|укажи|введи|выбери)\p{L}* (?:свой |твой |ваш )?город|отправ\p{L}* (?:свою )?геолокаци\p{L}*""",
    "gender" to """(?:укажи|введи|выбери)\p{L}* (?:свой |твой |ваш )?пол(?![\p{L}\p{N}_])|(?<![\p{L}\p{N}_])(?:ты|вы) (?:парень|девушка)|кого (?:ты |вы )?(?:ищешь|ищете|хочешь видеть|хотите видеть)""",
    "about" to """расскажи\p{L}* (?:немного )?о себе|что (?:ты |вы )?любишь|какие (?:у тебя |у вас )?интересы|(?:добавь|напиши|введи|измени|укажи)\p{L}* (?:новое |своё )?(?:описание|интересы)|чем (?:ты |вы )?увлека\p{L}*""",
    "message" to """(?:напиши|отправ|введи)\p{L}*[^.!?\n]{0,45}(?<![\p{L}\p{N}_])(?:письмо|сообщение)(?![\p{L}\p{N}_])|тво[её] письмо|текст сообщения""",
    "media" to """(?:пришли|отправ|загрузи|добавь|выбери|запиши)\p{L}*[^.!?\n]{0,60}(?<![\p{L}\p{N}_])(?:фото\p{L}*|видео|голосов\p{L}*|аудио\p{L}*)(?![\p{L}\p{N}_])|ещ[её] (?:одно |одну )?(?:фото|видео|фотографию)"""
).map { (kind, expression) -> kind to Regex(expression, RegexOption.IGNORE_CASE) }

internal fun serviceKind(text: String): String {
    val menu = text.lineSequence().mapNotNull { menuLine.matchEntire(it)?.groupValues?.get(2) }.toList()
    if (menu.any { it.contains("смотреть анкеты", true) } && menu.any { it.contains("моя анкета", true) }) {
        return "home"
    }
    return servicePatterns.firstOrNull { (_, pattern) -> pattern.containsMatchIn(text) }?.first ?: "other"
}

internal data class MenuAction(val label: String, val glyph: String)

internal fun serviceMenuAction(label: String, home: Boolean, profile: Boolean): MenuAction? {
    val command = label.lowercase().replace("\uFE0F", "").trimEnd { it.isWhitespace() || it == '⭐' || it == '.' }
    return when {
        home && command == "я больше не хочу никого искать" -> MenuAction("Приостановить поиск", "pause")
        (home || profile) && command == "активируй premium — будь в топе" -> MenuAction("Активировать Premium", "star")
        profile && command == "изменить фото/видео" -> MenuAction("Изменить фото и видео", "photo")
        profile && command == "изменить текст анкеты" -> MenuAction("Изменить текст анкеты", "letter")
        profile && command == "заполнить анкету заново" -> MenuAction("Заполнить анкету заново", "profile")
        else -> null
    }
}

private val sensitiveAction = Regex(
    """(?:удал|деактив|отключ|приостанов|выключ|скры)\p{L}*|не (?:хочу|искать|показывать|активировать)|выход из (?:поиска|знакомств)|заполнить анкету заново""",
    RegexOption.IGNORE_CASE
)

internal fun changesProfileVisibility(label: String): Boolean =
    sensitiveAction.containsMatchIn(label)

internal fun requiresTelegram(label: String): Boolean =
    label.startsWith("http://", true) || label.startsWith("https://", true) ||
        label.startsWith("tg:", true) || label.contains("t.me/", true) ||
        listOf("premium", "премиум", "подписк", "оплат", "купить", "донат", "звёзд", "звезд")
            .any { label.contains(it, true) }

private val linkPattern = Regex("""(?:https?://|tg://|(?<![\p{L}\p{N}./-])t\.me/)[^\s<>]+""", RegexOption.IGNORE_CASE)

internal fun containsServiceLink(text: String): Boolean = linkPattern.containsMatchIn(text)

internal fun telegramLink(text: String): String? =
    linkPattern.findAll(text).mapNotNull { match ->
        val url = match.value.trimEnd('.', ',', ')', ']', '"')
        when {
            url.startsWith("t.me/", true) -> "https://$url"
            url.startsWith("https://t.me/", true) || url.startsWith("tg://", true) -> url
            else -> null
        }
    }.firstOrNull()
internal fun serviceBody(text: String, buttons: List<String>): String {
    val labels = buttons.map { serviceLabel(text, it) }.toSet()
    val home = serviceKind(text) == "home"
    return text.lineSequence().filterNot { line ->
        val item = menuLine.matchEntire(line)?.groupValues?.get(2)?.trim()?.removeSuffix(".")
        (home && line.trim() == "***") || (item != null && item in labels)
    }.joinToString("\n").trim()
}
