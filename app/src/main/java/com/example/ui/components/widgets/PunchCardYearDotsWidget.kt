package com.example.ui.components.widgets

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.BoardWidgetItem
import com.example.data.model.PunchWidgetMode
import com.example.data.model.WidgetGridSize
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalPrintPalette
import com.example.ui.theme.SpaceGroteskFamily
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.ceil

/**
 * ② 打孔打卡 & 年度点阵进度（Punch Card / Year Dots）：
 * - 模式 A（YEAR.365）：365/366 极细半调圆点精准展现今年已过进度，支持自定义倒数日（如考试/纪念日/元旦）
 * - 模式 B（PUNCH.28）：工业考勤卡式 28 天圆孔矩阵，每日点击在纸面打出一个实心圆孔记录连续习惯
 */
@Composable
fun PunchCardYearDotsWidget(
    widget: BoardWidgetItem,
    currentTimeMillis: Long,
    onToggleMode: () -> Unit,
    onToggleTodayPunch: (String) -> Unit,
    onUpdateConfig: (habitTitle: String, countdownTitle: String, countdownTargetDate: String) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalPrintPalette.current
    val paperBg = palette.coatedCardColors[0]
    val ink = palette.coatedCardInks[0]
    val subInk = palette.coatedCardSecondaryInks[0]
    val spot = palette.spotAccent
    val onSpot = palette.onSpotAccent
    val isCompact = widget.size == WidgetGridSize.SIZE_2X2

    var showConfigDialog by remember(widget.id) { mutableStateOf(false) }

    val dayStats = remember(currentTimeMillis) { computeYearStats(currentTimeMillis) }
    val todayKey = dayStats.todayKey
    val punchedSet = remember(widget.punchedDates) { widget.punchedDates.toSet() }
    val isPunchedToday = todayKey in punchedSet
    val recent28Days = remember(todayKey) { buildRecentDays(currentTimeMillis, 28) }
    val streak = remember(punchedSet, todayKey) { computeStreak(punchedSet, currentTimeMillis) }
    val countdownDays = remember(widget.countdownTargetDate, todayKey) {
        computeDaysUntil(currentTimeMillis, widget.countdownTargetDate)
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(paperBg)
            .border(0.8.dp, palette.hairline, RoundedCornerShape(20.dp))
            .testTag("widget_punch_${widget.id}")
            .padding(horizontal = if (isCompact) 10.dp else 14.dp, vertical = 11.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // 顶栏：模式标题 + 切换胶囊 + 编辑入口
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (widget.punchMode == PunchWidgetMode.YEAR_DOTS) {
                        if (widget.countdownTitle.isNotBlank() && countdownDays != null) {
                            widget.countdownTitle
                        } else {
                            "${dayStats.year} YEAR MATRIX"
                        }
                    } else {
                        widget.punchHabitTitle
                    },
                    fontFamily = JetBrainsMonoFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = if (isCompact) 9.5.sp else 10.5.sp,
                    color = ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val subtitle = if (widget.punchMode == PunchWidgetMode.YEAR_DOTS) {
                    if (widget.countdownTitle.isNotBlank() && countdownDays != null) {
                        if (countdownDays >= 0) "倒计时 $countdownDays 天 · ${widget.countdownTargetDate}"
                        else "已过 ${-countdownDays} 天 · ${widget.countdownTargetDate}"
                    } else {
                        val pct = (dayStats.dayOfYear * 100f / dayStats.daysInYear)
                        String.format(Locale.US, "DAY %03d/%d · %.1f%%", dayStats.dayOfYear, dayStats.daysInYear, pct)
                    }
                } else {
                    "STREAK ${streak}D · TOTAL ${punchedSet.size}"
                }
                Text(
                    text = subtitle,
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = if (isCompact) 8.5.sp else 9.5.sp,
                    color = spot,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(ink.copy(alpha = 0.08f))
                        .border(0.6.dp, ink.copy(alpha = 0.2f), RoundedCornerShape(6.dp))
                        .clickable(onClick = onToggleMode)
                        .testTag("punch_mode_toggle_${widget.id}")
                        .padding(horizontal = 6.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = if (widget.punchMode == PunchWidgetMode.YEAR_DOTS) "365⇄打卡" else "打卡⇄365",
                        fontFamily = JetBrainsMonoFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 8.5.sp,
                        color = ink
                    )
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable { showConfigDialog = true }
                        .padding(3.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Edit,
                        contentDescription = "配置打卡与倒数日",
                        tint = subInk,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }

        // 主体渲染：365 点阵 vs 28 天工业打孔矩阵
        if (widget.punchMode == PunchWidgetMode.YEAR_DOTS) {
            val cols = when (widget.size) {
                WidgetGridSize.SIZE_2X2 -> 21
                WidgetGridSize.SIZE_4X2 -> 31
                WidgetGridSize.SIZE_4X4 -> 25
            }
            val rows = ceil(dayStats.daysInYear / cols.toFloat()).toInt()
            val canvasHeight = when (widget.size) {
                WidgetGridSize.SIZE_2X2 -> 98.dp
                WidgetGridSize.SIZE_4X2 -> 94.dp
                WidgetGridSize.SIZE_4X4 -> 210.dp
            }
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(canvasHeight)
                    .testTag("year_dots_canvas_${widget.id}")
            ) {
                val cellW = size.width / cols
                val cellH = size.height / rows
                val dotRadius = minOf(cellW, cellH) * 0.34f
                val passedColor = ink.copy(alpha = 0.88f)
                val futureColor = ink.copy(alpha = 0.16f)

                for (dayIdx in 1..dayStats.daysInYear) {
                    val zero = dayIdx - 1
                    val r = zero / cols
                    val c = zero % cols
                    val cx = (c + 0.5f) * cellW
                    val cy = (r + 0.5f) * cellH
                    when {
                        dayIdx < dayStats.dayOfYear -> {
                            drawCircle(color = passedColor, radius = dotRadius, center = Offset(cx, cy))
                        }
                        dayIdx == dayStats.dayOfYear -> {
                            drawCircle(color = spot.copy(alpha = 0.25f), radius = dotRadius * 1.65f, center = Offset(cx, cy))
                            drawCircle(color = spot, radius = dotRadius * 1.15f, center = Offset(cx, cy))
                        }
                        else -> {
                            drawCircle(color = futureColor, radius = dotRadius * 0.78f, center = Offset(cx, cy))
                        }
                    }
                }
            }
        } else {
            // 工业考勤打孔矩阵（最近 28 天：7 列 × 4 行，点击今日圆孔或下方按钮即刻打孔）
            val punchHeight = when (widget.size) {
                WidgetGridSize.SIZE_2X2 -> 66.dp
                WidgetGridSize.SIZE_4X2 -> 64.dp
                WidgetGridSize.SIZE_4X4 -> 150.dp
            }
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(punchHeight)
                    .clickable { onToggleTodayPunch(todayKey) }
                    .testTag("punch_holes_canvas_${widget.id}")
            ) {
                val cols = 7
                val rows = 4
                val cellW = size.width / cols
                val cellH = size.height / rows
                val holeR = minOf(cellW, cellH) * 0.34f
                val ringStroke = Stroke(width = 1.2.dp.toPx())

                for (i in 0 until 28) {
                    val r = i / cols
                    val c = i % cols
                    val cx = (c + 0.5f) * cellW
                    val cy = (r + 0.5f) * cellH
                    val key = recent28Days[i]
                    val punched = key in punchedSet
                    val isToday = key == todayKey

                    if (punched) {
                        // 纸面打穿的实心深墨圆孔 + 边缘压痕环
                        drawCircle(color = if (isToday) spot else ink, radius = holeR, center = Offset(cx, cy))
                        drawCircle(
                            color = palette.desktopBackdrop.copy(alpha = 0.32f),
                            radius = holeR * 0.34f,
                            center = Offset(cx, cy)
                        )
                    } else {
                        drawCircle(
                            color = if (isToday) spot else ink.copy(alpha = 0.28f),
                            radius = holeR,
                            center = Offset(cx, cy),
                            style = ringStroke
                        )
                        if (isToday) {
                            drawCircle(color = spot.copy(alpha = 0.35f), radius = holeR * 0.35f, center = Offset(cx, cy))
                        }
                    }
                }
            }

            // 今日打孔按钮
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(if (isPunchedToday) ink.copy(alpha = 0.08f) else spot)
                    .border(
                        width = 0.8.dp,
                        color = if (isPunchedToday) spot.copy(alpha = 0.45f) else spot,
                        shape = RoundedCornerShape(10.dp)
                    )
                    .clickable { onToggleTodayPunch(todayKey) }
                    .testTag("punch_today_btn_${widget.id}")
                    .padding(vertical = 7.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (isPunchedToday) "● 今日已打孔 · $todayKey" else "○ 点击今日打孔 · PUNCH",
                    fontFamily = JetBrainsMonoFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = if (isCompact) 9.5.sp else 10.5.sp,
                    color = if (isPunchedToday) spot else onSpot
                )
            }
        }
    }

    if (showConfigDialog) {
        PunchWidgetConfigDialog(
            initialHabit = widget.punchHabitTitle,
            initialCountdownTitle = widget.countdownTitle,
            initialCountdownDate = widget.countdownTargetDate,
            onSave = { habit, cdTitle, cdDate ->
                onUpdateConfig(habit, cdTitle, cdDate)
                showConfigDialog = false
            },
            onDismiss = { showConfigDialog = false }
        )
    }
}

