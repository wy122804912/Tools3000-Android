package com.tools3000.android.feature.ocr

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DataObject
import androidx.compose.material.icons.outlined.FlashOff
import androidx.compose.material.icons.outlined.FlashOn
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import com.tools3000.android.data.AndroidClipboardHelper
import com.tools3000.android.theme.ToolsActionChip
import com.tools3000.android.theme.ToolsCard
import com.tools3000.android.theme.ToolsPill
import com.tools3000.android.theme.ToolsTheme
import java.io.File

@Composable
fun OcrToolScreen(
    initialImageUri: Uri?,
    onConsumeInitialUri: () -> Unit,
    onSendToPc: (String) -> Unit,
    onOpenJsonWith: (String) -> Unit,
) {
    val context = LocalContext.current
    val colors = ToolsTheme.colors
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var torchOn by remember { mutableStateOf(false) }
    var recognizing by remember { mutableStateOf(false) }
    var resultText by remember { mutableStateOf("") }
    var cameraRef by remember { mutableStateOf<Camera?>(null) }
    val imageCapture = remember {
        ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .build()
    }

    val permLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasCameraPermission = granted
    }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            recognizing = true
            runChineseOcrFromUri(context, uri) { text, err ->
                recognizing = false
                if (err != null) {
                    Toast.makeText(context, "识别失败：$err", Toast.LENGTH_SHORT).show()
                } else {
                    resultText = text
                    if (text.isBlank()) Toast.makeText(context, "未识别到文字", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    LaunchedEffect(initialImageUri) {
        if (initialImageUri != null) {
            recognizing = true
            runChineseOcrFromUri(context, initialImageUri) { text, err ->
                recognizing = false
                onConsumeInitialUri()
                if (err != null) {
                    Toast.makeText(context, "识别失败：$err", Toast.LENGTH_SHORT).show()
                } else {
                    resultText = text
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Spacer(modifier = Modifier.height(4.dp))

        if (hasCameraPermission) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(260.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .border(1.dp, colors.borderStrong, RoundedCornerShape(14.dp)),
            ) {
                OcrCameraPreview(
                    imageCapture = imageCapture,
                    onCameraBound = { cameraRef = it },
                )
            }
        } else {
            ToolsCard {
                Text("离线中文 OCR", color = colors.textPrimary, style = MaterialTheme.typography.titleMedium)
                Spacer(modifier = Modifier.height(4.dp))
                Text("授权相机直接拍照识别，或从相册选图提取中英文文字，全程本机离线处理。", color = colors.textMuted, style = MaterialTheme.typography.bodySmall)
                Spacer(modifier = Modifier.height(10.dp))
                Button(
                    onClick = { permLauncher.launch(Manifest.permission.CAMERA) },
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accent),
                ) {
                    Text("授权相机", color = colors.onAccent)
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (hasCameraPermission) {
                Button(
                    enabled = !recognizing,
                    onClick = {
                        recognizing = true
                        val file = File(context.cacheDir, "ocr_${System.currentTimeMillis()}.jpg")
                        val options = ImageCapture.OutputFileOptions.Builder(file).build()
                        imageCapture.takePicture(
                            options,
                            ContextCompat.getMainExecutor(context),
                            object : ImageCapture.OnImageSavedCallback {
                                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                                    runChineseOcrFromUri(context, Uri.fromFile(file)) { text, err ->
                                        recognizing = false
                                        file.delete()
                                        if (err != null) {
                                            Toast.makeText(context, "识别失败：$err", Toast.LENGTH_SHORT).show()
                                        } else {
                                            resultText = text
                                            if (text.isBlank()) Toast.makeText(context, "未识别到文字", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                                }

                                override fun onError(exception: ImageCaptureException) {
                                    recognizing = false
                                    Toast.makeText(context, "拍照失败：${exception.message}", Toast.LENGTH_SHORT).show()
                                }
                            },
                        )
                    },
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accent),
                ) {
                    Icon(Icons.Outlined.CameraAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("拍照识别", color = colors.onAccent)
                }

                ToolsPill(
                    label = if (torchOn) "关灯" else "补光",
                    icon = if (torchOn) Icons.Outlined.FlashOn else Icons.Outlined.FlashOff,
                    selected = torchOn,
                    onClick = {
                        torchOn = !torchOn
                        cameraRef?.cameraControl?.enableTorch(torchOn)
                    },
                )
            }

            ToolsPill(
                label = "相册选图",
                icon = Icons.Outlined.Image,
                onClick = {
                    imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                },
            )
        }

        if (recognizing) {
            ToolsCard {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = colors.accent)
                    Text("正在本地离线识别文字...", color = colors.textSecondary, style = MaterialTheme.typography.bodySmall)
                }
            }
        }

        OutlinedTextField(
            value = resultText,
            onValueChange = { resultText = it },
            modifier = Modifier
                .fillMaxWidth()
                .height(180.dp),
            shape = RoundedCornerShape(12.dp),
            placeholder = { Text("识别结果会显示在此处，支持手动编辑修改", color = colors.textMuted) },
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = colors.cardBg,
                unfocusedContainerColor = colors.cardBg,
                focusedBorderColor = colors.accent,
                unfocusedBorderColor = colors.borderHairline,
                focusedTextColor = colors.textPrimary,
                unfocusedTextColor = colors.textPrimary,
            ),
        )

        if (resultText.isNotBlank()) {
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ToolsActionChip(
                    icon = Icons.Outlined.ContentCopy,
                    label = "复制",
                    tint = colors.accent,
                    onClick = { AndroidClipboardHelper.copyText(context, resultText) },
                )
                ToolsActionChip(
                    icon = Icons.AutoMirrored.Outlined.Send,
                    label = "发到电脑剪贴板",
                    tint = colors.success,
                    onClick = { onSendToPc(resultText) },
                )
                ToolsActionChip(
                    icon = Icons.Outlined.DataObject,
                    label = "送入 JSON",
                    onClick = { onOpenJsonWith(resultText) },
                )
            }
        }

        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
private fun OcrCameraPreview(
    imageCapture: ImageCapture,
    onCameraBound: (Camera) -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    AndroidView(
        factory = { ctx ->
            val previewView = PreviewView(ctx)
            val providerFuture = ProcessCameraProvider.getInstance(ctx)
            providerFuture.addListener(
                {
                    val provider = providerFuture.get()
                    val preview = Preview.Builder().build().also {
                        it.surfaceProvider = previewView.surfaceProvider
                    }
                    runCatching {
                        provider.unbindAll()
                        val camera = provider.bindToLifecycle(
                            lifecycleOwner,
                            CameraSelector.DEFAULT_BACK_CAMERA,
                            preview,
                            imageCapture,
                        )
                        onCameraBound(camera)
                    }
                },
                ContextCompat.getMainExecutor(context),
            )
            previewView
        },
        modifier = Modifier.fillMaxSize(),
    )
}

private fun runChineseOcrFromUri(
    context: Context,
    uri: Uri,
    onResult: (String, String?) -> Unit,
) {
    val image = runCatching { InputImage.fromFilePath(context, uri) }.getOrElse {
        onResult("", it.message ?: "无法读取图片")
        return
    }
    val recognizer = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    recognizer.process(image)
        .addOnSuccessListener { visionText -> onResult(visionText.text, null) }
        .addOnFailureListener { err -> onResult("", err.message ?: "OCR 异常") }
        .addOnCompleteListener { recognizer.close() }
}
