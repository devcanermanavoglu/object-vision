package org.depremrisk.app

import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.SystemClock
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

private const val FRAME_MAX_PX = 640
private const val BOX_ANIM_MS = 220 // yaklaşık kare aralığı; kutu bir sonraki sonuca kadar kayar

/** Kareyi dik çevir ve küçült. Kutular bu dik görüntüye göre normalize gelir. */
fun uprightFrame(src: Bitmap, rotationDegrees: Int): Bitmap {
    val k = FRAME_MAX_PX.toFloat() / maxOf(src.width, src.height)
    val m = Matrix().apply { postScale(k, k); postRotate(rotationDegrees.toFloat()) }
    return Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
}

fun Bitmap.toJpeg(): ByteArray = ByteArrayOutputStream().also { compress(Bitmap.CompressFormat.JPEG, 80, it) }.toByteArray()

@Composable
fun LiveScreen(apiUrl: String, onServerError: () -> Unit, paused: Boolean, answers: Map<String, Answer>, onSelect: (Finding) -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val owner = LocalLifecycleOwner.current
    var result by remember { mutableStateOf<Analysis?>(null) }
    val tracker = remember { Tracker() }
    var tracks by remember { mutableStateOf<List<Track>>(emptyList()) }
    var latency by remember { mutableLongStateOf(0L) }
    var error by remember { mutableStateOf<String?>(null) }
    val pausedFlag = remember { AtomicBoolean(false) }
    // Analiz iş parçacığı kamera bağlanırken kurulur; adres sonradan yenilenirse güncelini kullansın.
    val currentUrl by rememberUpdatedState(apiUrl)
    val currentOnServerError by rememberUpdatedState(onServerError)
    SideEffect { pausedFlag.set(paused) }

    // Eski sonucu temizle (detay paneli açıkken kutular sabit kalır).
    LaunchedEffect(Unit) {
        while (true) {
            delay(150)
            if (!pausedFlag.get()) tracks = tracker.prune(SystemClock.elapsedRealtime())
        }
    }

    val previewView = remember { PreviewView(ctx).apply { scaleType = PreviewView.ScaleType.FILL_CENTER } }
    DisposableEffect(owner) {
        val executor = Executors.newSingleThreadExecutor()
        val main = ContextCompat.getMainExecutor(ctx)
        val providerFuture = ProcessCameraProvider.getInstance(ctx)
        val selector = ResolutionSelector.Builder().setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY).build()
        providerFuture.addListener({
            val provider = providerFuture.get()
            val preview = Preview.Builder().setResolutionSelector(selector).build().also { it.surfaceProvider = previewView.surfaceProvider }
            val analysis = ImageAnalysis.Builder()
                .setResolutionSelector(selector)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST) // kuyruk birikmesin
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                .build()
            // Tek iş parçacığı + engelleyen çağrı: bir istek bitmeden yeni kare işlenmez, aradaki kareler atılır.
            analysis.setAnalyzer(executor) { proxy ->
                if (pausedFlag.get()) { proxy.close(); return@setAnalyzer }
                val frame = proxy.use { uprightFrame(it.toBitmap(), it.imageInfo.rotationDegrees) }
                val t0 = SystemClock.elapsedRealtime()
                try {
                    val r = analyze(currentUrl, frame.toJpeg(), verifyVlm = false, save = false)
                    val t1 = SystemClock.elapsedRealtime()
                    main.execute { if (!pausedFlag.get()) { result = r; tracks = tracker.update(r, t1); latency = t1 - t0; error = null } }
                } catch (e: ApiException) {
                    main.execute { error = e.message; if (e.retryable) currentOnServerError() }
                    Thread.sleep(if (e.retryable) 3000 else 1000) // sunucu yoksa sürekli denemesin; adres yenilensin
                }
            }
            provider.unbindAll()
            provider.bindToLifecycle(owner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analysis)
        }, main)
        onDispose {
            runCatching { providerFuture.get().unbindAll() }
            executor.shutdown()
        }
    }

    Column(Modifier.fillMaxSize().background(Color.Black).systemBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(16.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("‹ Geri", color = Color(0xFF4C9AFF), fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable(onClick = onClose))
            Spacer(Modifier.weight(1f))
            Box(Modifier.size(8.dp).background(Color(0xFFFF4D4F), CircleShape))
            Text("  CANLI", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 13.sp, letterSpacing = 1.sp)
            Spacer(Modifier.weight(1f))
            Text(if (BuildConfig.DEBUG && latency > 0) "$latency ms" else "", color = Color(0xFF8A97A8), fontSize = 12.sp, modifier = Modifier.width(60.dp))
        }
        Box(Modifier.fillMaxWidth().aspectRatio(3f / 4f)) {
            AndroidView({ previewView }, Modifier.fillMaxSize())
            LiveBoxes(tracks, answers, onSelect)
        }
        val r = result
        val msg = when {
            error != null -> error!!
            r == null -> "Eşyalar aranıyor… Kamerayı yavaşça gezdir."
            !r.assessable -> r.message.orEmpty()
            r.findings.isEmpty() -> "Hedef eşya görünmüyor. Bu, alanın güvenli olduğu anlamına gelmez."
            else -> "${r.findings.size} eşya kontrol gerektiriyor. Ayrıntı için kutuya dokun."
        }
        Text(msg, color = if (error != null) Color(0xFFFF4D4F) else Color.White, fontSize = 15.sp,
            modifier = Modifier.padding(16.dp).fillMaxWidth().background(Color(0xFF151B23), RoundedCornerShape(14.dp)).padding(16.dp))
        Text("Daha ayrıntılı sonuç için fotoğraf çek.",
            color = Color(0xFF8A97A8), fontSize = 12.sp, modifier = Modifier.padding(horizontal = 16.dp))
    }
}

/** Canlı kutular: kareler arası aynı nesne aynı anahtarla eşlenir, konum ve boyut yumuşak geçer. */
@Composable
fun LiveBoxes(tracks: List<Track>, answers: Map<String, Answer>, onSelect: (Finding) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        tracks.forEachIndexed { i, t ->
            key(t.key) {
                val spec = tween<Float>(BOX_ANIM_MS, easing = LinearEasing)
                val x by animateFloatAsState(t.det.x, spec); val y by animateFloatAsState(t.det.y, spec)
                val w by animateFloatAsState(t.det.w, spec); val h by animateFloatAsState(t.det.h, spec)
                val col = boxColor(t.finding, answers[t.finding.findingId])
                Box(Modifier.offset(maxWidth * x, maxHeight * y).size(maxWidth * w, maxHeight * h)
                    .border(2.dp, col, RoundedCornerShape(4.dp)).clickable { onSelect(t.finding) }) {
                    Text("${i + 1} ${t.finding.title}", color = if (col == Color(0xFFF5D547)) Color.Black else Color.White, fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold, maxLines = 1,
                        modifier = Modifier.wrapContentSize(Alignment.TopStart, unbounded = true)
                            .background(col, RoundedCornerShape(bottomEnd = 6.dp)).padding(horizontal = 5.dp))
                }
            }
        }
    }
}
