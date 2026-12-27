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
import android.os.Environment
import android.util.Base64
import android.webkit.JavascriptInterface
import java.io.File
import java.io.FileOutputStream

private class Mp3BlobDownloadBridge(private val context: Context) {
    @JavascriptInterface
    fun saveBlob(dataUrl: String, suggestedName: String, mimeType: String?) {
        try {
            val comma = dataUrl.indexOf(',')
            require(comma >= 0) { "Invalid blob data" }
            val bytes = Base64.decode(dataUrl.substring(comma + 1), Base64.DEFAULT)
            val safeName = suggestedName
                .substringAfterLast('/')
                .substringAfterLast('\\')
                .replace(Regex("[^A-Za-z0-9._ -]"), "_")
                .trim()
                .ifBlank { "music-${System.currentTimeMillis()}.mp3" }
            val finalName = if (safeName.contains('.')) safeName else "$safeName.mp3"
            val musicDir = context.getExternalFilesDir(Environment.DIRECTORY_MUSIC)
                ?: throw IllegalStateException("Music folder unavailable")
            if (!musicDir.exists()) musicDir.mkdirs()
            val target = File(musicDir, finalName)
            FileOutputStream(target).use { it.write(bytes) }
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                Toast.makeText(context, "İndirildi · DB Music/Music", Toast.LENGTH_LONG).show()
            }
        } catch (e: Exception) {
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                Toast.makeText(context, "İndirme kaydedilemedi: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }
}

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
                    val i = Intent(Intent.ACTION_VIEW, Uri.parse(webView?.url ?: "https://www.mp3indirdur.pro/"))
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
                    addJavascriptInterface(Mp3BlobDownloadBridge(context), "Mp3BlobBridge")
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
                            // Some download pages generate a blob: URL in JavaScript.
                            // Android DownloadManager cannot fetch blob: URLs, so save the
                            // blob bytes through the app bridge into the app Music folder.
                            view?.evaluateJavascript("""(function() {
                                if (window.__dbMusicBlobHook) return;
                                window.__dbMusicBlobHook = true;
                                document.addEventListener('click', function(event) {
                                    var link = event.target && event.target.closest ? event.target.closest('a') : null;
                                    if (!link) return;
                                    var href = link.href || '';
                                    if (!href.startsWith('blob:')) return;
                                    event.preventDefault();
                                    event.stopImmediatePropagation();
                                    fetch(href).then(function(response) { return response.blob(); }).then(function(blob) {
                                        var reader = new FileReader();
                                        reader.onloadend = function() {
                                            var data = reader.result || '';
                                            window.Mp3BlobBridge.saveBlob(String(data), link.getAttribute('download') || 'music.mp3', blob.type || 'audio/mpeg');
                                        };
                                        reader.readAsDataURL(blob);
                                    }).catch(function(error) { console.error('Blob download failed', error); });
                                }, true);
                            })();""", null)
                        }
                    }
                    setDownloadListener(DownloadListener { url, userAgent, contentDisposition, mimeType, _ ->
                        runCatching {
                            val downloadUri = Uri.parse(url)
                            require(downloadUri.scheme == "http" || downloadUri.scheme == "https") {
                                "Bu indirme türü doğrudan URL değil; sayfadaki indirme düğmesini tekrar deneyin."
                            }
                            val fileName = android.webkit.URLUtil.guessFileName(url, contentDisposition, mimeType)
                            val request = DownloadManager.Request(downloadUri)
                                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                                .setTitle(fileName)
                                .setDestinationInExternalFilesDir(context, Environment.DIRECTORY_MUSIC, fileName)
                            CookieManager.getInstance().getCookie(url)?.takeIf { it.isNotBlank() }?.let {
                                request.addRequestHeader("Cookie", it)
                            }
                            userAgent?.takeIf { it.isNotBlank() }?.let {
                                request.addRequestHeader("User-Agent", it)
                            }
                            webView?.url?.let { request.addRequestHeader("Referer", it) }
                            mimeType?.takeIf { it.isNotBlank() }?.let { request.setMimeType(it) }
                            val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
                            manager.enqueue(request)
                            Toast.makeText(context, "İndirme başlatıldı · DB Music/Music", Toast.LENGTH_SHORT).show()
                        }.onFailure {
                            Toast.makeText(context, "İndirme başlatılamadı: ${it.message}", Toast.LENGTH_LONG).show()
                        }
                    })
                    loadUrl("https://www.mp3indirdur.pro/")
                }
            },
            update = { webView = it },
            onRelease = { it.stopLoading(); it.destroy(); webView = null },
        )
    }
}
