package com.legacybridge.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.composables.icons.lucide.Activity
import com.composables.icons.lucide.Bug
import com.composables.icons.lucide.Lucide
import com.composables.icons.lucide.Terminal
import com.composables.icons.lucide.Wrench
import com.legacybridge.app.ui.state.LegacyBridgeUiState
import com.legacybridge.app.ui.theme.LocalLegacySemanticColors
import com.legacybridge.core.doctor.CrashSignatureMatch
import com.legacybridge.core.doctor.DoctorFixAction

@Composable
fun CrashDoctorScreen(
    state: LegacyBridgeUiState,
    onPackageChange: (String) -> Unit,
    onLogChange: (String) -> Unit,
    onCaptureLogcat: () -> Unit,
    onAnalyzeLog: () -> Unit,
    onApplyFix: (DoctorFixAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val semantic = LocalLegacySemanticColors.current

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(key = "doctor_controls") {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, semantic.border),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "Bác sĩ Crash (Phân tích Logcat & Lỗi cài đặt)",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    OutlinedTextField(
                        value = state.doctorTargetPackage,
                        onValueChange = onPackageChange,
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        label = { Text("Package ID cần lọc") },
                        placeholder = { Text("com.example.classicgame") },
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                        shape = MaterialTheme.shapes.small,
                    )
                    OutlinedTextField(
                        value = state.doctorLogInput,
                        onValueChange = onLogChange,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 120.dp, max = 200.dp),
                        label = { Text("Nhật ký Logcat / Thông báo lỗi") },
                        placeholder = { Text("Thu thập tự động qua Shizuku hoặc dán trực tiếp lỗi crash / adb install tại đây...") },
                        textStyle = MaterialTheme.typography.labelSmall,
                        shape = MaterialTheme.shapes.small,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = onAnalyzeLog,
                            modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                            shape = MaterialTheme.shapes.small,
                        ) {
                            Icon(Lucide.Activity, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Phân tích lỗi")
                        }
                        OutlinedButton(
                            onClick = onCaptureLogcat,
                            enabled = state.deviceProfile.shizukuPermissionGranted && !state.isCapturingLogcat,
                            modifier = Modifier.heightIn(min = 48.dp),
                            shape = MaterialTheme.shapes.small,
                            border = BorderStroke(1.dp, semantic.border),
                        ) {
                            Icon(Lucide.Terminal, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(if (state.isCapturingLogcat) "Đang đọc..." else "Lấy Logcat")
                        }
                    }
                }
            }
        }

        if (state.doctorMatches.isEmpty()) {
            item(key = "doctor_empty") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, semantic.border),
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            text = "Bộ nhận diện 12 chữ ký lỗi game cũ",
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Tự động phát hiện crash Unity JNIBridge Android 17 (ServiceConnection default method), INSTALL_FAILED_DEPRECATED_SDK_VERSION, 32-bit ABI wall, lỗi căn lề ELF 16KB, org.apache.http.legacy, extractNativeLibs, chữ ký v1, OBB Scoped Storage, ANGLE EGL_BAD_CONFIG và lỗi nâng targetSdk quá cao.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        } else {
            item(key = "doctor_results_title") {
                Text(
                    text = "Chẩn đoán phát hiện (${state.doctorMatches.size})",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            items(state.doctorMatches, key = { it.id }) { match ->
                CrashMatchPanel(match = match, onApplyFix = { onApplyFix(match.fixAction) })
            }
        }
    }
}

@Composable
private fun CrashMatchPanel(
    match: CrashSignatureMatch,
    onApplyFix: () -> Unit,
) {
    val semantic = LocalLegacySemanticColors.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, semantic.warning.copy(alpha = 0.5f)),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Lucide.Bug,
                    contentDescription = null,
                    tint = semantic.warning,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = match.titleVi,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .background(semantic.codeSurface)
                    .padding(10.dp),
            ) {
                Text(
                    text = match.matchedExcerpt,
                    style = MaterialTheme.typography.labelSmall,
                    color = semantic.onBlockedContainer,
                )
            }

            Text(
                text = match.rootCauseVi,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Button(
                onClick = onApplyFix,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
                shape = MaterialTheme.shapes.small,
            ) {
                Icon(Lucide.Wrench, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(match.fixLabelVi, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}
