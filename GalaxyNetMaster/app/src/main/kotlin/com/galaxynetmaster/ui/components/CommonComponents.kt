package com.galaxynetmaster.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.galaxynetmaster.ui.theme.*

@Composable
fun InfoRow(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    isMono: Boolean = false,
    valueColor: Color = TextPrimary
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label,
            color = TextSecondary,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(1f, fill = false)
        )
        Spacer(Modifier.width(12.dp))
        Text(
            value,
            color = valueColor,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
            fontFamily = if (isMono) FontFamily.Monospace else FontFamily.Default,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1.3f, fill = false)
        )
    }
}

@Composable
fun StatusDot(
    active: Boolean,
    color: Color = if (active) Success else TextTertiary,
    size: Int = 8
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier.size((size + 4).dp)
    ) {
        // Outer subtle halo
        if (active) {
            Box(
                modifier = Modifier
                    .size((size + 4).dp)
                    .clip(CircleShape)
                    .background(color.copy(alpha = 0.25f))
            )
        }
        // Inner solid dot
        Box(
            modifier = Modifier
                .size(size.dp)
                .clip(CircleShape)
                .background(color)
        )
    }
}

@Composable
fun StockBadge(text: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        color = DarkPanel,
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(1.dp, DarkCardBorder)
    ) {
        Text(
            text = "Stock: $text",
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            fontFamily = FontFamily.Monospace,
            fontSize = 10.sp
        )
    }
}

@Composable
fun StatusPill(
    label: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    activeColor: Color = Success,
    inactiveColor: Color = TextSecondary
) {
    Surface(
        modifier = modifier,
        color = if (active) activeColor.copy(alpha = 0.12f) else DarkPanel,
        shape = RoundedCornerShape(20.dp),
        border = BorderStroke(1.dp, if (active) activeColor.copy(alpha = 0.4f) else DarkCardBorder)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            StatusDot(active = active, color = if (active) activeColor else inactiveColor, size = 6)
            Spacer(Modifier.width(6.dp))
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                color = if (active) activeColor else inactiveColor,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
fun SectionCard(
    title: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    subtitle: String? = null,
    badge: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = DarkCard),
        border = BorderStroke(1.dp, DarkCardBorder),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp)
    ) {
        Column(
            modifier = Modifier
                .padding(14.dp)
                .fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f, fill = false),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (icon != null) {
                        Icon(
                            icon,
                            contentDescription = null,
                            tint = AccentBlue,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    Column {
                        Text(
                            title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary
                        )
                        if (!subtitle.isNullOrBlank()) {
                            Text(
                                subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary
                            )
                        }
                    }
                }
                if (badge != null) {
                    Spacer(Modifier.width(8.dp))
                    badge()
                }
            }
            Spacer(Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
fun SignalBar(
    label: String,
    value: Int,
    minVal: Int,
    maxVal: Int,
    unit: String = "dBm",
    inverted: Boolean = false,
    infoText: String? = null
) {
    var showInfo by remember(label, infoText) { mutableStateOf(false) }
    val hasMeasurement = minVal < maxVal && value in minVal..maxVal
    val progress = if (hasMeasurement) {
        ((value - minVal).toFloat() / (maxVal - minVal).toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val color = if (inverted) {
        when {
            progress < 0.5f -> Success
            progress < 0.75f -> Warning
            else -> ErrorColor
        }
    } else {
        when {
            progress > 0.7f -> Success
            progress > 0.4f -> Warning
            else -> ErrorColor
        }
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
    ) {
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(label, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                if (!infoText.isNullOrBlank()) {
                    Box(
                        modifier = Modifier
                            .size(22.dp)
                            .clickable(role = Role.Button) { showInfo = true }
                            .semantics {
                                contentDescription = "Information about $label"
                                role = Role.Button
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Filled.Info,
                            contentDescription = null,
                            tint = AccentBlue.copy(alpha = 0.8f),
                            modifier = Modifier.size(12.dp)
                        )
                    }
                }
            }
            Text(
                if (hasMeasurement) "$value $unit" else "Not reported",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = TextPrimary,
                fontFamily = FontFamily.Monospace
            )
        }
        if (hasMeasurement) {
            Spacer(Modifier.height(5.dp))
            LinearProgressIndicator(
                progress = { progress },
                color = color,
                trackColor = DarkPanel,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
            )
        }
    }
    if (showInfo && !infoText.isNullOrBlank()) {
        AlertDialog(
            onDismissRequest = { showInfo = false },
            title = { Text(label) },
            text = { Text(infoText) },
            confirmButton = { TextButton(onClick = { showInfo = false }) { Text("Got it") } }
        )
    }
}

@Composable
fun ToggleChip(
    label: String,
    enabled: Boolean,
    onToggle: (Boolean) -> Unit
) {
    FilterChip(
        selected = enabled,
        onClick = { onToggle(!enabled) },
        label = {
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (enabled) FontWeight.Bold else FontWeight.Normal
            )
        },
        shape = RoundedCornerShape(20.dp),
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = AccentBlue.copy(alpha = 0.15f),
            selectedLabelColor = AccentBlue,
            containerColor = DarkPanel,
            labelColor = TextSecondary
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = enabled,
            borderColor = if (enabled) AccentBlue.copy(alpha = 0.5f) else DarkCardBorder
        )
    )
}

@Composable
fun ActionButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    danger: Boolean = false,
    enabled: Boolean = true,
    isLoading: Boolean = false,
    icon: ImageVector? = null,
    containerColor: Color = if (danger) ErrorColor else AccentBlue
) {
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = 40.dp),
        enabled = enabled && !isLoading,
        shape = RoundedCornerShape(10.dp),
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = containerColor,
            disabledContainerColor = containerColor.copy(alpha = 0.4f),
            contentColor = if (containerColor == AccentBlue) Color.Black else Color.White
        )
    ) {
        if (isLoading) {
            CircularProgressIndicator(
                color = if (containerColor == AccentBlue) Color.Black else Color.White,
                strokeWidth = 2.dp,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(8.dp))
        } else if (icon != null) {
            Icon(
                icon,
                contentDescription = null,
                modifier = Modifier.size(17.dp),
                tint = if (containerColor == AccentBlue) Color.Black else Color.White
            )
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
fun LoadingOutlinedButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    isLoading: Boolean = false,
    icon: ImageVector? = null
) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = 40.dp),
        enabled = enabled && !isLoading,
        shape = RoundedCornerShape(10.dp),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        border = BorderStroke(1.dp, if (enabled) DarkCardBorder else DarkPanel),
        colors = ButtonDefaults.outlinedButtonColors(
            contentColor = TextPrimary
        )
    ) {
        if (isLoading) {
            CircularProgressIndicator(
                color = AccentBlue,
                strokeWidth = 2.dp,
                modifier = Modifier.size(14.dp)
            )
            Spacer(Modifier.width(6.dp))
        } else if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp), tint = TextSecondary)
            Spacer(Modifier.width(6.dp))
        }
        Text(text, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun FeedbackCard(
    message: String,
    modifier: Modifier = Modifier,
    isError: Boolean = false
) {
    if (message.isBlank()) return
    val bgColor = if (isError) ErrorColor.copy(alpha = 0.12f) else Success.copy(alpha = 0.12f)
    val borderColor = if (isError) ErrorColor.copy(alpha = 0.4f) else Success.copy(alpha = 0.4f)
    val iconColor = if (isError) ErrorColor else Success
    val icon = if (isError) Icons.Filled.Error else Icons.Filled.CheckCircle

    Surface(
        modifier = modifier.fillMaxWidth(),
        color = bgColor,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, borderColor)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = iconColor, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Text(
                message,
                color = TextPrimary,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@Composable
fun OutputText(text: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(DarkInputBg)
            .border(BorderStroke(1.dp, DarkCardBorder), RoundedCornerShape(10.dp))
            .padding(12.dp)
    ) {
        Text(
            text = text,
            fontFamily = FontFamily.Monospace,
            color = TextPrimary,
            style = MaterialTheme.typography.bodySmall,
            lineHeight = 16.sp
        )
    }
}

@Composable
fun LoadingBox() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        CircularProgressIndicator(
            color = AccentBlue,
            strokeWidth = 3.dp,
            modifier = Modifier.size(32.dp)
        )
    }
}

