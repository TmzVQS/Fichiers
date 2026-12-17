package app.fichiers.ui

import android.content.ContentUris
import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore
import android.util.Size
import coil3.ImageLoader
import coil3.asImage
import coil3.decode.DataSource
import coil3.fetch.FetchResult
import coil3.fetch.Fetcher
import coil3.fetch.ImageFetchResult
import coil3.request.ImageRequest
import coil3.request.Options
import java.io.File

/**
 * Vignette d'une photo ou d'une vidéo, préparée et gardée par Android quand le fichier est dans son index : une
 * liste ne relit plus chaque photo en entier. Sinon (fichier caché, tout juste modifié…), le fichier lui-même, réduit.
 */
data class IndexThumb(val path: String, val modified: Long) {
    class Factory : Fetcher.Factory<IndexThumb> {
        override fun create(data: IndexThumb, options: Options, imageLoader: ImageLoader) = Fetcher { load(data, options.context, imageLoader) }

        private suspend fun load(t: IndexThumb, context: Context, loader: ImageLoader): FetchResult? {
            val bmp = runCatching { indexed(context, t)?.let { context.contentResolver.loadThumbnail(it, Size(PX, PX), null) } }.getOrNull()
            if (bmp != null) {
                val hw = runCatching { bmp.copy(Bitmap.Config.HARDWARE, false) }.getOrNull()
                if (hw != null) bmp.recycle()
                return ImageFetchResult((hw ?: bmp).asImage(), isSampled = true, dataSource = DataSource.DISK)
            }
            val image = loader.execute(ImageRequest.Builder(context).data(File(t.path)).size(PX).build()).image ?: return null
            return ImageFetchResult(image, isSampled = true, dataSource = DataSource.DISK)
        }

        /** L'élément de l'index d'Android, s'il correspond bien au fichier actuel. */
        private fun indexed(context: Context, t: IndexThumb): Uri? =
            context.contentResolver.query(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL),
                arrayOf("_id", "media_type", "date_modified"), "_data = ?", arrayOf(t.path), null)?.use { c ->
                if (!c.moveToFirst() || kotlin.math.abs(c.getLong(2) - t.modified / 1000) > 2) return@use null
                val base = when (c.getInt(1)) {
                    MediaStore.Files.FileColumns.MEDIA_TYPE_IMAGE -> MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
                    MediaStore.Files.FileColumns.MEDIA_TYPE_VIDEO -> MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
                    else -> return@use null
                }
                ContentUris.withAppendedId(base, c.getLong(0))
            }
    }

    private companion object { const val PX = 320 }
}
