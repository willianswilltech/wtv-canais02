package com.wtv.canais

import android.annotation.SuppressLint
import android.os.Bundle
import android.view.View
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.appcompat.app.AppCompatActivity
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.webkit.WebViewAssetLoader
import com.wtv.canais.ui.PlayerHelper

class TrailerActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_YT_ID = "extra_yt_id"
        const val EXTRA_VIDEO_URL = "extra_video_url"
    }

    private var player: ExoPlayer? = null
    private lateinit var webView: WebView

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_trailer)

        webView = findViewById(R.id.trailer_webview)
        val playerView = findViewById<PlayerView>(R.id.trailer_player_view)
        findViewById<View>(R.id.trailer_close_btn).setOnClickListener { finish() }

        val ytId = intent.getStringExtra(EXTRA_YT_ID)
        val videoUrl = intent.getStringExtra(EXTRA_VIDEO_URL)

        if (!ytId.isNullOrBlank()) {
            val loader = WebViewAssetLoader.Builder()
                .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
                .build()
            webView.settings.javaScriptEnabled = true
            webView.settings.mediaPlaybackRequiresUserGesture = false
            webView.settings.domStorageEnabled = true
            webView.settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            webView.addJavascriptInterface(object {
                @JavascriptInterface fun onReady() = Unit
                @JavascriptInterface fun onEnded() = runOnUiThread { finish() }
                @JavascriptInterface fun onError(code: Int) {
                    if (!videoUrl.isNullOrBlank()) {
                        runOnUiThread { fallbackToMp4(playerView, videoUrl) }
                    }
                }
            }, "WtvTrailer")
            webView.webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(view: WebView, req: WebResourceRequest): WebResourceResponse? =
                    loader.shouldInterceptRequest(req.url)
            }
            webView.loadUrl("https://appassets.androidplatform.net/assets/trailer_player.html?v=$ytId")
        } else if (!videoUrl.isNullOrBlank()) {
            fallbackToMp4(playerView, videoUrl)
        } else {
            finish()
        }
    }

    private fun fallbackToMp4(playerView: PlayerView, url: String) {
        webView.visibility = View.GONE
        playerView.visibility = View.VISIBLE
        val exo = PlayerHelper.buildPlayer(this)
        playerView.player = exo
        player = exo
        PlayerHelper.playUrl(exo, url)
    }

    override fun onDestroy() {
        super.onDestroy()
        webView.destroy()
        player?.release()
        player = null
    }
}
