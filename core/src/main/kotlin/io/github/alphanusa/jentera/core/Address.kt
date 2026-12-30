package io.github.alphanusa.jentera.core

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * Reads the address of a Jentera as a person types it. Null when it is not usable.
 * Without a scheme it is https.
 */
fun parseAddress(text: String): HttpUrl? {
    val typed = text.trim()
    val url = (if ("://" in typed) typed else "https://$typed").toHttpUrlOrNull() ?: return null
    if (url.username.isNotEmpty() || url.password.isNotEmpty()) return null
    // The web app and API live at the root, so a pasted page address still works.
    return HttpUrl.Builder().scheme(url.scheme).host(url.host).port(url.port).build()
}

/**
 * Whether a login may travel to [url]. Plain http is only for addresses that cannot be on the
 * public internet: anyone on the way could read the login, which can approve sudo.
 */
fun isSafeAddress(url: HttpUrl): Boolean = url.isHttps || isPrivateHost(url.host)

private fun isPrivateHost(host: String): Boolean {
    if (host == "localhost" || host.endsWith(".localhost") || host == "::1") return true
    val parts = host.split('.').map { it.toIntOrNull() ?: return false }
    if (parts.size != 4) return false
    val (a, b) = parts
    return a == 10 || a == 127 || (a == 172 && b in 16..31) || (a == 192 && b == 168) ||
        // Shared address space, used by Tailscale and other VPNs.
        (a == 100 && b in 64..127)
}
