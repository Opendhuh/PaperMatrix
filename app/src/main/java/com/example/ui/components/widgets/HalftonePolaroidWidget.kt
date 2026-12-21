package com.example.ui.components.widgets

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddPhotoAlternate
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.BoardWidgetItem
import com.example.data.model.PolaroidRenderMode
import com.example.data.model.WidgetGridSize
import com.example.system.PolaroidPhotoStorage
import com.example.ui.components.HighResCoverMatrices
import com.example.ui.components.HighResCoverSampler
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalPrintPalette
import com.example.ui.theme.SpaceGroteskFamily
import kotlin.math.min
import kotlin.math.pow

/**
 * ④ 半调 / ASCII 拍立得相框（Halftone Polaroid Frame）：
 * - 复用音乐卡的高精度 116×66 半调点阵与 112×48 高密 ASCII 引擎
 * - 零权限系统相册选图并原子持久化保存至私有目录
 * - 点击相框画面在「原图 / 高密半调 / 高精 ASCII / 胶片黑白」4 种模式间实时切换
 * - 底部拍立得白边支持点击编辑一行等宽配文
 */
@Composable
fun HalftonePolaroidWidget(
    widget: BoardWidgetItem,
    photoVersion: Long,
    onPickPhoto: () -> Unit,
    onCycleRenderMode: () -> Unit,
    onUpdateCaption: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val palette = LocalPrintPalette.current
    val framePaper = palette.coatedCardColors[0]
    val ink = palette.coatedCardInks[0]
    val subInk = palette.coatedCardSecondaryInks[0]
    val spot = palette.spotAccent
    val isDarkPaper = remember(framePaper) { framePaper.luminance() < 0.42f }
    val isCompact = widget.size == WidgetGridSize.SIZE_2X2

    var bitmap by remember(widget.id) { mutableStateOf<Bitmap?>(null) }
    var matrices by remember(widget.id) { mutableStateOf<HighResCoverMatrices?>(null) }
    var showCaptionDialog by remember(widget.id) { mutableStateOf(false) }

    LaunchedEffect(widget.polaroidPhotoFileName, photoVersion) {
        val loaded = if (widget.polaroidPhotoFileName.isNotBlank()) {
            PolaroidPhotoStorage.loadBitmap(context, widget.polaroidPhotoFileName)
        } else {
            null
        }
        bitmap = loaded
        matrices = if (loaded != null) {
            HighResCoverSampler.getOrBuildMatrices(
                artworkKey = "polaroid_${widget.id}_${widget.polaroidPhotoFileName}_$photoVersion",
                bitmap = loaded
            )
        } else {
            null
        }
    }

    val photoHeight = when (widget.size) {
        WidgetGridSize.SIZE_2X2 -> 112.dp
        WidgetGridSize.SIZE_4X2 -> 148.dp
        WidgetGridSize.SIZE_4X4 -> 252.dp
    }

    val bwFilmFilter = remember {
        val sat = ColorMatrix().apply { setToSaturation(0f) }
        val contrast = ColorMatrix(
            floatArrayOf(
                1.22f, 0f, 0f, 0f, -24f,
                0f, 1.22f, 0f, 0f, -24f,
                0f, 0f, 1.22f, 0f, -24f,
                0f, 0f, 0f, 1f, 0f
            )
        )
        sat.timesAssign(contrast)
        ColorFilter.colorMatrix(sat)
    }

    val asciiPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.MONOSPACE
            isSubpixelText = true
            isLinearText = true
            style = Paint.Style.FILL
        }
    }

    // 拍立得相纸外壳：上左右等距边框 + 底部加宽配文留白
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(framePaper)
            .border(0.9.dp, palette.hairline, RoundedCornerShape(16.dp))
            .testTag("widget_polaroid_${widget.id}")
            .padding(
                start = if (isCompact) 8.dp else 12.dp,
                end = if (isCompact) 8.dp else 12.dp,
                top = if (isCompact) 8.dp else 12.dp,
                bottom = if (isCompact) 10.dp else 14.dp
            )
    ) {
        // 画面视窗
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(photoHeight)
                .clip(RoundedCornerShape(8.dp))
                .background(if (isDarkPaper) Color.Black.copy(alpha = 0.28f) else ink.copy(alpha = 0.05f))
                .border(0.75.dp, ink.copy(alpha = 0.2f), RoundedCornerShape(8.dp))
                .clickable {
                    if (bitmap == null) onPickPhoto() else onCycleRenderMode()
                }
                .testTag("polaroid_photo_area_${widget.id}"),
            contentAlignment = Alignment.Center
        ) {
            val currentBmp = bitmap
            if (currentBmp == null) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.AddPhotoAlternate,
                        contentDescription = "从相册选择照片",
                        tint = subInk,
                        modifier = Modifier.size(26.dp)
                    )
                    Text(
                        text = if (isCompact) "点击选图" else "点击从系统相册装入拍立得照片",
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = if (isCompact) 9.sp else 10.5.sp,
                        color = subInk
                    )
                }
            } else {
                when (widget.polaroidRenderMode) {
                    PolaroidRenderMode.ORIGINAL -> {
                        Image(
                            bitmap = currentBmp.asImageBitmap(),
                            contentDescription = widget.polaroidCaption,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    PolaroidRenderMode.FILM_BW -> {
                        Image(
                            bitmap = currentBmp.asImageBitmap(),
                            contentDescription = widget.polaroidCaption,
                            contentScale = ContentScale.Crop,
                            colorFilter = bwFilmFilter,
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    PolaroidRenderMode.HALFTONE -> {
                        val m = matrices
                        if (m != null) {
                            Canvas(modifier = Modifier.fillMaxSize().padding(3.dp)) {
                                val cols = m.halftoneCols
                                val rows = m.halftoneRows
                                val cellW = size.width / cols
                                val cellH = size.height / rows
                                val maxR = min(cellW, cellH) * 0.46f
                                val dotInk = ink.copy(alpha = 0.93f)
                                val dotSpot = spot.copy(alpha = 0.94f)
                                for (r in 0 until rows) {
                                    val rowOff = r * cols
                                    val cy = (r + 0.5f) * cellH
                                    for (c in 0 until cols) {
                                        val idx = rowOff + c
                                        val lum = m.halftoneLuma[idx]
                                        val rawW = if (isDarkPaper) lum else (1f - lum)
                                        if (rawW < 0.05f) continue
                                        val w = rawW.pow(0.88f).coerceIn(0.08f, 1f)
                                        val isSpot = m.halftoneSpotMask[idx] && rawW > 0.26f
                                        drawCircle(
                                            color = if (isSpot) dotSpot else dotInk,
                                            radius = maxR * w,
                                            center = Offset((c + 0.5f) * cellW, cy)
                                        )
                                    }
                                }
                            }
                        }
                    }

                    PolaroidRenderMode.ASCII -> {
                        val m = matrices
                        if (m != null) {
                            val lines = if (isDarkPaper) m.asciiLinesDarkPaper else m.asciiLinesLightPaper
                            val inkArgb = ink.copy(alpha = 0.94f).toArgb()
                            Canvas(modifier = Modifier.fillMaxSize().padding(3.dp)) {
                                val cols = m.asciiCols
                                val rows = m.asciiRows
                                if (cols <= 0 || rows <= 0 || size.width <= 1f || size.height <= 1f) return@Canvas
                                val cellW = size.width / cols
                                val cellH = size.height / rows
                                asciiPaint.color = inkArgb
                                asciiPaint.textScaleX = 1f
                                asciiPaint.textSize = (cellH * 1.15f).coerceAtLeast(3.2f)
                                val charW = asciiPaint.measureText("M").coerceAtLeast(0.5f)
                                asciiPaint.textScaleX = (cellW / charW).coerceIn(0.55f, 1.55f)
                                val fm = asciiPaint.fontMetrics
                                val shift = (cellH - (fm.descent + fm.ascent)) * 0.5f
                                drawIntoCanvas { canvas ->
                                    val native = canvas.nativeCanvas
                                    for (r in 0 until rows) {
                                        native.drawText(lines[r], 0f, r * cellH + shift, asciiPaint)
                                    }
                                }
                            }
                        }
                    }
                }

                // 右上角模式角标 + 换图按钮
                Row(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(framePaper.copy(alpha = 0.86f))
                            .border(0.6.dp, ink.copy(alpha = 0.25f), RoundedCornerShape(5.dp))
                            .clickable(onClick = onPickPhoto)
                            .testTag("polaroid_pick_btn_${widget.id}")
                            .padding(horizontal = 5.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "+IMG",
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 8.5.sp,
                            color = ink
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(5.dp))
                            .background(spot.copy(alpha = 0.92f))
                            .clickable(onClick = onCycleRenderMode)
                            .testTag("polaroid_mode_chip_${widget.id}")
                            .padding(horizontal = 5.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = widget.polaroidRenderMode.label,
                            fontFamily = JetBrainsMonoFamily,
                            fontWeight = FontWeight.Bold,
                            fontSize = 8.5.sp,
                            color = palette.onSpotAccent
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(if (isCompact) 8.dp else 11.dp))

        // 底部拍立得留白等宽配文区（点击可编辑）
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(6.dp))
                .clickable { showCaptionDialog = true }
                .testTag("polaroid_caption_${widget.id}")
                .padding(horizontal = 2.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = widget.polaroidCaption,
                fontFamily = JetBrainsMonoFamily,
                fontWeight = FontWeight.Medium,
                fontSize = if (isCompact) 9.5.sp else 11.sp,
                letterSpacing = 0.4.sp,
                color = ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Icon(
                imageVector = Icons.Outlined.Edit,
                contentDescription = "编辑拍立得配文",
                tint = subInk.copy(alpha = 0.72f),
                modifier = Modifier.size(13.dp)
            )
        }
    }

    if (showCaptionDialog) {
        var draftCaption by remember(widget.polaroidCaption) { mutableStateOf(widget.polaroidCaption) }
        val scheme = MaterialTheme.colorScheme
        AlertDialog(
            onDismissRequest = { showCaptionDialog = false },
            containerColor = scheme.surface,
            title = {
                Text(
                    text = "编辑拍立得等宽配文",
                    fontFamily = SpaceGroteskFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    color = scheme.onSurface
                )
            },
            text = {
                OutlinedTextField(
                    value = draftCaption,
                    onValueChange = { draftCaption = it.take(40) },
                    label = { Text("一行配文", fontFamily = JetBrainsMonoFamily, fontSize = 11.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onUpdateCaption(draftCaption.trim().ifBlank { "PAPERMATRIX // INSTANT FILM" })
                    showCaptionDialog = false
                }) {
                    Text("保存", fontFamily = JetBrainsMonoFamily, fontWeight = FontWeight.Bold, color = scheme.primary)
                }
            },
            dismissButton = {
                TextButton(onClick = { showCaptionDialog = false }) {
                    Text("取消", fontFamily = JetBrainsMonoFamily, color = scheme.onSurface)
                }
            }
        )
    }
}
