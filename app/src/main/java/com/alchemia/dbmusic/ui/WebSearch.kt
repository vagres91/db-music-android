package com.alchemia.dbmusic.ui

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.OpenInBrowser
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.alchemia.dbmusic.L
import android.content.Intent

@Composable
fun WebSearchScreen() {
    var webView by remember { mutableStateOf<WebView?>(null) }
    var title by remember { mutableStateOf("MP3 İndir Dur") }
    var canGoBack by remember { mutableStateOf(false) }

    BackHandler(enabled = canGoBack) { webView?.goBack() }

    Column(Modifier.fillMaxSize().background(T.bg)) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { if (canGoBack) webView?.goBack() else Nav.pop() }) {
                Icon(Icons.Rounded.ArrowBack, contentDescription = L("Back"), tint = T.text)
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = dm(16f, W7), color = T.text, maxLines = 1)
                Text("Downloads save to Music", style = dm(11f), color = T.muted)
            }
            IconButton(onClick = { webView?.reload() }) {
                Icon(Icons.Rounded.Refresh, contentDescription = L("Reload"), tint = T.text)
            }
            IconButton(onClick = {
                runCatching {
                    val i = Intent(Intent.ACTION_VIEW, Uri.parse(webView?.url ?: "https://www.mp3indirdur.com.tr/"))
                    webView?.context?.startActivity(i)
                }
            }) {
                Icon(Icons.Rounded.OpenInBrowser, contentDescription = L("Open in browser"), tint = T.text)
            }
        }
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { context ->
                WebView(context).apply {
                    webView = this
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.loadsImagesAutomatically = true
                    settings.javaScriptCanOpenWindowsAutomatically = false
                    settings.setSupportMultipleWindows(false)
                    CookieManager.getInstance().setAcceptCookie(true)
                    webChromeClient = object : WebChromeClient() {
                        override fun onReceivedTitle(view: WebView?, pageTitle: String?) {
                            title = pageTitle?.take(70)?.ifBlank { "MP3 İndir Dur" } ?: "MP3 İndir Dur"
                        }
                    }
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                            val uri = request.url
                            if (uri.scheme == "http" || uri.scheme == "https") return false
                            return true
                        }
                        override fun onPageFinished(view: WebView?, url: String?) {
                            canGoBack = view?.canGoBack() == true
                        }
                    }
                    setDownloadListener(DownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
                        runCatching {
                            val fileName = android.webkit.URLUtil.guessFileName(url, contentDisposition, mimeType)
                            val request = DownloadManager.Request(Uri.parse(url))
                                .addRequestHeader("Cookie", CookieManager.getInstance().getCookie(url).orEmpty())
                                .addRequestHeader("User-Agent", userAgent.orEmpty())
                                .setMimeType(mimeType)
                                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                                .setTitle(fileName)
                                // Keep downloads inside DB Music's app-specific Music folder.
                                .setDestinationInExternalFilesDir(context, android.os.Environment.DIRECTORY_MUSIC, fileName)
                                .allowScanningByMediaScanner()
                            val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                            manager.enqueue(request)
                            Toast.makeText(context, L("Download started") + " · DB Music/Music", Toast.LENGTH_SHORT).show()
                        }.onFailure {
                            Toast.makeText(context, L("Could not start download"), Toast.LENGTH_SHORT).show()
                        }
                    })
                    loadUrl("https://www.mp3indirdur.com.tr/")
                }
            },
            update = { webView = it },
            onRelease = { it.stopLoading(); it.destroy(); webView = null },
        )
    }
}
