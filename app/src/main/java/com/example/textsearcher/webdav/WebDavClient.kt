package com.example.textsearcher.webdav

import android.content.Context
import com.example.textsearcher.LogManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit

class WebDavClient(context: Context) {
    private val prefs = context.getSharedPreferences("app_settings", Context.MODE_PRIVATE)

    private val server: String get() = prefs.getString("server", "") ?: ""
    private val port: String get() = prefs.getString("port", "80") ?: "80"
    private val protocol: String get() = prefs.getString("protocol", "http") ?: "http"
    private val username: String get() = prefs.getString("username", "") ?: ""
    private val password: String get() = prefs.getString("password", "") ?: ""

    // Split server field into host + optional path prefix
    private val host: String get() {
        val slash = server.indexOf('/')
        return if (slash < 0) server else server.substring(0, slash)
    }
    private val rootPath: String get() {
        val slash = server.indexOf('/')
        if (slash < 0) return ""
        return server.substring(slash).trimEnd('/')
    }

    private val client by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private fun authHeader(): String? {
        return if (username.isNotEmpty()) Credentials.basic(username, password) else null
    }

    private fun baseUrl(): String {
        val p = port.toIntOrNull() ?: if (protocol == "https") 443 else 80
        val defaultPort = if (protocol == "https") 443 else 80
        val addr = if (p == defaultPort) "$protocol://$host" else "$protocol://$host:$p"
        return addr + rootPath
    }

    private fun buildUrl(path: String): String {
        // Strip rootPath prefix from the WebDAV absolute path to avoid duplication
        val relative = if (rootPath.isNotEmpty() && path.startsWith("$rootPath/")) {
            path.removePrefix("$rootPath/")
        } else if (rootPath.isNotEmpty() && path == rootPath) {
            "/"
        } else {
            path.trimStart('/')
        }
        val encoded = if (relative.isEmpty() || relative == "/") {
            "/"
        } else {
            relative.split("/").filter { it.isNotEmpty() }
                .joinToString("/", prefix = "/") { java.net.URLEncoder.encode(it, "UTF-8") }
        }
        return baseUrl().trimEnd('/') + encoded
    }

    private fun checkResponse(response: Response, context: String) {
        if (!response.isSuccessful) {
            val msg = "HTTP ${response.code} ${response.message} | ${response.request.url}"
            LogManager.e("WebDAV", "$context 失败: $msg")
            throw IOException(msg)
        }
    }

    private fun isLocalTag(parser: XmlPullParser, localName: String): Boolean {
        val name = parser.name
        return name == localName || name.endsWith(":$localName")
    }

    suspend fun listFiles(path: String): List<WebDavFileItem> = withContext(Dispatchers.IO) {
        val url = buildUrl(path)
        LogManager.d("WebDAV", "PROPFIND $url")

        val body = """<?xml version="1.0" encoding="utf-8"?>
<D:propfind xmlns:D="DAV:">
  <D:prop>
    <D:resourcetype/>
    <D:getcontenttype/>
  </D:prop>
</D:propfind>"""

        val requestBuilder = Request.Builder()
            .url(url)
            .method("PROPFIND", body.toRequestBody("application/xml".toMediaType()))
            .header("Depth", "1")
        authHeader()?.let { requestBuilder.header("Authorization", it) }
        val request = requestBuilder.build()

        client.newCall(request).execute().use { response ->
            checkResponse(response, "PROPFIND")
            LogManager.d("WebDAV", "PROPFIND 响应: ${response.code}")

            val items = mutableListOf<WebDavFileItem>()
            val factory = XmlPullParserFactory.newInstance()
            val parser = factory.newPullParser()
            response.body?.byteStream()?.let { parser.setInput(it, "UTF-8") }
                ?: throw IOException("空响应")

            var currentHref: String? = null
            var isCollection = false
            var inResponse = false
            var inHref = false
            val normalizedPath = path.trimEnd('/')

            var eventType = parser.eventType
            while (eventType != XmlPullParser.END_DOCUMENT) {
                when (eventType) {
                    XmlPullParser.START_TAG -> {
                        when {
                            isLocalTag(parser, "response") -> {
                                inResponse = true
                                currentHref = null
                                isCollection = false
                            }
                            isLocalTag(parser, "href") -> inHref = true
                            isLocalTag(parser, "collection") -> isCollection = true
                        }
                    }
                    XmlPullParser.END_TAG -> {
                        when {
                            isLocalTag(parser, "response") -> {
                                if (currentHref != null) {
                                    val decodedPath = java.net.URLDecoder.decode(currentHref!!, "UTF-8")
                                        .trimEnd('/')
                                    if (decodedPath.isNotEmpty() &&
                                        decodedPath != normalizedPath &&
                                        decodedPath != normalizedPath + "/"
                                    ) {
                                        val name = if (decodedPath.startsWith(normalizedPath)) {
                                            decodedPath.removePrefix(normalizedPath)
                                                .trimStart('/')
                                                .ifEmpty { decodedPath.substringAfterLast('/') }
                                        } else {
                                            decodedPath.substringAfterLast('/')
                                        }
                                        if (name.isNotEmpty()) {
                                            items.add(WebDavFileItem(
                                                name = name,
                                                path = decodedPath,
                                                isDirectory = isCollection
                                            ))
                                        }
                                    }
                                }
                                inResponse = false
                            }
                            isLocalTag(parser, "href") -> inHref = false
                        }
                    }
                    XmlPullParser.TEXT -> {
                        if (inHref) { currentHref = parser.text }
                    }
                }
                eventType = parser.next()
            }

            LogManager.d("WebDAV", "目录: ${items.size} 项 ($path)")
            items.sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
        }
    }

    suspend fun getInputStream(path: String): InputStream = withContext(Dispatchers.IO) {
        val url = buildUrl(path)
        LogManager.d("WebDAV", "GET $url")

        val requestBuilder = Request.Builder().url(url).get()
        authHeader()?.let { requestBuilder.header("Authorization", it) }
        val request = requestBuilder.build()

        client.newCall(request).execute().use { response ->
            checkResponse(response, "GET")
            val bytes = response.body?.bytes() ?: throw IOException("空响应")
            LogManager.d("WebDAV", "GET ${bytes.size} 字节")
            ByteArrayInputStream(bytes)
        }
    }

    suspend fun testConnection(): Boolean = withContext(Dispatchers.IO) {
        try {
            listFiles("/")
            true
        } catch (e: Exception) {
            false
        }
    }

    fun isConfigured(): Boolean = server.isNotBlank()
}
