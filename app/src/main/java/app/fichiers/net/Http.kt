package app.fichiers.net

import app.fichiers.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

/** Client HTTP unique : pas de cookies, pas d'identifiant, juste le nom de l'appli. */
object Http {

    /** Nom envoyé aux services (demandé par OpenStreetMap) : l'appli, jamais l'utilisateur. */
    val userAgent = "Fichiers/${BuildConfig.VERSION_NAME} (+https://github.com/TmzVQS/Fichiers)"

    val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .build()
    }

    /** Texte d'une adresse (exception si le serveur répond par une erreur). */
    suspend fun get(url: String): String = withContext(Dispatchers.IO) {
        client.newCall(Request.Builder().url(url).header("User-Agent", userAgent).build()).execute().use { r ->
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            r.body.string()
        }
    }
}
