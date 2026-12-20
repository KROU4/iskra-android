package dev.ldv

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy

internal data class Preferences(
    val swipeHaptics: Boolean = true,
    val confirmLikes: Boolean = false,
    val secureScreen: Boolean = false
)

internal class IskraPreferences(context: Context) {
    private val storage = context.getSharedPreferences("iskra_preferences", Context.MODE_PRIVATE)

    fun load() = Preferences(
        swipeHaptics = storage.getBoolean("swipe_haptics", true),
        confirmLikes = storage.getBoolean("confirm_likes", false),
        secureScreen = storage.getBoolean("secure_screen", false)
    )

    fun save(preferences: Preferences) {
        storage.edit()
            .putBoolean("swipe_haptics", preferences.swipeHaptics)
            .putBoolean("confirm_likes", preferences.confirmLikes)
            .putBoolean("secure_screen", preferences.secureScreen)
            .apply()
    }
}

@Composable
internal fun SettingsDialog(
    preferences: Preferences,
    onChange: (Preferences) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Настройки", fontWeight = FontWeight.Bold) },
        containerColor = MaterialTheme.colorScheme.background,
        properties = DialogProperties(
            securePolicy = if (preferences.secureScreen) SecureFlagPolicy.SecureOn else SecureFlagPolicy.SecureOff
        ),
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                SettingsToggle("Виброотклик при свайпе", "Короткая вибрация при выборе реакции свайпом.",
                    preferences.swipeHaptics) { onChange(preferences.copy(swipeHaptics = it)) }
                HorizontalDivider()
                SettingsToggle("Подтверждать лайки", "Запрашивать подтверждение перед отправкой лайка.",
                    preferences.confirmLikes) { onChange(preferences.copy(confirmLikes = it)) }
                HorizontalDivider()
                SettingsToggle("Защита экрана", "Скрывает содержимое в обзоре приложений и блокирует снимки экрана.",
                    preferences.secureScreen) { onChange(preferences.copy(secureScreen = it)) }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Готово") } }
    )
}

@Composable
private fun SettingsToggle(title: String, description: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
            Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}
