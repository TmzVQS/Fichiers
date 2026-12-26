package app.fichiers.content

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import app.fichiers.FichiersApp
import app.fichiers.MainActivity
import app.fichiers.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Garde Fichiers en vie pendant l'analyse des documents, ou le téléchargement qui reconnaît les photos, quand on quitte l'appli, avec une notification discrète (sans
 * son) qui dit où elle en est et permet de l'arrêter. Le travail lui-même reste dans [ContentSearch], qui dit quand ce
 * service est utile ([ContentSearch.background]) ; il s'arrête seul à la fin.
 */
class IndexService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val content get() = (application as FichiersApp).content
    private var watching = false
    private var lastStartId = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        if (intent?.action == ACTION_STOP) {
            content.stopBackground()
            if (!watching) stopSelf(startId)
            return START_NOT_STICKY
        }
        // Toujours fait, même si l'analyse vient de finir : Android l'exige après startForegroundService
        ServiceCompat.startForeground(this, NOTIF_ID, build(content.status.value, content.fetch.value), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        if (!watching) {
            watching = true
            scope.launch {
                // Plus utile : arrêt aussitôt (une nouvelle demande arrivée entre-temps garde le service, grâce à son numéro)
                content.background.collect { if (!it) { awake(false); stopSelf(lastStartId) } }
            }
            scope.launch {
                val nm = getSystemService(NotificationManager::class.java)
                while (true) {
                    delay(2_000)
                    if (content.background.value) { awake(true); runCatching { nm?.notify(NOTIF_ID, build(content.status.value, content.fetch.value)) } }
                }
            }
        }
        if (content.background.value) awake(true) else stopSelf(startId)
        return START_NOT_STICKY
    }

    /** Écran éteint : le téléphone ne s'endort pas au milieu de l'analyse. Toujours limité, au cas où. */
    private val wake by lazy {
        getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "fichiers:analyse").apply { setReferenceCounted(false) }
    }
    private fun awake(on: Boolean) { if (on) wake.acquire(60_000) else if (wake.isHeld) wake.release() }

    /** Android limite ces services à 6 h par jour : l'analyse reprendra en charge, ou à la prochaine ouverture. */
    override fun onTimeout(startId: Int, fgsType: Int) { content.backgroundTimedOut(); stopSelf() }

    /** Jamais le nom d'un fichier : la notification peut se voir écran verrouillé. */
    private fun build(s: ContentSearch.Status, f: ContentSearch.Fetch): Notification {
        val download = f as? ContentSearch.Fetch.Running
        val open = PendingIntent.getActivity(this, 2, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 3, Intent(this, IndexService::class.java).setAction(ACTION_STOP), PendingIntent.FLAG_IMMUTABLE)
        val known = s.running && s.total > 0
        return NotificationCompat.Builder(this, FichiersApp.CHANNEL_CONTENT)
            .setSmallIcon(R.drawable.ic_stat_folder)
            .setContentTitle(if (download != null) "Reconnaissance des photos" else "Analyse des fichiers")
            .setContentText(if (download != null) "Téléchargement : ${(download.progress * 100).toInt()} %" else if (known) "${s.done} sur ${s.total} fichiers" else "Préparation…")
            .setProgress(if (download != null) 100 else if (known) s.total else 0, if (download != null) (download.progress * 100).toInt() else if (known) s.done else 0, download == null && !known)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(0, "Arrêter", stop)
            .build()
    }

    override fun onDestroy() {
        awake(false)
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val NOTIF_ID = 78
        private const val ACTION_STOP = "app.fichiers.STOP_INDEX"
    }
}
