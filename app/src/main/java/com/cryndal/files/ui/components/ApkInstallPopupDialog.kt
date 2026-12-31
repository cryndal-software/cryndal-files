/*
 * Copyright (c) 2026 Cryndal Software
 *
 * This Source Code Form is subject to the terms of the Mozilla Public
 * License, v. 2.0. If a copy of the MPL was not distributed with this
 * file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */
package com.cryndal.files.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.cryndal.files.R
import com.cryndal.files.data.ApkInstallDialogUiState
import com.cryndal.files.data.ApkInstallPhase
import com.cryndal.files.ui.theme.LocalCryndalColors
import com.cryndal.files.ui.theme.SpaceGroteskFamily
import kotlin.math.roundToInt

@Composable
fun ApkInstallPopupDialog(
    state: ApkInstallDialogUiState,
    onOpenApp: () -> Unit,
    onDone: () -> Unit,
    onRetry: () -> Unit,
    onOpenPermissionSettings: () -> Unit
) {
    val c = LocalCryndalColors.current
    val canDismiss = state.phase == ApkInstallPhase.SUCCESS ||
        state.phase == ApkInstallPhase.ERROR ||
        state.phase == ApkInstallPhase.NEEDS_PERMISSION ||
        (state.phase == ApkInstallPhase.INSTALLING && state.waitingSystemConfirm)

    val accentColor by animateColorAsState(
        targetValue = when (state.phase) {
            ApkInstallPhase.PREPARING -> c.blue
            ApkInstallPhase.INSTALLING -> c.teal
            ApkInstallPhase.NEEDS_PERMISSION -> c.orange
            ApkInstallPhase.SUCCESS -> c.green
            ApkInstallPhase.ERROR -> c.red
        },
        animationSpec = tween(250),
        label = "apk_install_accent"
    )

    val modeColor = when (state.methodLabel) {
        "Root" -> c.red
        "Shizuku" -> c.green
        else -> c.blue
    }

    val phaseTitle = when (state.phase) {
        ApkInstallPhase.PREPARING -> "Preparing Package"
        ApkInstallPhase.INSTALLING -> "Installing App"
        ApkInstallPhase.NEEDS_PERMISSION -> "Permission Required"
        ApkInstallPhase.SUCCESS -> "Installation Complete"
        ApkInstallPhase.ERROR -> "Installation Failed"
    }

    val animatedFraction by animateFloatAsState(
        targetValue = (state.progress ?: 0f).coerceIn(0f, 1f),
        animationSpec = tween(180, easing = FastOutSlowInEasing),
        label = "apk_install_progress"
    )

    Dialog(
        onDismissRequest = {
            if (canDismiss) onDone()
        },
        properties = DialogProperties(
            dismissOnBackPress = canDismiss,
            dismissOnClickOutside = canDismiss
        )
    ) {
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = c.card,
            border = BorderStroke(1.dp, c.cardBorder),
            tonalElevation = 6.dp,
            modifier = Modifier
                .fillMaxWidth()
                .testTag("apk_install_popup_dialog")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp)
            ) {
                // Header: Phase title + Installer Method Pill
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(accentColor)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = phaseTitle,
                            fontFamily = SpaceGroteskFamily,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            color = accentColor
                        )
                    }

                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(modeColor.copy(alpha = 0.14f))
                            .border(1.dp, modeColor.copy(alpha = 0.3f), RoundedCornerShape(8.dp))
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = state.methodLabel.uppercase(),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = modeColor
                        )
                    }
                }

                Spacer(Modifier.height(16.dp))

                // App Icon + Label + Package Name
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(54.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(c.bg)
                            .border(1.dp, c.divider, RoundedCornerShape(14.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        val icon = state.appIcon
                        if (icon != null) {
                            Image(
                                bitmap = icon.asImageBitmap(),
                                contentDescription = state.appLabel,
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(10.dp))
                            )
                        } else {
                            Icon(
                                painter = painterResource(R.drawable.ic_apk),
                                contentDescription = state.appLabel,
                                tint = accentColor,
                                modifier = Modifier.size(30.dp)
                            )
                        }
                    }

                    Spacer(Modifier.width(14.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = state.appLabel,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.Bold,
                            color = c.textPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (!state.packageName.isNullOrBlank()) {
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = state.packageName,
                                fontSize = 11.sp,
                                fontFamily = FontFamily.Monospace,
                                color = c.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        } else {
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = state.displayName,
                                fontSize = 11.sp,
                                color = c.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.MiddleEllipsis
                            )
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))
                HorizontalDivider(color = c.divider)
                Spacer(Modifier.height(14.dp))

                // Progress / Status Body
                when (state.phase) {
                    ApkInstallPhase.PREPARING, ApkInstallPhase.INSTALLING -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = state.stageText,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = c.textPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            if (state.progress != null) {
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = "${(animatedFraction * 100f).roundToInt()}%",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = accentColor
                                )
                            }
                        }

                        Spacer(Modifier.height(10.dp))

                        if (state.progress != null) {
                            LinearProgressIndicator(
                                progress = { animatedFraction },
                                color = accentColor,
                                trackColor = c.divider,
                                strokeCap = StrokeCap.Round,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(7.dp)
                                    .clip(RoundedCornerShape(4.dp))
                            )
                        } else {
                            LinearProgressIndicator(
                                color = accentColor,
                                trackColor = c.divider,
                                strokeCap = StrokeCap.Round,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(7.dp)
                                    .clip(RoundedCornerShape(4.dp))
                            )
                        }

                        if (!state.detailText.isNullOrBlank()) {
                            Spacer(Modifier.height(8.dp))
                            Text(
                                text = state.detailText,
                                fontSize = 12.sp,
                                color = c.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        if (state.phase == ApkInstallPhase.INSTALLING && state.waitingSystemConfirm) {
                            Spacer(Modifier.height(14.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OutlinedButton(
                                    onClick = onDone,
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, c.divider),
                                    contentPadding = PaddingValues(horizontal = 12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("btn_apk_install_done")
                                ) {
                                    Text(
                                        text = "Done",
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = c.textSecondary
                                    )
                                }
                                if (state.canLaunchInstalledApp) {
                                    Button(
                                        onClick = onOpenApp,
                                        shape = RoundedCornerShape(12.dp),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = c.teal,
                                            contentColor = Color.White
                                        ),
                                        contentPadding = PaddingValues(horizontal = 12.dp),
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(48.dp)
                                            .testTag("btn_apk_install_open")
                                    ) {
                                        Text(
                                            text = "Open",
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }
                    }

                    ApkInstallPhase.SUCCESS -> {
                        Surface(
                            color = c.green.copy(alpha = 0.13f),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, c.green.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(30.dp)
                                        .clip(CircleShape)
                                        .background(c.green.copy(alpha = 0.2f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_check_w),
                                        contentDescription = "Installed",
                                        tint = c.green,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                                Spacer(Modifier.width(10.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = state.stageText,
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold,
                                        color = c.green
                                    )
                                    if (!state.detailText.isNullOrBlank()) {
                                        Text(
                                            text = state.detailText,
                                            fontSize = 11.sp,
                                            color = c.textSecondary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(Modifier.height(16.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = onDone,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, c.divider),
                                contentPadding = PaddingValues(horizontal = 12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("btn_apk_install_done")
                            ) {
                                Text(
                                    text = "Done",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = c.textPrimary
                                )
                            }
                            if (state.canLaunchInstalledApp) {
                                Button(
                                    onClick = onOpenApp,
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = c.teal,
                                        contentColor = Color.White
                                    ),
                                    contentPadding = PaddingValues(horizontal = 12.dp),
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("btn_apk_install_open")
                                ) {
                                    Text(
                                        text = "Open",
                                        fontSize = 14.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }

                    ApkInstallPhase.NEEDS_PERMISSION -> {
                        Surface(
                            color = c.orange.copy(alpha = 0.13f),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, c.orange.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = state.stageText,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = c.textPrimary,
                                modifier = Modifier.padding(12.dp)
                            )
                        }

                        Spacer(Modifier.height(16.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = onDone,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, c.divider),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("btn_apk_install_done")
                            ) {
                                Text("Done", fontSize = 13.sp, color = c.textSecondary)
                            }
                            OutlinedButton(
                                onClick = onOpenPermissionSettings,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, c.orange.copy(alpha = 0.6f)),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("btn_apk_install_permission")
                            ) {
                                Text("Settings", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = c.orange)
                            }
                            Button(
                                onClick = onRetry,
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = c.teal,
                                    contentColor = Color.White
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("btn_apk_install_retry")
                            ) {
                                Text("Retry", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    ApkInstallPhase.ERROR -> {
                        Surface(
                            color = c.red.copy(alpha = 0.13f),
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, c.red.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = state.stageText,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = c.red,
                                modifier = Modifier.padding(12.dp)
                            )
                        }

                        Spacer(Modifier.height(16.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = onDone,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(1.dp, c.divider),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("btn_apk_install_done")
                            ) {
                                Text(
                                    text = "Done",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = c.textPrimary
                                )
                            }
                            Button(
                                onClick = onRetry,
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = c.teal,
                                    contentColor = Color.White
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("btn_apk_install_retry")
                            ) {
                                Text(
                                    text = "Retry",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
