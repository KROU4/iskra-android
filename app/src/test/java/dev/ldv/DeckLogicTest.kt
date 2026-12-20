package dev.ldv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DeckLogicTest {
    @Test
    fun `returns the ordinary heart at the right swipe threshold`() {
        assertEquals("❤️", swipeAction(50f, 200f, listOf("❤️⭐", "❤️", "👎")))
    }

    @Test
    fun `returns the heart without a variation selector`() {
        assertEquals("❤", swipeAction(75f, 200f, listOf("👎", "❤")))
    }

    @Test
    fun `returns the dislike at the left swipe threshold`() {
        assertEquals("👎", swipeAction(-50f, 200f, listOf("❤️", "👎")))
    }

    @Test
    fun `returns no action below the swipe threshold`() {
        val buttons = listOf("❤️", "👎")
        for (offset in listOf(-49.99f, 0f, 49.99f)) {
            assertNull("offset = $offset", swipeAction(offset, 200f, buttons))
        }
    }

    @Test
    fun `returns no action when the width is invalid`() {
        for (width in listOf(0f, -200f, Float.NaN, Float.POSITIVE_INFINITY)) {
            assertNull("width = $width", swipeAction(100f, width, listOf("❤️", "👎")))
        }
    }

    @Test
    fun `returns no action when the offset is nonfinite`() {
        for (offset in listOf(Float.NaN, Float.NEGATIVE_INFINITY, Float.POSITIVE_INFINITY)) {
            assertNull("offset = $offset", swipeAction(offset, 200f, listOf("❤️", "👎")))
        }
    }

    @Test
    fun `requires an exact ordinary heart for a right swipe`() {
        assertNull(swipeAction(100f, 200f, listOf("❤️⭐", " ❤️", "👎")))
    }

    @Test
    fun `requires an exact dislike for a left swipe`() {
        assertNull(swipeAction(-100f, 200f, listOf("👎 ", "❤️")))
    }

    @Test
    fun `splits a profile caption at each supported dash separator`() {
        for (separator in listOf(" – ", " — ", " - ")) {
            assertEquals(
                "separator = $separator",
                listOf("Имя, 22", "Минск", "текст"),
                splitCaption("Имя, 22, Минск${separator}текст"),
            )
        }
    }

    @Test
    fun `returns an empty description for a caption without a bio`() {
        assertEquals(listOf("Имя, 22", "Минск", ""), splitCaption("Имя, 22, Минск"))
    }

    @Test
    fun `returns the whole trimmed caption when the profile template is absent`() {
        assertEquals(
            listOf("Имя, город — произвольный текст", "", ""),
            splitCaption("  Имя, город — произвольный текст  "),
        )
    }

    @Test
    fun `preserves line breaks and punctuation inside the bio`() {
        val bio = "Первая строка\n\nВторая, со знаком — и дефисом"
        assertEquals(listOf("Имя, 22", "Минск", bio), splitCaption("Имя, 22, Минск — $bio"))
    }

    @Test
    fun `keeps an unspaced hyphen in the city name`() {
        assertEquals(
            listOf("Имя, 22", "Санкт-Петербург", "текст"),
            splitCaption("Имя, 22, Санкт-Петербург - текст"),
        )
    }
}
