package com.example.data.remote

import android.webkit.CookieManager
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

class VuLmsCookieJar : CookieJar {
    private val cookieStore = ConcurrentHashMap<String, MutableList<Cookie>>()

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        val host = url.host
        val current = cookieStore.getOrPut(host) { mutableListOf() }
        synchronized(current) {
            for (newCookie in cookies) {
                current.removeAll { it.name == newCookie.name }
                current.add(newCookie)
            }
        }
        syncHostToAndroidWebView(url.toString(), cookies)
    }

    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        val host = url.host
        val cookies = cookieStore[host] ?: return emptyList()
        val now = System.currentTimeMillis()
        synchronized(cookies) {
            cookies.removeAll { it.expiresAt < now }
            return cookies.toList()
        }
    }

    fun clear() {
        cookieStore.clear()
        try {
            CookieManager.getInstance()?.removeAllCookies(null)
            CookieManager.getInstance()?.flush()
        } catch (_: Throwable) {
        }
    }

    fun hasSessionCookie(): Boolean {
        return cookieStore.values.flatten().any {
            it.name.contains("Session", ignoreCase = true) ||
                it.name.contains("ASP", ignoreCase = true) ||
                it.name.contains("Auth", ignoreCase = true)
        }
    }

    fun syncToAndroidWebView() {
        try {
            val cm = CookieManager.getInstance() ?: return
            cm.setAcceptCookie(true)
            val now = System.currentTimeMillis()
            for ((host, cookies) in cookieStore) {
                val baseUrl = "https://$host/"
                synchronized(cookies) {
                    cookies.removeAll { it.expiresAt < now }
                    for (cookie in cookies) {
                        val header = buildString {
                            append(cookie.name).append("=").append(cookie.value)
                            append("; path=").append(cookie.path)
                            if (cookie.secure) append("; Secure")
                            if (cookie.httpOnly) append("; HttpOnly")
                        }
                        cm.setCookie(baseUrl, header)
                    }
                }
            }
            cm.flush()
        } catch (_: Throwable) {
        }
    }

    /**
     * Safely merges cookies read from Android WebView's CookieManager back into OkHttp's store.
     * Existing cookies keep their authoritative metadata (HttpOnly, Secure, Path, Domain, Expiry)
     * because CookieManager.getCookie() only returns name=value pairs.
     */
    fun syncFromAndroidWebView(url: String) {
        val parsed = url.toHttpUrlOrNull() ?: return
        if (!isTrustedVuHost(parsed.host) || !parsed.isHttps) return
        try {
            val cm = CookieManager.getInstance() ?: return
            val rawCookieHeader = cm.getCookie(url).orEmpty()
            if (rawCookieHeader.isNotBlank()) {
                mergeCookiesFromHeader(parsed, rawCookieHeader)
            }
            cm.flush()
        } catch (_: Throwable) {
        }
    }

    internal fun mergeCookiesFromHeader(url: HttpUrl, rawCookieHeader: String) {
        if (!isTrustedVuHost(url.host) || !url.isHttps || rawCookieHeader.isBlank()) return
        val pairs = parseCookiePairs(rawCookieHeader)
        if (pairs.isEmpty()) return

        val host = url.host
        val now = System.currentTimeMillis()
        val current = cookieStore.getOrPut(host) { mutableListOf() }

        synchronized(current) {
            current.removeAll { it.expiresAt < now }
            for ((name, value) in pairs) {
                val existingIndex = current.indexOfFirst { it.name == name }
                if (existingIndex >= 0) {
                    val existing = current[existingIndex]
                    if (existing.value != value) {
                        val builder = Cookie.Builder()
                            .name(existing.name)
                            .value(value)
                            .path(existing.path)
                        if (existing.hostOnly) {
                            builder.hostOnlyDomain(existing.domain)
                        } else {
                            builder.domain(existing.domain)
                        }
                        if (existing.persistent) {
                            builder.expiresAt(existing.expiresAt)
                        }
                        if (existing.secure) {
                            builder.secure()
                        }
                        if (existing.httpOnly) {
                            builder.httpOnly()
                        }
                        current[existingIndex] = builder.build()
                    }
                } else {
                    val newCookie = Cookie.Builder()
                        .name(name)
                        .value(value)
                        .hostOnlyDomain(host)
                        .path("/")
                        .apply { if (url.isHttps) secure() }
                        .build()
                    current.add(newCookie)
                }
            }
        }
    }

    private fun parseCookiePairs(rawCookieHeader: String): List<Pair<String, String>> {
        return rawCookieHeader.split(";")
            .mapNotNull { part ->
                val eqIndex = part.indexOf('=')
                if (eqIndex <= 0) return@mapNotNull null
                val name = part.substring(0, eqIndex).trim()
                val value = part.substring(eqIndex + 1).trim()
                if (name.isEmpty()) null else (name to value)
            }
    }

    private fun syncHostToAndroidWebView(url: String, cookies: List<Cookie>) {
        try {
            val cm = CookieManager.getInstance() ?: return
            cm.setAcceptCookie(true)
            for (cookie in cookies) {
                val header = buildString {
                    append(cookie.name).append("=").append(cookie.value)
                    append("; path=").append(cookie.path)
                    if (cookie.secure) append("; Secure")
                    if (cookie.httpOnly) append("; HttpOnly")
                }
                cm.setCookie(url, header)
            }
            cm.flush()
        } catch (_: Throwable) {
        }
    }

    companion object {
        val shared = VuLmsCookieJar()

        fun isTrustedVuHost(host: String?): Boolean {
            val normalized = host?.trim()?.lowercase(Locale.US).orEmpty()
            return normalized == "vu.edu.pk" || normalized.endsWith(".vu.edu.pk")
        }
    }
}
