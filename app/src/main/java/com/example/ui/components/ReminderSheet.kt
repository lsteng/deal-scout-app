package com.example.ui.components

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccessAlarm
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Send
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.DealEntity
import com.example.data.currentTaiwanEpochDay
import com.example.data.epochDayToTaipeiMorningMillis
import com.example.reminder.DealReminderScheduler

private data class ReminderPreset(
    val id: String,
    val label: String,
    val subtitle: String,
    val triggerAtMillis: Long,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReminderBottomSheet(
    deal: DealEntity,
    onDismiss: () -> Unit,
    onSchedule: (triggerAtMillis: Long, label: String) -> Unit,
    onCancelReminder: () -> Unit,
    onSendTestNotification: () -> Unit,
) {
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var pendingAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    var permissionDeniedNote by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            permissionDeniedNote = false
            pendingAction?.invoke()
            pendingAction = null
        } else {
            permissionDeniedNote = true
            pendingAction = null
        }
    }

    fun runWithNotificationPermission(action: () -> Unit) {
        if (DealReminderScheduler.hasNotificationPermission(context)) {
            action()
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            pendingAction = action
            permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            action()
        }
    }

    val now = System.currentTimeMillis()
    val today = currentTaiwanEpochDay(now)
    val presets = remember(deal.id, deal.endDateEpochDay) {
        buildList {
            deal.endDateEpochDay?.let { endDay ->
                val oneDayBefore = epochDayToTaipeiMorningMillis(endDay - 1, 9, 0)
                if (oneDayBefore > now + 60_000L) {
                    add(
                        ReminderPreset(
                            id = "1d_before",
                            label = "優惠截止前 1 天上午 09:00",
                            subtitle = formatReminderShort(oneDayBefore),
                            triggerAtMillis = oneDayBefore,
                        )
                    )
                }
                val threeDaysBefore = epochDayToTaipeiMorningMillis(endDay - 3, 9, 0)
                if (threeDaysBefore > now + 60_000L) {
                    add(
                        ReminderPreset(
                            id = "3d_before",
                            label = "優惠截止前 3 天上午 09:00",
                            subtitle = formatReminderShort(threeDaysBefore),
                            triggerAtMillis = threeDaysBefore,
                        )
                    )
                }
            }
            val tomorrowMorning = epochDayToTaipeiMorningMillis(today + 1, 9, 0)
            add(
                ReminderPreset(
                    id = "tomorrow_9am",
                    label = "明天上午 09:00",
                    subtitle = formatReminderShort(tomorrowMorning),
                    triggerAtMillis = tomorrowMorning,
                )
            )
            val inOneHour = now + 3_600_000L
            add(
                ReminderPreset(
                    id = "1h",
                    label = "1 小時後提醒",
                    subtitle = formatReminderShort(inOneHour),
                    triggerAtMillis = inOneHour,
                )
            )
            val inTenSeconds = now + 10_000L
            add(
                ReminderPreset(
                    id = "10s_test",
                    label = "10 秒後提醒（立即體驗）",
                    subtitle = "10 秒後推送系統提醒通知",
                    triggerAtMillis = inTenSeconds,
                )
            )
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 8.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Outlined.NotificationsActive,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp),
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = stringResource(R.string.reminder_dialog_title),
                    style = MaterialTheme.typography.titleLarge,
                )
            }

            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = deal.title,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            if (permissionDeniedNote) {
                Spacer(modifier = Modifier.height(10.dp))
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(12.dp),
                ) {
                    Text(
                        text = stringResource(R.string.reminder_permission_rationale),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.padding(12.dp),
                    )
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                presets.forEach { preset ->
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .testTag("reminder_preset_${preset.id}")
                            .clickable {
                                runWithNotificationPermission {
                                    onSchedule(preset.triggerAtMillis, preset.label)
                                    onDismiss()
                                }
                            },
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.AccessAlarm,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp),
                                )
                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    Text(
                                        text = preset.label,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    Text(
                                        text = preset.subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(modifier = Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        runWithNotificationPermission {
                            onSendTestNotification()
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("test_notification_button"),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Send,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(text = stringResource(R.string.action_test_notification))
                }

                if (deal.reminderAtMillis != null) {
                    OutlinedButton(
                        onClick = {
                            onCancelReminder()
                            onDismiss()
                        },
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error,
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag("cancel_reminder_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.NotificationsOff,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(text = stringResource(R.string.action_cancel_reminder))
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}
