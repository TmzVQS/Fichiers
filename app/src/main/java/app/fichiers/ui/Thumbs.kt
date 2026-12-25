package app.fichiers.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color as AColor
import android.graphics.pdf.PdfRenderer
import android.media.MediaMetadataRetriever
import android.os.ParcelFileDescriptor
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.InsertDriveFile
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.TextSnippet
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FontDownload
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Slideshow
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import app.fichiers.data.Kind
import app.fichiers.data.Kinds
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import coil3.size.Precision
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

fun kindIcon(kind: Kind): ImageVector = when (kind) {
    Kind.FOLDER -> Icons.Rounded.Folder
    Kind.IMAGE -> Icons.Rounded.Image
    Kind.VIDEO -> Icons.Rounded.VideoFile
    Kind.AUDIO -> Icons.Rounded.AudioFile
    Kind.PDF -> Icons.Rounded.PictureAsPdf
    Kind.DOCUMENT -> Icons.Rounded.Description
    Kind.SHEET -> Icons.Rounded.TableChart
    Kind.SLIDES -> Icons.Rounded.Slideshow
    Kind.TEXT -> Icons.AutoMirrored.Rounded.TextSnippet
    Kind.CODE -> Icons.Rounded.Code
    Kind.ARCHIVE -> Icons.Rounded.Archive
    Kind.APK -> Icons.Rounded.Android
    Kind.EBOOK -> Icons.AutoMirrored.Rounded.MenuBook
    Kind.FONT -> Icons.Rounded.FontDownload
    Kind.OTHER -> Icons.AutoMirrored.Rounded.InsertDriveFile
}

/**
 * Vignettes que Coil ne sait pas faire seul : icône d'une APK, première page d'un PDF, pochette d'un
 * morceau. Calculées en arrière-plan, gardées en mémoire (quelques dizaines de Mo au plus).
 */
object ExtraThumbs {
    private val cache = object : LruCache<String, ImageBitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }
    private val missing = java.util.Collections.synchronizedSet(HashSet<String>())

    suspend fun load(context: Context, file: File, px: Int, modified: Long): ImageBitmap? {
        val key = "${file.path}|$modified|$px"
        cache.get(key)?.let { return it }
        if (key in missing) return null
        val bmp = withContext(Dispatchers.IO) {
            runCatching {
                when (Kinds.kindOf(file.name)) {
                    Kind.APK -> apkIcon(context, file, px)
                    Kind.PDF -> pdfPage(file, px)
                    Kind.AUDIO -> audioArt(file, px)
                    else -> null
                }
            }.getOrNull()
        }?.asImageBitmap()
        if (bmp != null) cache.put(key, bmp) else missing += key
        return bmp
    }

    private fun apkIcon(context: Context, file: File, px: Int): Bitmap? {
        val pm = context.packageManager
        val info = pm.getPackageArchiveInfo(file.path, 0) ?: return null
        val ai = info.applicationInfo ?: return null
        ai.sourceDir = file.path
        ai.publicSourceDir = file.path
        return ai.loadIcon(pm).toBitmap(px, px)
    }

    private fun pdfPage(file: File, px: Int): Bitmap? =
        ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { r ->
                if (r.pageCount == 0) return null
                r.openPage(0).use { page ->
                    val scale = px.toFloat() / maxOf(page.width, page.height)
                    val bmp = Bitmap.createBitmap((page.width * scale).toInt().coerceAtLeast(1), (page.height * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
                    Canvas(bmp).drawColor(AColor.WHITE)
                    page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    bmp
                }
            }
        }

    private fun audioArt(file: File, px: Int): Bitmap? {
        val r = MediaMetadataRetriever()
        try {
            r.setDataSource(file.path)
            val bytes = r.embeddedPicture ?: return null
            val opts = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            var sample = 1
            while (opts.outWidth / (sample * 2) >= px && opts.outHeight / (sample * 2) >= px) sample *= 2
            return android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size, android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
        } finally {
            runCatching { r.release() }
        }
    }
}

/** Icône de type, blanche sur une pastille de sa couleur. */
@Composable
fun KindBadge(kind: Kind, size: Dp, modifier: Modifier = Modifier) {
    val base = kindColor(kind)
    val top = androidx.compose.ui.graphics.lerp(base, Color.White, .22f)
    Box(modifier.size(size).clip(RoundedCornerShape(size * .26f)).background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(top, base))), contentAlignment = Alignment.Center) {
        Icon(kindIcon(kind), null, tint = Color.White, modifier = Modifier.size((size * 0.58f).coerceAtMost(44.dp)))
    }
}

/** Vignette d'un fichier (image, vidéo, PDF, APK, pochette), ou son icône de type. */
@Composable
fun FileThumb(file: File, isDir: Boolean, size: Dp, modifier: Modifier = Modifier, corner: Dp = size / 4, kindName: String = file.name, date: Long? = null) {
    // Date déjà connue de la liste : pas de lecture du disque pendant le défilement
    val modified = date ?: remember(file) { file.lastModified() }
    val kind = if (isDir) Kind.FOLDER else Kinds.kindOf(kindName)
    val context = LocalContext.current
    when (kind) {
        Kind.IMAGE, Kind.VIDEO -> {
            var shown by remember(file, modified) { mutableStateOf(false) }
            Box(modifier.size(size).clip(RoundedCornerShape(corner)).background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
                if (!shown) KindBadge(kind, size)
                AsyncImage(
                    model = remember(file, modified) {
                        ImageRequest.Builder(context).data(IndexThumb(file.path, modified)).size(256).precision(Precision.INEXACT).crossfade(true)
                            .memoryCacheKey("${file.path}@$modified").build()
                    },
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    onSuccess = { shown = true },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Kind.APK, Kind.PDF, Kind.AUDIO -> {
            val px = with(androidx.compose.ui.platform.LocalDensity.current) { size.roundToPx() }.coerceAtMost(320)
            val bmp by produceState<ImageBitmap?>(null, file.path, modified) { value = ExtraThumbs.load(context, file, px, modified) }
            val b = bmp
            if (b != null) Image(b, null, contentScale = if (kind == Kind.APK) ContentScale.Fit else ContentScale.Crop,
                modifier = modifier.size(size).clip(RoundedCornerShape(corner)).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    // Page blanche sur carte blanche : un trait fin la détoure
                    .then(if (kind == Kind.PDF) Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(corner)) else Modifier))
            else KindBadge(kind, size, modifier)
        }
        else -> KindBadge(kind, size, modifier)
    }
}
