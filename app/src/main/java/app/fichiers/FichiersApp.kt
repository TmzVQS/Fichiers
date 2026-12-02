package app.fichiers

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import app.fichiers.data.Store
import app.fichiers.data.Volumes
import app.fichiers.update.Updater
import app.fichiers.vault.Vault
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.video.VideoFrameDecoder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class FichiersApp : Application(), SingletonImageLoader.Factory {

    /** Tâches qui doivent survivre à l'écran (copies, nettoyage de la corbeille). */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    lateinit var store: Store; private set
    lateinit var updater: Updater; private set
    lateinit var vault: Vault; private set

    /** Vignettes : images et images de vidéos. */
    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context).components { add(VideoFrameDecoder.Factory()) }.build()

    override fun onCreate() {
        super.onCreate()
        store = Store(this)
        updater = Updater(this)
        vault = Vault(this)
        vault.clearOpened()
        // Coffre : verrouillé dès qu'on quitte l'appli ; les copies déchiffrées pour d'autres applis
        // sont effacées au retour (le temps que l'autre appli les lise)
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) { vault.clearOpened() }
            override fun onStop(owner: LifecycleOwner) { vault.onAppHidden() }
        })
        getSystemService(NotificationManager::class.java)?.createNotificationChannel(
            NotificationChannel(CHANNEL_OPERATIONS, getString(R.string.channel_operations), NotificationManager.IMPORTANCE_LOW))
        // Corbeille : ce qui y est depuis plus de 30 jours part pour de bon
        scope.launch { runCatching { Volumes.purgeTrash(this@FichiersApp) } }
        scope.launch { if (store.autoCheckUpdates.value) updater.check() }
    }

    companion object {
        const val CHANNEL_OPERATIONS = "operations"
    }
}