@Composable
fun StealthVectorCard(
    title: String,
    desc: String,
    stockDesc: String,
    active: Boolean,
    onToggle: (Boolean) -> Unit,
    cons: String = "",
    lossImpact: String = "",
    jitterImpact: String = "",
    bwImpact: String = "",
    recommendedNote: String = ""
) {
    Surface(
        color = DarkPanel,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, DarkCardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(title, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                    Spacer(Modifier.height(2.dp))
                    Text(desc, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                    Text("Stock Value: $stockDesc", style = MaterialTheme.typography.labelSmall, color = TextTertiary, fontFamily = FontFamily.Monospace)
                }
                Spacer(Modifier.width(8.dp))
                Switch(
                    checked = active,
                    onCheckedChange = onToggle,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = Success,
                        uncheckedTrackColor = DarkCardBorder
                    )
                )
            }
            if (cons.isNotBlank() || lossImpact.isNotBlank() || jitterImpact.isNotBlank() || bwImpact.isNotBlank() || recommendedNote.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Surface(
                    color = DarkCardElevated,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, DarkCardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        if (cons.isNotBlank()) {
                            Text("Cons / Risk: $cons", style = MaterialTheme.typography.labelSmall, color = Warning)
                        }
                        if (lossImpact.isNotBlank()) {
                            Text("Packet Loss: $lossImpact", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                        }
                        if (jitterImpact.isNotBlank()) {
                            Text("Jitter / Latency: $jitterImpact", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                        }
                        if (bwImpact.isNotBlank()) {
                            Text("Bandwidth: $bwImpact", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                        }
                        if (recommendedNote.isNotBlank()) {
                            Text("Tip: $recommendedNote", style = MaterialTheme.typography.labelSmall, color = AccentCyan)
                        }
                    }
                }
            }
        }
    }
}
