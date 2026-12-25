package app.fichiers.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import app.fichiers.data.Kind

/** Les couleurs de Fichiers, en clair ou en sombre selon le réglage Apparence (au départ : comme le téléphone). */
@Composable
fun FichiersTheme(content: @Composable () -> Unit) {
    val look by (LocalContext.current.applicationContext as app.fichiers.FichiersApp).store.theme.collectAsState()
    val dark = when (look) { "light" -> false; "dark" -> true; else -> isSystemInDarkTheme() }
    MaterialTheme(colorScheme = if (dark) SoftDark else SoftLight, typography = SoftType, content = content)
}

/** Couleur d'une famille de fichiers : fond de pastille, avec un dessin blanc dessus. */
fun kindColor(kind: Kind): Color = when (kind) {
    Kind.FOLDER -> Color(0xFF3557D6)
    Kind.IMAGE -> Color(0xFFC23A2B)
    Kind.VIDEO -> Color(0xFF8E2AA8)
    Kind.AUDIO -> Color(0xFFB35A00)
    Kind.PDF -> Color(0xFFC62828)
    Kind.DOCUMENT -> Color(0xFF1565C0)
    Kind.SHEET -> Color(0xFF2E7D32)
    Kind.SLIDES -> Color(0xFFD84315)
    Kind.TEXT, Kind.CODE -> Color(0xFF4A5563)
    Kind.ARCHIVE -> Color(0xFF8D6200)
    Kind.APK -> Color(0xFF2E7D32)
    Kind.EBOOK -> Color(0xFF6A3FB5)
    Kind.FONT -> Color(0xFF4A5563)
    Kind.OTHER -> Color(0xFF5F6470)
}
