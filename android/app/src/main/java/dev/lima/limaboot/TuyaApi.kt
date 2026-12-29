package dev.lima.limaboot

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

// Tuya Device Sharing wire format. The public client registration is the
// Home Assistant integration shown to the user on the authorization screen.
private const val CLIENT = "HA_3y9q4ak7g4ephrvke"
private const val LOGIN = "https://apigw.iotbing.com/v1.0/m/life/home-assistant/qrcode/tokens"

internal fun validEndpoint(url: String) = url.matches(
    Regex("https://apigw[0-9]*[.](tuyaus|tuyaeu|tuyain|tuyacn|tuya|iotbing)[.]com")
)

private fun ByteArray.hex() = joinToString("") { (it.toInt() and 255).toString(16).padStart(2, '0') }
private fun sign(key: String, text: String) = Mac.getInstance("HmacSHA256").run {
    init(SecretKeySpec(key.toByteArray(), "HmacSHA256"))
    doFinal(text.toByteArray()).hex()
}

internal class SharingEnvelope(private val requestId: String, refresh: String) {
    private val hash = MessageDigest.getInstance("MD5").digest((requestId + refresh).toByteArray()).hex()
    private val key = SecretKeySpec(sign(requestId, hash).take(16).toByteArray(), "AES")

    fun seal(data: String, nonce: ByteArray = ByteArray(12).also { SecureRandom().nextBytes(it) }): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, nonce))
        return Base64.getEncoder().encodeToString(nonce + cipher.doFinal(data.toByteArray()))
    }

    fun open(encoded: String): String {
        val bytes = Base64.getDecoder().decode(encoded)
        require(bytes.size >= 28)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, bytes, 0, 12))
        return String(cipher.doFinal(bytes, 12, bytes.size - 12), Charsets.UTF_8)
    }

    fun headers(access: String, time: Long, payload: String): Map<String, String> {
        val values = linkedMapOf("X-appKey" to CLIENT, "X-requestId" to requestId,
            "X-time" to time.toString(), "X-token" to access)
        val message = values.entries.joinToString("||") { it.key + "=" + it.value }
        values["X-sid"] = ""
        values["X-sign"] = sign(hash, message + payload)
        return values
    }
}

internal class TuyaApi(private val vault: Vault) {
    private val http = OkHttpClient.Builder().followRedirects(false).retryOnConnectionFailure(false)
        .connectTimeout(3, TimeUnit.SECONDS).callTimeout(6, TimeUnit.SECONDS).build()
    // Only status reads may recover from a stale pooled connection or try another route.
    private val reads = http.newBuilder().retryOnConnectionFailure(true).build()

    private fun execute(request: Request, client: OkHttpClient = http): JSONObject = client.newCall(request).execute().use {
        check(it.isSuccessful)
        val result = JSONObject(requireNotNull(it.body).string())
        check(result.optBoolean("success"))
        result
    }

    fun begin(code: String): String {
        val url = LOGIN.toHttpUrl().newBuilder().addQueryParameter("clientid", CLIENT)
            .addQueryParameter("usercode", code).addQueryParameter("schema", "haauthorize").build()
        return execute(Request.Builder().url(url).post("".toRequestBody(null)).build())
            .getJSONObject("result").getString("qrcode")
    }

    @Synchronized fun finish(code: String, ticket: String) {
        val url = LOGIN.toHttpUrl().newBuilder().addPathSegment(ticket)
            .addQueryParameter("clientid", CLIENT).addQueryParameter("usercode", code).build()
        val response = execute(Request.Builder().url(url).build())
        val data = response.getJSONObject("result")
        val endpoint = data.getString("endpoint").trimEnd('/')
        require(validEndpoint(endpoint))
        val session = JSONObject().put("endpoint", endpoint).put("terminal", data.getString("terminal_id"))
            .put("access", data.getString("access_token")).put("refresh", data.getString("refresh_token"))
            .put("expires", response.getLong("t") + 1000L * data.getLong("expire_time"))
        vault.write("tuya", session)
    }

    private fun exchange(session: JSONObject, path: String, query: JSONObject? = null,
                         body: JSONObject? = null): JSONObject {
        val endpoint = session.getString("endpoint")
        require(validEndpoint(endpoint))
        val url = endpoint.toHttpUrl().newBuilder().encodedPath(path)
        val envelope = SharingEnvelope(UUID.randomUUID().toString(), session.getString("refresh"))
        val payload = (query ?: body)?.let { envelope.seal(it.toString()) }.orEmpty()
        if (query != null) url.addQueryParameter("encdata", payload)
        val request = Request.Builder().url(url.build())
        envelope.headers(session.getString("access"), System.currentTimeMillis(), payload)
            .forEach { (k, v) -> request.header(k, v) }
        if (body != null) {
            request.post(relayBody(payload))
        }
        val readOnly = body == null && path == "/v1.0/m/life/ha/devices/detail"
        val response = execute(request.build(), if (readOnly) reads else http)
        val encrypted = response.optString("result")
        if (encrypted.isNotEmpty() && !response.isNull("result")) {
            val raw = envelope.open(encrypted)
            response.put("result", org.json.JSONTokener(raw).nextValue())
        }
        return response
    }

    @Synchronized fun call(path: String, query: JSONObject? = null, body: JSONObject? = null): JSONObject {
        val session = requireNotNull(vault.read("tuya"))
        if (session.getLong("expires") <= System.currentTimeMillis() + 90_000) {
            val token = session.getString("refresh")
            require(token.matches(Regex("[a-zA-Z0-9._~-]+")))
            val response = exchange(session, "/v1.0/m/token/$token")
            val data = response.getJSONObject("result")
            session.put("access", data.getString("accessToken")).put("refresh", data.getString("refreshToken"))
                .put("expires", response.getLong("t") + data.getLong("expireTime") * 1000L)
            vault.write("tuya", session)
        }
        return exchange(session, path, query, body)
    }

    @Synchronized fun unlink() {
        vault.forget("rooms")
        vault.forget("tuya")
    }
}

internal fun relayBody(payload: String): okhttp3.RequestBody {
    // A 503 with Retry-After: 0 can otherwise replay a command even on a no-retry client.
    val command = JSONObject().put("encdata", payload).toString().toRequestBody("application/json".toMediaType())
    return object : okhttp3.RequestBody() {
        override fun contentType() = command.contentType()
        override fun contentLength() = command.contentLength()
        override fun writeTo(sink: okio.BufferedSink) = command.writeTo(sink)
        override fun isOneShot() = true
    }
}
