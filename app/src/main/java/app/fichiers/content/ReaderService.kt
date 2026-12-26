package app.fichiers.content

import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Binder
import android.os.IBinder
import android.os.Parcel
import android.os.Process
import android.os.RemoteException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Lecture du contenu dans un processus à part (« :lecture ») : un PDF ou une image abîmés qui font tomber le code
 * natif, ou qui n'en finissent pas, n'arrêtent que lui. Fichiers continue et passe au suivant.
 */
class ReaderService : Service() {

    private val reader by lazy { Reader(applicationContext) }

    private val binder = object : Binder() {
        override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
            when (code) {
                PID -> reply?.writeInt(Process.myPid())
                READ -> {
                    val path = data.readString() ?: return false
                    // Ne gêne ni l'écran ni les autres applis
                    Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                    val text = try { synchronized(reader) { reader.read(File(path)) } } catch (_: Throwable) { null }
                    // Compressé : un message entre processus est limité à 1 Mo
                    val bytes = text?.let { t -> ByteArrayOutputStream().also { o -> GZIPOutputStream(o).use { it.write(t.toByteArray()) } }.toByteArray() }
                    if (bytes == null || bytes.size > 700_000) reply?.writeInt(0) else { reply?.writeInt(1); reply?.writeByteArray(bytes) }
                }
                LOOK -> {
                    val path = data.readString() ?: return false
                    Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                    val look = try { synchronized(reader) { reader.look(File(path)) } } catch (_: Throwable) { null }
                    if (look == null) reply?.writeInt(0) else { reply?.writeInt(1); reply?.writeByteArray(look) }
                }
                else -> return super.onTransact(code, data, reply, flags)
            }
            return true
        }
    }

    override fun onBind(intent: Intent?): IBinder = binder

    companion object {
        const val PID = IBinder.FIRST_CALL_TRANSACTION
        const val READ = IBinder.FIRST_CALL_TRANSACTION + 1
        const val LOOK = IBinder.FIRST_CALL_TRANSACTION + 2
    }
}

/** Côté Fichiers : confie les lectures au processus à part, et l'arrête s'il tombe, s'éternise ou n'est plus utile. */
class ReaderClient(private val context: Context) {

    sealed interface Result {
        data class Text(val text: String) : Result
        /** Ce que montre la photo ([app.fichiers.content.Look]). */
        class Seen(val look: ByteArray) : Result
        /** Abîmé, chiffré, trop gros. */
        data object Unreadable : Result
        /** Le lecteur est tombé ou n'a pas répondu à temps : la faute de ce fichier, ou du téléphone à court de mémoire. */
        data object Lost : Result
        /** Le lecteur n'a pas pu démarrer : aucun rapport avec ce fichier. */
        data object NoReader : Result
    }

    private class Link(val connection: ServiceConnection, val binder: IBinder, val pid: Int)
    @Volatile private var link: Link? = null

    suspend fun read(file: File): Result = ask(ReaderService.READ, file) { r ->
        Result.Text(GZIPInputStream(r.createByteArray()!!.inputStream()).use { it.readBytes() }.decodeToString())
    }

    suspend fun look(file: File): Result = ask(ReaderService.LOOK, file) { Result.Seen(it.createByteArray()!!) }

    private suspend fun ask(what: Int, file: File, answer: (Parcel) -> Result): Result = withContext(Dispatchers.IO) {
        val l = connect() ?: return@withContext Result.NoReader
        coroutineScope {
            // Annulation ou délai dépassé : l'appel ci-dessous ne rend la main que si le processus s'arrête
            busy = l
            val watch = launch(start = CoroutineStart.UNDISPATCHED) { try { delay(HARD_LIMIT_MS) } finally { if (!answered(l)) close() } }
            val data = Parcel.obtain(); val reply = Parcel.obtain()
            val r = try {
                data.writeString(file.path)
                l.binder.transact(what, data, reply, 0)
                if (reply.readInt() == 1) answer(reply) else Result.Unreadable
            } catch (_: RemoteException) { close(); Result.Lost } finally { busy = null; data.recycle(); reply.recycle() }
            watch.cancel()
            currentCoroutineContext().ensureActive()
            r
        }
    }

    @Volatile private var busy: Link? = null
    private fun answered(l: Link) = busy !== l

    private suspend fun connect(): Link? {
        link?.let { if (it.binder.isBinderAlive) return it else close() }
        val ready = CompletableDeferred<IBinder?>()
        val c = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) { ready.complete(service) }
            override fun onServiceDisconnected(name: ComponentName?) {}
            override fun onBindingDied(name: ComponentName?) { ready.complete(null) }
            override fun onNullBinding(name: ComponentName?) { ready.complete(null) }
        }
        val asked = runCatching { context.bindService(Intent(context, ReaderService::class.java), c, Context.BIND_AUTO_CREATE or Context.BIND_NOT_FOREGROUND) }.getOrDefault(false)
        val binder = try { if (asked) withTimeoutOrNull(15_000) { ready.await() } else null }
            catch (e: kotlinx.coroutines.CancellationException) { runCatching { context.unbindService(c) }; throw e }
        val pid = binder?.let { b ->
            val d = Parcel.obtain(); val r = Parcel.obtain()
            try { b.transact(ReaderService.PID, d, r, 0); r.readInt() } catch (_: RemoteException) { null } finally { d.recycle(); r.recycle() }
        }
        if (binder == null || pid == null) { runCatching { context.unbindService(c) }; return null }
        return Link(c, binder, pid).also { link = it }
    }

    /** Rend toute la mémoire (Tesseract en occupe des dizaines de Mo). */
    @Synchronized
    fun close() {
        val l = link ?: return
        link = null
        runCatching { context.unbindService(l.connection) }
        if (l.pid != Process.myPid()) Process.killProcess(l.pid)
    }

    private companion object {
        /** Aucun fichier ne bloque plus longtemps (la lecture s'arrête d'elle-même bien avant, sauf blocage). */
        const val HARD_LIMIT_MS = 120_000L
    }
}
