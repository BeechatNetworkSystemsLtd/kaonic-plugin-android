package network.beechat.kaonic.exmpl

import android.Manifest
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import network.beechat.kaonic.exmpl.ui.theme.MyApplicationTheme
import network.beechat.kaonic.plugin.MicrophoneService
import java.io.ByteArrayOutputStream
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MyApplicationTheme {
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    PushToTalkScreen(
                        modifier = Modifier.padding(innerPadding),
                    )
                }
            }
        }
    }
}

@Composable
fun PushToTalkScreen(modifier: Modifier = Modifier) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val microphoneService = remember { MicrophoneService() }
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    val totalBytesAtomic = remember { AtomicLong(0L) }
    val chunkCountAtomic = remember { AtomicInteger(0) }
    val lastChunkSizeAtomic = remember { AtomicInteger(0) }
    val lastCaptureBytesAtomic = remember { AtomicReference<ByteArray?>(null) }
    val sessionBuffer = remember { ByteArrayOutputStream() }
    val sessionBufferLock = remember { Any() }

    var totalBytes by remember { mutableLongStateOf(0L) }
    var chunkCount by remember { mutableIntStateOf(0) }
    var lastChunkSize by remember { mutableIntStateOf(0) }
    var lastCaptureSize by remember { mutableIntStateOf(0) }
    var isListening by remember { mutableStateOf(false) }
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
            lastChunkSize = lastChunkSizeAtomic.get()
            delay(200)
        }
    }

    LaunchedEffect(isPressed, hasMicPermission) {
        if (isPressed && hasMicPermission) {
            totalBytesAtomic.set(0L)
            chunkCountAtomic.set(0)
            lastChunkSizeAtomic.set(0)
            synchronized(sessionBufferLock) {
                sessionBuffer.reset()
            }
            microphoneService.startListening { bytes ->
                lastChunkSizeAtomic.set(bytes.size)
                totalBytesAtomic.addAndGet(bytes.size.toLong())
                chunkCountAtomic.incrementAndGet()
                synchronized(sessionBufferLock) {
                    sessionBuffer.write(bytes)
                }
            }
            isListening = microphoneService.isListening()
        } else {
            microphoneService.stopListening()
            val captured = synchronized(sessionBufferLock) {
                sessionBuffer.toByteArray()
            }
            if (captured.isNotEmpty()) {
                lastCaptureBytesAtomic.set(captured)
                lastCaptureSize = captured.size
            }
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
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(text = "Push-to-talk verification")
        Text(text = "Mic permission: ${if (hasMicPermission) "granted" else "missing"}")
        Text(text = "Listening: $isListening")
        Text(text = "Chunks: $chunkCount")
        Text(text = "Total bytes: $totalBytes")
        Text(text = "Last chunk bytes: $lastChunkSize")
        Text(text = "Last capture bytes: $lastCaptureSize")

        if (!hasMicPermission) {
            Button(onClick = { permissionLauncher.launch(Manifest.permission.RECORD_AUDIO) }) {
                Text("Grant microphone permission")
            }
        }

        Button(
            onClick = {},
            interactionSource = interactionSource,
            enabled = hasMicPermission,
        ) {
            Text("Hold to talk")
        }

        Button(
            onClick = {
                lastCaptureBytesAtomic.get()?.let { playPcm16Mono16k(it) }
            },
            enabled = hasMicPermission && !isListening && lastCaptureSize > 0,
        ) {
            Text("Play last capture")
        }
    }
}

private fun playPcm16Mono16k(bytes: ByteArray) {
    if (bytes.size < 2) return

    val pcmBytes = if (bytes.size % 2 == 0) bytes else bytes.copyOf(bytes.size - 1)

    val minBufferSize = AudioTrack.getMinBufferSize(
        16_000,
        AudioFormat.CHANNEL_OUT_MONO,
        AudioFormat.ENCODING_PCM_16BIT,
    )

    if (minBufferSize <= 0) return

    Thread {
        val audioTrack = AudioTrack(
            android.media.AudioManager.STREAM_MUSIC,
            16_000,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            minBufferSize,
            AudioTrack.MODE_STREAM,
        )

        if (audioTrack.state != AudioTrack.STATE_INITIALIZED) {
            audioTrack.release()
            return@Thread
        }

        try {
            audioTrack.play()
            var offset = 0
            while (offset < pcmBytes.size) {
                val written = audioTrack.write(
                    pcmBytes,
                    offset,
                    pcmBytes.size - offset,
                    AudioTrack.WRITE_BLOCKING,
                )
                if (written <= 0) break
                offset += written
            }

            if (audioTrack.playState == AudioTrack.PLAYSTATE_PLAYING) {
                audioTrack.stop()
            }
        } catch (_: IllegalStateException) {
        } finally {
            audioTrack.release()
        }
    }.start()
}

@Preview(showBackground = true)
@Composable
fun PushToTalkPreview() {
    MyApplicationTheme {
        PushToTalkScreen()
    }
}