package org.depremrisk.app

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

private val Bg = Color(0xFF0B0F14)
private val Card = Color(0xFF151B23)
private val Line = Color(0xFF232C38)
private val Txt = Color(0xFFE8EDF3)
private val Dim = Color(0xFF8A97A8)
private val Red = Color(0xFFFF4D4F)
private val Amber = Color(0xFFFFB020)
private val Orange = Color(0xFFFF8A3D)
private val Yellow = Color(0xFFF5D547)
private val Green = Color(0xFF2FD07A)
private val Blue = Color(0xFF4C9AFF)

enum class Answer(val label: String) { YES("Evet"), NO("Hayır"), UNKNOWN("Bilmiyorum") }

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(SystemBarStyle.dark(android.graphics.Color.TRANSPARENT), SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(background = Bg, surface = Card, primary = Red)) {
                Surface(Modifier.fillMaxSize(), color = Bg) { App() }
            }
        }
    }
}

@Composable
fun App() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var photo by remember { mutableStateOf<Uri?>(null) }
    var bitmap by remember { mutableStateOf<ImageBitmap?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<Analysis?>(null) }
    var selected by remember { mutableStateOf<Finding?>(null) }
    val answers = remember { mutableStateMapOf<String, Answer>() }
    val reported = remember { mutableStateMapOf<String, Boolean>() }
    // Quick Tunnel adresi her yeniden başlatmada değişir; APK'yı yeniden derlemeden değiştirilebilsin.
    val prefs = remember { ctx.getSharedPreferences("settings", android.content.Context.MODE_PRIVATE) }
    var apiUrl by remember { mutableStateOf(prefs.getString("apiUrl", BuildConfig.API_URL)!!) }
    var serverUp by remember { mutableStateOf<Boolean?>(null) } // null: kontrol ediliyor
    remember { Auth.deviceToken = prefs.getString("deviceToken", null) }
    var job by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var analysisId by remember { mutableStateOf("") } // seçili bulgunun kaydı; canlı modda boş (kaydedilmez)

    /** Cihaz anahtarı yoksa kaydol. Başarısızsa paylaşılan anahtarla devam edilir (sunucu izin verdikçe). */
    fun ensureDevice() {
        runCatching { registerDevice(apiUrl) }.onSuccess {
            Auth.deviceToken = it; prefs.edit().putString("deviceToken", it).apply()
        }
    }
    val refreshMutex = remember { kotlinx.coroutines.sync.Mutex() }

    /** Gist'ten güncel adresi al (tünel yeniden başlamış olabilir), sonra sunucuyu yokla. */
    suspend fun refreshServer(): String = refreshMutex.withLock {
        withContext(Dispatchers.IO) {
            if (BuildConfig.DISCOVERY_URL.isNotEmpty()) discoverApiUrl(BuildConfig.DISCOVERY_URL)?.let { found ->
                if (found != apiUrl) { apiUrl = found; prefs.edit().putString("apiUrl", found).apply() }
            }
            serverUp = isServerUp(apiUrl)
            if (serverUp == true && Auth.deviceToken == null) ensureDevice()
        }
        apiUrl
    }
    LaunchedEffect(Unit) { refreshServer() }

    /** İstek ulaşamazsa adresi yenileyip bir kez daha dene. */
    suspend fun <T> withServer(block: (String) -> T): T = try {
        withContext(Dispatchers.IO) { block(apiUrl) }.also { serverUp = true }
    } catch (e: ApiException) {
        if (e.code == 401 && Auth.deviceToken != null) {
            // Anahtar iptal edilmiş ya da veriler silinmiş: yeni kayıt al, bir kez tekrar dene.
            Auth.deviceToken = null; prefs.edit().remove("deviceToken").apply()
            withContext(Dispatchers.IO) { ensureDevice(); block(apiUrl) }
        } else {
        if (!e.retryable) throw e
        val url = refreshServer()
        if (serverUp != true) throw e
        withContext(Dispatchers.IO) { block(url) }
        }
    }

    fun run(uri: Uri) {
        photo = uri; busy = true; error = null; result = null; answers.clear(); reported.clear()
        job?.cancel()
        job = scope.launch {
            try {
                val (bmp, bytes) = withContext(Dispatchers.IO) {
                    // ImageDecoder EXIF yönünü uygular; sunucu da aynı dönüşü yapar, koordinatlar eşleşir.
                    val src = ImageDecoder.createSource(ctx.contentResolver, uri)
                    val b = ImageDecoder.decodeBitmap(src) { d, info, _ ->
                        val k = maxOf(1, maxOf(info.size.width, info.size.height) / 2048)
                        d.setTargetSize(info.size.width / k, info.size.height / k)
                    }
                    b.asImageBitmap() to ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
                }
                bitmap = bmp
                result = withServer { url -> analyze(url, bytes) }
            } catch (e: ApiException) {
                error = e.message
            } catch (e: Exception) {
                error = "Fotoğraf okunamadı: ${e.message}"
            } finally {
                busy = false
            }
        }
    }

    val pickPhoto = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { it?.let(::run) }
    var cameraUri by remember { mutableStateOf<Uri?>(null) }
    val takePhoto = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok -> if (ok) cameraUri?.let(::run) }

    // CAMERA izni manifestte olduğu için sistem kamera uygulaması da izin verilmeden açılamaz.
    var afterPermission by remember { mutableStateOf<(() -> Unit)?>(null) }
    val askCamera = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) afterPermission?.invoke() else error = "Kamera izni gerekli."
        afterPermission = null
    }
    fun withCamera(action: () -> Unit) {
        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) action()
        else { afterPermission = action; askCamera.launch(Manifest.permission.CAMERA) }
    }
    var live by remember { mutableStateOf(false) }

    fun openCamera() {
        val f = File(ctx.cacheDir, "photos").apply { mkdirs() }.let { File(it, "room.jpg") }
        cameraUri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", f)
        takePhoto.launch(cameraUri!!)
    }

    // Geri/yeni analiz: süren isteği iptal et; geç gelen sonuç ekranı ezmesin.
    val reset = { job?.cancel(); photo = null; bitmap = null; result = null; error = null; busy = false }
    BackHandler(enabled = photo != null, onBack = reset)
    BackHandler(enabled = live) { live = false }
    val sheet: @Composable () -> Unit = {
        selected?.let { f ->
        DetailSheet(f, answers[f.findingId], reported[f.findingId] == true,
            onAnswer = { a ->
                answers[f.findingId] = a
                // Kayıt arka planda; başarısızsa ekrandaki cevap geçerli kalır.
                if (analysisId.isNotEmpty()) scope.launch(Dispatchers.IO) { runCatching { sendAnswer(apiUrl, analysisId, f.findingId, a.name.lowercase()) } }
            },
            onReport = {
                reported[f.findingId] = true
                if (analysisId.isNotEmpty()) scope.launch(Dispatchers.IO) { runCatching { sendReport(apiUrl, analysisId, f.findingId) } }
            },
            onClose = { selected = null })
    }
    }

    if (live) {
        LiveScreen(apiUrl, onServerError = { scope.launch { refreshServer() } }, paused = selected != null, answers, onSelect = { analysisId = ""; selected = it }, onClose = { live = false })
        sheet()
        return
    }

    if (photo == null) {
        Home(error, apiUrl, serverUp,
            onDeleteData = {
                scope.launch {
                    error = try {
                        withContext(Dispatchers.IO) { deleteMyData(apiUrl) }
                        Auth.deviceToken = null; prefs.edit().remove("deviceToken").apply()
                        "Verilerin silindi."
                    } catch (e: ApiException) { "Silinemedi: ${e.message}" }
                }
            }, onRefresh = { scope.launch { serverUp = null; refreshServer() } }, onApiUrl = { url ->
                apiUrl = url; prefs.edit().putString("apiUrl", url).apply()
                serverUp = null; scope.launch { serverUp = withContext(Dispatchers.IO) { isServerUp(url) } }
            }, onCamera = { withCamera(::openCamera) },
            onLive = { withCamera { error = null; live = true } },
            onGallery = { pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) })
        return
    }

    Column(Modifier.fillMaxSize().systemBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(16.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("‹ Yeni analiz", color = Blue, fontWeight = FontWeight.SemiBold, modifier = Modifier.clickable(onClick = reset))
            Text("Sonuç", color = Txt, fontWeight = FontWeight.Bold, fontSize = 17.sp,
                modifier = Modifier.weight(1f).wrapContentWidth(Alignment.CenterHorizontally))
            Spacer(Modifier.width(90.dp))
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 32.dp)) {
            item { PhotoWithBoxes(bitmap, result, answers, onSelect = { analysisId = result?.analysisId.orEmpty(); selected = it }) }
            if (busy) item {
                Column(Modifier.fillMaxWidth().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(color = Blue)
                    Spacer(Modifier.height(12.dp))
                    Text("Eşyalar taranıyor…", color = Dim)
                }
            }
            error?.let { msg ->
                item {
                    Banner(Red) {
                        Text(msg, color = Txt)
                        Button(onClick = { run(photo!!) }, colors = ButtonDefaults.buttonColors(Blue),
                            modifier = Modifier.padding(top = 10.dp)) { Text("Tekrar dene", fontWeight = FontWeight.Bold) }
                    }
                }
            }
            result?.let { r -> findingsSection(r, answers, reported, onSelect = { analysisId = r.analysisId; selected = it }) }
        }
    }

    sheet()
}

