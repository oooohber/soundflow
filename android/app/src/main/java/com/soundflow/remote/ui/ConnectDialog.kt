package com.soundflow.remote.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.WifiFind
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.soundflow.remote.model.DiscoveredHost
import com.soundflow.remote.model.PairingUriParser
import com.soundflow.remote.ui.theme.FluidSurface
import com.soundflow.remote.ui.theme.StudioColors
import com.soundflow.remote.ui.theme.StudioStatusDot
import com.soundflow.remote.ui.theme.TactilePressContainer

private val ConnectInkOnMint = Color(0xFF06110D)
private val ConnectInkOnCyan = Color(0xFF051118)
private val ConnectTabular = TextStyle(fontFeatureSettings = "tnum")

@Composable
fun ConnectDialog(
    initialIp: String,
    initialPort: Int,
    initialToken: String,
    discovered: List<DiscoveredHost>,
    onDiscover: () -> Unit,
    onConnect: (String, Int, String) -> Unit,
    onDismiss: () -> Unit,
) {
    var ip by remember { mutableStateOf(initialIp) }
    var port by remember { mutableStateOf(initialPort.toString()) }
    var token by remember { mutableStateOf(initialToken) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) { onDiscover() }

    val qrLauncher = rememberLauncherForActivityResult(ScanContract()) { result ->
        val content = result.contents ?: return@rememberLauncherForActivityResult
        val parsed = PairingUriParser.parse(content)
        if (parsed != null) {
            onConnect(parsed.ip, parsed.port, parsed.token)
            onDismiss()
        } else {
            errorMsg = "QR Code SoundFlow inválido"
        }
    }

    val fieldColors = OutlinedTextFieldDefaults.colors(
        focusedBorderColor = StudioColors.Cyan.copy(alpha = 0.65f),
        unfocusedBorderColor = Color.Transparent,
        focusedContainerColor = Color.White.copy(alpha = 0.06f),
        unfocusedContainerColor = Color.White.copy(alpha = 0.055f),
        focusedTextColor = StudioColors.Text,
        unfocusedTextColor = StudioColors.Text,
        focusedLabelColor = StudioColors.Cyan,
        unfocusedLabelColor = StudioColors.Muted,
        cursorColor = StudioColors.Cyan,
    )

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(22.dp),
        containerColor = StudioColors.Panel,
        tonalElevation = 0.dp,
        titleContentColor = StudioColors.Text,
        title = {
            Text(
                "Conectar ao SoundFlow PC",
                fontWeight = FontWeight.SemiBold,
                fontSize = 17.sp,
                color = StudioColors.Text,
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = {
                        val opts = ScanOptions()
                            .setDesiredBarcodeFormats(ScanOptions.QR_CODE)
                            .setPrompt("Escaneie o QR Code do SoundFlow no seu PC")
                            .setBeepEnabled(false)
                        qrLauncher.launch(opts)
                    },
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = StudioColors.Mint,
                        contentColor = ConnectInkOnMint,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        Icons.Default.QrCodeScanner,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Escanear QR Code", fontWeight = FontWeight.SemiBold)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TactilePressContainer(
                        onClick = onDiscover,
                        pressScale = 0.96f,
                        modifier = Modifier.weight(1f),
                    ) {
                        FluidSurface(
                            modifier = Modifier.fillMaxWidth(),
                            radius = 12.dp,
                            containerColor = Color.White.copy(alpha = 0.065f),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    Icons.Default.WifiFind,
                                    contentDescription = null,
                                    tint = StudioColors.Cyan,
                                    modifier = Modifier.size(15.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    "Buscar Wi-Fi",
                                    color = StudioColors.Text,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                    }

                    TactilePressContainer(
                        onClick = {
                            ip = "127.0.0.1"
                            port = "9753"
                        },
                        pressScale = 0.96f,
                        modifier = Modifier.weight(1f),
                    ) {
                        FluidSurface(
                            modifier = Modifier.fillMaxWidth(),
                            radius = 12.dp,
                            containerColor = Color.White.copy(alpha = 0.065f),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 10.dp, vertical = 10.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    Icons.Default.Usb,
                                    contentDescription = null,
                                    tint = StudioColors.Mint,
                                    modifier = Modifier.size(15.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    "USB ADB",
                                    color = StudioColors.Text,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                )
                            }
                        }
                    }
                }

                if (discovered.isNotEmpty()) {
                    Text(
                        "Encontrados na rede (toque para preencher):",
                        color = StudioColors.Muted,
                        fontSize = 11.sp,
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        discovered.forEach { host ->
                            TactilePressContainer(
                                onClick = {
                                    ip = host.ip
                                    port = host.port.toString()
                                    errorMsg = null
                                },
                                pressScale = 0.97f,
                            ) {
                                FluidSurface(
                                    modifier = Modifier.fillMaxWidth(),
                                    radius = 14.dp,
                                    containerColor = Color.White.copy(alpha = 0.055f),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            StudioStatusDot(
                                                color = StudioColors.Cyan,
                                                glowing = true,
                                                size = 6.dp,
                                            )
                                            Text(
                                                host.name,
                                                color = StudioColors.Text,
                                                fontWeight = FontWeight.Medium,
                                                fontSize = 12.5.sp,
                                            )
                                        }
                                        Text(
                                            "${host.ip}:${host.port}",
                                            color = StudioColors.Cyan,
                                            fontSize = 11.sp,
                                            fontFamily = FontFamily.Monospace,
                                            style = ConnectTabular,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = ip,
                    onValueChange = {
                        ip = it
                        errorMsg = null
                    },
                    label = { Text("Endereço IP do PC") },
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    textStyle = ConnectTabular.copy(fontFamily = FontFamily.Monospace),
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = port,
                        onValueChange = { port = it },
                        label = { Text("Porta") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        textStyle = ConnectTabular.copy(fontFamily = FontFamily.Monospace),
                        colors = fieldColors,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = token,
                        onValueChange = {
                            token = it.uppercase()
                            errorMsg = null
                        },
                        label = { Text("Token") },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        textStyle = ConnectTabular.copy(fontFamily = FontFamily.Monospace),
                        colors = fieldColors,
                        modifier = Modifier.weight(1.4f),
                    )
                }

                errorMsg?.let {
                    Spacer(Modifier.height(2.dp))
                    Text(it, color = StudioColors.Danger, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val p = port.toIntOrNull() ?: 9753
                    if (ip.isBlank() || token.isBlank()) {
                        errorMsg = "Informe o IP e o Token (ou escaneie o QR Code)"
                    } else {
                        onConnect(ip, p, token)
                        onDismiss()
                    }
                },
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = StudioColors.Cyan,
                    contentColor = ConnectInkOnCyan,
                ),
            ) {
                Text("Conectar", fontWeight = FontWeight.SemiBold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancelar", color = StudioColors.Muted)
            }
        },
    )
}
