package network.beechat.kaonic.exmpl

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import network.beechat.kaonic.exmpl.ui.theme.Accent
import network.beechat.kaonic.exmpl.ui.theme.MyApplicationTheme
import network.beechat.kaonic.plugin.MicrophoneService
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class CallActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MyApplicationTheme {
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    CallScreen(
                        modifier = Modifier.padding(innerPadding),
                        onHangUp = { finish() },
                    )
                }
            }
        }
    }
}

@Composable
fun CallScreen(
    modifier: Modifier = Modifier,
    onHangUp: () -> Unit = {},
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val microphoneService = remember { MicrophoneService() }
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val totalBytesAtomic = remember { AtomicLong(0L) }
    val chunkCountAtomic = remember { AtomicInteger(0) }
    val volumeLevelPermilleAtomic = remember { AtomicInteger(0) }

    var totalBytes by remember { mutableLongStateOf(0L) }
    var chunkCount by remember { mutableIntStateOf(0) }
    var volumeProgress by remember { mutableStateOf(0f) }
    var isListening by remember { mutableStateOf(false) }
    var startTimestampMs by remember { mutableLongStateOf(0L) }
    var elapsedSeconds by remember { mutableLongStateOf(0L) }
    var hasMicPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO,
            ) == PackageManager.PERMISSION_GRANTED,
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasMicPermission = granted
    }

    LaunchedEffect(Unit) {
        while (true) {
            totalBytes = totalBytesAtomic.get()
            chunkCount = chunkCountAtomic.get()
            volumeProgress = volumeLevelPermilleAtomic.get() / 1000f
            delay(50)
        }
    }

    LaunchedEffect(isListening, startTimestampMs) {
        while (isListening) {
            elapsedSeconds = ((SystemClock.elapsedRealtime() - startTimestampMs) / 1000L)
            delay(200)
        }
    }

    LaunchedEffect(isPressed, hasMicPermission) {
        if (isPressed && hasMicPermission) {
            totalBytesAtomic.set(0L)
            chunkCountAtomic.set(0)
            volumeLevelPermilleAtomic.set(0)
            startTimestampMs = SystemClock.elapsedRealtime()
            elapsedSeconds = 0L
            microphoneService.startListening { bytes ->
                totalBytesAtomic.addAndGet(bytes.size.toLong())
                chunkCountAtomic.incrementAndGet()
                val current = calculateVolumeProgress(bytes)
                val previous = volumeLevelPermilleAtomic.get() / 1000f
                val smoothed = (previous * 0.65f) + (current * 0.35f)
                volumeLevelPermilleAtomic.set((smoothed * 1000f).toInt().coerceIn(0, 1000))
            }
            isListening = microphoneService.isListening()
        } else {
            microphoneService.stopListening()
            volumeLevelPermilleAtomic.set(0)
            isListening = microphoneService.isListening()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            microphoneService.close()
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            border = BorderStroke(1.dp, Accent),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = if (isListening) "Receiving..." else "Ready",
                    color = if (isListening) Accent else MaterialTheme.colorScheme.onSurface,
                )
                Text(text = formatDuration(elapsedSeconds))
                Text(
                    text = if (isListening) "Receiving audio..." else "Press and hold to talk",
                    color = if (isListening) Accent else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                LinearProgressIndicator(
                    progress = { if (isListening) volumeProgress else 0f },
                    color = Accent,
                    trackColor = Accent.copy(alpha = 0.1f),
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = "Bytes: $totalBytes",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Spacer(modifier = Modifier.height(48.dp))

        Box(
            modifier = Modifier.fillMaxWidth(),
            contentAlignment = Alignment.Center,
        ) {
            Button(
                onClick = {},
                interactionSource = interactionSource,
                enabled = hasMicPermission,
                modifier = Modifier.size(180.dp),
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (isListening) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.inverseSurface,
                    contentColor = if (isListening) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.inverseOnSurface,
                ),
            ) {
                Icon(
                    imageVector = if (isListening) Icons.Filled.Mic else Icons.Filled.MicOff,
                    contentDescription = if (isListening) "Microphone active" else "Microphone inactive",
                    modifier = Modifier.size(64.dp),
                )
            }
        }

        Text(
            text = if (isListening) "Microphone is active" else "Hold to talk",
            color = if (isListening) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        )

        if (!hasMicPermission) {
            OutlinedButton(onClick = { permissionLauncher.launch(Manifest.permission.RECORD_AUDIO) }) {
                Text("Grant microphone permission")
            }
        }

        Spacer(modifier = Modifier.weight(1f))

        Button(
            onClick = {
                microphoneService.close()
                onHangUp()
            },
            modifier = Modifier.size(72.dp),
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.error,
                contentColor = MaterialTheme.colorScheme.onError,
            ),
        ) {
            Icon(
                imageVector = Icons.Filled.CallEnd,
                contentDescription = "Hang up",
                modifier = Modifier.size(34.dp),
            )
        }
    }
}

private fun formatDuration(totalSeconds: Long): String {
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return String.format("%02d:%02d", minutes, seconds)
}

private fun calculateVolumeProgress(bytes: ByteArray): Float {
    if (bytes.size < 2) return 0f

    var sumSquares = 0.0
    var samples = 0
    var index = 0
    while (index + 1 < bytes.size) {
        val low = bytes[index].toInt() and 0xFF
        val high = bytes[index + 1].toInt()
        val sample = (high shl 8) or low
        sumSquares += (sample * sample).toDouble()
        samples++
        index += 2
    }

    if (samples == 0) return 0f

    val rms = kotlin.math.sqrt(sumSquares / samples)
    return (rms / 12000.0).toFloat().coerceIn(0f, 1f)
}

@Preview(showBackground = true)
@Composable
fun CallScreenPreview() {
    MyApplicationTheme {
        CallScreen()
    }
}
