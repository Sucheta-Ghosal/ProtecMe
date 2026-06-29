package com.protecme.app.ui.onboarding

import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.protecme.app.ui.theme.ColorPrimary

/**
 * The onboarding "face scan" visual: a circular viewport that shows the live FRONT camera
 * (when [hasCamera] is true) with an animated laser line sweeping over it. When the camera
 * permission is missing/denied it falls back to a plain black circle + laser so the flow
 * still works.
 *
 * The camera is bound to the composition lifecycle, so it turns on while this is shown and
 * automatically turns off when the scan finishes (this leaves composition) or the app is
 * backgrounded.
 */
@Composable
fun FaceScanCircle(hasCamera: Boolean, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "scan")
    val offset by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(2500, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "laser"
    )
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 30.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(220.dp)
                .clip(CircleShape)
                .background(Color.Black)
                .border(3.dp, ColorPrimary, CircleShape),
            contentAlignment = Alignment.TopCenter
        ) {
            if (hasCamera) {
                CameraPreview(modifier = Modifier.matchParentSize())
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = (220 * offset).dp.coerceAtMost(216.dp))
                    .height(4.dp)
                    .background(Brush.horizontalGradient(listOf(Color.Transparent, ColorPrimary, Color.Transparent)))
            )
        }
    }
}

/** Live front-camera preview using CameraX, bound to the composition lifecycle. */
@Composable
private fun CameraPreview(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }
    DisposableEffect(lifecycleOwner) {
        var provider: ProcessCameraProvider? = null
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({
            try {
                val cameraProvider = future.get()
                provider = cameraProvider
                val preview = Preview.Builder().build().also {
                    it.setSurfaceProvider(previewView.surfaceProvider)
                }
                cameraProvider.unbindAll()
                cameraProvider.bindToLifecycle(
                    lifecycleOwner,
                    CameraSelector.DEFAULT_FRONT_CAMERA,
                    preview
                )
            } catch (_: Exception) {
                // Front camera unavailable (e.g. emulator) — fall back to the laser-only view.
            }
        }, ContextCompat.getMainExecutor(context))

        onDispose {
            try { provider?.unbindAll() } catch (_: Exception) {}
        }
    }
    AndroidView(factory = { previewView }, modifier = modifier)
}
