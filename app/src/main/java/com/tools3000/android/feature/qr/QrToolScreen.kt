package com.tools3000.android.feature.qr

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Computer
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.ContentPaste
import androidx.compose.material.icons.outlined.DataObject
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.OpenInBrowser
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.common.InputImage
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.tools3000.android.data.AndroidClipboardHelper
import com.tools3000.android.data.db.PairedDeviceEntity
import com.tools3000.android.theme.CodeBadge
import com.tools3000.android.theme.CodeSurface
import com.tools3000.android.theme.MonospaceCodeStyle
import com.tools3000.android.theme.ToolsActionChip
import com.tools3000.android.theme.ToolsCard
import com.tools3000.android.theme.ToolsPill
import com.tools3000.android.theme.ToolsTheme
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.Executors

@Composable
fun QrToolScreen(
    initialTabScan: Boolean,
    initialText: String,
    onSendToPc: (String) -> Unit,
    onOpenUrlOnPc: (String) -> Unit,
    onPairWithQr: suspend (ParsedQrPayload.Tools3000Pair) -> Result<PairedDeviceEntity>,
    onOpenJsonWith: (String) -> Unit,
) {
    var scanMode by remember(initialTabScan) { mutableStateOf(initialTabScan) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
    ) {
        Spacer(modifier = Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ToolsPill(
                label = "扫码识别",
                icon = Icons.Outlined.QrCodeScanner,
                selected = scanMode,
                onClick = { scanMode = true },
            )
            ToolsPill(
                label = "生成二维码",
                icon = Icons.Outlined.QrCode2,
                selected = !scanMode,
                onClick = { scanMode = false },
            )
        }
        Spacer(modifier = Modifier.height(10.dp))

        if (scanMode) {
            QrScanPane(
                onSendToPc = onSendToPc,
                onOpenUrlOnPc = onOpenUrlOnPc,
                onPairWithQr = onPairWithQr,
                onOpenJsonWith = onOpenJsonWith,
            )
        } else {
            QrGeneratePane(initialText = initialText)
        }
    }
}

