package com.example.ui.components.widgets

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.model.BoardWidgetItem
import com.example.data.model.SystemTelemetrySnapshot
import com.example.data.model.WidgetGridSize
import com.example.system.SystemTelemetryReader
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalPrintPalette
import java.util.Locale

/**
 * ③ ASCII 硬件状态仪（System Telemetry）：
 * 实时读取本机真实电量、充电状态、运行内存与剩余存储空间，
 * 以纯等宽 ASCII 进度条呈现（例如 BAT [▓▓▓▓▓▓░░] 78% / MEM [▓▓▓░░░░░] 41%）。
 */
@Composable
fun AsciiTelemetryWidget(
    widget: BoardWidgetItem,
    telemetry: SystemTelemetrySnapshot,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalPrintPalette.current
    val paperBg = palette.coatedCardColors[1]
    val ink = palette.coatedCardInks[1]
    val subInk = palette.coatedCardSecondaryInks[1]
    val spot = palette.spotAccent
    val isCompact = widget.size == WidgetGridSize.SIZE_2X2
    val barSegments = if (isCompact) 6 else 10

    val batBar = SystemTelemetryReader.formatAsciiBar(telemetry.batteryPercent, barSegments)
    val memBar = SystemTelemetryReader.formatAsciiBar(telemetry.memUsedPercent, barSegments)
    val stoBar = SystemTelemetryReader.formatAsciiBar(telemetry.storageUsedPercent, barSegments)

    val memDetail = "${SystemTelemetryReader.formatGb(telemetry.usedMemBytes)}/${SystemTelemetryReader.formatGb(telemetry.totalMemBytes)}"
    val stoDetail = "${SystemTelemetryReader.formatGb(telemetry.freeStorageBytes)} FREE"

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(paperBg)
            .border(0.8.dp, palette.hairline, RoundedCornerShape(20.dp))
            .clickable(onClick = onRefresh)
            .testTag("widget_telemetry_${widget.id}")
            .padding(horizontal = if (isCompact) 10.dp else 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(if (isCompact) 6.dp else 8.dp)
    ) {
        // 顶栏
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = if (isCompact) "SYS // TELEMETRY" else "SYS.TELEMETRY // ${telemetry.deviceModel}",
                fontFamily = JetBrainsMonoFamily,
                fontWeight = FontWeight.Bold,
                fontSize = if (isCompact) 9.sp else 10.sp,
                color = ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = if (telemetry.isCharging) "● ${telemetry.chargeSourceLabel}" else "○ ${telemetry.chargeSourceLabel}",
                fontFamily = JetBrainsMonoFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 9.sp,
                color = if (telemetry.isCharging) spot else subInk
            )
        }

        HorizontalDivider(color = ink.copy(alpha = 0.14f), thickness = 0.7.dp)

        TelemetryRow(
            code = "BAT",
            bar = batBar,
            percentText = "${telemetry.batteryPercent}%",
            detail = if (isCompact) null else String.format(Locale.US, "%.1f°C · %s", telemetry.batteryTempC, telemetry.chargeSourceLabel),
            highlightBar = telemetry.isCharging || telemetry.batteryPercent <= 20,
            ink = ink,
            subInk = subInk,
            spot = spot,
            compact = isCompact
        )

        TelemetryRow(
            code = "MEM",
            bar = memBar,
            percentText = "${telemetry.memUsedPercent}%",
            detail = if (isCompact) null else memDetail,
            highlightBar = telemetry.memUsedPercent >= 85,
            ink = ink,
            subInk = subInk,
            spot = spot,
            compact = isCompact
        )

        TelemetryRow(
            code = "STO",
            bar = stoBar,
            percentText = "${telemetry.storageUsedPercent}%",
            detail = if (isCompact) null else stoDetail,
            highlightBar = telemetry.storageUsedPercent >= 90,
            ink = ink,
            subInk = subInk,
            spot = spot,
            compact = isCompact
        )

        if (widget.size == WidgetGridSize.SIZE_4X4) {
            Spacer(modifier = Modifier.height(4.dp))
            HorizontalDivider(color = ink.copy(alpha = 0.14f), thickness = 0.7.dp)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = ">> DEVICE : ${telemetry.deviceModel}",
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 10.sp,
                    color = subInk
                )
                Text(
                    text = ">> MEMORY : USED $memDetail",
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 10.sp,
                    color = subInk
                )
                Text(
                    text = ">> STORAGE: $stoDetail / ${SystemTelemetryReader.formatGb(telemetry.totalStorageBytes)} TOTAL",
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 10.sp,
                    color = subInk
                )
                Text(
                    text = ">> THERMAL: ${String.format(Locale.US, "%.1f", telemetry.batteryTempC)}°C · TAP TO POLL",
                    fontFamily = JetBrainsMonoFamily,
                    fontSize = 10.sp,
                    color = spot
                )
            }
        } else if (!isCompact) {
            Text(
                text = "FREE $stoDetail · RAM $memDetail · TAP TO REFRESH",
                fontFamily = JetBrainsMonoFamily,
                fontSize = 8.5.sp,
                color = subInk.copy(alpha = 0.78f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun TelemetryRow(
    code: String,
    bar: String,
    percentText: String,
    detail: String?,
    highlightBar: Boolean,
    ink: Color,
    subInk: Color,
    spot: Color,
    compact: Boolean
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = "$code $bar ${percentText.padStart(4, ' ')}",
            fontFamily = JetBrainsMonoFamily,
            fontWeight = FontWeight.Bold,
            fontSize = if (compact) 9.5.sp else 11.5.sp,
            color = if (highlightBar) spot else ink,
            maxLines = 1
        )
        if (detail != null) {
            Text(
                text = detail,
                fontFamily = JetBrainsMonoFamily,
                fontSize = 9.5.sp,
                color = subInk,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
