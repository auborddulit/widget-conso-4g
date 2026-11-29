package fr.auborddulit.widgetconso

import java.net.HttpURLConnection
import java.net.URL

data class HttpResp(
    val code: Int,
    val body: String,
    val headers: Map<String, List<String>>,
    val location: String?,
) {
    fun header(name: String): List<String> =
        headers.entries.filter { it.key.equals(name, ignoreCase = true) }.flatMap { it.value }
}

object Http {
    const val UA =
        "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    fun get(url: String, headers: Map<String, String> = emptyMap(), follow: Boolean = true): HttpResp {
        val c = URL(url).openConnection() as HttpURLConnection
        c.instanceFollowRedirects = follow
        c.connectTimeout = 20_000
        c.readTimeout = 30_000
        c.setRequestProperty("User-Agent", UA)
        c.setRequestProperty("Accept", "application/json, text/plain, */*")
        c.setRequestProperty("Accept-Language", "fr-FR,fr;q=0.9")
        headers.forEach { (k, v) -> c.setRequestProperty(k, v) }
        try {
            val code = c.responseCode
            val stream = if (code >= 400) c.errorStream else c.inputStream
            val body = stream?.bufferedReader()?.use { it.readText() } ?: ""
            @Suppress("UNCHECKED_CAST")
            val hdrs = c.headerFields.filterKeys { it != null } as Map<String, List<String>>
            return HttpResp(code, body, hdrs, c.getHeaderField("Location"))
        } finally {
            c.disconnect()
        }
    }
}
