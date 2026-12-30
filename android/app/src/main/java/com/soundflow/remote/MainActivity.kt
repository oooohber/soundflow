package com.soundflow.remote

import android.graphics.Color as AndroidColor
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.soundflow.remote.network.MixerClient
import com.soundflow.remote.ui.MixerScreen
import com.soundflow.remote.ui.theme.SoundFlowTheme
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    private lateinit var client: MixerClient

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(AndroidColor.TRANSPARENT),
        )
        client = MixerClient(applicationContext)
        client.autoConnectIfSaved()

        setContent {
            val remoteTheme by client.remoteTheme.collectAsState()

            var keepOn by remember { mutableStateOf(true) }
            var oledDimMinutes by remember { mutableIntStateOf(client.loadOledDimMinutes()) }
            var isDimmed by remember { mutableStateOf(false) }
            var lastInteractionMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

            LaunchedEffect(keepOn) {
                if (keepOn) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }

            LaunchedEffect(keepOn, oledDimMinutes, lastInteractionMs) {
                if (!keepOn || oledDimMinutes <= 0) {
                    isDimmed = false
                } else {
                    delay(oledDimMinutes * 60_000L)
                    isDimmed = true
                }
            }

            LaunchedEffect(isDimmed) {
                window.attributes = window.attributes.apply {
                    screenBrightness = if (isDimmed) 0.04f else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                }
            }

            SoundFlowTheme(remoteTheme = remoteTheme) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(Unit) {
                            awaitPointerEventScope {
                                while (true) {
                                    awaitPointerEvent(PointerEventPass.Initial)
                                    lastInteractionMs = System.currentTimeMillis()
                                }
                            }
                        },
                ) {
                    MixerScreen(
                        client = client,
                        keepScreenOn = keepOn,
                        onToggleKeepScreenOn = { keepOn = !keepOn },
                        oledDimMinutes = oledDimMinutes,
                        onSelectOledDimMinutes = { mins ->
                            oledDimMinutes = mins
                            client.saveOledDimMinutes(mins)
                            isDimmed = false
                            lastInteractionMs = System.currentTimeMillis()
                        },
                    )

                    AnimatedVisibility(
                        visible = isDimmed,
                        enter = fadeIn(tween(600)),
                        exit = fadeOut(tween(180)),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.50f))
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                ) {
                                    isDimmed = false
                                    lastInteractionMs = System.currentTimeMillis()
                                },
                        ) {
                            Text(
                                text = "Proteção OLED · Toque para acordar",
                                color = Color.White.copy(alpha = 0.26f),
                                fontSize = 11.sp,
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .navigationBarsPadding()
                                    .padding(bottom = 24.dp),
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        client.onAppForeground()
    }

    override fun onDestroy() {
        window.attributes = window.attributes.apply {
            screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        }
        client.disconnect()
        super.onDestroy()
    }
}
