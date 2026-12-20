package com.hawez.tester

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.util.Base64
import android.view.Gravity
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
    private lateinit var resolveInfo: TextView
    private lateinit var listBox: LinearLayout

    private data class Item(val url: String, var res: String = "—")

    private val items = mutableListOf<Item>()
    private var currentUrl: String? = null
    private var lastResolved: LinkResolver.Result? = null
    private val prefs by lazy { getSharedPreferences("tester_prefs", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0B1220"))
            setPadding(24, 20, 24, 20)
        }

        // 1. Player Area (16:9)
        val playerFrame = FrameLayout(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 500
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
            textSize = 13f
            setBackgroundColor(Color.parseColor("#CC000000"))
            setPadding(16, 6, 16, 6)
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.END
            ).apply { setMargins(10, 10, 10, 10) }
        }
        playerFrame.addView(resBadge)
        root.addView(playerFrame)

        statusText = TextView(this).apply {
            setTextColor(Color.parseColor("#FFE066"))
            textSize = 13f
            setPadding(0, 12, 0, 8)
            text = "Enter URL or M3U text — or Resolve 302 to get Static Base"
        }
        root.addView(statusText)

        // 2. URL Input
        urlInput = EditText(this).apply {
            hint = "https://... (m3u8 / mpd / ts / token URL)"
            setHintTextColor(Color.GRAY)
            setTextColor(Color.WHITE)
            textSize = 14f
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        }
        root.addView(urlInput)

        // 3. Resolve Button + Copy Static Base
        val resolveRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 8, 0, 8)
        }
        val resolveBtn = Button(this).apply {
            text = "🔗 Resolve (302 / Token)"
            textSize = 12f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#0F766E"))
            setOnClickListener { resolveCurrentUrl() }
        }
        resolveRow.addView(resolveBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.2f))

        val copyBaseBtn = Button(this).apply {
            text = "📋 Copy Static"
            textSize = 12f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#1E6BD6"))
            setOnClickListener {
                val res = lastResolved
                if (res != null) {
                    copyToClipboard(res.staticBase)
                } else {
                    val input = urlInput.text.toString().trim()
                    if (input.isNotEmpty()) {
                        copyToClipboard(LinkResolver.buildStaticBase(input))
                    }
                }
            }
        }
        resolveRow.addView(copyBaseBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            setMargins(8, 0, 0, 0)
        })
        root.addView(resolveRow)

        // Resolved Info Box
        resolveInfo = TextView(this).apply {
            text = "No resolved info yet"
            setTextColor(Color.parseColor("#9FB3C8"))
            textSize = 11f
            setBackgroundColor(Color.parseColor("#122033"))
            setPadding(12, 8, 12, 8)
            setOnClickListener { copyToClipboard(urlInput.text.toString()) }
        }
        root.addView(resolveInfo, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(0, 0, 0, 10) })

        // 4. DRM Options
        drmType = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                listOf(
                    "No DRM",
                    "ClearKey (kid:key)",
                    "ClearKey License URL",
                    "Widevine License URL"
                )
            )
        }
        root.addView(drmType)

        drmKeyInput = EditText(this).apply {
            hint = "ClearKey: kid:key (32 hex each)"
            setHintTextColor(Color.GRAY)
            setTextColor(Color.WHITE)
            textSize = 13f
        }
        root.addView(drmKeyInput)

        licInput = EditText(this).apply {
            hint = "License URL (Widevine / ClearKey)"
            setHintTextColor(Color.GRAY)
            setTextColor(Color.WHITE)
            textSize = 13f
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        }
        root.addView(licInput)

        // 5. Play & Add Button
        val playBtn = Button(this).apply {
            text = "▶ Play & Add to Playlist"
            textSize = 14f
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(Color.parseColor("#111111"))
            setBackgroundColor(Color.parseColor("#FFE066"))
            setOnClickListener {
                val raw = urlInput.text.toString().trim()
                handleInput(raw)
            }
        }
        root.addView(playBtn, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { setMargins(0, 10, 0, 10) })

        // 6. Playlist
        val listTitle = TextView(this).apply {
            text = "Playlist (tap to play, ✕ to remove)"
            setTextColor(Color.parseColor("#9FB3C8"))
            textSize = 13f
            setPadding(0, 4, 0, 6)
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
            setPadding(14, 10, 14, 10)
        }
        scroll.addView(listBox)
        root.addView(scroll)

        // 7. Bottom Actions
        val bottomRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, 10, 0, 0)
        }
        bottomRow.addView(Button(this).apply {
            text = "⬇ Download Playlist (.m3u)"
            textSize = 13f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#1E6BD6"))
            setOnClickListener { exportPlaylist() }
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 2f))

        bottomRow.addView(Button(this).apply {
            text = "Clear"
            textSize = 13f
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#8E2A2A"))
            setOnClickListener {
                items.clear()
                saveItems()
                renderList()
                statusText.text = "Playlist cleared"
            }
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            setMargins(10, 0, 0, 0)
        })
        root.addView(bottomRow)

        setContentView(root)

        // 8. ExoPlayer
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
                    Player.STATE_BUFFERING -> statusText.text = "Buffering..."
                    Player.STATE_READY -> {
                        val vf = player.videoFormat
                        val w = vf?.width ?: 0
                        val h = vf?.height ?: 0
                        if (w > 0 && h > 0) updateResolution("${w}x${h}")
                        else updateResolution("Audio / TS")
                        statusText.text = "Playing ✅"
                    }
                    Player.STATE_ENDED -> statusText.text = "Ended"
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                statusText.text = "Error ❌: ${error.errorCodeName}"
            }
        })

        loadItems()
        renderList()
    }

    private fun resolveCurrentUrl() {
        val raw = urlInput.text.toString().trim()
        if (raw.isEmpty() || (!raw.startsWith("http", true) && !raw.startsWith("#EXTM3U", true))) {
            statusText.text = "Enter a valid http(s) URL first"
            return
        }
        if (raw.startsWith("#EXTM3U", true)) {
            statusText.text = "Paste a single URL to resolve"
            return
        }
        statusText.text = "Resolving redirects & token..."
        resolveInfo.text = "Working..."

        Thread {
            val result = LinkResolver.resolve(raw)
            runOnUiThread {
                lastResolved = result
                val hopsText = if (result.chain.size > 1) "Chain: ${result.chain.size} hops" else "Direct"
                resolveInfo.text = buildString {
                    append("Final URL: ${result.finalUrl}\n")
                    append("Static Base: ${result.staticBase}\n")
                    append("Note: ${result.note} · $hopsText (tap to copy)")
                }
                urlInput.setText(result.finalUrl)
                statusText.text = "Resolved ✅ (${result.note})"
            }
        }.start()
    }

    private fun handleInput(raw: String) {
        if (raw.isEmpty()) {
            statusText.text = "Please enter a URL or M3U text"
            return
        }
        if (raw.startsWith("#EXTM3U", true)) {
            val links = raw.lines().map { it.trim() }.filter { it.startsWith("http", true) }
            if (links.isEmpty()) {
                statusText.text = "No links found in M3U"
                return
            }
            links.forEach { addUrl(it) }
            playUrl(links.first())
            urlInput.setText("")
            statusText.text = "${links.size} links added to Playlist"
        } else if (raw.startsWith("http", true)) {
            addUrl(raw)
            playUrl(raw)
        } else {
            statusText.text = "Invalid URL (must start with http or #EXTM3U)"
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
        statusText.text = "Waiting for stream..."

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
                        val kid = Base64.encodeToString(
                            hexToBytes(parts[0]),
                            Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP
                        )
                        val key = Base64.encodeToString(
                            hexToBytes(parts[1]),
                            Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP
                        )
                        val json = """{"keys":[{"kty":"oct","kid":"$kid","k":"$key"}],"type":"temporary"}"""
                        val dataUri = "data:application/json;base64," +
                                Base64.encodeToString(json.toByteArray(), Base64.NO_WRAP)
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
            statusText.text = "DRM Error: ${e.message}"
            return
        }

        player.setMediaItem(builder.build())
        player.prepare()
        player.playWhenReady = true
    }

    private fun updateResolution(res: String) {
        resBadge.text = res
        val u = currentUrl ?: return
        val item = items.firstOrNull { it.url == u } ?: return
        if (item.res != res) {
            item.res = res
            saveItems()
            renderList()
        }
    }

    private fun renderList() {
        listBox.removeAllViews()
        if (items.isEmpty()) {
            val tv = TextView(this).apply {
                text = "Playlist is empty"
                setTextColor(Color.GRAY)
                textSize = 13f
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
                setPadding(8, 10, 8, 10)
                setBackgroundColor(
                    if (item.url == currentUrl) Color.parseColor("#1B334D")
                    else Color.parseColor("#162230")
                )
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply { setMargins(0, 0, 0, 7) }
                isClickable = true
                setOnClickListener { playUrl(item.url) }
            }

            val info = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            info.addView(TextView(this).apply {
                text = "${index + 1}. ${item.url}"
                setTextColor(Color.WHITE)
                textSize = 12f
                maxLines = 2
            })
            info.addView(TextView(this).apply {
                text = "Resolution: ${item.res}"
                setTextColor(Color.parseColor("#FFE066"))
                textSize = 11f
            })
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

    private fun copyToClipboard(text: String) {
        val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Hawez Tester", text))
        Toast.makeText(this, "Copied ✅", Toast.LENGTH_SHORT).show()
    }

    private fun exportPlaylist() {
        if (items.isEmpty()) {
  
