package com.hawez.tester

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object LinkResolver {

    data class Result(
        val finalUrl: String,
        val staticBase: String,
        val chain: List<String>,
        val note: String
    )

    fun resolve(inputUrl: String): Result {
        var current = inputUrl.trim()
        val chain = mutableListOf<String>()
        chain.add(current)
        var note = "Direct"

        try {
            var hops = 0
            while (hops < 10) {
                val conn = (URL(current).openConnection() as HttpURLConnection).apply {
                    instanceFollowRedirects = false
                    connectTimeout = 12000
                    readTimeout = 12000
                    requestMethod = "GET"
                    setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36")
                    setRequestProperty("Accept", "*/*")
                }

                val code = conn.responseCode
                if (code in 300..399) {
                    val loc = conn.getHeaderField("Location")
                    conn.disconnect()
                    if (!loc.isNullOrBlank()) {
                        val next = URL(URL(current), loc).toString()
                        if (next != current) {
                            current = next
                            chain.add(current)
                            note = "HTTP $code Redirect (${hops + 1} hop)"
                            hops++
                            continue
                        }
                    }
                    break
                } else if (code in 200..299) {
                    val ctype = conn.contentType ?: ""
                    val stream = conn.inputStream
                    val buf = ByteArray(16384)
                    val read = try { stream.read(buf) } catch (_: Exception) { -1 }
                    try { stream.close() } catch (_: Exception) {}
                    conn.disconnect()

                    if (read > 0) {
                        val text = String(buf, 0, read, Charsets.UTF_8)
                        val found = extractUrlFromBody(text, ctype, current)
                        if (!found.isNullOrBlank() && found != current) {
                            current = found
                            chain.add(current)
                            note = "Extracted from response"
                            hops++
                            continue
                        }
                    }
                    note = "Resolved HTTP $code"
                    break
                } else {
                    val errMsg = conn.errorStream?.bufferedReader()?.use { it.readText() } ?: ""
                    conn.disconnect()
                    note = "HTTP $code ${errMsg.take(40)}"
                    break
                }
            }
        } catch (e: Exception) {
            note = "Error: ${e.message?.take(50)}"
        }

        val staticBase = buildStaticBase(current)
        return Result(
            finalUrl = current,
            staticBase = staticBase,
            chain = chain,
            note = note
        )
    }

    private fun extractUrlFromBody(text: String, contentType: String, baseUrl: String): String? {
        val trimmed = text.trim()

        // 1. JSON response (API token / playUrl)
        if (contentType.contains("json", true) || trimmed.startsWith("{") || trimmed.startsWith("[")) {
            try {
                val parsed = parseJsonForUrl(trimmed)
                if (!parsed.isNullOrBlank()) {
                    return URL(URL(baseUrl), parsed).toString()
                }
            } catch (_: Exception) {}
        }

        // 2. Direct media URL in text
        val regex = Regex("https?://[^\\s\"'<>\\\\]+\\.(?:m3u8|mpd|ts|m3u)(?:\\?[^\\s\"'<>\\\\]*)?", RegexOption.IGNORE_CASE)
        regex.find(text)?.let { return it.value }

        // 3. Relative m3u8/mpd path
        val relRegex = Regex("[\"'](/[^\"']+\\.(?:m3u8|mpd|ts|m3u)[^\"']*)[\"']", RegexOption.IGNORE_CASE)
        relRegex.find(text)?.let {
            return URL(URL(baseUrl), it.groupValues[1]).toString()
        }

        return null
    }

    private fun parseJsonForUrl(jsonText: String): String? {
        val keys = setOf(
            "url", "stream", "playurl", "play_url", "link", "src",
            "file", "hls", "dash", "m3u8", "mpd", "source", "path"
        )

        fun walk(obj: Any?): String? {
            return when (obj) {
                is JSONObject -> {
                    val it = obj.keys()
                    while (it.hasNext()) {
                        val k = it.next()
                        val v = obj.opt(k)
                        val vStr = v as? String
                        if (vStr != null && vStr.startsWith("http", true) &&
                            (keys.contains(k.lowercase()) || vStr.contains(".m3u8", true) || vStr.contains(".mpd", true))
                        ) {
                            return vStr
                        }
                        val deeper = walk(v)
                        if (deeper != null) return deeper
                    }
                    null
                }
                is JSONArray -> {
                    for (i in 0 until obj.length()) {
                        val deeper = walk(obj.opt(i))
                        if (deeper != null) return deeper
                    }
                    null
                }
                else -> null
            }
        }

        return walk(JSONObject(jsonText))
    }

    /**
     * جیاکردنەوەی تۆکن و دروستکردنی لینکی جێگیر (Static Base)
     * نموونە:
     * http://104.160.15.138/yYQq...=---/cache/AVA-Sport-HD-LB/m3u8/AVA-Sport-HD_tracks-v1a1_mono.m3u8
     * -> http://104.160.15.138/cache/AVA-Sport-HD-LB/m3u8/AVA-Sport-HD_tracks-v1a1_mono.m3u8
     */
    fun buildStaticBase(url: String): String {
        var base = url

        // 1. لابردنی تۆکنی ناو ڕێگا (segment ending with ---)
        try {
            val u = URL(base)
            val host = "${u.protocol}://${u.host}${if (u.port != -1) ":${u.port}" else ""}"
            val path = u.path ?: ""
            val segs = path.split("/").filter { it.isNotEmpty() }
            if (segs.size >= 2 && (segs[0].endsWith("---") || segs[0].contains("__hi__"))) {
                val rest = segs.drop(1).joinToString("/")
                base = "$host/$rest"
            } else {
                base = "$host$path"
            }
        } catch (_: Exception) {}

        // 2. لابردنی پارامیتەرەکانی تۆکن لە Query
        val queryIdx = base.indexOf("?")
        if (queryIdx > 0) {
            val rawQuery = base.substring(queryIdx + 1)
            val kept = rawQuery.split("&").filter { p ->
                val k = p.substringBefore("=").lowercase()
                !(k in listOf("token", "sig", "signature", "expires", "exp", "key", "auth", "hash", "st", "e"))
            }
            base = if (kept.isEmpty()) base.substring(0, queryIdx) else base.substring(0, queryIdx) + "?" + kept.joinToString("&")
        }

        return base
    }
}
