package com.example

import android.annotation.SuppressLint
import android.content.pm.ActivityInfo
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.example.security.TrackerBlocker
import com.example.security.UrlValidator
import java.io.ByteArrayInputStream

class WebAppActivity : ComponentActivity() {
  private var webView: WebView? = null
  private var rootContainer: FrameLayout? = null
  private var customView: View? = null
  private var customViewCallback: WebChromeClient.CustomViewCallback? = null

  private fun exitFullscreen() {
    val cv = customView ?: return
    rootContainer?.removeView(cv)
    customView = null
    webView?.visibility = View.VISIBLE
    requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    rootContainer?.let {
      WindowInsetsControllerCompat(window, it).show(WindowInsetsCompat.Type.systemBars())
    }
    try {
      customViewCallback?.onCustomViewHidden()
    } catch (_: Throwable) {}
    customViewCallback = null
  }

  @SuppressLint("SetJavaScriptEnabled")
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    val targetUrl = intent?.dataString
    if (targetUrl.isNullOrBlank() || !UrlValidator.isSafeWebUrl(targetUrl)) {
      finish()
      return
    }

    val wv = WebView(this).apply {
      layoutParams = ViewGroup.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.MATCH_PARENT
      )
      settings.apply {
        javaScriptEnabled = true
        domStorageEnabled = true
        useWideViewPort = true
        loadWithOverviewMode = true
        mediaPlaybackRequiresUserGesture = false
        javaScriptCanOpenWindowsAutomatically = false
        setSupportMultipleWindows(false)
        mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
      }
      webChromeClient = object : WebChromeClient() {
        override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
          if (view == null) {
            callback?.onCustomViewHidden()
            return
          }
          if (customView != null) {
            exitFullscreen()
          }
          customView = view
          customViewCallback = callback
          webView?.visibility = View.GONE
          rootContainer?.addView(
            view,
            FrameLayout.LayoutParams(
              ViewGroup.LayoutParams.MATCH_PARENT,
              ViewGroup.LayoutParams.MATCH_PARENT
            )
          )
          requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
          rootContainer?.let {
            val controller = WindowInsetsControllerCompat(window, it)
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
          }
        }

        override fun onHideCustomView() {
          exitFullscreen()
        }
      }
      webViewClient = object : WebViewClient() {
        override fun shouldInterceptRequest(view: WebView?, request: WebResourceRequest?): WebResourceResponse? {
          val reqUrl = request?.url?.toString() ?: return null
          val pageHost = UrlValidator.extractHost(targetUrl)
          if (TrackerBlocker.shouldBlockRequest(reqUrl, pageHost, true)) {
            return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
          }
          return null
        }

        override fun onPageFinished(view: WebView?, url: String?) {
          super.onPageFinished(view, url)
          val adCss = "ins.adsbygoogle,[data-ad],[data-ad-slot],[data-ad-client],[id^='google_ads_'],[id^='div-gpt-ad'],[class*='ad-banner'],[class*='sponsored'],iframe[src*='doubleclick'],iframe[src*='googlesyndication'],iframe[src*='adservice'],ytd-ad-slot-renderer,ytm-ad-slot-renderer,ytm-promoted-sparkles-web-renderer,ytm-companion-ad-renderer,.ytp-ad-overlay-container,.ytp-ad-message-container,.ima-ad-container,amp-ad,amp-sticky-ad{display:none!important;height:0!important;pointer-events:none!important;}"
          val js = "(function(){try{if(window.__kio_wa_ad)return;window.__kio_wa_ad=true;window.open=function(){return null;};if(/youtube\\.com|youtu\\.be/.test(location.hostname)){var sa=function(d){if(d&&typeof d==='object'){if('adPlacements'in d)d.adPlacements=[];if('playerAds'in d)d.playerAds=[];if('adSlots'in d)d.adSlots=[];}return d;};sa(window.ytInitialPlayerResponse);var op=JSON.parse;JSON.parse=function(){return sa(op.apply(this,arguments));};if(window.Response&&Response.prototype&&Response.prototype.json){var oj=Response.prototype.json;Response.prototype.json=function(){return oj.apply(this,arguments).then(sa);};}setInterval(function(){try{var p=document.querySelector('#movie_player,.html5-video-player');if(p&&(p.classList.contains('ad-showing')||p.classList.contains('ad-interrupting'))){if(typeof p.skipAd==='function')p.skipAd();var b=p.querySelectorAll('.ytp-ad-skip-button,.ytp-ad-skip-button-modern,.ytp-skip-ad-button');for(var i=0;i<b.length;i++)b[i].click();var v=p.querySelectorAll('video');for(var j=0;j<v.length;j++){v[j].muted=true;v[j].playbackRate=16.0;if(isFinite(v[j].duration)&&v[j].duration>0)v[j].currentTime=v[j].duration;}}}catch(e){}},500);}if(!document.getElementById('kio-wa-ad')){var s=document.createElement('style');s.id='kio-wa-ad';s.textContent=\"$adCss\";(document.head||document.documentElement).appendChild(s);}}catch(e){}})();"
          view?.evaluateJavascript(js, null)
        }

        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
          val url = request?.url?.toString() ?: return false
          return !UrlValidator.isSafeWebUrl(url) || TrackerBlocker.isAdOrPopunderNavigation(url)
        }
      }
      loadUrl(targetUrl)
    }
    webView = wv
    androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, true)
    val container = FrameLayout(this).apply {
      layoutParams = ViewGroup.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.MATCH_PARENT
      )
      setBackgroundColor(android.graphics.Color.BLACK)
      addView(wv)
    }
    rootContainer = container
    ViewCompat.setOnApplyWindowInsetsListener(container) { v, windowInsets ->
      val bars = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars())
      v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
      WindowInsetsCompat.CONSUMED
    }
    setContentView(container)

    onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
      override fun handleOnBackPressed() {
        if (customView != null) {
          exitFullscreen()
          return
        }
        val current = webView
        if (current != null && current.canGoBack()) {
          current.goBack()
        } else {
          finish()
        }
      }
    })
  }

  override fun onDestroy() {
    webView?.destroy()
    webView = null
    super.onDestroy()
  }
}
