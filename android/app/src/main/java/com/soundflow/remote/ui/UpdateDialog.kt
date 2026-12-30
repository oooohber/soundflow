package com.soundflow.remote.ui

import androidx.compose.foundation.background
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
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.soundflow.remote.network.AppUpdater
import com.soundflow.remote.network.UpdateCheckState
import com.soundflow.remote.ui.theme.FluidSurface
import com.soundflow.remote.ui.theme.StudioColors
import com.soundflow.remote.ui.theme.StudioStatusDot
import kotlinx.coroutines.launch

private val UpdateInkOnMint = Color(0xFF06110D)
private val UpdateInkOnCyan = Color(0xFF051118)
private val UpdateTabular = TextStyle(fontFeatureSettings = "tnum")

@Composable
fun UpdateDialog(
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val (currentVersionCode, currentVersionName) = remember {
        AppUpdater.getAppVersionInfo(context)
    }

    var manifestUrl by remember { mutableStateOf(AppUpdater.loadUpdateUrl(context)) }
    var state by remember { mutableStateOf(UpdateCheckState()) }

    val busy = state.checking || state.downloading

    AlertDialog(
        onDismissRequest = { if (!state.downloading) onDismiss() },
        shape = RoundedCornerShape(22.dp),
        containerColor = StudioColors.Panel,
        tonalElevation = 0.dp,
        titleContentColor = StudioColors.Text,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    Icons.Default.SystemUpdate,
                    contentDescription = null,
                    tint = StudioColors.Mint,
                    modifier = Modifier.size(20.dp),
                )
                Text(
                    "Atualizações (GitHub Releases)",
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 17.sp,
                    color = StudioColors.Text,
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                // Current version pill badge (borderless tonal + tabular monospace)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        "Versão atual",
                        color = StudioColors.Muted,
                        fontSize = 12.sp,
                    )
                    FluidSurface(
                        radius = 8.dp,
                        containerColor = Color.White.copy(alpha = 0.06f),
                    ) {
                        Text(
                            "v$currentVersionName ($currentVersionCode)",
                            color = StudioColors.Text,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                            style = UpdateTabular,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }

                OutlinedTextField(
                    value = manifestUrl,
                    onValueChange = {
                        manifestUrl = it
                        AppUpdater.saveUpdateUrl(context, it)
                        if (state.error != null || state.upToDate) {
                            state = state.copy(error = null, upToDate = false)
                        }
                    },
                    enabled = !busy,
                    label = { Text("Repositório GitHub (usuario/repo)") },
                    placeholder = {
                        Text(
                            AppUpdater.DEFAULT_GITHUB_REPO,
                            fontSize = 11.sp,
                            color = StudioColors.Dim,
                        )
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = StudioColors.Cyan.copy(alpha = 0.65f),
                        unfocusedBorderColor = Color.Transparent,
                        focusedContainerColor = Color.White.copy(alpha = 0.06f),
                        unfocusedContainerColor = Color.White.copy(alpha = 0.055f),
                        disabledContainerColor = Color.White.copy(alpha = 0.03f),
                        disabledBorderColor = Color.Transparent,
                        focusedTextColor = StudioColors.Text,
                        unfocusedTextColor = StudioColors.Text,
                        disabledTextColor = StudioColors.Muted,
                        focusedLabelColor = StudioColors.Cyan,
                        unfocusedLabelColor = StudioColors.Muted,
                        cursorColor = StudioColors.Cyan,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )

                Text(
                    "Use usuario/repo (GitHub) ou, opcionalmente, uma URL de manifesto JSON.",
                    color = StudioColors.Dim,
                    fontSize = 11.sp,
                )

                Button(
                    onClick = {
                        val trimmed = manifestUrl.trim()
                        val target = trimmed.ifBlank { AppUpdater.DEFAULT_GITHUB_REPO }
                        AppUpdater.saveUpdateUrl(context, trimmed)
                        state = UpdateCheckState(checking = true)
                        scope.launch {
                            val result = AppUpdater.checkForUpdate(
                                manifestUrl = target,
                                currentVersionCode = currentVersionCode,
                                currentVersionName = currentVersionName,
                            )
                            state = result.fold(
                                onSuccess = { manifest ->
                                    if (manifest != null) {
                                        UpdateCheckState(available = manifest)
                                    } else {
                                        UpdateCheckState(upToDate = true)
                                    }
                                },
                                onFailure = { err ->
                                    UpdateCheckState(
                                        error = err.message ?: "Erro ao verificar atualização",
                                    )
                                },
                            )
                        }
                    },
                    enabled = !busy,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = StudioColors.Cyan,
                        contentColor = UpdateInkOnCyan,
                        disabledContainerColor = Color.White.copy(alpha = 0.06f),
                        disabledContentColor = StudioColors.Dim,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (state.checking) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = StudioColors.Dim,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Verificando...", fontWeight = FontWeight.SemiBold)
                    } else {
                        Text("Verificar agora", fontWeight = FontWeight.SemiBold)
                    }
                }

                if (state.upToDate) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                    ) {
                        StudioStatusDot(
                            color = StudioColors.Mint,
                            glowing = true,
                            size = 6.dp,
                        )
                        Text(
                            "Você já está na última versão",
                            color = StudioColors.Mint,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }

                state.error?.let { msg ->
                    Text(
                        msg,
                        color = StudioColors.Danger,
                        fontSize = 12.sp,
                    )
                }

                state.available?.let { manifest ->
                    FluidSurface(
                        modifier = Modifier.fillMaxWidth(),
                        radius = 14.dp,
                        containerColor = Color.White.copy(alpha = 0.055f),
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp),
                            ) {
                                StudioStatusDot(
                                    color = StudioColors.Mint,
                                    glowing = true,
                                    size = 6.dp,
                                )
                                Text(
                                    "Nova versão disponível",
                                    color = StudioColors.Mint,
                                    fontWeight = FontWeight.SemiBold,
                                    fontSize = 13.sp,
                                    modifier = Modifier.weight(1f),
                                )
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(StudioColors.Mint.copy(alpha = 0.16f))
                                        .padding(horizontal = 7.dp, vertical = 2.dp),
                                ) {
                                    Text(
                                        if (manifest.versionCode > 0) {
                                            "v${manifest.versionName} (${manifest.versionCode})"
                                        } else {
                                            "v${manifest.versionName}"
                                        },
                                        color = StudioColors.Mint,
                                        fontSize = 10.sp,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.SemiBold,
                                        style = UpdateTabular,
                                    )
                                }
                            }

                            if (manifest.notes.isNotBlank()) {
                                Text(
                                    manifest.notes,
                                    color = StudioColors.Text,
                                    fontSize = 12.sp,
                                )
                            }

                            if (state.downloading) {
                                Spacer(Modifier.height(2.dp))
                                LinearProgressIndicator(
                                    progress = { state.downloadProgress },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(999.dp)),
                                    color = StudioColors.Mint,
                                    trackColor = Color.White.copy(alpha = 0.08f),
                                )
                                Text(
                                    "Baixando... ${(state.downloadProgress * 100).toInt()}%",
                                    color = StudioColors.Muted,
                                    fontSize = 11.sp,
                                    fontFamily = FontFamily.Monospace,
                                    style = UpdateTabular,
                                )
                            } else {
                                Button(
                                    onClick = {
                                        state = state.copy(
                                            downloading = true,
                                            downloadProgress = 0f,
                                            error = null,
                                        )
                                        scope.launch {
                                            val res = AppUpdater.downloadAndInstallApk(
                                                context = context,
                                                manifest = manifest,
                                                onProgress = { progress ->
                                                    state = state.copy(downloadProgress = progress)
                                                },
                                            )
                                            state = res.fold(
                                                onSuccess = {
                                                    state.copy(
                                                        downloading = false,
                                                        downloadProgress = 1f,
                                                    )
                                                },
                                                onFailure = { err ->
                                                    state.copy(
                                                        downloading = false,
                                                        error = err.message ?: "Falha ao baixar/instalar",
                                                    )
                                                },
                                            )
                                        }
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = StudioColors.Mint,
                                        contentColor = UpdateInkOnMint,
                                    ),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Icon(
                                        Icons.Default.Download,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text("Baixar e Instalar", fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                enabled = !state.downloading,
            ) {
                Text("Fechar", color = StudioColors.Muted)
            }
        },
    )
}
