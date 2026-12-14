package com.bridge.personal.wear.ui

import android.graphics.ImageDecoder
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.material.Button
import androidx.wear.compose.material.ButtonDefaults
import androidx.wear.compose.material.Icon
import androidx.wear.compose.material.MaterialTheme
import androidx.wear.compose.material.Text
import java.io.File

@Composable
fun GalleryScreen(
    onBack: () -> Unit
) {
    val context = LocalContext.current
    val photosDir = remember { File(context.filesDir, "photos").apply { mkdirs() } }
    var photos by remember {
        mutableStateOf(
            photosDir.listFiles()?.filter { it.isFile && !it.name.endsWith(".part") }
                ?.sortedByDescending { it.lastModified() } ?: emptyList()
        )
    }
    var selectedFile by remember { mutableStateOf<File?>(null) }

    if (selectedFile != null) {
        FullscreenPhotoViewer(
            file = selectedFile!!,
            onDelete = {
                selectedFile?.delete()
                selectedFile = null
                photos = photosDir.listFiles()?.filter { it.isFile && !it.name.endsWith(".part") }
                    ?.sortedByDescending { it.lastModified() } ?: emptyList()
            },
            onClose = { selectedFile = null }
        )
        return
    }

    val rows = remember(photos) { photos.chunked(2) }

    ScalingLazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(WatchColors.BgBlack),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        item {
            Button(
                onClick = onBack,
                colors = ButtonDefaults.secondaryButtonColors(backgroundColor = WatchColors.SurfaceCard),
                modifier = Modifier
                    .padding(bottom = 6.dp)
                    .size(38.dp)
            ) {
                Icon(Icons.Rounded.ArrowBack, contentDescription = "Назад", tint = Color.White)
            }
        }

        if (photos.isEmpty()) {
            item {
                Text(
                    text = "Нет загруженных фото.\nОтправьте с iPhone!",
                    style = MaterialTheme.typography.caption2,
                    color = WatchColors.TextSecondary,
                    modifier = Modifier.padding(12.dp)
                )
            }
        } else {
            items(rows) { pair ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 3.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    for (file in pair) {
                        val preview = remember(file.absolutePath) {
                            runCatching {
                                val src = ImageDecoder.createSource(file)
                                ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
                                    val scale = maxOf(info.size.width / 220, info.size.height / 220, 1)
                                    decoder.setTargetSampleSize(scale)
                                }.asImageBitmap()
                            }.getOrNull()
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(WatchColors.SurfaceCard)
                                .clickable { selectedFile = file }
                        ) {
                            if (preview != null) {
                                Image(
                                    bitmap = preview,
                                    contentDescription = file.name,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                    }
                    if (pair.size == 1) {
                        Box(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun FullscreenPhotoViewer(
    file: File,
    onDelete: () -> Unit,
    onClose: () -> Unit
) {
    val fullBitmap = remember(file.absolutePath) {
        runCatching {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)).asImageBitmap()
        }.getOrNull()
    }
    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(WatchColors.BgBlack)
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    scale = (scale * zoom).coerceIn(1f, 4f)
                    if (scale > 1f) {
                        offsetX += pan.x
                        offsetY += pan.y
                    } else {
                        offsetX = 0f
                        offsetY = 0f
                    }
                }
            }
    ) {
        if (fullBitmap != null) {
            Image(
                bitmap = fullBitmap,
                contentDescription = file.name,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(
                        scaleX = scale,
                        scaleY = scale,
                        translationX = offsetX,
                        translationY = offsetY
                    )
            )
        }
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Button(
                onClick = onClose,
                colors = ButtonDefaults.secondaryButtonColors(backgroundColor = Color(0xAA1C1C1E)),
                modifier = Modifier.size(38.dp)
            ) {
                Icon(Icons.Rounded.Close, contentDescription = "Закрыть", tint = Color.White)
            }
            Button(
                onClick = onDelete,
                colors = ButtonDefaults.primaryButtonColors(backgroundColor = Color(0xAAFF453A)),
                modifier = Modifier.size(38.dp)
            ) {
                Icon(Icons.Rounded.Delete, contentDescription = "Удалить", tint = Color.White)
            }
        }
    }
}