@Composable
private fun QrGeneratePane(initialText: String) {
    val context = LocalContext.current
    val colors = ToolsTheme.colors
    var text by remember(initialText) { mutableStateOf(initialText) }

    val qrBitmap = remember(text) {
        if (text.isBlank()) null else generateQrBitmap(text, 768)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            modifier = Modifier
                .fillMaxWidth()
                .height(110.dp),
            textStyle = MonospaceCodeStyle.copy(color = colors.textPrimary),
            shape = RoundedCornerShape(12.dp),
            placeholder = { Text("输入文本、链接或从剪贴板读取", color = colors.textMuted) },
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = colors.cardBg,
                unfocusedContainerColor = colors.cardBg,
                focusedBorderColor = colors.accent,
                unfocusedBorderColor = colors.borderHairline,
            ),
        )

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ToolsPill(
                label = "读取剪贴板",
                icon = Icons.Outlined.ContentPaste,
                onClick = { AndroidClipboardHelper.readText(context)?.let { text = it } },
            )
            ToolsPill(
                label = "清空",
                accentColor = colors.danger,
                onClick = { text = "" },
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        if (qrBitmap != null) {
            // 深色模式下二维码仍固定白底静区以确保扫码成功率
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.76f)
                    .aspectRatio(1f)
                    .background(Color.White, RoundedCornerShape(16.dp))
                    .border(1.dp, colors.borderStrong, RoundedCornerShape(16.dp))
                    .padding(14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    bitmap = qrBitmap.asImageBitmap(),
                    contentDescription = "二维码预览",
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Spacer(modifier = Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ToolsActionChip(
                    icon = Icons.Outlined.Download,
                    label = "保存到相册",
                    tint = colors.accent,
                    onClick = { saveBitmapToGallery(context, qrBitmap) },
                )
                ToolsActionChip(
                    icon = Icons.Outlined.Share,
                    label = "分享图片",
                    onClick = { shareBitmap(context, qrBitmap) },
                )
            }
        } else {
            ToolsCard {
                Text(
                    "输入任意文本后自动生成白底高对比二维码。",
                    color = colors.textMuted,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
private fun QrScanPane(
    onSendToPc: (String) -> Unit,
    onOpenUrlOnPc: (String) -> Unit,
    onPairWithQr: suspend (ParsedQrPayload.Tools3000Pair) -> Result<PairedDeviceEntity>,
    onOpenJsonWith: (String) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val colors = ToolsTheme.colors
    var pairing by remember { mutableStateOf(false) }
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var scannedRaw by remember { mutableStateOf<String?>(null) }

    val permLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasCameraPermission = granted
    }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            scanBarcodeFromUri(context, uri) { result ->
                if (result != null) {
                    scannedRaw = result
                } else {
                    Toast.makeText(context, "未识别到二维码", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (scannedRaw == null) {
            if (hasCameraPermission) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(300.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .border(1.dp, colors.borderStrong, RoundedCornerShape(14.dp)),
                ) {
                    BarcodeCameraPreview(
                        onCodeDetected = { value ->
                            if (scannedRaw == null) {
                                scannedRaw = value
                            }
                        },
                    )
                }
            } else {
                ToolsCard {
                    Text("需要相机权限以进行实时扫码", color = colors.textPrimary, style = MaterialTheme.typography.titleMedium)
                    Spacer(modifier = Modifier.height(6.dp))
                    Text("你也可以直接从相册选择含二维码的图片进行识别。", color = colors.textMuted, style = MaterialTheme.typography.bodySmall)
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
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ToolsPill(
                label = "相册识别",
                icon = Icons.Outlined.Image,
                onClick = {
                    imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                },
            )
            if (scannedRaw != null) {
                ToolsPill(
                    label = "重新扫码",
                    selected = true,
                    onClick = { scannedRaw = null },
                )
            }
        }

        scannedRaw?.let { raw ->
            val parsed = remember(raw) { QrPayloadParser.parse(raw) }
            ToolsCard {
                when (parsed) {
                    is ParsedQrPayload.Tools3000Pair -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("Tools3000 电脑配对码", color = colors.textPrimary, style = MaterialTheme.typography.titleMedium)
                            CodeBadge("PAIR", color = colors.success)
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("设备名：${parsed.name}", color = colors.textPrimary, style = MaterialTheme.typography.bodyMedium)
                        Text("候选地址：${parsed.hosts.joinToString(", ")}", color = colors.textSecondary, style = MonospaceCodeStyle)
                        Text("端口：${parsed.port}", color = colors.textSecondary, style = MonospaceCodeStyle)
                        Spacer(modifier = Modifier.height(10.dp))
                        Button(
                            enabled = !pairing,
                            onClick = {
                                pairing = true
                                scope.launch {
                                    val res = onPairWithQr(parsed)
                                    pairing = false
                                    res.onSuccess { dev ->
                                        Toast.makeText(context, "配对成功：${dev.name}", Toast.LENGTH_SHORT).show()
                                    }.onFailure { err ->
                                        Toast.makeText(context, "配对失败：${err.message}", Toast.LENGTH_LONG).show()
                                    }
                                }
                            },
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = colors.accent),
                        ) {
                            Text(if (pairing) "正在配对..." else "立即配对电脑", color = colors.onAccent)
                        }
                    }
                    is ParsedQrPayload.Url -> {
                        CodeBadge("URL", color = colors.accent)
                        Spacer(modifier = Modifier.height(8.dp))
                        CodeSurface(parsed.raw)
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            ToolsActionChip(
                                icon = Icons.Outlined.OpenInBrowser,
                                label = "打开链接",
                                tint = colors.accent,
                                onClick = {
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(parsed.raw)))
                                    }
                                },
                            )
                            ToolsActionChip(
                                icon = Icons.Outlined.Computer,
                                label = "电脑打开",
                                tint = colors.accent,
                                onClick = { onOpenUrlOnPc(parsed.raw) },
                            )
                            ToolsActionChip(
                                icon = Icons.Outlined.ContentCopy,
                                label = "复制",
                                onClick = { AndroidClipboardHelper.copyText(context, parsed.raw) },
                            )
                            ToolsActionChip(
                                icon = Icons.AutoMirrored.Outlined.Send,
                                label = "发电脑",
                                onClick = { onSendToPc(parsed.raw) },
                            )
                        }
                    }
                    is ParsedQrPayload.Wifi -> {
                        CodeBadge("Wi-Fi", color = colors.success)
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("网络名称：${parsed.ssid}", color = colors.textPrimary, style = MaterialTheme.typography.bodyMedium)
                        Text("加密方式：${parsed.authType}", color = colors.textSecondary, style = MaterialTheme.typography.bodySmall)
                        if (parsed.password.isNotEmpty()) {
                            Spacer(modifier = Modifier.height(4.dp))
                            CodeSurface(parsed.password)
                            Spacer(modifier = Modifier.height(8.dp))
                            ToolsActionChip(
                                icon = Icons.Outlined.ContentCopy,
                                label = "复制密码",
                                tint = colors.accent,
                                onClick = { AndroidClipboardHelper.copyText(context, parsed.password) },
                            )
                        }
                    }
                    is ParsedQrPayload.PlainText -> {
                        CodeBadge("TEXT")
                        Spacer(modifier = Modifier.height(8.dp))
                        CodeSurface(parsed.raw)
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            ToolsActionChip(
                                icon = Icons.Outlined.ContentCopy,
                                label = "复制",
                                tint = colors.accent,
                                onClick = { AndroidClipboardHelper.copyText(context, parsed.raw) },
                            )
                            ToolsActionChip(
                                icon = Icons.AutoMirrored.Outlined.Send,
                                label = "发电脑",
                                onClick = { onSendToPc(parsed.raw) },
                            )
                            ToolsActionChip(
                                icon = Icons.Outlined.DataObject,
                                label = "送入 JSON",
                                onClick = { onOpenJsonWith(parsed.raw) },
                            )
                        }
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(24.dp))
    }
}

@OptIn(ExperimentalGetImage::class)
@Composable
private fun BarcodeCameraPreview(onCodeDetected: (String) -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scanner = remember { BarcodeScanning.getClient() }
    val executor = remember { Executors.newSingleThreadExecutor() }

    DisposableEffect(Unit) {
        onDispose {
            executor.shutdown()
            scanner.close()
        }
    }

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
                    val analysis = ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()
                        .also { ia ->
                            ia.setAnalyzer(executor) { proxy ->
                                val media = proxy.image
                                if (media == null) {
                                    proxy.close()
                                    return@setAnalyzer
                                }
                                val img = InputImage.fromMediaImage(media, proxy.imageInfo.rotationDegrees)
                                scanner.process(img)
                                    .addOnSuccessListener { barcodes ->
                                        val first = barcodes.firstOrNull { !it.rawValue.isNullOrBlank() }?.rawValue
                                        if (first != null) {
                                            onCodeDetected(first)
                                        }
                                    }
                                    .addOnCompleteListener { proxy.close() }
                            }
                        }
                    runCatching {
                        provider.unbindAll()
                        provider.bindToLifecycle(
                            lifecycleOwner,
                            CameraSelector.DEFAULT_BACK_CAMERA,
                            preview,
                            analysis,
                        )
                    }
                },
                ContextCompat.getMainExecutor(context),
            )
            previewView
        },
        modifier = Modifier.fillMaxSize(),
    )
}

