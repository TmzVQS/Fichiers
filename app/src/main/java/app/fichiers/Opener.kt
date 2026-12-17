package app.fichiers

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.net.Uri
import androidx.core.content.FileProvider
import app.fichiers.data.Kinds
import java.io.File

/** Passer un fichier aux autres applis : ouvrir, partager, installer. Seulement des liens temporaires en lecture. */
object Opener {

    fun uri(context: Context, file: File): Uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)

    /** Ouvre avec l'appli par défaut ([choose] : toujours proposer la liste). Faux si aucune appli ne sait l'ouvrir. */
    fun view(context: Context, file: File, choose: Boolean = false, mime: String = Kinds.mime(file.name)): Boolean {
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri(context, file), mime)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            context.startActivity(if (choose) Intent.createChooser(intent, "Ouvrir avec").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) else intent)
            true
        } catch (e: ActivityNotFoundException) {
            false
        } catch (e: IllegalArgumentException) {
            false // fichier hors des emplacements partageables
        }
    }

    fun share(context: Context, files: List<File>) {
        if (files.isEmpty()) return
        val uris = files.map { uri(context, it) }
        val mimes = files.map { Kinds.mime(it.name) }.distinct()
        val mime = when {
            mimes.size == 1 -> mimes.first()
            mimes.all { it.substringBefore('/') == mimes.first().substringBefore('/') } -> mimes.first().substringBefore('/') + "/*"
            else -> "*/*"
        }
        val intent = if (uris.size == 1) {
            Intent(Intent.ACTION_SEND).putExtra(Intent.EXTRA_STREAM, uris.first())
        } else {
            Intent(Intent.ACTION_SEND_MULTIPLE).putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
        }
        intent.type = mime
        intent.clipData = ClipData.newRawUri(null, uris.first()).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        // Des milliers de fichiers d'un coup : Android refuse (l'appli plantait)
        runCatching { context.startActivity(Intent.createChooser(intent, "Partager").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.onFailure {
            android.widget.Toast.makeText(context, "Trop de fichiers à partager d'un coup : compresse-les d'abord en zip.", android.widget.Toast.LENGTH_LONG).show()
        }
    }

    /** Installation d'une APK par l'installateur d'Android (il demande l'autorisation la première fois). */
    fun install(context: Context, apk: File): Boolean = view(context, apk, mime = "application/vnd.android.package-archive")

    /** Raccourci vers un dossier sur l'écran d'accueil. */
    fun pinFolder(context: Context, dir: File): Boolean {
        val sm = context.getSystemService(ShortcutManager::class.java) ?: return false
        if (!sm.isRequestPinShortcutSupported) return false
        val info = ShortcutInfo.Builder(context, "dossier:" + dir.path)
            .setShortLabel(dir.name.ifBlank { "Stockage" })
            .setLongLabel(dir.path)
            .setIcon(Icon.createWithResource(context, R.mipmap.ic_launcher))
            .setIntent(Intent(ACTION_OPEN_FOLDER).setClass(context, MainActivity::class.java).putExtra(EXTRA_PATH, dir.path))
            .build()
        return sm.requestPinShortcut(info, null)
    }

    const val ACTION_OPEN_FOLDER = "app.fichiers.OPEN_FOLDER"
    const val EXTRA_PATH = "path"
}
