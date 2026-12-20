package dev.ldv

import android.content.Context
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf

data class Screen(
    val step: String = "keys",
    val hint: String = "",
    val busy: Boolean = false,
    val error: String = "",
    val card: Card? = null,
)

data class Card(
    val id: Long,
    val text: String,
    val media: List<String>,
    val buttons: List<String>,
    val swipe: Boolean,
    val locationButton: String? = null,
    val hasInline: Boolean = false,
    val profileText: String = "",
)

object Session {
    private val current = mutableStateOf(Screen())
    val state: State<Screen> = current
    lateinit var tg: Telegram
        private set

    fun init(context: Context) {
        if (!::tg.isInitialized) {
            tg = Telegram(context.applicationContext) { current.value = it }
        }
    }
}