private fun scanBarcodeFromUri(
    context: Context,
    uri: Uri,
    onResult: (String?) -> Unit,
) {
    val image = runCatching { InputImage.fromFilePath(context, uri) }.getOrNull() ?: run {
        onResult(null)
        return
    }
    val scanner = BarcodeScanning.getClient()
    scanner.process(image)
        .addOnSuccessListener { list ->
            onResult(list.firstOrNull { !it.rawValue.isNullOrBlank() }?.rawValue)
        }
        .addOnFailureListener { onResult(null) }
        .addOnCompleteListener { scanner.close() }
}

private fun generateQrBitmap(content: String, sizePx: Int): Bitmap? {
    return runCatching {
        val hints = mapOf(
            EncodeHintType.CHARACTER_SET to "UTF-8",
            EncodeHintType.MARGIN to 1,
        )
        val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
        val pixels = IntArray(sizePx * sizePx)
        for (y in 0 until sizePx) {
            val rowOffset = y * sizePx
            for (x in 0 until sizePx) {
                pixels[rowOffset + x] = if (matrix.get(x, y)) AndroidColor.BLACK else AndroidColor.WHITE
            }
        }
        Bitmap.createBitmap(pixels, sizePx, sizePx, Bitmap.Config.ARGB_8888)
    }.getOrNull()
}

private fun saveBitmapToGallery(context: Context, bitmap: Bitmap) {
    val fileName = "Tools3000_QR_${System.currentTimeMillis()}.png"
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Tools3000")
        }
    }
    val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
    if (uri == null) {
        Toast.makeText(context, "保存失败", Toast.LENGTH_SHORT).show()
        return
    }
    runCatching {
        context.contentResolver.openOutputStream(uri)?.use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        Toast.makeText(context, "已保存到相册/Tools3000", Toast.LENGTH_SHORT).show()
    }.onFailure {
        Toast.makeText(context, "保存失败：${it.message}", Toast.LENGTH_SHORT).show()
    }
}

private fun shareBitmap(context: Context, bitmap: Bitmap) {
    runCatching {
        val dir = File(context.cacheDir, "shared").apply { mkdirs() }
        val file = File(dir, "tools3000_qr.png")
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(intent, "分享二维码"))
    }.onFailure {
        Toast.makeText(context, "分享失败：${it.message}", Toast.LENGTH_SHORT).show()
    }
}