@Composable
fun Home(error: String?, apiUrl: String, serverUp: Boolean?, onDeleteData: () -> Unit, onRefresh: () -> Unit, onApiUrl: (String) -> Unit, onCamera: () -> Unit, onLive: () -> Unit, onGallery: () -> Unit) {
    var editing by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    if (confirmDelete) AlertDialog(
        onDismissRequest = { confirmDelete = false }, containerColor = Card,
        title = { Text("Verilerimi sil", color = Txt) },
        text = { Text("Bu cihazdan yapılan analiz kayıtları, cevaplar ve bildirimler sunucudan kalıcı olarak silinir. Fotoğraflar zaten saklanmıyor.", color = Txt) },
        confirmButton = { TextButton(onClick = { confirmDelete = false; onDeleteData() }) { Text("Sil", color = Red) } },
        dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Vazgeç") } },
    )
    if (editing) ServerDialog(apiUrl, onSave = { onApiUrl(it); editing = false }, onDismiss = { editing = false })
    Column(Modifier.fillMaxSize().systemBarsPadding().padding(24.dp), verticalArrangement = Arrangement.Center) {
        Text("DEPREM HAZIRLIĞI", color = Red, fontWeight = FontWeight.ExtraBold, fontSize = 12.sp, letterSpacing = 2.sp)
        Text("Odandaki riskli eşyaları bul", color = Txt, fontSize = 34.sp, fontWeight = FontWeight.ExtraBold,
            lineHeight = 40.sp, modifier = Modifier.padding(top = 8.dp))
        Text("Bir oda fotoğrafı yükle. Düşebilecek veya devrilebilecek eşyaları işaretleyip ne yapman gerektiğini söyleyelim.",
            color = Dim, fontSize = 15.sp, lineHeight = 22.sp, modifier = Modifier.padding(top = 10.dp))
        Column(Modifier.padding(top = 28.dp).fillMaxWidth().background(Card, RoundedCornerShape(16.dp))
            .border(1.dp, Line, RoundedCornerShape(16.dp)).padding(16.dp)) {
            Text("İyi bir çekim için", color = Txt, fontWeight = FontWeight.Bold)
            listOf("Işıkları aç, net çek", "Eşyaların tamamı kadrajda olsun", "Odanın köşesinden geniş açıyla çek")
                .forEach { Text("•  $it", color = Txt, fontSize = 14.sp, lineHeight = 22.sp) }
        }
        Button(onClick = onCamera, shape = RoundedCornerShape(14.dp), colors = ButtonDefaults.buttonColors(Red),
            modifier = Modifier.fillMaxWidth().padding(top = 14.dp).height(54.dp)) {
            Text("📷  Fotoğraf çek", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color.White)
        }
        OutlinedButton(onClick = onGallery, shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, Line),
            modifier = Modifier.fillMaxWidth().padding(top = 14.dp).height(54.dp)) {
            Text("🖼  Galeriden seç", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Txt)
        }
        OutlinedButton(onClick = onLive, shape = RoundedCornerShape(14.dp), border = BorderStroke(1.dp, Line),
            modifier = Modifier.fillMaxWidth().padding(top = 14.dp).height(54.dp)) {
            Text("🎥  Canlı tara", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Txt)
        }
        error?.let { Text(it, color = Red, modifier = Modifier.padding(top = 12.dp)) }
        Row(Modifier.padding(top = 20.dp).clickable(onClick = onRefresh), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(8.dp).background(when (serverUp) { true -> Green; false -> Red; null -> Dim }, CircleShape))
            Text(when (serverUp) {
                true -> "  Hizmet açık"
                false -> "  Hizmet şu an kapalı · yenile"
                null -> "  Hizmet kontrol ediliyor…"
            }, color = if (serverUp == false) Red else Dim, fontSize = 13.sp)
        }
        Text("Fotoğrafın saklanmaz; yalnız sonuç özeti 30 gün tutulur. Uzman değerlendirmesinin yerini tutmaz.",
            color = Dim, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 24.dp))
        Row(Modifier.padding(top = 12.dp)) {
            // Sunucu adresi yalnız geliştirme sürümünde; yayında adres gist'ten otomatik gelir.
            if (BuildConfig.DEBUG) Text("Sunucu: ${apiUrl.removePrefix("https://").removePrefix("http://")}", color = Blue, fontSize = 12.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f).clickable { editing = true })
            else Spacer(Modifier.weight(1f))
            Text("  Verilerimi sil", color = Red, fontSize = 12.sp, modifier = Modifier.clickable { confirmDelete = true })
        }
    }
}

