package com.zinalili.screenshotstripper

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.ValueCallback
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.core.content.FileProvider
import androidx.webkit.WebViewAssetLoader
import com.awxkee.jxlcoder.JxlCoder
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream

class MainActivity : Activity() {

    private lateinit var webView: WebView
    private var filePathCallback: ValueCallback<Array<Uri>>? = null
    private var pendingSharedJson: String? = null
    private var pageReady = false

    companion object {
        private const val FILE_CHOOSER_REQ = 1001
        private const val APP_URL = "https://appassets.androidplatform.net/assets/index.html"
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val assetLoader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()

        webView = WebView(this).apply {
            setBackgroundColor(0xFF090D16.toInt())
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.builtInZoomControls = false
            settings.displayZoomControls = false

            addJavascriptInterface(AndroidBridge(), "AndroidBridge")

            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(
                    view: WebView,
                    request: WebResourceRequest
                ): WebResourceResponse? {
                    return assetLoader.shouldInterceptRequest(request.url)
                }

                override fun onPageFinished(view: WebView, url: String) {
                    pageReady = true
                    if (pendingSharedJson != null) {
                        view.evaluateJavascript(
                            "window.__loadNativeSharedImage && window.__loadNativeSharedImage();",
                            null
                        )
                    }
                }
            }

            webChromeClient = object : android.webkit.WebChromeClient() {
                override fun onShowFileChooser(
                    view: WebView,
                    callback: ValueCallback<Array<Uri>>,
                    params: FileChooserParams
                ): Boolean {
                    filePathCallback?.onReceiveValue(null)
                    filePathCallback = callback
                    val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
                        addCategory(Intent.CATEGORY_OPENABLE)
                        type = "*/*"
                        putExtra(
                            Intent.EXTRA_MIME_TYPES,
                            arrayOf("image/*", "image/jxl", "application/octet-stream")
                        )
                    }
                    return try {
                        startActivityForResult(
                            Intent.createChooser(intent, "Pick Screenshot"),
                            FILE_CHOOSER_REQ
                        )
                        true
                    } catch (_: Exception) {
                        filePathCallback = null
                        false
                    }
                }
            }
        }

        setContentView(webView)
        handleIncomingIntent(intent)
        webView.loadUrl(APP_URL)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
        if (pageReady && pendingSharedJson != null) {
            webView.evaluateJavascript(
                "window.__loadNativeSharedImage && window.__loadNativeSharedImage();",
                null
            )
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == FILE_CHOOSER_REQ) {
            val uri = if (resultCode == RESULT_OK) data?.data else null
            filePathCallback?.onReceiveValue(if (uri != null) arrayOf(uri) else null)
            filePathCallback = null
        }
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        val uri: Uri? = when (intent.action) {
            Intent.ACTION_SEND -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
            }
            Intent.ACTION_VIEW -> intent.data
            else -> null
        }

        if (uri == null) return

        try {
            val rawBytes = contentResolver.openInputStream(uri)?.use { it.readBytes() }
                ?: run {
                    pendingSharedJson = JSONObject().put("error", "Could not read shared file stream.").toString()
                    return
                }

            val detectedMime = sniffMime(rawBytes, intent.type ?: "")
            val finalBytes: ByteArray
            val finalMime: String

            if (detectedMime == "image/jxl") {
                val bitmap: Bitmap = JxlCoder.decode(rawBytes)
                val out = ByteArrayOutputStream()
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                bitmap.recycle()
                finalBytes = out.toByteArray()
                finalMime = "image/png"
            } else {
                finalBytes = rawBytes
                finalMime = if (detectedMime.startsWith("image/")) detectedMime else "image/png"
            }

            pendingSharedJson = JSONObject()
                .put("base64", Base64.encodeToString(finalBytes, Base64.NO_WRAP))
                .put("mimeType", finalMime)
                .toString()
        } catch (e: Exception) {
            pendingSharedJson = JSONObject()
                .put("error", "Failed to open image: ${e.message ?: "unknown error"}")
                .toString()
        }
    }

    private fun sniffMime(b: ByteArray, fallback: String): String {
        if (b.size >= 8 &&
            b[0] == 0x89.toByte() && b[1] == 0x50.toByte() &&
            b[2] == 0x4E.toByte() && b[3] == 0x47.toByte()
        ) return "image/png"
        if (b.size >= 3 &&
            b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte() && b[2] == 0xFF.toByte()
        ) return "image/jpeg"
        if (b.size >= 6 && b[0] == 'G'.code.toByte() && b[1] == 'I'.code.toByte() && b[2] == 'F'.code.toByte()) {
            return "image/gif"
        }
        if (b.size >= 12 &&
            b[0] == 'R'.code.toByte() && b[1] == 'I'.code.toByte() && b[2] == 'F'.code.toByte() && b[3] == 'F'.code.toByte() &&
            b[8] == 'W'.code.toByte() && b[9] == 'E'.code.toByte() && b[10] == 'B'.code.toByte() && b[11] == 'P'.code.toByte()
        ) return "image/webp"
        // JPEG XL container: 00 00 00 0C 4A 58 4C 20
        if (b.size >= 12 &&
            b[0] == 0x00.toByte() && b[1] == 0x00.toByte() && b[2] == 0x00.toByte() && b[3] == 0x0C.toByte() &&
            b[4] == 0x4A.toByte() && b[5] == 0x58.toByte() && b[6] == 0x4C.toByte() && b[7] == 0x20.toByte()
        ) return "image/jxl"
        // JPEG XL codestream: FF 0A
        if (b.size >= 2 && b[0] == 0xFF.toByte() && b[1] == 0x0A.toByte()) {
            return "image/jxl"
        }
        if (b.size >= 2 && b[0] == 'B'.code.toByte() && b[1] == 'M'.code.toByte()) {
            return "image/bmp"
        }
        if (b.size >= 12 && b[4] == 'f'.code.toByte() && b[5] == 't'.code.toByte() && b[6] == 'y'.code.toByte() && b[7] == 'p'.code.toByte()) {
            val brand = String(b, 8, 4).lowercase()
            if (brand == "avif" || brand == "avis") return "image/avif"
        }
        return fallback
    }

    private fun decodeDataUrl(dataUrl: String): ByteArray {
        val comma = dataUrl.indexOf(',')
        val raw = if (comma >= 0) dataUrl.substring(comma + 1) else dataUrl
        return Base64.decode(raw, Base64.DEFAULT)
    }

    inner class AndroidBridge {
        @JavascriptInterface
        fun consumePendingImage(): String {
            val out = pendingSharedJson ?: ""
            pendingSharedJson = null
            return out
        }

        @JavascriptInterface
        fun decodeJxlBase64(jxlBase64: String): String {
            return try {
                val raw = Base64.decode(jxlBase64, Base64.DEFAULT)
                val bitmap = JxlCoder.decode(raw)
                val out = ByteArrayOutputStream()
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                bitmap.recycle()
                Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
            } catch (_: Exception) {
                ""
            }
        }

        @JavascriptInterface
        fun sharePng(dataUrl: String, fileName: String): Boolean {
            return try {
                val bytes = decodeDataUrl(dataUrl)
                val dir = File(cacheDir, "shared").apply { mkdirs() }
                val file = File(dir, fileName.ifBlank { "screenshot.png" })
                FileOutputStream(file).use { it.write(bytes) }
                val uri = FileProvider.getUriForFile(
                    this@MainActivity,
                    "$packageName.fileprovider",
                    file
                )
                val share = Intent(Intent.ACTION_SEND).apply {
                    type = "image/png"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                startActivity(Intent.createChooser(share, "Share Edited Screenshot"))
                true
            } catch (_: Exception) {
                false
            }
        }

        @JavascriptInterface
        fun savePng(dataUrl: String, fileName: String): Boolean {
            return try {
                val bytes = decodeDataUrl(dataUrl)
                val name = fileName.ifBlank { "screenshot-${System.currentTimeMillis()}.png" }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val values = ContentValues().apply {
                        put(MediaStore.Images.Media.DISPLAY_NAME, name)
                        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                        put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/ScreenshotStripper")
                    }
                    val uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                        ?: return false
                    contentResolver.openOutputStream(uri)?.use { it.write(bytes) } ?: return false
                } else {
                    @Suppress("DEPRECATION")
                    val dir = File(
                        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
                        "ScreenshotStripper"
                    ).apply { mkdirs() }
                    FileOutputStream(File(dir, name)).use { it.write(bytes) }
                }
                true
            } catch (_: Exception) {
                false
            }
        }
    }
}
