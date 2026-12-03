package com.example.pes.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.pes.binary.BinaryDiffRange
import com.example.pes.binary.PesBinaryUtils
import com.example.pes.binary.ValidationStatus
import com.example.ui.theme.*

@Composable
fun StudioPanelCard(
    modifier: Modifier = Modifier,
    containerColor: Color = StudioPanel.copy(alpha = 0.92f),
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier,
        color = containerColor,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, StudioBorder),
        tonalElevation = 2.dp
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content
        )
    }
}

@Composable
fun StudioStatusBadge(
    status: ValidationStatus,
    modifier: Modifier = Modifier
) {
    val (bg, fg) = when (status) {
        ValidationStatus.VERIFIED -> StatusSuccess.copy(alpha = 0.16f) to StatusSuccess
        ValidationStatus.PARTIAL -> StatusWarning.copy(alpha = 0.16f) to StatusWarning
        ValidationStatus.UNKNOWN_FORMAT -> StatusWarning.copy(alpha = 0.18f) to StatusWarning
        ValidationStatus.CORRUPTED -> StatusDanger.copy(alpha = 0.18f) to StatusDanger
    }
    Surface(
        modifier = modifier,
        color = bg,
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(1.dp, fg.copy(alpha = 0.45f))
    ) {
        Text(
            text = status.label,
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            maxLines = 1
        )
    }
}

@Composable
fun StudioSliderControl(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float> = -1f..1f,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = StudioTextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "%.2f".format(value),
                style = MaterialTheme.typography.labelSmall,
                color = CyanAccent
            )
        }
        Slider(
            value = value.coerceIn(valueRange.start, valueRange.endInclusive),
            onValueChange = onValueChange,
            valueRange = valueRange,
            colors = SliderDefaults.colors(
                thumbColor = ElectricBlueBright,
                activeTrackColor = ElectricBlue,
                inactiveTrackColor = StudioBorder
            )
        )
    }
}

@Composable
fun StudioSectionHeader(
    title: String,
    subtitle: String? = null,
    trailing: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = StudioTextPrimary,
                fontWeight = FontWeight.SemiBold
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = StudioTextSecondary
                )
            }
        }
        trailing?.invoke()
    }
}

@Composable
fun BinaryDiffSummaryCard(
    fileName: String,
    status: ValidationStatus,
    beforeSize: Long,
    afterSize: Long,
    diffs: List<BinaryDiffRange>,
    modifier: Modifier = Modifier
) {
    StudioPanelCard(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("DIRECT BIN SYNC", style = MaterialTheme.typography.labelMedium, color = CyanAccent)
                Text(fileName, style = MaterialTheme.typography.bodySmall, color = StudioTextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            StudioStatusBadge(status)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text("Before Size", style = MaterialTheme.typography.labelSmall, color = StudioTextMuted)
                Text(PesBinaryUtils.formatBytes(beforeSize), style = MaterialTheme.typography.labelMedium, color = StudioTextPrimary)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text("After Size", style = MaterialTheme.typography.labelSmall, color = StudioTextMuted)
                Text(
                    PesBinaryUtils.formatBytes(afterSize),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (beforeSize == afterSize) StatusSuccess else StatusWarning
                )
            }
        }
        if (diffs.isEmpty()) {
            Text(
                "No binary offsets modified yet. Sculpting or vertex edits update the BIN buffer live.",
                style = MaterialTheme.typography.bodySmall,
                color = StudioTextSecondary
            )
        } else {
            Text(
                "${diffs.size} modified binary block(s):",
                style = MaterialTheme.typography.labelMedium,
                color = ElectricBlueBright
            )
            diffs.take(5).forEach { d ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(StudioBgDeep.copy(alpha = 0.6f), RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        "0x%06X (%d B)".format(d.offset, d.length),
                        style = MaterialTheme.typography.labelSmall,
                        color = CyanAccent
                    )
                    Text(
                        d.label,
                        style = MaterialTheme.typography.labelSmall,
                        color = StudioTextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}