@Composable
fun ServerDialog(current: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(current) }
    val valid = text.trim().let { (it.startsWith("https://") || it.startsWith("http://")) && it.length > 10 }
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = Card,
        title = { Text("Sunucu adresi", color = Txt) },
        text = {
            OutlinedTextField(text, { text = it }, singleLine = true, isError = !valid,
                supportingText = { Text("Örnek: https://….trycloudflare.com") })
        },
        confirmButton = { TextButton(onClick = { onSave(text.trim().trimEnd('/')) }, enabled = valid) { Text("Kaydet") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Vazgeç") } },
    )
}

fun boxColor(f: Finding, a: Answer?) = when {
    a == Answer.YES -> Green
    f.priority == "high" -> Red
    f.priority == "medium" -> Orange
    else -> Yellow
}

fun statusLabel(f: Finding, a: Answer?) = when {
    a == Answer.YES -> "Sabit (beyan)"
    f.notAssessable -> "Belirsiz"
    f.priority == "high" -> "Yüksek"
    f.priority == "medium" -> "Orta"
    else -> "Düşük"
}

@Composable
fun PhotoWithBoxes(bitmap: ImageBitmap?, result: Analysis?, answers: Map<String, Answer>, onSelect: (Finding) -> Unit) {
    val ratio = result?.let { it.width.toFloat() / it.height } ?: bitmap?.let { it.width.toFloat() / it.height } ?: (4f / 3f)
    Box(Modifier.fillMaxWidth().aspectRatio(ratio).background(Color.Black)) {
        bitmap?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
        FindingBoxes(result, answers, onSelect)
    }
}

