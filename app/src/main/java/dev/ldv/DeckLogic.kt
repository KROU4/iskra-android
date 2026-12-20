package dev.ldv

internal fun swipeAction(offsetPx: Float, widthPx: Float, buttons: List<String>): String? {
    if (!offsetPx.isFinite() || !widthPx.isFinite() || widthPx <= 0f || offsetPx == 0f) return null
    val fraction = offsetPx.toDouble() / widthPx.toDouble()
    return when {
        fraction >= .25 -> buttons.firstOrNull { it == "❤️" || it == "❤" }
        fraction <= -.25 -> buttons.firstOrNull { it == "👎" }
        else -> null
    }
}

private val captionHeader = Regex(
    """^([^,\r\n]+),[ \t]*(\d{1,3}),[ \t]*([^,\r\n]+?)(?:[ \t]*[–—][ \t]*|[ \t]+-[ \t]+)([\s\S]*)$"""
)
private val captionWithoutBio = Regex("""^([^,\r\n]+),[ \t]*(\d{1,3}),[ \t]*([^,\r\n]+)$""")

internal fun splitCaption(text: String): List<String> {
    val caption = text.trim()
    val match = captionHeader.matchEntire(caption) ?: captionWithoutBio.matchEntire(caption)
        ?: return listOf(caption, "", "")
    val name = match.groupValues[1].trim()
    val city = match.groupValues[3].trim()
    if (name.isEmpty() || city.isEmpty()) return listOf(caption, "", "")
    return listOf("$name, ${match.groupValues[2]}", city, match.groupValues.getOrElse(4) { "" }.trim())
}
