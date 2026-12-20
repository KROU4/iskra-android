package dev.ldv

import androidx.core.content.FileProvider

// Доступ выдаётся установщику только на URI проверенного APK.
class UpdateFileProvider : FileProvider()