/** Bulgu kutularını üst üste çizer; ebeveyn, analiz edilen görüntüyle aynı en-boy oranında olmalı. */
@Composable
fun FindingBoxes(result: Analysis?, answers: Map<String, Answer>, onSelect: (Finding) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val byId = result?.detections?.associateBy { it.objectId } ?: emptyMap()
        result?.findings?.forEachIndexed { i, f ->
            val d = byId[f.objectIds.first()] ?: return@forEachIndexed
            val col = boxColor(f, answers[f.findingId])
            Box(Modifier.offset(maxWidth * d.x, maxHeight * d.y).size(maxWidth * d.w, maxHeight * d.h)
                .border(2.dp, col, RoundedCornerShape(4.dp)).clickable { onSelect(f) }) {
                Text("${i + 1} ⚠", color = if (col == Yellow) Color.Black else Color.White, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1,
                    modifier = Modifier.wrapContentSize(Alignment.TopStart, unbounded = true) // küçük kutuda kırpılmasın
                        .background(col, RoundedCornerShape(bottomEnd = 6.dp)).padding(horizontal = 5.dp))
            }
        }
    }
}

@Composable
fun Banner(color: Color, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.padding(16.dp).fillMaxWidth().background(Card, RoundedCornerShape(14.dp))
        .border(1.dp, color, RoundedCornerShape(14.dp)).padding(16.dp), content = content)
}

