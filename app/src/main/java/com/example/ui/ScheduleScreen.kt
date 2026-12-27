package com.example.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.EventAvailable
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.DateKeys
import com.example.data.DoseInstruction
import com.example.data.DoseStatus
import com.example.data.Medicine
import com.example.data.UiState
import com.example.ui.theme.DoseCobalt
import com.example.ui.theme.DoseCobaltLight
import com.example.ui.theme.DoseIceText
import com.example.ui.theme.DoseSkyBlue

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ScheduleScreen(
    weekDateKeys: List<String>,
    selectedDateKey: String,
    medicinesState: UiState<List<Medicine>>,
    logsMap: Map<String, String>,
    showNotificationBanner: Boolean,
    onRequestNotificationPermission: () -> Unit,
    onSelectDate: (String) -> Unit,
    onSetDoseStatus: (Medicine, String) -> Unit,
    onAddClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val todayKey = DateKeys.todayKey()
    val isToday = selectedDateKey == todayKey
    val selectedDayName = DateKeys.dayShortName(selectedDateKey)

    Box(
        modifier = modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 680.dp),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = 8.dp,
                bottom = 112.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Optional notification permission banner (Android 13+)
            if (showNotificationBanner) {
                item(key = "notif_banner") {
                    NotificationPermissionCard(onEnable = onRequestNotificationPermission)
                }
            }

            // 7-day rolling calendar strip
            item(key = "week_strip") {
                val allMeds = (medicinesState as? UiState.Success)?.data.orEmpty()
                WeekStrip(
                    weekDateKeys = weekDateKeys,
                    selectedDateKey = selectedDateKey,
                    todayKey = todayKey,
                    medicines = allMeds,
                    logsMap = logsMap,
                    onSelectDate = onSelectDate,
                )
            }

            when (medicinesState) {
                is UiState.Loading -> {
                    item(key = "loading") {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 48.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }

                is UiState.Error -> {
                    item(key = "error") {
                        ErrorBannerCard(message = medicinesState.message)
                    }
                }

                is UiState.Success -> {
                    val scheduledDoses = medicinesState.data.filter { med ->
                        med.enabled && selectedDayName in med.days
                    }
                    val takenCount = scheduledDoses.count { med ->
                        logsMap["${med.id}_${selectedDateKey}"] == DoseStatus.TAKEN
                    }
                    val skippedCount = scheduledDoses.count { med ->
                        logsMap["${med.id}_${selectedDateKey}"] == DoseStatus.SKIPPED
                    }

                    // Hero cobalt progress card
                    item(key = "progress_hero") {
                        ProgressHeroCard(
                            title = if (isToday) {
                                stringResource(R.string.progress_title)
                            } else {
                                stringResource(
                                    R.string.progress_title_date,
                                    DateKeys.displayMonthDay(selectedDateKey),
                                )
                            },
                            doses = scheduledDoses,
                            takenCount = takenCount,
                            skippedCount = skippedCount,
                            selectedDateKey = selectedDateKey,
                            logsMap = logsMap,
                        )
                    }

                    // Section header
                    item(key = "section_header") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = if (isToday) {
                                    stringResource(R.string.section_today_schedule)
                                } else {
                                    stringResource(
                                        R.string.section_day_schedule,
                                        DateKeys.displayMonthDay(selectedDateKey),
                                    )
                                },
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onBackground,
                            )
                            if (scheduledDoses.isNotEmpty()) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                                ) {
                                    Text(
                                        text = "${scheduledDoses.size} ${if (scheduledDoses.size == 1) "dose" else "doses"}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    )
                                }
                            }
                        }
                    }

                    if (scheduledDoses.isEmpty()) {
                        item(key = "empty_schedule") {
                            EmptyScheduleCard(onAddClick = onAddClick)
                        }
                    } else {
                        items(scheduledDoses, key = { "${it.id}_${selectedDateKey}" }) { med ->
                            val status = logsMap["${med.id}_${selectedDateKey}"]
                            DoseCard(
                                medicine = med,
                                status = status,
                                onTake = { onSetDoseStatus(med, DoseStatus.TAKEN) },
                                onSkip = { onSetDoseStatus(med, DoseStatus.SKIPPED) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NotificationPermissionCard(onEnable: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.NotificationsActive,
                    contentDescription = stringResource(R.string.cd_notifications),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
            }
            Text(
                text = stringResource(R.string.notification_banner_text),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f),
            )
            TextButton(
                onClick = onEnable,
                modifier = Modifier.testTag("enable_notifications_button"),
            ) {
                Text(
                    text = stringResource(R.string.action_enable_alerts),
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
private fun WeekStrip(
    weekDateKeys: List<String>,
    selectedDateKey: String,
    todayKey: String,
    medicines: List<Medicine>,
    logsMap: Map<String, String>,
    onSelectDate: (String) -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            weekDateKeys.forEach { key ->
                val isSelected = key == selectedDateKey
                val isToday = key == todayKey
                val dayName = DateKeys.dayShortName(key)
                val dayNum = DateKeys.dayNumber(key)
                val dayMeds = medicines.filter { it.enabled && dayName in it.days }
                val hasTakenAll = dayMeds.isNotEmpty() &&
                    dayMeds.all { logsMap["${it.id}_${key}"] == DoseStatus.TAKEN }
                val hasScheduled = dayMeds.isNotEmpty()

                val bgColor by animateColorAsState(
                    targetValue = when {
                        isSelected -> MaterialTheme.colorScheme.primary
                        isToday -> MaterialTheme.colorScheme.surfaceContainerHighest
                        else -> Color.Transparent
                    },
                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                    label = "day_bg",
                )
                val contentColor by animateColorAsState(
                    targetValue = if (isSelected) {
                        MaterialTheme.colorScheme.onPrimary
                    } else if (isToday) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    label = "day_fg",
                )

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .background(bgColor)
                        .clickable { onSelectDate(key) }
                        .padding(vertical = 10.dp, horizontal = 2.dp)
                        .testTag("week_day_$key"),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = dayName,
                        style = MaterialTheme.typography.labelSmall,
                        color = contentColor,
                        maxLines = 1,
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = dayNum.toString(),
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = if (isSelected) contentColor else MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                    )
                    Spacer(modifier = Modifier.height(5.dp))
                    Box(
                        modifier = Modifier
                            .size(5.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    hasTakenAll && !isSelected -> MaterialTheme.colorScheme.secondary
                                    hasTakenAll && isSelected -> MaterialTheme.colorScheme.onPrimary
                                    hasScheduled && isSelected -> MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.7f)
                                    hasScheduled -> MaterialTheme.colorScheme.primary.copy(alpha = 0.7f)
                                    else -> Color.Transparent
                                }
                            )
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProgressHeroCard(
    title: String,
    doses: List<Medicine>,
    takenCount: Int,
    skippedCount: Int,
    selectedDateKey: String,
    logsMap: Map<String, String>,
) {
    val total = doses.size
    val targetProgress = if (total > 0) takenCount.toFloat() / total.toFloat() else 0f
    val animatedProgress by animateFloatAsState(
        targetValue = targetProgress,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessLow,
        ),
        label = "progress_anim",
    )
    val percent = (animatedProgress * 100).toInt()

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(
                Brush.linearGradient(
                    colors = listOf(DoseCobalt, DoseCobaltLight),
                )
            )
            .padding(22.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.headlineSmall,
                        color = DoseIceText,
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = stringResource(R.string.progress_summary, takenCount, total) +
                            if (skippedCount > 0) " • $skippedCount skipped" else "",
                        style = MaterialTheme.typography.bodyMedium,
                        color = DoseIceText.copy(alpha = 0.85f),
                    )
                }
                Spacer(modifier = Modifier.width(12.dp))
                Box(contentAlignment = Alignment.Center, modifier = Modifier.size(64.dp)) {
                    CircularProgressIndicator(
                        progress = { 1f },
                        color = Color.White.copy(alpha = 0.18f),
                        strokeWidth = 6.dp,
                        modifier = Modifier.fillMaxSize(),
                    )
                    CircularProgressIndicator(
                        progress = { animatedProgress },
                        color = DoseSkyBlue,
                        strokeWidth = 6.dp,
                        modifier = Modifier.fillMaxSize(),
                    )
                    Text(
                        text = "$percent%",
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = DoseIceText,
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Smooth horizontal linear bar matching original HTML progress bar aesthetic
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xFF142A54)),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction = animatedProgress.coerceIn(0f, 1f))
                        .height(8.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(DoseSkyBlue),
                )
            }

            Spacer(modifier = Modifier.height(18.dp))

            Text(
                text = stringResource(R.string.checklist_label),
                style = MaterialTheme.typography.labelLarge,
                color = DoseIceText.copy(alpha = 0.9f),
            )
            Spacer(modifier = Modifier.height(10.dp))

            if (doses.isEmpty()) {
                Text(
                    text = stringResource(R.string.checklist_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = DoseIceText.copy(alpha = 0.72f),
                )
            } else {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    doses.forEach { med ->
                        val status = logsMap["${med.id}_${selectedDateKey}"]
                        val chipIcon = when (status) {
                            DoseStatus.TAKEN -> Icons.Rounded.Check
                            DoseStatus.SKIPPED -> Icons.Rounded.Close
                            else -> Icons.Rounded.Schedule
                        }
                        val chipBg = when (status) {
                            DoseStatus.TAKEN -> MaterialTheme.colorScheme.secondary.copy(alpha = 0.28f)
                            DoseStatus.SKIPPED -> MaterialTheme.colorScheme.tertiary.copy(alpha = 0.26f)
                            else -> Color.White.copy(alpha = 0.14f)
                        }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = chipBg,
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Icon(
                                    imageVector = chipIcon,
                                    contentDescription = null,
                                    tint = DoseIceText,
                                    modifier = Modifier.size(14.dp),
                                )
                                Text(
                                    text = med.name,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = DoseIceText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun DoseCard(
    medicine: Medicine,
    status: String?,
    onTake: () -> Unit,
    onSkip: () -> Unit,
) {
    val isTaken = status == DoseStatus.TAKEN
    val isSkipped = status == DoseStatus.SKIPPED
    val borderColor by animateColorAsState(
        targetValue = when {
            isTaken -> MaterialTheme.colorScheme.secondary.copy(alpha = 0.55f)
            isSkipped -> MaterialTheme.colorScheme.tertiary.copy(alpha = 0.45f)
            else -> MaterialTheme.colorScheme.outlineVariant
        },
        label = "dose_card_border",
    )

    Surface(
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, borderColor),
        tonalElevation = 1.dp,
        modifier = Modifier
            .fillMaxWidth()
            .testTag("dose_card_${medicine.id}"),
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(
                            if (isTaken) MaterialTheme.colorScheme.secondaryContainer
                            else MaterialTheme.colorScheme.surfaceContainerHighest
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = if (isTaken) {
                            Icons.Rounded.CheckCircle
                        } else {
                            iconForForm(medicine.formEnum())
                        },
                        contentDescription = stringResource(R.string.cd_medicine_icon),
                        tint = if (isTaken) {
                            MaterialTheme.colorScheme.secondary
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                        modifier = Modifier.size(26.dp),
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = medicine.name,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = medicine.dosage,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                ) {
                    Text(
                        text = medicine.formattedTime(),
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                val instrEnum = medicine.instructionEnum()
                if (instrEnum != DoseInstruction.NONE) {
                    TagChip(
                        label = medicine.instruction,
                        icon = iconForInstruction(instrEnum),
                    )
                }
                TagChip(
                    label = medicine.type,
                    icon = iconForForm(medicine.formEnum()),
                )
            }

            AnimatedVisibility(visible = isSkipped || isTaken) {
                Text(
                    text = if (isTaken) {
                        stringResource(R.string.status_dose_taken)
                    } else {
                        stringResource(R.string.status_dose_skipped)
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isTaken) {
                        MaterialTheme.colorScheme.secondary
                    } else {
                        MaterialTheme.colorScheme.tertiary
                    },
                    modifier = Modifier.padding(top = 10.dp),
                )
            }

            Spacer(modifier = Modifier.height(14.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedButton(
                    onClick = onSkip,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(
                        1.dp,
                        if (isSkipped) MaterialTheme.colorScheme.tertiary
                        else MaterialTheme.colorScheme.outline,
                    ),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = if (isSkipped) {
                            MaterialTheme.colorScheme.tertiary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        containerColor = if (isSkipped) {
                            MaterialTheme.colorScheme.tertiaryContainer
                        } else {
                            Color.Transparent
                        },
                    ),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("skip_button_${medicine.id}"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isSkipped) {
                            stringResource(R.string.action_skipped)
                        } else {
                            stringResource(R.string.action_skip)
                        },
                        style = MaterialTheme.typography.labelLarge,
                    )
                }

                Spacer(modifier = Modifier.width(10.dp))

                Button(
                    onClick = onTake,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isTaken) {
                            MaterialTheme.colorScheme.secondary
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                        contentColor = if (isTaken) {
                            MaterialTheme.colorScheme.onSecondary
                        } else {
                            MaterialTheme.colorScheme.onPrimary
                        },
                    ),
                    modifier = Modifier
                        .height(48.dp)
                        .testTag("take_button_${medicine.id}"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Check,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = if (isTaken) {
                            stringResource(R.string.action_taken)
                        } else {
                            stringResource(R.string.action_take)
                        },
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    )
                }
            }
        }
    }
}

@Composable
private fun TagChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            if (icon != null) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(14.dp),
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun EmptyScheduleCard(onAddClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 36.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.EventAvailable,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(32.dp),
                )
            }
            Spacer(modifier = Modifier.height(16.dp))
            Text(
                text = stringResource(R.string.empty_schedule_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = stringResource(R.string.empty_schedule_tip),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(20.dp))
            Button(
                onClick = onAddClick,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.height(48.dp),
            ) {
                Text(stringResource(R.string.modal_new_prescription))
            }
        }
    }
}

@Composable
fun ErrorBannerCard(message: String) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.errorContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onErrorContainer,
            modifier = Modifier.padding(16.dp),
        )
    }
}
