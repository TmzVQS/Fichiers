package app.fichiers

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.os.Bundle
import android.os.Environment
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.fragment.app.FragmentActivity
import app.fichiers.ui.FichiersTheme
import app.fichiers.ui.MainViewModel
import app.fichiers.ui.PickMode
import java.io.File

/**
 * « Joindre un fichier » depuis une autre appli : on parcourt comme d'habitude, et le fichier choisi
 * est remis à l'appli par un lien temporaire en lecture seule.
 */
class PickerActivity : FragmentActivity() {

    private val vm: MainViewModel by viewModels()
    private var hasAccess by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setResult(Activity.RESULT_CANCELED)
        vm.pickMode = PickMode(intent?.type ?: "*/*", intent?.getBooleanExtra(Intent.EXTRA_ALLOW_MULTIPLE, false) == true)
        vm.onPicked = ::deliver
        hasAccess = Environment.isExternalStorageManager()
        setContent { FichiersTheme { AppRoot(vm, hasAccess, onPick = ::deliver, onCancelPick = { finish() }) } }
    }

    override fun onResume() {
        super.onResume()
        hasAccess = Environment.isExternalStorageManager()
    }

    private fun deliver(files: List<File>) {
        if (files.isEmpty()) return
        val chosen = if (vm.pickMode?.multiple == true) files else files.take(1)
        val uris = chosen.map { Opener.uri(this, it) }
        val result = Intent().setData(uris.first()).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        if (uris.size > 1) result.clipData = ClipData.newRawUri(null, uris.first()).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
        setResult(Activity.RESULT_OK, result)
        finish()
    }
}
