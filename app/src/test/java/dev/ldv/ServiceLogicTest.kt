package dev.ldv

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ServiceLogicTest {
    @Test
    fun `uses the matching menu entry for a number with emoji`() {
        assertEquals("Смотреть анкеты", serviceLabel(homeMenu, "1 🚀"))
    }

    @Test
    fun `matches a multi digit button to its full number`() {
        val menu = "1. Первый пункт.\n10. Десятый пункт."

        assertEquals("Десятый пункт", serviceLabel(menu, "10"))
    }

    @Test
    fun `resolves a menu number followed by a closing parenthesis`() {
        assertEquals("Продолжить", serviceLabel("1) Продолжить.", "1"))
    }

    @Test
    fun `resolves a menu number followed by a spaced dash`() {
        assertEquals("Продолжить", serviceLabel("1 - Продолжить.", "1"))
    }

    @Test
    fun `preserves punctuation within the matching menu entry`() {
        assertEquals("Продолжить? Да", serviceLabel("1. Продолжить? Да.", "1"))
    }

    @Test
    fun `keeps a numeric button when the menu lacks a matching entry`() {
        assertEquals("3 🚀", serviceLabel(homeMenu, "3 🚀"))
    }

    @Test
    fun `keeps a numeric button when its menu entry is ambiguous`() {
        assertEquals("1 🚀", serviceLabel("1. Продолжить.\n1. Отмена.", "1 🚀"))
    }

    @Test
    fun `keeps a button when the number is followed by words`() {
        assertEquals("42 года", serviceLabel("42. Продолжить.", "42 года"))
    }

    @Test
    fun `keeps a nonnumeric button unchanged`() {
        assertEquals("🔍", serviceLabel(homeMenu, "🔍"))
    }

    @Test
    fun `classifies a prompt asking for age`() {
        assertEquals("age", serviceKind("Сколько тебе лет?"))
    }

    @Test
    fun `classifies a prompt asking for a name`() {
        assertEquals("name", serviceKind("Как тебя зовут?"))
    }

    @Test
    fun `classifies a prompt asking for a city`() {
        assertEquals("city", serviceKind("Из какого ты города?"))
    }

    @Test
    fun `classifies a prompt asking for gender`() {
        assertEquals("gender", serviceKind("Укажи свой пол."))
    }

    @Test
    fun `classifies a prompt asking for a bio`() {
        assertEquals("about", serviceKind("Расскажи о себе."))
    }

    @Test
    fun `classifies a prompt asking for profile media`() {
        assertEquals("media", serviceKind("Пришли фото или видео."))
    }

    @Test
    fun `classifies the main menu`() {
        assertEquals("home", serviceKind(homeMenu))
    }

    @Test
    fun `classifies a like notification`() {
        assertEquals("likes", serviceKind("Ты кому-то понравился!"))
    }

    @Test
    fun `classifies a mutual match notification`() {
        assertEquals("match", serviceKind("У вас взаимная симпатия!"))
    }

    @Test
    fun `classifies a prompt asking for a message`() {
        assertEquals("message", serviceKind("Напиши сообщение."))
    }

    @Test
    fun `classifies a message prompt with video or voice options as message`() {
        assertEquals("message", serviceKind("Напиши сообщение или отправь видео / голосовое"))
    }

    @Test
    fun `classifies unfamiliar content as other`() {
        assertEquals("other", serviceKind("Временная ошибка"))
    }

    @Test
    fun `classifies blank text as other`() {
        assertEquals("other", serviceKind(" \r\n\t"))
    }

    @Test
    fun `removes the home separator while preserving the hint`() {
        val text = "Выбери действие.\n***\n$homeMenu"

        assertEquals("Выбери действие.\n$homeMenu", serviceBody(text, emptyList()))
    }

    @Test
    fun `omits only home menu entries represented by buttons`() {
        val text = "Выбери действие.\n$homeMenu"

        assertEquals("Выбери действие.\n2. Моя анкета.", serviceBody(text, listOf("1 🚀")))
    }

    @Test
    fun `leaves the home hint when all menu entries have buttons`() {
        val text = "$homeMenu\n***\nМожно вернуться позже."

        assertEquals("Можно вернуться позже.", serviceBody(text, listOf("1 🚀", "2")))
    }

    @Test
    fun `extracts an HTTPS link to Telegram from a sentence`() {
        assertEquals("https://t.me/example", telegramLink("Открой (https://t.me/example)."))
    }

    @Test
    fun `normalizes a bare Telegram link to HTTPS`() {
        assertEquals("https://t.me/example", telegramLink("Открой t.me/example."))
    }

    @Test
    fun `accepts a Telegram app link`() {
        assertEquals("tg://resolve?domain=example", telegramLink("tg://resolve?domain=example"))
    }

    @Test
    fun `rejects URLs that imitate the Telegram domain`() {
        val lookalikes = listOf(
            "https://t.me.example.org/example",
            "https://t.me@fake.example/example",
            "https://fake.example/t.me/example",
            "fake-t.me/example",
        )
        for (link in lookalikes) {
            assertNull(link, telegramLink(link))
        }
    }

    @Test
    fun `rejects a Telegram web link over HTTP`() {
        assertNull(telegramLink("http://t.me/example"))
    }

    @Test
    fun `requires confirmation for an action that stops showing the profile`() {
        assertTrue(changesProfileVisibility("Приостановить поиск"))
    }

    @Test
    fun `requires confirmation before resetting the profile`() {
        assertTrue(changesProfileVisibility("Заполнить анкету заново"))
    }

    @Test
    fun `allows opening the profile without a visibility confirmation`() {
        assertFalse(changesProfileVisibility("Моя анкета"))
    }

    @Test
    fun `routes a premium purchase to Telegram`() {
        assertTrue(requiresTelegram("Активировать Premium"))
    }

    @Test
    fun `routes a Telegram link to Telegram`() {
        assertTrue(requiresTelegram("https://t.me/example"))
    }

    @Test
    fun `allows browsing profiles in the app`() {
        assertFalse(requiresTelegram("Смотреть анкеты"))
    }

    private val homeMenu = "1. Смотреть анкеты.\n2. Моя анкета."
}