@Composable
private fun PunchWidgetConfigDialog(
    initialHabit: String,
    initialCountdownTitle: String,
    initialCountdownDate: String,
    onSave: (String, String, String) -> Unit,
    onDismiss: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    var habit by remember { mutableStateOf(initialHabit) }
    var cdTitle by remember { mutableStateOf(initialCountdownTitle) }
    var cdDate by remember { mutableStateOf(initialCountdownDate) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = scheme.surface,
        title = {
            Text(
                text = "配置打卡名称与倒数日",
                fontFamily = SpaceGroteskFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 16.sp,
                color = scheme.onSurface
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = habit,
                    onValueChange = { habit = it.take(24) },
                    label = { Text("打卡习惯标题", fontFamily = JetBrainsMonoFamily, fontSize = 11.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = cdTitle,
                    onValueChange = { cdTitle = it.take(24) },
                    label = { Text("倒数日事件（留空显示年度进度）", fontFamily = JetBrainsMonoFamily, fontSize = 11.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = cdDate,
                    onValueChange = { cdDate = it.take(10) },
                    label = { Text("目标日期 yyyy-MM-dd（如 2027-01-01）", fontFamily = JetBrainsMonoFamily, fontSize = 11.sp) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onSave(habit.trim().ifBlank { "DAILY HABIT" }, cdTitle.trim(), cdDate.trim())
            }) {
                Text("保存", fontFamily = JetBrainsMonoFamily, fontWeight = FontWeight.Bold, color = scheme.primary)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", fontFamily = JetBrainsMonoFamily, color = scheme.onSurface)
            }
        }
    )
}

private data class YearDayStats(
    val year: Int,
    val dayOfYear: Int,
    val daysInYear: Int,
    val todayKey: String
)

private fun computeYearStats(nowMillis: Long): YearDayStats {
    val cal = Calendar.getInstance().apply { timeInMillis = nowMillis }
    val year = cal.get(Calendar.YEAR)
    val dayOfYear = cal.get(Calendar.DAY_OF_YEAR)
    val daysInYear = cal.getActualMaximum(Calendar.DAY_OF_YEAR)
    val key = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(nowMillis))
    return YearDayStats(year, dayOfYear, daysInYear, key)
}

private fun buildRecentDays(nowMillis: Long, count: Int): List<String> {
    val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    val cal = Calendar.getInstance().apply { timeInMillis = nowMillis }
    cal.add(Calendar.DAY_OF_YEAR, -(count - 1))
    return List(count) {
        val label = fmt.format(cal.time)
        cal.add(Calendar.DAY_OF_YEAR, 1)
        label
    }
}

private fun computeStreak(punched: Set<String>, nowMillis: Long): Int {
    if (punched.isEmpty()) return 0
    val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
    val cal = Calendar.getInstance().apply { timeInMillis = nowMillis }
    val today = fmt.format(cal.time)
    if (today !in punched) {
        cal.add(Calendar.DAY_OF_YEAR, -1)
    }
    var count = 0
    while (fmt.format(cal.time) in punched && count < 366) {
        count++
        cal.add(Calendar.DAY_OF_YEAR, -1)
    }
    return count
}

private fun computeDaysUntil(nowMillis: Long, targetDateStr: String): Int? {
    if (targetDateStr.isBlank()) return null
    val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { isLenient = false }
    val target = runCatching { fmt.parse(targetDateStr) }.getOrNull() ?: return null
    val todayClean = fmt.parse(fmt.format(Date(nowMillis))) ?: return null
    val diffMs = target.time - todayClean.time
    return (diffMs / 86_400_000L).toInt()
}
