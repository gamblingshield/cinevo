package fr.cinevo.tv

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.WebChromeClient
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.TextView

class TrailerActivity : Activity() {
    private var webView: WebView? = null

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        window.decorView.keepScreenOn = true
        val rawUrl = intent.getStringExtra("url").orEmpty()
        val title = intent.getStringExtra("title").orEmpty().ifBlank { "Bande-annonce" }
        val ytId = extractYoutubeId(rawUrl)

        val root = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
        }

        val wv = WebView(this).apply {
            keepScreenOn = true
            setBackgroundColor(Color.BLACK)
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.useWideViewPort = true
            settings.loadWithOverviewMode = true
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            settings.mediaPlaybackRequiresUserGesture = false
            settings.userAgentString =
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
            webChromeClient = object : WebChromeClient() {
                override fun getDefaultVideoPoster(): Bitmap {
                    return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
                }
            }
            webViewClient = WebViewClient()
            if (ytId != null) {
                loadDataWithBaseURL(
                    "https://gamblingshield.github.io/cinevo/",
                    youtubeHtml(ytId),
                    "text/html",
                    "utf-8",
                    null
                )
            } else {
                loadUrl(rawUrl, mapOf("Referer" to "https://gamblingshield.github.io/cinevo/"))
            }
        }
        webView = wv
        root.addView(
            wv,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        )

        val topBar = FrameLayout(this).apply {
            setPadding(40, 28, 40, 20)
        }
        val backBtn = Button(this).apply {
            text = "← Fermer la bande-annonce  •  $title"
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#CCE50914"))
            setPadding(28, 14, 28, 14)
            isFocusable = true
            setOnClickListener { finish() }
        }
        topBar.addView(
            backBtn,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.START or Gravity.TOP)
        )
        root.addView(
            topBar,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP)
        )

        setContentView(root)
        backBtn.requestFocus()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            finish()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onDestroy() {
        webView?.apply {
            stopLoading()
            loadUrl("about:blank")
            destroy()
        }
        webView = null
        super.onDestroy()
    }

    private fun extractYoutubeId(rawUrl: String): String? {
        val embedMatch = Regex("youtube\\.com/embed/([A-Za-z0-9_-]{6,})").find(rawUrl)
        if (embedMatch != null) return embedMatch.groupValues[1]
        val watchMatch = Regex("[?&]v=([A-Za-z0-9_-]{6,})").find(rawUrl)
        if (watchMatch != null) return watchMatch.groupValues[1]
        val shortMatch = Regex("youtu\\.be/([A-Za-z0-9_-]{6,})").find(rawUrl)
        if (shortMatch != null) return shortMatch.groupValues[1]
        return null
    }

    private fun youtubeHtml(videoId: String): String {
        return """
            <!DOCTYPE html>
            <html>
            <head>
            <meta name="viewport" content="width=device-width, initial-scale=1.0">
            <style>html,body,#player{margin:0;padding:0;width:100%;height:100%;background:#000;overflow:hidden;}</style>
            </head>
            <body>
            <div id="player"></div>
            <script src="https://www.youtube.com/iframe_api"></script>
            <script>
            function onYouTubeIframeAPIReady() {
              new YT.Player('player', {
                videoId: '$videoId',
                playerVars: {
                  autoplay: 1,
                  mute: 0,
                  controls: 1,
                  playsinline: 1,
                  rel: 0,
                  modestbranding: 1,
                  origin: 'https://gamblingshield.github.io'
                },
                events: {
                  onReady: function(e) { e.target.playVideo(); },
                  onError: function() { window.location.href = 'https://m.youtube.com/watch?v=$videoId'; }
                }
              });
            }
            </script>
            </body>
            </html>
        """.trimIndent()
    }
}
