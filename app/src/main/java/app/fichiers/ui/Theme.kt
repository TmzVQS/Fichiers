package app.fichiers.ui

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import app.fichiers.data.Kind

private val LightFallback = lightColorScheme(
    primary = Color(0xFF3557D6), onPrimary = Color.White,
    primaryContainer = Color(0xFFDDE1FF), onPrimaryContainer = Color(0xFF001257),
    secondaryContainer = Color(0xFFE0E1F9), surface = Color(0xFFFBF8FF), background = Color(0xFFFBF8FF),
    surfaceContainer = Color(0xFFEFEDF7), surfaceContainerHigh = Color(0xFFE9E7F1), surfaceContainerLow = Color(0xFFF5F2FC),
)
private val DarkFallback = darkColorScheme(
    primary = Color(0xFFB8C3FF), onPrimary = Color(0xFF002388),
    primaryContainer = Color(0xFF1C3EBE), onPrimaryContainer = Color(0xFFDDE1FF),
    secondaryContainer = Color(0xFF424659), surface = Color(0xFF121318), background = Color(0xFF121318),
    surfaceContainer = Color(0xFF1F1F25), surfaceContainerHigh = Color(0xFF292A2F), surfaceContainerLow = Color(0xFF1B1B21),
)

/** Couleurs Material You (celles du fond d'écran) si possible, sinon un bleu sobre ; clair ou sombre selon le système. */
@Composable
fun FichiersTheme(content: @Composable () -> Unit) {
    val dark = isSystemInDarkTheme()
    val context = LocalContext.current
    val scheme = when {
        Build.VERSION.SDK_INT >= 31 -> if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> DarkFallback
        else -> LightFallback
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

/** Couleur d'une famille de fichiers (icônes) : lisible en clair comme en sombre. */
fun kindColor(kind: Kind, dark: Boolean): Color = when (kind) {
    Kind.FOLDER -> if (dark) Color(0xFF9DB3FF) else Color(0xFF3557D6)
    Kind.IMAGE -> if (dark) Color(0xFFFFB4A9) else Color(0xFFC23A2B)
    Kind.VIDEO -> if (dark) Color(0xFFF2B0FF) else Color(0xFF8E2AA8)
    Kind.AUDIO -> if (dark) Color(0xFFFFC48A) else Color(0xFFB35A00)
    Kind.PDF -> if (dark) Color(0xFFFF9B9B) else Color(0xFFC62828)
    Kind.DOCUMENT -> if (dark) Color(0xFF8EC5FF) else Color(0xFF1565C0)
    Kind.SHEET -> if (dark) Color(0xFF8FDCA0) else Color(0xFF2E7D32)
    Kind.SLIDES -> if (dark) Color(0xFFFFB27A) else Color(0xFFD84315)
    Kind.TEXT, Kind.CODE -> if (dark) Color(0xFFB9C3D0) else Color(0xFF4A5563)
    Kind.ARCHIVE -> if (dark) Color(0xFFE6C27A) else Color(0xFF8D6200)
    Kind.APK -> if (dark) Color(0xFF9EE29A) else Color(0xFF2E7D32)
    Kind.EBOOK -> if (dark) Color(0xFFD6B4FF) else Color(0xFF6A3FB5)
    Kind.FONT -> if (dark) Color(0xFFB9C3D0) else Color(0xFF4A5563)
    Kind.OTHER -> if (dark) Color(0xFFB0B4BE) else Color(0xFF5F6470)
}
