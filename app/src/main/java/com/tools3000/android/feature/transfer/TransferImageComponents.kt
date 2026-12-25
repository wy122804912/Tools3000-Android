package com.tools3000.android.feature.transfer

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DocumentScanner
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.tools3000.android.theme.ToolsActionChip
import com.tools3000.android.theme.ToolsTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

private object TransferThumbCache {
    private val cache = LruCache<String, ImageBitmap>(40)

    fun get(key: String): ImageBitmap? = cache.get(key)

    fun put(key: String, bitmap: ImageBitmap) {
        cache.put(key, bitmap)
    }
}

internal suspend fun decodeSampledImageBitmap(
    context: Context,
    uriString: String,
    maxDimensionPx: Int,
): ImageBitmap? = withContext(Dispatchers.IO) {
    runCatching {
        val uri = Uri.parse(uriString)
        val isFileScheme = uri.scheme.equals("file", ignoreCase = true)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = if (isFileScheme) {
                val path = uri.path ?: return@runCatching null
                val file = File(path)
                if (!file.exists()) return@runCatching null
                ImageDecoder.createSource(file)
            } else {
                ImageDecoder.createSource(context.contentResolver, uri)
            }
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val width = info.size.width
                val height = info.size.height
                val maxSide = max(width, height)
                if (maxSide > maxDimensionPx && maxSide > 0) {
                    val ratio = maxDimensionPx.toFloat() / maxSide.toFloat()
                    decoder.setTargetSize(
                        (width * ratio).roundToInt().coerceAtLeast(1),
                        (height * ratio).roundToInt().coerceAtLeast(1),
                    )
                }
            }.asImageBitmap()
        } else {
            val openStream = {
                if (isFileScheme) {
                    val path = uri.path ?: throw IllegalStateException("missing_path")
                    File(path).inputStream()
                } else {
                    context.contentResolver.openInputStream(uri)
                        ?: throw IllegalStateException("open_failed")
                }
            }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            openStream().use { BitmapFactory.decodeStream(it, null, bounds) }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
            var sampleSize = 1
            while (max(bounds.outWidth / sampleSize, bounds.outHeight / sampleSize) > maxDimensionPx) {
                sampleSize *= 2
            }
            val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
            openStream().use { BitmapFactory.decodeStream(it, null, opts) }?.asImageBitmap()
        }
    }.getOrNull()
}

@Composable
fun TransferImageThumbnail(
    uriString: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val colors = ToolsTheme.colors
    val cacheKey = remember(uriString) { "thumb:$uriString" }
    var bitmap by remember(cacheKey) { mutableStateOf(TransferThumbCache.get(cacheKey)) }

    LaunchedEffect(cacheKey) {
        if (bitmap == null) {
            val loaded = decodeSampledImageBitmap(context, uriString, maxDimensionPx = 256)
            if (loaded != null) {
                TransferThumbCache.put(cacheKey, loaded)
                bitmap = loaded
            }
        }
    }

    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = modifier
            .size(64.dp)
            .clip(shape)
            .background(colors.secondaryBg, shape)
            .border(1.dp, colors.borderHairline, shape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        val ready = bitmap
        if (ready != null) {
            Image(
                bitmap = ready,
                contentDescription = "图片预览",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(
                imageVector = Icons.Outlined.Image,
                contentDescription = null,
                tint = colors.accent,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@Composable
fun TransferImagePreviewDialog(
    fileName: String,
    uriString: String,
    onDismiss: () -> Unit,
    onCopyImage: () -> Unit,
    onShare: () -> Unit,
    onSendToOcr: () -> Unit,
) {
    val context = LocalContext.current
    val colors = ToolsTheme.colors
    var bitmap by remember(uriString) { mutableStateOf<ImageBitmap?>(null) }
    var loading by remember(uriString) { mutableStateOf(true) }
    var scale by remember(uriString) { mutableFloatStateOf(1f) }
    var offsetX by remember(uriString) { mutableFloatStateOf(0f) }
    var offsetY by remember(uriString) { mutableFloatStateOf(0f) }

    LaunchedEffect(uriString) {
        loading = true
        bitmap = decodeSampledImageBitmap(context, uriString, maxDimensionPx = 2048)
        loading = false
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xF00B0D12)),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = fileName,
                    color = Color(0xFFF4F4F6),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.width(8.dp))
                IconButton(onClick = onDismiss) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "关闭",
                        tint = Color(0xFFF4F4F6),
                    )
                }
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .pointerInput(uriString) {
                        detectTapGestures(
                            onDoubleTap = {
                                scale = 1f
                                offsetX = 0f
                                offsetY = 0f
                            },
                        )
                    }
                    .pointerInput(uriString) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            val nextScale = (scale * zoom).coerceIn(1f, 4f)
                            scale = nextScale
                            if (nextScale > 1f) {
                                offsetX += pan.x
                                offsetY += pan.y
                            } else {
                                offsetX = 0f
                                offsetY = 0f
                            }
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                val ready = bitmap
                when {
                    loading -> CircularProgressIndicator(color = colors.accent)
                    ready != null -> Image(
                        bitmap = ready,
                        contentDescription = fileName,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer(
                                scaleX = scale,
                                scaleY = scale,
                                translationX = offsetX,
                                translationY = offsetY,
                            ),
                    )
                    else -> Text(
                        text = "无法加载该图片（可能已被移动或删除）",
                        color = Color(0xFFA8ACB8),
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ToolsActionChip(
                    icon = Icons.Outlined.ContentCopy,
                    label = "复制图片",
                    tint = colors.accent,
                    onClick = onCopyImage,
                )
                ToolsActionChip(
                    icon = Icons.Outlined.Share,
                    label = "分享",
                    tint = Color(0xFFF4F4F6),
                    onClick = onShare,
                )
                ToolsActionChip(
                    icon = Icons.Outlined.DocumentScanner,
                    label = "送去 OCR",
                    tint = colors.accent,
                    onClick = onSendToOcr,
                )
            }
        }
    }
}
