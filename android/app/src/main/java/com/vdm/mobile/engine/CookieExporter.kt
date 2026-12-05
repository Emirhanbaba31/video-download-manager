package com.vdm.mobile.engine

import android.webkit.CookieManager
import java.io.File
import java.net.URI

/**
 * Generates temporary Netscape-format cookies.txt files from Android's WebView CookieManager
 * so yt-dlp can properly attach session cookies across subdomains and redirects.
 */
object CookieExporter {

    fun writeNetscapeCookiesFile(
        targetUrl: String,
        refererUrl: String = "",
        explicitCookieHeader: String = "",
        outputFile: File
    ): File? {
        val entries = linkedMapOf<String, CookieLine>()

        collectFromCookieManager(targetUrl, entries)

        // Include referer cookies only when sharing the same registrable domain suffix
        if (refererUrl.isNotBlank() && sharesBaseDomain(targetUrl, refererUrl)) {
            collectFromCookieManager(refererUrl, entries)
        }

        // Also include any explicit cookie header captured at sniff time for the exact target host
        if (explicitCookieHeader.isNotBlank()) {
            val host = extractHost(targetUrl)
            if (host.isNotBlank()) {
                parseCookieHeader(host, targetUrl.startsWith("https://", true), explicitCookieHeader, entries)
            }
        }

        if (entries.isEmpty()) return null

        val content = buildNetscapeText(entries.values.toList())
        outputFile.writeText(content, Charsets.UTF_8)
        return outputFile
    }

    internal data class CookieLine(
        val domain: String,
        val includeSubdomains: Boolean,
        val path: String,
        val secure: Boolean,
        val expiry: Long,
        val name: String,
        val value: String
    )

    internal fun buildNetscapeText(lines: List<CookieLine>): String {
        val sb = StringBuilder()
        sb.append("# Netscape HTTP Cookie File\n")
        for (c in lines) {
            val sub = if (c.includeSubdomains) "TRUE" else "FALSE"
            val sec = if (c.secure) "TRUE" else "FALSE"
            sb.append(c.domain).append('\t')
                .append(sub).append('\t')
                .append(c.path).append('\t')
                .append(sec).append('\t')
                .append(c.expiry).append('\t')
                .append(c.name).append('\t')
                .append(c.value).append('\n')
        }
        return sb.toString()
    }

    internal fun parseCookieHeader(
        host: String,
        isHttps: Boolean,
        cookieHeader: String,
        out: MutableMap<String, CookieLine>
    ) {
        val cleanHost = host.lowercase().trim()
        if (cleanHost.isEmpty()) return
        val dotDomain = if (cleanHost.startsWith(".")) cleanHost else ".$cleanHost"
        val pairs = cookieHeader.split(';')
        for (rawPair in pairs) {
            val trimmed = rawPair.trim()
            val eqIdx = trimmed.indexOf('=')
            if (eqIdx <= 0) continue
            val name = MediaSniffer.sanitizeHeaderValue(trimmed.substring(0, eqIdx))
            val value = MediaSniffer.sanitizeHeaderValue(trimmed.substring(eqIdx + 1))
            if (name.isEmpty()) continue
            val key = "$dotDomain|$name"
            out[key] = CookieLine(
                domain = dotDomain,
                includeSubdomains = true,
                path = "/",
                secure = isHttps,
                expiry = 0L,
                name = name,
                value = value
            )
        }
    }

    private fun collectFromCookieManager(url: String, out: MutableMap<String, CookieLine>) {
        val host = extractHost(url)
        if (host.isEmpty()) return
        val isHttps = url.startsWith("https://", true)
        val cm = runCatching { CookieManager.getInstance() }.getOrNull() ?: return

        val candidateUrls = buildList {
            add(url)
            val base = baseDomainOf(host)
            if (base.isNotBlank() && base != host) {
                add("https://$base/")
            }
        }
        for (u in candidateUrls) {
            val cookieStr = runCatching { cm.getCookie(u) }.getOrNull()
            if (!cookieStr.isNullOrBlank()) {
                val h = extractHost(u).ifBlank { host }
                parseCookieHeader(h, isHttps, cookieStr, out)
            }
        }
    }

    internal fun sharesBaseDomain(urlA: String, urlB: String): Boolean {
        val a = baseDomainOf(extractHost(urlA))
        val b = baseDomainOf(extractHost(urlB))
        return a.isNotBlank() && a == b
    }

    internal fun extractHost(url: String): String {
        return runCatching { URI(url).host?.lowercase().orEmpty() }.getOrDefault("")
    }

    internal fun baseDomainOf(host: String): String {
        val parts = host.lowercase().trim('.').split('.').filter { it.isNotBlank() }
        if (parts.size <= 2) return parts.joinToString(".")
        // Handle common two-part TLDs like .com.tr, .co.uk
        val secondLast = parts[parts.size - 2]
        val last = parts.last()
        return if (last.length == 2 && secondLast in setOf("com", "co", "org", "net", "gov", "edu")) {
            parts.takeLast(3).joinToString(".")
        } else {
            parts.takeLast(2).joinToString(".")
        }
    }
}
