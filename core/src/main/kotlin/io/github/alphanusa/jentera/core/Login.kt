package io.github.alphanusa.jentera.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import okio.ByteString.Companion.encodeUtf8
import java.net.URI
import java.net.URLDecoder
import java.security.SecureRandom
import java.util.Base64
import kotlin.time.Instant

/** Where the browser hands the user back to the app. Declared in AndroidManifest.xml too. */
const val CALLBACK = "jentera://auth"

@Serializable
data class AppToken(val token: String, @SerialName("expires_at") val expiresAt: Instant)

/**
 * A login in the user's browser. Only the app that knows [verifier] can turn the code that
 * comes back into a login (PKCE), because other apps can claim the same callback address.
 */
@Serializable
data class LoginAttempt(val state: String = random(), val verifier: String = random()) {
    fun url(api: Api, deviceName: String): String = api.request(
        "v1/auth/app/login",
        mapOf(
            "redirect_uri" to CALLBACK,
            "state" to state,
            "code_challenge" to verifier.encodeUtf8().sha256().base64Url().trimEnd('='),
            "name" to deviceName,
        ),
    ).url.toString()
}

suspend fun Api.finishLogin(attempt: LoginAttempt, code: String): AppToken =
    send("POST", "v1/auth/app/token", buildJsonObject {
        put("code", code)
        put("code_verifier", attempt.verifier)
    })

/** Carries out what the user verified in the browser, such as approving a sudo request. */
suspend fun Api.finishConfirmation(code: String) =
    send<Unit>("POST", "v1/auth/app/confirm", buildJsonObject { put("confirmation_code", code) })

/** The query of a callback address, or null when [address] is something else. */
fun parseCallback(address: String): Map<String, String>? {
    if (address != CALLBACK && !address.startsWith("$CALLBACK?")) return null
    val query = runCatching { URI(address).rawQuery }.getOrNull() ?: return emptyMap()
    return query.split('&').filter { '=' in it }.associate {
        val (name, value) = it.split('=', limit = 2)
        name to URLDecoder.decode(value, "UTF-8")
    }
}

val loginErrors = mapOf(
    "no_access" to "Akunmu belum diberi akses ke Jentera ini. Minta admin memberi role di Logto.",
    "login_expired" to "Waktu masuk habis. Coba lagi.",
    "login_cancelled" to "Masuk dibatalkan.",
    "provider_unavailable" to "Penyedia login tidak bisa dihubungi. Coba lagi sebentar lagi.",
)

val confirmationErrors = mapOf(
    "confirmation_cancelled" to "Verifikasi dibatalkan. Permintaannya masih menunggu.",
    "confirmation_expired" to "Waktu verifikasi habis. Coba lagi.",
    "confirmation_unsupported" to "Logto tidak mendukung verifikasi ulang ini. Cek versi dan pengaturan Logto.",
    "already_decided" to "Permintaan ini sudah dijawab lebih dulu.",
    "sudo_held" to "Izin sudo server ini sedang ditahan karena pemeriksaan keamanan file tidak lolos.",
    "forbidden" to "Akunmu tidak punya izin untuk tindakan ini.",
    "provider_unavailable" to "Penyedia login tidak bisa dihubungi. Coba lagi sebentar lagi.",
)

private fun random(): String {
    val bytes = ByteArray(32).also(SecureRandom()::nextBytes)
    return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
}
