package dev.ldv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HistoryTest {
    @Test
    fun `returns no result for empty history`() {
        assertNull(parseHistory(emptyList()))
    }

    @Test
    fun `returns no result when the newest message is outgoing`() {
        val messages = listOf(
            entry(3, text = "❤️", outgoing = true),
            entry(2, text = "Подпись анкеты", files = listOf(101)),
        )

        assertNull(parseHistory(messages))
    }

    @Test
    fun `uses the keyboard above a captioned profile photo for swiping`() {
        val keyboard = listOf("❤️⭐", "❤️", "💌 📹 🎤", "👎", "💤")
        val photo = entry(4, text = "Подпись анкеты", files = listOf(101))
        val messages = listOf(
            entry(2, text = "✨🔍", buttons = keyboard),
            photo,
            entry(1, buttons = listOf("1 🚀", "2", "3", "4")),
        )

        assertEquals(Parsed(photo.id, photo.text, photo.files, keyboard, true), parseHistory(messages))
    }

    @Test
    fun `keeps the previous incoming keyboard across an outgoing message`() {
        val keyboard = listOf("❤️", "👎")
        val messages = listOf(
            entry(1, text = "✨🔍", buttons = keyboard),
            entry(2, text = "❤️", outgoing = true),
            entry(3, text = "Следующая анкета", files = listOf(102)),
        )

        assertEquals(keyboard, requireNotNull(parseHistory(messages)).buttons)
    }

    @Test
    fun `returns the numeric menu without enabling swipes`() {
        val menu = entry(1, text = "Меню", buttons = listOf("1 🚀", "2", "3", "4"))

        assertEquals(Parsed(menu.id, menu.text, emptyList(), menu.buttons, false), parseHistory(listOf(menu)))
    }

    @Test
    fun `uses the notification keyboard in place of older swipe buttons`() {
        val notification = entry(2, text = "Уведомление", buttons = listOf("🚀 Смотреть анкеты"))
        val oldProfile = entry(1, text = "Предыдущая анкета", files = listOf(101), buttons = listOf("❤️", "👎"))
        val messages = listOf(notification, oldProfile)

        assertEquals(
            Parsed(notification.id, notification.text, emptyList(), notification.buttons, false),
            parseHistory(messages),
        )
    }

    @Test
    fun `groups the current album without older unrelated media`() {
        val messages = listOf(
            entry(4, files = listOf(102), album = 20),
            entry(2, files = listOf(201), album = 19),
            entry(3, text = "Подпись альбома", files = listOf(101), album = 20),
        )

        val parsed = requireNotNull(parseHistory(messages))
        assertEquals(listOf(101, 102), parsed.files.sorted())
        assertEquals("Подпись альбома", parsed.text)
    }

    @Test
    fun `does not enable swipes for media without a caption`() {
        val photo = entry(1, files = listOf(101), buttons = listOf("❤️", "👎"))

        assertFalse(requireNotNull(parseHistory(listOf(photo))).swipe)
    }

    @Test
    fun `does not enable swipes for a text message with reaction buttons`() {
        val message = entry(1, text = "Уведомление", buttons = listOf("❤️", "👎"))

        assertFalse(requireNotNull(parseHistory(listOf(message))).swipe)
    }

    @Test
    fun `does not treat the premium reaction as the ordinary heart`() {
        val photo = entry(1, text = "Подпись анкеты", files = listOf(101), buttons = listOf("❤️⭐", "👎"))

        assertFalse(requireNotNull(parseHistory(listOf(photo))).swipe)
    }

    @Test
    fun `requires the dislike button for swiping`() {
        val photo = entry(1, text = "Подпись анкеты", files = listOf(101), buttons = listOf("❤️"))

        assertFalse(requireNotNull(parseHistory(listOf(photo))).swipe)
    }

    @Test
    fun `enables swipes for album media with an earlier caption`() {
        val messages = listOf(
            entry(1, text = "Подпись альбома", files = listOf(101), buttons = listOf("❤️", "👎"), album = 20),
            entry(2, files = listOf(102), album = 20),
        )

        assertTrue(requireNotNull(parseHistory(messages)).swipe)
    }

    @Test
    fun `clears inherited reactions when the bot removes the keyboard`() {
        val messages = listOf(
            entry(1, buttons = listOf("❤️", "👎")),
            entry(2, text = "Подпись анкеты", files = listOf(101), keyboardChanged = true),
        )

        val parsed = requireNotNull(parseHistory(messages))
        assertEquals(emptyList<String>() to false, parsed.buttons to parsed.swipe)
    }

    @Test
    fun `keeps a location request separate from text buttons`() {
        val messages = listOf(entry(1, buttons = listOf("Назад"), locationButton = "Поделиться геопозицией"))

        val parsed = requireNotNull(parseHistory(messages))
        assertEquals(listOf("Назад") to "Поделиться геопозицией", parsed.buttons to parsed.locationButton)
    }

    @Test
    fun `reports inline actions on the current message`() {
        assertTrue(requireNotNull(parseHistory(listOf(entry(1, hasInline = true)))).hasInline)
    }

    @Test
    fun `does not inherit inline actions from an earlier message`() {
        val messages = listOf(entry(1, hasInline = true), entry(2, text = "Следующий шаг"))

        assertFalse(requireNotNull(parseHistory(messages)).hasInline)
    }

    @Test
    fun `attaches the preceding photo and caption to the profile editor`() {
        val messages = listOf(
            entry(1, text = "Подпись своей анкеты", files = listOf(101)),
            profileEditor(2),
        )

        val parsed = requireNotNull(parseHistory(messages))
        assertEquals(listOf(101) to "Подпись своей анкеты", parsed.files to parsed.profileText)
    }

    @Test
    fun `does not use a profile from before an outgoing message in the editor`() {
        val messages = listOf(
            entry(1, text = "Предыдущая анкета", files = listOf(101)),
            entry(2, text = "2", outgoing = true),
            profileEditor(3),
        )

        val parsed = requireNotNull(parseHistory(messages))
        assertEquals(emptyList<Int>() to "", parsed.files to parsed.profileText)
    }

    @Test
    fun `does not attach a profile displayed with a separate reaction keyboard to the editor`() {
        val messages = listOf(
            entry(1, buttons = listOf("❤️", "👎")),
            entry(2, text = "Чужая анкета", files = listOf(101)),
            profileEditor(3),
        )

        val parsed = requireNotNull(parseHistory(messages))
        assertEquals(emptyList<Int>() to "", parsed.files to parsed.profileText)
    }

    private fun profileEditor(id: Long) = entry(
        id,
        text = "1. Заполнить анкету заново.\n2. Изменить фото/видео.\n3. Изменить текст анкеты.",
        buttons = listOf("1", "2", "3"),
    )

    private fun entry(
        id: Long,
        text: String = "",
        files: List<Int> = emptyList(),
        buttons: List<String> = emptyList(),
        outgoing: Boolean = false,
        album: Long = 0,
        locationButton: String? = null,
        hasInline: Boolean = false,
        keyboardChanged: Boolean = buttons.isNotEmpty() || locationButton != null,
    ) = Entry(id, text, files, buttons, outgoing, album, locationButton, hasInline, keyboardChanged)
}
