package org.depremrisk.app

import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.util.UUID

data class Detection(val objectId: String, val className: String, val confidence: Double,
                     val x: Float, val y: Float, val w: Float, val h: Float)

data class Finding(val findingId: String, val objectIds: List<String>, val title: String,
                   val notAssessable: Boolean, val reasons: List<String>, val unknowns: List<String>,
                   val recommendation: String, val question: String, val priority: String = "medium")

data class Analysis(val assessable: Boolean, val message: String?, val width: Int, val height: Int,
                    val detections: List<Detection>, val findings: List<Finding>,
                    val modelVersion: String, val verifier: String?, val analysisId: String = "")

/** retryable: sunucuya ulaşılamadı veya tünel kapalı; adres yenilenip tekrar denenebilir. */
class ApiException(message: String, val retryable: Boolean = false, val code: Int = 0) : Exception(message)

/** Cihaza özgü anahtar (ilk açılışta /devices ile alınır). Yoksa paylaşılan kayıt anahtarıyla gidilir. */
object Auth {
    @Volatile var deviceToken: String? = null
    fun apply(c: HttpURLConnection) {
        deviceToken?.let { c.setRequestProperty("X-Device-Token", it) } ?: c.setRequestProperty("X-App-Token", BuildConfig.APP_TOKEN)
    }
}

const val SERVICE_DOWN = "Hizmet şu an kapalı. Sunucu bilgisayarı kapalı olabilir; biraz sonra tekrar deneyin."

private fun JSONArray.strings() = List(length()) { getString(it) }
private fun JSONArray.objects() = List(length()) { getJSONObject(it) }
private fun JSONObject.str(key: String) = if (isNull(key)) null else getString(key)

fun parseAnalysis(o: JSONObject): Analysis {
    val img = o.getJSONObject("image")
    return Analysis(
        analysisId = o.optString("analysisId"),
        assessable = o.getString("status") == "completed",
        message = o.str("message"),
        width = img.getInt("width"), height = img.getInt("height"),
        detections = o.getJSONArray("detections").objects().map {
            Detection(it.getString("objectId"), it.getString("className"), it.getDouble("detectionConfidence"),
                it.getDouble("x").toFloat(), it.getDouble("y").toFloat(), it.getDouble("w").toFloat(), it.getDouble("h").toFloat())
        },
        findings = o.getJSONArray("findings").objects().map {
            Finding(it.getString("findingId"), it.getJSONArray("objectIds").strings(), it.getString("title"),
                it.getString("assessmentStatus") == "not_assessable", it.getJSONArray("reasons").strings(),
                it.getJSONArray("unknowns").strings(), it.getString("recommendation"), it.getString("question"),
                it.optString("priority", "medium"))
        },
        modelVersion = o.getString("modelVersion"),
        verifier = o.str("verifier"),
    )
}

/** Fotoğrafı multipart olarak gönderir. Ana iş parçacığında çağırma. */
fun analyze(baseUrl: String, bytes: ByteArray, verifyVlm: Boolean = true, save: Boolean = true): Analysis {
    val boundary = UUID.randomUUID().toString()
    val conn = URL("${baseUrl.trimEnd('/')}/analyses?verify_vlm=$verifyVlm&save=$save").openConnection() as HttpURLConnection
    try {
        conn.connectTimeout = 10_000
        conn.readTimeout = 60_000
        conn.doOutput = true
        conn.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
        Auth.apply(conn)
        conn.outputStream.use {
            it.write("--$boundary\r\nContent-Disposition: form-data; name=\"file\"; filename=\"room.jpg\"\r\nContent-Type: image/jpeg\r\n\r\n".toByteArray())
            it.write(bytes)
            it.write("\r\n--$boundary--\r\n".toByteArray())
        }
        val ok = conn.responseCode in 200..299
        val body = (if (ok) conn.inputStream else conn.errorStream)?.bufferedReader()?.readText().orEmpty()
        // 502/503/530: Cloudflare sunucuya ya da tünele ulaşamadı.
        if (conn.responseCode in setOf(502, 503, 504, 530)) throw ApiException(SERVICE_DOWN, retryable = true)
        if (!ok) throw ApiException(runCatching { JSONObject(body).getString("detail") }.getOrElse { "Sunucu hatası (${conn.responseCode})" },
            code = conn.responseCode)
        return parseAnalysis(JSONObject(body))
    } catch (e: SocketTimeoutException) {
        throw ApiException("Analiz zaman aşımına uğradı.", retryable = true)
    } catch (e: IOException) {
        throw ApiException(SERVICE_DOWN, retryable = true)
    } finally {
        conn.disconnect()
    }
}

private fun getText(url: String, timeoutMs: Int): String? = runCatching {
    val c = URL(url).openConnection() as HttpURLConnection
    try {
        c.connectTimeout = timeoutMs; c.readTimeout = timeoutMs; c.useCaches = false
        if (c.responseCode == 200) c.inputStream.bufferedReader().readText() else null
    } finally { c.disconnect() }
}.getOrNull()

/** Gist'ten güncel sunucu adresini okur. Önbelleği atlamak için zaman damgası eklenir. */
fun discoverApiUrl(discoveryUrl: String): String? {
    val body = getText("$discoveryUrl?t=${System.currentTimeMillis()}", 8_000) ?: return null
    val url = runCatching { JSONObject(body).getString("apiUrl").trim().trimEnd('/') }.getOrNull() ?: return null
    return url.takeIf { it.startsWith("https://") }
}

fun isServerUp(baseUrl: String): Boolean =
    getText("${baseUrl.trimEnd('/')}/health", 5_000)?.let { runCatching { JSONObject(it).getBoolean("ok") }.getOrNull() } == true

/** Küçük JSON istekleri; hata durumunda ApiException. */
private fun call(method: String, url: String, json: String? = null, register: Boolean = false): String {
    val c = URL(url).openConnection() as HttpURLConnection
    try {
        c.requestMethod = method; c.connectTimeout = 10_000; c.readTimeout = 15_000
        if (register) c.setRequestProperty("X-App-Token", BuildConfig.APP_TOKEN) else Auth.apply(c)
        if (json != null) {
            c.doOutput = true; c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(json.toByteArray()) }
        }
        val code = c.responseCode
        if (code in setOf(502, 503, 504, 530)) throw ApiException(SERVICE_DOWN, retryable = true, code = code)
        if (code !in 200..299) throw ApiException("İstek başarısız ($code)", code = code)
        return c.inputStream.bufferedReader().readText()
    } catch (e: IOException) {
        throw ApiException(SERVICE_DOWN, retryable = true)
    } finally { c.disconnect() }
}

/** Yeni cihaz kaydı; dönen anahtar yalnız bu cihaza ait ve sunucudan iptal edilebilir. */
fun registerDevice(baseUrl: String): String =
    JSONObject(call("POST", "${baseUrl.trimEnd('/')}/devices", register = true)).getString("token")

fun sendAnswer(baseUrl: String, analysisId: String, findingId: String, answer: String) {
    call("PUT", "${baseUrl.trimEnd('/')}/analyses/$analysisId/findings/$findingId/answer", JSONObject().put("answer", answer).toString())
}

fun sendReport(baseUrl: String, analysisId: String, findingId: String) {
    call("POST", "${baseUrl.trimEnd('/')}/analyses/$analysisId/findings/$findingId/report")
}

fun deleteMyData(baseUrl: String) {
    call("DELETE", "${baseUrl.trimEnd('/')}/devices/me")
}
