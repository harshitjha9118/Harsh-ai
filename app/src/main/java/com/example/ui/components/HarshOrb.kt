package com.example.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.ui.theme.CrimsonAlert
import com.example.ui.theme.ElectricCyan
import com.example.ui.theme.NeuralEmerald
import com.example.ui.theme.RoyalAmber

enum class OrbMode { IDLE, LISTENING, THINKING, SPEAKING, ERROR }

@Composable
fun AnimatedHarshOrb(
    mode: OrbMode,
    rmsDb: Float = 0f,
    size: Dp = 180.dp,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "harsh_orb")
    val spinAngle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (mode == OrbMode.THINKING) 2600 else 6500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "orb_spin"
    )
    val pulse by transition.animateFloat(
        initialValue = 0.88f,
        targetValue = 1.08f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = if (mode == OrbMode.LISTENING) 700 else 1800, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "orb_pulse"
    )

    val primaryGlow = when (mode) {
        OrbMode.IDLE -> ElectricCyan
        OrbMode.LISTENING -> NeuralEmerald
        OrbMode.THINKING -> RoyalAmber
        OrbMode.SPEAKING -> ElectricCyan
        OrbMode.ERROR -> CrimsonAlert
    }
    val secondaryGlow = when (mode) {
        OrbMode.IDLE -> RoyalAmber
        OrbMode.LISTENING -> ElectricCyan
        OrbMode.THINKING -> ElectricCyan
        OrbMode.SPEAKING -> RoyalAmber
        OrbMode.ERROR -> RoyalAmber
    }

    val rmsBoost = (rmsDb / 14f).coerceIn(0f, 0.25f)

    Canvas(modifier = modifier.size(size)) {
        val radius = this.size.minDimension / 2f
        val center = Offset(this.size.width / 2f, this.size.height / 2f)
        val dynamicScale = (pulse + rmsBoost).coerceAtMost(1.25f)

        // Outer ambient quantum aura
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(primaryGlow.copy(alpha = 0.34f), Color.Transparent),
                center = center,
                radius = radius * dynamicScale
            ),
            radius = radius * dynamicScale,
            center = center
        )

        // Rotating segmented neural ring 1
        rotate(degrees = spinAngle, pivot = center) {
            drawCircle(
                brush = Brush.sweepGradient(
                    colors = listOf(primaryGlow, Color.Transparent, secondaryGlow, Color.Transparent, primaryGlow),
                    center = center
                ),
                radius = radius * 0.78f,
                center = center,
                style = Stroke(width = radius * 0.045f, cap = StrokeCap.Round)
            )
        }

        // Counter-rotating inner telemetry ring 2
        rotate(degrees = -spinAngle * 1.4f, pivot = center) {
            drawCircle(
                brush = Brush.sweepGradient(
                    colors = listOf(secondaryGlow.copy(alpha = 0.9f), Color.Transparent, primaryGlow.copy(alpha = 0.8f), Color.Transparent),
                    center = center
                ),
                radius = radius * 0.62f,
                center = center,
                style = Stroke(width = radius * 0.03f, cap = StrokeCap.Round)
            )
        }

        // Glowing core sphere
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color.White.copy(alpha = 0.95f),
                    primaryGlow.copy(alpha = 0.88f),
                    secondaryGlow.copy(alpha = 0.35f),
                    Color(0xFF070B14)
                ),
                center = Offset(center.x - radius * 0.12f, center.y - radius * 0.14f),
                radius = radius * 0.52f * dynamicScale
            ),
            radius = radius * 0.44f * (0.94f + rmsBoost * 0.5f),
            center = center
        )
    }
}

@Composable
fun ConnectivityBadge(
    isOnline: Boolean,
    providerLabel: String,
    modifier: Modifier = Modifier,
    isError: Boolean = false
) {
    val badgeColor = when {
        isError -> MaterialTheme.colorScheme.error
        isOnline -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.secondary
    }
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(50),
        color = badgeColor.copy(alpha = 0.14f),
        border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.45f))
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (isOnline) Icons.Default.Wifi else Icons.Default.WifiOff,
                contentDescription = if (isOnline) "Online" else "Offline",
                tint = badgeColor,
                modifier = Modifier.size(14.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = providerLabel,
                style = MaterialTheme.typography.labelSmall,
                color = badgeColor,
                fontWeight = FontWeight.SemiBold
            )
        }
    }
}

@Composable
fun HarshGlassCard(
    modifier: Modifier = Modifier,
    accentBorder: Color = MaterialTheme.colorScheme.outlineVariant,
    content: @Composable () -> Unit
) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 2.dp,
        border = BorderStroke(1.dp, accentBorder)
    ) {
        content()
    }
}

/**
 * Real CameraX modal dialog to capture a live photograph for AI Vision or Photo Studio.
 */
@Composable
fun CameraXCaptureDialog(
    onImageCaptured: (Bitmap) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val imageCapture = remember { ImageCapture.Builder().build() }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    val previewView = PreviewView(ctx)
                    val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                    cameraProviderFuture.addListener({
                        try {
                            val cameraProvider = cameraProviderFuture.get()
                            val preview = Preview.Builder().build().also {
                                it.surfaceProvider = previewView.surfaceProvider
                            }
                            cameraProvider.unbindAll()
                            cameraProvider.bindToLifecycle(
                                lifecycleOwner,
                                CameraSelector.DEFAULT_BACK_CAMERA,
                                preview,
                                imageCapture
                            )
                        } catch (_: Exception) {
                        }
                    }, ContextCompat.getMainExecutor(ctx))
                    previewView
                }
            )

            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(20.dp)
                    .background(Color.Black.copy(alpha = 0.55f), CircleShape)
                    .testTag("camera_close_button")
            ) {
                Icon(Icons.Default.Close, contentDescription = "Close camera", tint = Color.White)
            }

            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.65f))
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Button(
                    onClick = {
                        imageCapture.takePicture(
                            ContextCompat.getMainExecutor(context),
                            object : ImageCapture.OnImageCapturedCallback() {
                                override fun onCaptureSuccess(image: ImageProxy) {
                                    val buffer = image.planes[0].buffer
                                    val bytes = ByteArray(buffer.remaining())
                                    buffer.get(bytes)
                                    val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                                    image.close()
                                    if (bmp != null) {
                                        onImageCaptured(bmp)
                                    }
                                    onDismiss()
                                }

                                override fun onError(exception: ImageCaptureException) {
                                    onDismiss()
                                }
                            }
                        )
                    },
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = ElectricCyan, contentColor = Color(0xFF070B14)),
                    modifier = Modifier
                        .height(56.dp)
                        .testTag("camera_shutter_button")
                ) {
                    Icon(Icons.Default.CameraAlt, contentDescription = "Capture photo")
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Capture Photo", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
