package com.hawez.tester

import android.graphics.Color
import android.os.Bundle
import android.text.InputType
import android.util.Base64
import android.view.ViewGroup
import android.widget.*
import androidx.appcompat.app.AppCompatActivity
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView

@UnstableApi
class MainActivity : AppCompatActivity() {

    private lateinit var player: ExoPlayer
    private lateinit var playerView: PlayerView
    private lateinit var status: TextView
    private lateinit var urlInput: EditText
    private lateinit var drmKeyInput: EditText
    private lateinit var licInput: EditText
    private lateinit var drmType: Spinner
    private lateinit var historyBox: LinearLayout

    private val history = mutableListOf<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0B1220"))
            setPadding(24, 24, 24, 24)
        }

        playerView = PlayerView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 560
            )
            setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
        }
        root.addView(playerView)

        status = TextView(this).apply {
            setTextColor(Color.parseColor("#FFE066"))
            textSize = 13f
            setPadding(0, 12, 0, 12)
            text = "حاڵەت: ئامادەیە بۆ تێست"
        }
        root.addView(status)

        urlInput = EditText(this).apply {
            hint = "لینک: .m3u8 / .ts / .mpd یان دەقی #EXTM3U"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        }
        root.addView(urlInput)

        drmType = Spinner(this).apply {
            adapter = ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_spinner_dropdown_item,
                listOf("بێ DRM", "ClearKey (kid:key)", "ClearKey (JSON/URL)", "Widevine (License URL)")
            )
        }
        root.addView(drmType)

        drmKeyInput = EditText(this).apply {
            hint = "ClearKey: kid:key بە hex (نموونە: 1111...:2222...)"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
        }
        root.addView(drmKeyInput)

        licInput = EditText(this).apply {
            hint = "License URL بۆ Widevine / ClearKey"
            setTextColor(Color.WHITE)
            setHintTextColor(Color.GRAY)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        }
        root.addView(licInput)

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }

        val playBtn = Button(this).apply {
            text = "تێست / پەخش"
            setOnClickListener { startTest() }
        }
        btnRow.addView(playBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val m3uBtn = Button(this).apply {
            text = "پارسی M3U"
            setOnClickListener { parseM3uFromInput() }
        }
        btnRow.addView(m3uBtn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        root.addView(btnRow)

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
        }
        historyBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        scroll.addView(historyBox)
        root.addView(scroll)

        setContentView(root)

        val httpFactory = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setUserAgent("Mozilla/5.0")

        val dataSourceFactory = DefaultDataSource.Factory(this, httpFactory)

        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(this).setDataSourceFactory(dataSourceFactory)
            )
            .build()

        playerView.player = player

        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                val v = player.videoFormat
                val s = when (state) {
                    Player.STATE_BUFFERING -> "Buffering..."
                    Player.STATE_READY -> "READY ✅ | ${v?.width ?: 0}x${v?.height ?: 0} | ${v?.codecs ?: ""}"
                    Player.STATE_ENDED -> "کۆتایی هات"
                    Player.STATE_IDLE -> "IDLE"
                    else -> "?"
                }
                status.text = "حاڵەت: $s"
            }

            override fun onPlayerError(error: PlaybackException) {
                status.text = "هەڵە ❌: ${error.errorCodeName} - ${error.message}"
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) {
                    val v = player.videoFormat
                    val a = player.audioFormat
                    status.text = "پەخش دەکرێت ✅ | ${v?.width ?: 0}x${v?.height ?: 0} | ${v?.bitrate ?: 0} bps | Audio: ${a?.codecs ?: "-"}"
                }
            }
        })
    }

    private fun startTest(url: String = urlInput.text.toString().trim()) {
        if (url.isEmpty()) {
            status.text = "تکایە لینکێک بنووسە"
            return
        }
        if (!url.startsWith("http", true) && !url.startsWith("#EXTM3U", true)) {
            status.text = "لینکەکە دەبێت بە http یان #EXTM3U دەست پێبکات"
            return
        }
        urlInput.setText(url)
        status.text = "چاوەڕوانی پەخش..."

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
                    val raw = drmKeyInput.text.toString().trim()
                    val parts = raw.split(":")
                    if (parts.size != 2 || parts[0].length < 32 || parts[1].length < 32) {
                        status.text = "ClearKey هەڵە: پێویستە kid:key بێت (32 hex بۆ هەرکام)"
                        return
                    }
                    val kid = hexToBytes(parts[0])
                    val key = hexToBytes(parts[1])
                    val kidB64 = Base64.encodeToString(kid, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
                    val keyB64 = Base64.encodeToString(key, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
                    val json = """{"keys":[{"kty":"oct","kid":"$kidB64","k":"$keyB64"}],"type":"temporary"}"""
                    val dataUri = "data:application/json;base64," +
                        Base64.encodeToString(json.toByteArray(), Base64.NO_WRAP)
                    builder.setDrmConfiguration(
                        MediaItem.DrmConfiguration.Builder(C.CLEARKEY_UUID)
                            .setLicenseUri(dataUri)
                            .setForceDefaultLicenseUri(true)
                            .build()
                    )
                }
                2 -> {
                    val lic = licInput.text.toString().trim()
                    if (lic.isEmpty()) {
                        status.text = "تکایە License URL یان data URI بنووسە"
                        return
                    }
                    builder.setDrmConfiguration(
                        MediaItem.DrmConfiguration.Builder(C.CLEARKEY_UUID)
                            .setLicenseUri(lic)
                            .setForceDefaultLicenseUri(true)
                            .build()
                    )
                }
                3 -> {
                    val lic = licInput.text.toString().trim()
                    if (lic.isEmpty()) {
                        status.text = "تکایە Widevine License URL بنووسە"
                        return
                    }
                    builder.setDrmConfiguration(
                        MediaItem.DrmConfiguration.Builder(C.WIDEVINE_UUID)
                            .setLicenseUri(lic)
                            .setForceDefaultLicenseUri(true)
                            .build()
                    )
                }
            }
        } catch (e: Exception) {
            status.text = "هەڵەی DRM: ${e.message}"
            return
        }

        player.setMediaItem(builder.build())
        player.prepare()
        player.playWhenReady = true

        if (!history.contains(url)) {
            history.add(0, url)
            rebuildHistory()
        }
    }

    private fun parseM3uFromInput() {
        val text = urlInput.text.toString().trim()
        if (!text.startsWith("#EXTM3U", true)) {
            status.text = "تکایە دەقی M3U دابنێ (دەبێت بە #EXTM3U دەست پێبکات)"
            return
        }
        val links = text.lines()
            .map { it.trim() }
            .filter { it.startsWith("http", true) }
        if (links.isEmpty()) {
            status.text = "هیچ لینکێک لە M3U دا نەدۆزرایەوە"
            return
        }
        links.forEach { if (!history.contains(it)) history.add(it) }
        rebuildHistory()
        startTest(links.first())
    }

    private fun rebuildHistory() {
        historyBox.removeAllViews()
        history.forEach { link ->
            val b = Button(this).apply {
                text = link
                textSize = 11f
                isAllCaps = false
                setOnClickListener { startTest(link) }
            }
            historyBox.addView(b)
        }
    }

    private fun hexToBytes(hex: String): ByteArray {
        val clean = hex.trim().replace(" ", "").replace("-", "")
        if (clean.length % 2 != 0) throw IllegalArgumentException("hex درێژی جوت نییە")
        return clean.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    }

    override fun onDestroy() {
        player.release()
        super.onDestroy()
    }
}