fun androidx.compose.foundation.lazy.LazyListScope.findingsSection(
    r: Analysis, answers: Map<String, Answer>, reported: Map<String, Boolean>, onSelect: (Finding) -> Unit,
) {
    if (!r.assessable) {
        item { Banner(Amber) { Text("Değerlendirilemedi", color = Txt, fontWeight = FontWeight.Bold); Text(r.message.orEmpty(), color = Txt) } }
        return
    }
    if (r.findings.isEmpty()) {
        item { Banner(Line) { Text("Bulgu yok", color = Txt, fontWeight = FontWeight.Bold); Text(r.message.orEmpty(), color = Txt) } }
        return
    }
    item {
        val open = r.findings.count { answers[it.findingId] != Answer.YES }
        Row(Modifier.padding(16.dp).fillMaxWidth().background(Card, RoundedCornerShape(16.dp))
            .border(1.dp, Line, RoundedCornerShape(16.dp)).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("$open", color = Red, fontSize = 40.sp, fontWeight = FontWeight.ExtraBold)
            Spacer(Modifier.width(14.dp))
            Text("eşya kontrol gerektiriyor. Kutulara veya listeye dokunarak ayrıntıları gör.", color = Txt, fontSize = 15.sp)
        }
    }
    itemsIndexed(r.findings, key = { _, f -> f.findingId }) { i, f ->
        val a = answers[f.findingId]
        val col = boxColor(f, a)
        Row(Modifier.fillMaxWidth().clickable { onSelect(f) }.padding(16.dp, 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(28.dp).background(col, CircleShape), contentAlignment = Alignment.Center) {
                Text("${i + 1}", color = if (col == Yellow) Color.Black else Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 12.sp)
            }
            Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                Text(f.title + if (reported[f.findingId] == true) "  · bildirildi" else "", color = Txt, fontWeight = FontWeight.SemiBold)
                Text(f.reasons.last(), color = Dim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(statusLabel(f, a),
                color = col, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.border(1.dp, col, RoundedCornerShape(50)).padding(10.dp, 3.dp))
        }
        HorizontalDivider(color = Line, modifier = Modifier.padding(horizontal = 16.dp))
    }
    item {
        Text("İşaretlenmeyen eşyalar güvenli kabul edilmemelidir. Model: ${r.modelVersion}" +
                (r.verifier?.let { " + $it doğrulaması" } ?: ""),
            color = Dim, fontSize = 12.sp, modifier = Modifier.padding(16.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailSheet(f: Finding, answer: Answer?, reported: Boolean, onAnswer: (Answer) -> Unit, onReport: () -> Unit, onClose: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onClose, containerColor = Card,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.navigationBarsPadding().padding(20.dp, 0.dp, 20.dp, 24.dp)) {
            Text(f.title, color = Txt, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
            Section("Neden işaretlendi") { f.reasons.forEach { Text("•  $it", color = Txt, fontSize = 14.sp, lineHeight = 22.sp) } }
            Section("Önerilen kontrol") { Text(f.recommendation, color = Txt) }
            Section("Görüntüden bilinemeyenler") { Text(f.unknowns.joinToString(" · "), color = Dim, fontSize = 13.sp) }
            Section(f.question) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Answer.entries.forEach { a ->
                        val on = answer == a
                        OutlinedButton(onClick = { onAnswer(a) }, modifier = Modifier.weight(1f), shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, if (on) Blue else Line),
                            contentPadding = PaddingValues(4.dp, 10.dp),
                            colors = ButtonDefaults.outlinedButtonColors(containerColor = if (on) Color(0xFF1B2A40) else Color.Transparent)) {
                            Text(a.label, color = Txt, maxLines = 1, fontSize = 14.sp)
                        }
                    }
                }
                when (answer) {
                    Answer.YES -> Text("Beyanın kaydedildi. Bağlantının yeterliliği doğrulanmadı; düzenli kontrol et.",
                        color = Dim, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
                    Answer.NO -> Text("Öncelikli: ${f.recommendation}", color = Red, modifier = Modifier.padding(top = 8.dp))
                    else -> {}
                }
            }
            Text(if (reported) "Teşekkürler, bildirildi" else "Yanlış tespit mi? Bildir",
                color = if (reported) Dim else Blue, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 16.dp).clickable(enabled = !reported, onClick = onReport))
        }
    }
}

@Composable
fun Section(label: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.padding(top = 16.dp)) {
        Text(label.uppercase(), color = Dim, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp,
            modifier = Modifier.padding(bottom = 6.dp))
        content()
    }
}
