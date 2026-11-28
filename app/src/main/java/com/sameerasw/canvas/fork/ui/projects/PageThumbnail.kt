package com.sameerasw.canvas.fork.ui.projects

import android.content.Context
import android.util.LruCache
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import com.sameerasw.canvas.fork.projects.PageEntity
import com.sameerasw.canvas.fork.projects.PhotoStore
import com.sameerasw.canvas.fork.projects.ProjectRepository
import com.sameerasw.canvas.fork.projects.renderView
import com.sameerasw.canvas.fork.ui.PageRenderer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Small renders of pages for the overview screens, kept in memory only (they are cheap to
 * redraw and never need backing up). Keyed by page id and last edit, so an edit shows at once.
 */
object ThumbnailCache {
    private const val SIDE = 640
    // Sized in bytes: an eighth of the app's heap at most
    private val memory = object : LruCache<String, ImageBitmap>((Runtime.getRuntime().maxMemory() / 8).toInt()) {
        override fun sizeOf(key: String, value: ImageBitmap): Int = value.width * value.height * 4
    }

    private fun key(pageId: Long, updatedAt: Long, background: Color) = "$pageId:$updatedAt:${background.toArgb()}"

    fun cached(pageId: Long, updatedAt: Long, background: Color): ImageBitmap? =
        memory.get(key(pageId, updatedAt, background))

    suspend fun load(context: Context, pageId: Long, updatedAt: Long, background: Color, page: PageEntity? = null): ImageBitmap? {
        val k = key(pageId, updatedAt, background)
        memory.get(k)?.let { return it }
        return withContext(Dispatchers.Default) {
            val repo = ProjectRepository.get(context)
            val entity = page ?: repo.page(pageId) ?: return@withContext null
            val content = repo.loadContent(entity).renderView()
            // Each photo at roughly thumbnail size; a missing photo is just left out
            val bitmaps = HashMap<String, android.graphics.Bitmap>()
            try {
                content.images.map { it.file }.distinct().forEach { name ->
                    PhotoStore.decode(context, name, SIDE)?.let { bitmaps[name] = it }
                }
                PageRenderer.renderPage(
                    context = context,
                    content = content,
                    bitmaps = bitmaps,
                    maxSide = SIDE,
                    background = background,
                    margin = 32f
                )?.asImageBitmap()?.also { memory.put(k, it) }
            } catch (e: Exception) {
                null
            } catch (e: OutOfMemoryError) {
                null
            } finally {
                bitmaps.values.forEach { it.recycle() }
            }
        }
    }
}

/** A page's thumbnail, or [placeholderIcon] on a tinted tile while it renders or when blank. */
@Composable
fun PageThumbnail(
    pageId: Long?,
    updatedAt: Long?,
    placeholderIcon: Int,
    modifier: Modifier = Modifier,
    page: PageEntity? = null,
    placeholderColor: Color = MaterialTheme.colorScheme.surfaceContainerHighest,
    contentScale: ContentScale = ContentScale.Crop
) {
    val context = LocalContext.current
    val background = MaterialTheme.colorScheme.background
    val image by produceState(
        initialValue = if (pageId != null && updatedAt != null) ThumbnailCache.cached(pageId, updatedAt, background) else null,
        pageId, updatedAt, background
    ) {
        if (pageId != null && updatedAt != null) {
            value = ThumbnailCache.load(context, pageId, updatedAt, background, page)
        } else {
            value = null
        }
    }
    Box(modifier.background(if (image != null) background else placeholderColor), contentAlignment = Alignment.Center) {
        AnimatedContent(
            targetState = image,
            transitionSpec = { fadeIn(tween(220)) togetherWith fadeOut(tween(120)) },
            label = "thumbnail"
        ) { img ->
            if (img != null) {
                Image(
                    bitmap = img,
                    contentDescription = null,
                    contentScale = contentScale,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(
                        painterResource(placeholderIcon),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                        modifier = Modifier.size(32.dp)
                    )
                }
            }
        }
    }
}
