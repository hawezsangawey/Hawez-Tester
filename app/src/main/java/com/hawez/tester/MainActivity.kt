package com.hawez.tester

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.util.Base64
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import org.json.JSONArray
import org.json.JSONObject

@UnstableApi
class MainActivity : AppCompatActivity() {

    private lateinit var player: ExoPlayer
    private lateinit var playerView: PlayerView
    private lateinit var resBadge: TextView
    private lateinit var statusText: TextView
    private lateinit var urlInput: EditText
    private lateinit var drmType: Spinner
    private lateinit var drmKeyInput: EditText
    private lateinit var licInput: EditText
    private lateinit var listBox: LinearLayout

    private data class Item(val url: String, var res: String = "—")

    private val items = mutableListOf<Item>()
    private var currentUrl: String? = null
    private val prefs by lazy { getSharedPreferences("tester_prefs", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0B1220"))
            setPadding(28, 24, 28, 24)
        }

        // 1. پلەیەر (16:9)
        val playerFrame = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 520
            )
            setBackgroundColor(Color.BLACK)
        }
        playerView = PlayerView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
            setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
        }
        playerFrame.addView(playerView)

        resBadge = TextView(this).apply {
            text = "—"
            setTextColor(Color.WHITE)
            textSize = 14f
            setBackgroundColor(Color.parseColor("#CC000000"))
            setPadding(18, 8, 18, 8)
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.END
            ).apply { setMargins(12, 12, 12, 12) }
        }
        playerFrame.addView(resBadge)
        root.addView(playerFrame)

        statusText = TextView(this).apply {
            setTextColor(Color.parseColor("#FFE066"))
            textSize = 14f
            setPadding(0, 14, 0, 10)
            text = "لینک بنووسە یان دەقی M3U دابنێ — دەستبەجێ پەخش دەبێت و دەچێتە ناو Playlist"
        }
        root.addView(statusText)

        // 2. خانەی لینک
        urlInput = EditText(this).apply {
            hint = "https://... (m3u8 / ts / mpd) یان #EXTM3U"
            setHintTextColor(Color.GRAY)
            setTextColor(Color.WHITE)
            textSize = 15f
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        }
        root.addView(urlInput)

        // 3. DRM (بە کورتکراوەیی)
        drmType = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                listOf("بێ DRM", "ClearKey (kid:key)", "ClearKey License URL", "Widevine License URL")
            )
        }
        root.addView(drmType)

        drmKeyInput = EditText(this).apply {
            hint = "ClearKey: kid:key (hex)"
            setHintTextColor(Color.GRAY)
            setTextColor(Color.WHITE)
            textSize = 14f
        }
        root.addView(drmKeyInput)

        licInput = EditText(this).apply {
            hint = "License URL (بۆ Widevine / ClearKey)"
            setHintTextColor(Color.GRAY)
            setTextColor(Color.WHITE)
            textSize = 14f
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        }
        root.addView(licInput)

        // 4. دوگمەی پەخش + زیادکردن
        val playBtn = Button(this).apply {
            text = "▶ پەخش و زیادکردن بۆ Playlist"
            textSize = 15f
            setTextColor(Color.parseColor("#111111"))
            setBackgroundColor(Color.parseColor("#FFE066"))
            setOnClickListener {
                val raw = urlInput.text.toString().trim()
                handleInput(raw)
            }
        }
        root.addView(playBtn, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(0, 12, 0, 12) })

        // 5. لیستی Playlist
        val listTitle = TextView(this).apply {
            text = "Playlist (کلیک بکە بۆ پەخش، × بۆ سڕینەوە)"
            setTextColor(Color.parseColor("#9FB3C8"))
            textSize = 14f
            setPadding(0, 4, 0, 8)
        }
        root.addView(listTitle)

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
            setBackgroundColor(Color.parseColor("#101B28"))
        }
        listBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(16, 12, 16, 12)
        }
        scroll.addView(listBox)
        root.addView(scroll)

        // 6. دوگمەکانی خوارەوە (Download + Clear)
        val bottomRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 12, 0, 0)
        }
        val downloadBtn = Button(this).apply {
            text = "⬇ Download Playlist (.m3u)"
            textSize = 14f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#1E6BD6"))
            setOnClickListener { exportPlaylist() }
        }
        bottomRow.addView(downloadBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 2f))

        val clearBtn = Button(this).apply {
            text = "پاککردنەوە"
            textSize = 14f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#8E2A2A"))
            setOnClickListener {
                items.clear()
                saveItems()
                renderList()
                statusText.text = "Playlist پاککرایەوە"
            }
        }
        bottomRow.addView(clearBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            setMargins(10, 0, 0, 0)
        })
        root.addView(bottomRow)

        setContentView(root)

        // 7. ExoPlayer
        val httpFactory = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setUserAgent("Mozilla/5.0")
        val dsFactory = DefaultDataSource.Factory(this, httpFactory)

        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(this).setDataSourceFactory(dsFactory)
            )
            .build()
        playerView.player = player

        player.addListener(object : Player.Listener {
            override fun onVideoSizeChanged(videoSize: VideoSize) {
                val w = videoSize.width
                val h = videoSize.height
                if (w > 0 && h > 0) updateResolution("${w}x${h}")
            }

            override fun onPlaybackStateChanged(state: Int) {
                when (state) {
                    Player.STATE_BUFFERING -> statusText.text = "چاوەڕوانی پەخش..."
                    Player.STATE_READY -> {
                        val vf = player.videoFormat
                        val w = vf?.width ?: 0
                        val h = vf?.height ?: 0
                        if (w > 0 && h > 0) updateResolution("${w}x${h}")
                        else updateResolution("Audio / TS")
                        statusText.text = "پەخش دەکرێت ✅"
                    }
                    Player.STATE_ENDED -> statusText.text = "کۆتایی هات"
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                statusText.text = "هەڵە ❌: ${error.errorCodeName}"
            }
        })

        loadItems()
        renderList()
    }

    private fun handleInput(raw: String) {
        if (raw.isEmpty()) {
            statusText.text = "تکایە لینکێک بنووسە یان دەقی M3U دابنێ"
            return
        }
        if (raw.startsWith("#EXTM3U", true)) {
            val links = raw.lines().map { it.trim() }.filter { it.startsWith("http", true) }
            if (links.isEmpty()) {
                statusText.text = "هیچ لینکێک لە M3U دا نەدۆزرایەوە"
                return
            }
            links.forEach { addUrl(it) }
            playUrl(links.first())
            urlInput.setText("")
            statusText.text = "${links.size} لینک زیادکرا بۆ Playlist"
        } else if (raw.startsWith("http", true)) {
            addUrl(raw)
            playUrl(raw)
        } else {
            statusText.text = "لینکەکە دەبێت بە http یان #EXTM3U دەست پێبکات"
        }
    }

    private fun addUrl(url: String) {
        if (items.none { it.url == url }) {
            items.add(0, Item(url))
            saveItems()
            renderList()
        }
    }

    private fun playUrl(url: String) {
        currentUrl = url
        urlInput.setText(url)
        updateResolution("—")
        statusText.text = "چاوەڕوانی پەخش..."

        val mime = when {
            url.contains(".m3u8", true) -> MimeTypes.APPLICATION_M3U8
            url.contains(".mpd", true) -> MimeTypes.APPLICATION_MPD
            url.contains(".ts", true) -> MimeTypes.VIDEO_MP2T
            else -> null
        }
        val builder = MediaItem.Builder().setUri(url)
        if (mime != null) builder.setMimeType(mime)

        try {
            when (drmType.selectedItemPosition) {
                1 -> {
                    val parts = drmKeyInput.text.toString().trim().split(":")
                    if (parts.size == 2 && parts[0].length >= 32 && parts[1].length >= 32) {
                        val kid = Base64.encodeToString(hexToBytes(parts[0]), Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
                        val key = Base64.encodeToString(hexToBytes(parts[1]), Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
                        val json = """{"keys":[{"kty":"oct","kid":"$kid","k":"$key"}],"type":"temporary"}"""
                        val dataUri = "data:application/json;base64," + Base64.encodeToString(json.toByteArray(), Base64.NO_WRAP)
                        builder.setDrmConfiguration(
                            MediaItem.DrmConfiguration.Builder(C.CLEARKEY_UUID)
                                .setLicenseUri(dataUri)
                                .setForceDefaultLicenseUri(true)
                                .build()
                        )
                    }
                }
                2 -> {
                    val lic = licInput.text.toString().trim()
                    if (lic.isNotEmpty()) {
                        builder.setDrmConfiguration(
                            MediaItem.DrmConfiguration.Builder(C.CLEARKEY_UUID)
                                .setLicenseUri(lic)
                                .setForceDefaultLicenseUri(true)
                                .build()
                        )
                    }
                }
                3 -> {
                    val lic = licInput.text.toString().trim()
                    if (lic.isNotEmpty()) {
                        builder.setDrmConfiguration(
                            MediaItem.DrmConfiguration.Builder(C.WIDEVINE_UUID)
                                .setLicenseUri(lic)
                                .setForceDefaultLicenseUri(true)
                                .build()
                        )
                    }
                }
            }
        } catch (e: Exception) {
            statusText.text = "هەڵەی DRM: ${e.message}"
            return
        }

        player.setMediaItem(builder.build())
        player.prepare()
        player.playWhenReady = true
    }

    private fun updateResolution(res: String) {
        resBadge.text = res
        val u = currentUrl ?: return
        val it = items.firstOrNull { it.url == u } ?: return
        if (it.res != res) {
            it.res = res
            saveItems()
            renderList()
        }
    }

    private fun renderList() {
        listBox.removeAllViews()
        if (items.isEmpty()) {
            val tv = TextView(this).apply {
                text = "Playlist بەتاڵە"
                setTextColor(Color.GRAY)
                textSize = 14f
                gravity = Gravity.CENTER
                setPadding(0, 30, 0, 30)
            }
            listBox.addView(tv)
            return
        }
        items.forEachIndexed { index, item ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(8, 12, 8, 12)
                setBackgroundColor(if (item.url == currentUrl) Color.parseColor("#1B334D") else Color.parseColor("#162230"))
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { setMargins(0, 0, 0, 8) }
                isClickable = true
                setOnClickListener { playUrl(item.url) }
            }

            val info = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            val urlTv = TextView(this).apply {
                text = "${index + 1}. ${item.url}"
                setTextColor(Color.WHITE)
                textSize = 13f
                maxLines = 2
            }
            val resTv = TextView(this).apply {
                text = "Resolution: ${item.res}"
                setTextColor(Color.parseColor("#FFE066"))
                textSize = 12f
            }
            info.addView(urlTv)
            info.addView(resTv)
            row.addView(info)

            val delBtn = TextView(this).apply {
                text = "✕"
                setTextColor(Color.parseColor("#FF6B6B"))
                textSize = 20f
                setPadding(20, 10, 10, 10)
                setOnClickListener {
                    items.removeAt(index)
                    saveItems()
                    renderList()
                }
            }
            row.addView(delBtn)
            listBox.addView(row)
        }
    }

    private fun saveItems() {
        val arr = JSONArray()
        items.forEach {
            arr.put(JSONObject().put("url", it.url).put("res", it.res))
        }
        prefs.edit().putString("playlist", arr.toString()).apply()
    }

    private fun loadItems() {
        items.clear()
        val raw = prefs.getString("playlist", "[]") ?: "[]"
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                items.add(Item(o.optString("url"), o.optString("res", "—")))
            }
        } catch (_: Exception) {}
    }

    // دابەزاندنی Playlist وەک فایلی .m3u بۆ مۆبایل
    private fun exportPlaylist() {
        if (items.isEmpty()) {
            statusText.text = "Playlist بەتاڵە"
            return
        }
        val sb = StringBuilder("#EXTM3U\n")
        items.forEachIndexed { i, it ->
            sb.append("#EXTINF:-1 tvg-id=\"ch${i + 1}\" tvg-name=\"Channel ${i + 1}\",Channel ${i + 1}\n")
            sb.append(it.url).append("\n")
        }
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_TITLE, "hawez_playlist.m3u")
        }
        startActivityForResult(intent, REQ_EXPORT)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_EXPORT && resultCode == Activity.RESULT_OK) {
            val uri: Uri = data?.data ?: return
            try {
                val sb = StringBuilder("#EXTM3U\n")
                items.forEachIndexed { i, it ->
                    sb.append("#EXTINF:-1 tvg-id=\"ch${i + 1}\" tvg-name=\"Channel ${i + 1}\",Channel ${i + 1}\n")
                    sb.append(it.url).append("\n")
                }
                contentResolver.openOutputStream(uri)?.use { out ->
                    out.write(sb.toString().toByteArray())
                }
                statusText.text = "Playlist بە سەرکەوتوویی دابەزێندرا ✅"
            } catch (e: Exception) {
                statusText.text = "هەڵە لە دابەزاندن: ${e.message}"
            }
        }
    }

    private fun hexToBytes(hex: String): ByteArray {
        val clean = hex.trim().replace(" ", "").replace("-", "")
        return clean.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    }

    override fun onDestroy() {
        player.release()
        super.onDestroy()
    }

    companion object {
        private const val REQ_EXPORT = 1001
    }
}
