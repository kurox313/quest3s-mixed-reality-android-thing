// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.kurox313.roomtop.pluginhost

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/** Downloads with a size cap. An interface so tests can serve fake packages. */
fun interface HttpFetcher {
    @Throws(IOException::class)
    fun get(url: String, maxBytes: Long): ByteArray
}

class UrlConnectionFetcher(private val userAgent: String) : HttpFetcher {
    override fun get(url: String, maxBytes: Long): ByteArray {
        var current = URL(url)
        repeat(5) {
            val c = current.openConnection() as HttpURLConnection
            try {
                c.instanceFollowRedirects = false
                c.connectTimeout = 15_000
                c.readTimeout = 30_000
                c.setRequestProperty("User-Agent", userAgent)
                val code = c.responseCode
                if (code in 300..399) {
                    val next = URL(current, c.getHeaderField("Location") ?: throw IOException("redirect without Location"))
                    // Never let an https download be redirected to plain http.
                    if (current.protocol == "https" && next.protocol != "https") throw IOException("insecure redirect")
                    current = next
                    return@repeat
                }
                if (code != 200) throw IOException("server answered $code")
                if (c.contentLengthLong > maxBytes) throw IOException("file is larger than ${maxBytes / 1048576} MB")
                c.inputStream.use { input ->
                    val out = ByteArrayOutputStream()
                    val buf = ByteArray(16 * 1024)
                    var total = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > maxBytes) throw IOException("file is larger than ${maxBytes / 1048576} MB")
                        out.write(buf, 0, n)
                    }
                    return out.toByteArray()
                }
            } finally {
                c.disconnect()
            }
        }
        throw IOException("too many redirects")
    }
}
