package app.fichiers.service

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import app.fichiers.FichiersApp
import app.fichiers.MainActivity
import app.fichiers.R
import app.fichiers.data.Fs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Garde Fichiers en vie pendant les longues opérations (copie de gros dossiers…) et affiche leur
 * progression dans une notification, avec un bouton « Annuler ». S'arrête seul à la fin.
 */
class OperationService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var watcher: Job? = null
    private var lastStartId = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) {
            Operations.cancel()
            if (watcher == null) stopSelf(startId)
            return START_NOT_STICKY
        }
        lastStartId = startId
        ServiceCompat.startForeground(this, NOTIF_ID, build(Operations.running.value),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        if (watcher == null) watcher = scope.launch {
            var idle = 0
            val nm = getSystemService(android.app.NotificationManager::class.java)
            // Progression deux fois par seconde ; arrêt quand plus rien ne tourne depuis 2 s
            while (true) {
                delay(500)
                val r = Operations.running.value
                idle = if (r == null) idle + 1 else 0
                // Tout se passe sur le fil principal : aucune nouvelle demande ne peut s'intercaler ici
                if (idle >= 4) { watcher = null; stopSelf(lastStartId); break }
                if (r != null) runCatching { nm?.notify(NOTIF_ID, build(r)) }
                awake(r != null && !waiting)
            }
        }
        return START_NOT_STICKY
    }

    /** Copie en cours, écran éteint : le téléphone ne s'endort pas au milieu (sauf en attendant une réponse). */
    private val wake by lazy {
        getSystemService(android.os.PowerManager::class.java).newWakeLock(android.os.PowerManager.PARTIAL_WAKE_LOCK, "fichiers:operation").apply { setReferenceCounted(false) }
    }
    private fun awake(on: Boolean) { if (on) wake.acquire(60_000) else if (wake.isHeld) wake.release() }

    /** Une question (nom déjà pris, mot de passe) attend une réponse dans l'appli. */
    private val waiting get() = Operations.conflict.value != null || Operations.password.value != null

    /** Android limite ces services à 6 h par jour : on s'arrête proprement (la copie continue tant que l'appli vit). */
    override fun onTimeout(startId: Int, fgsType: Int) { stopSelf() }

    private fun build(r: Running?): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val cancel = PendingIntent.getService(this, 1, Intent(this, OperationService::class.java).setAction(ACTION_CANCEL),
            PendingIntent.FLAG_IMMUTABLE)
        val p = r?.progress
        val b = NotificationCompat.Builder(this, FichiersApp.CHANNEL_OPERATIONS)
            .setSmallIcon(R.drawable.ic_stat_folder)
            .setContentTitle(r?.op?.title ?: "Fichiers")
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .addAction(0, "Annuler", cancel)
        if (waiting) {
            b.setContentText("En attente de ta réponse : ouvre Fichiers")
        } else if (p != null && p.measurable) {
            b.setProgress(1000, (p.fraction * 1000).toInt(), false)
            b.setContentText("${p.label} · ${p.current}")
        } else {
            b.setProgress(0, 0, true)
            b.setContentText(p?.current ?: "En cours…")
        }
        if ((r?.queued ?: 0) > 0) b.setSubText("${r!!.queued} en attente")
        return b.build()
    }

    override fun onDestroy() {
        awake(false)
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val NOTIF_ID = 77
        private const val ACTION_CANCEL = "app.fichiers.CANCEL"
    }
}
