package com.syariflab.codepreview

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.webkit.JavascriptInterface
import android.webkit.MimeTypeMap
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import android.view.ViewGroup
import androidx.documentfile.provider.DocumentFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.InputStream

class MainActivity : Activity() {
    private lateinit var webView: WebView
    @Volatile private var projectTreeUri: Uri? = null

    companion object {
        private const val REQUEST_PROJECT_FOLDER = 4101
        private const val PREFS = "codepreview_preferences"
        private const val KEY_PROJECT_URI = "project_tree_uri"
        private const val PROJECT_HOST = "codepreview.local"
    }

    @Suppress("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.statusBarColor = android.graphics.Color.rgb(10, 11, 17)
        window.navigationBarColor = android.graphics.Color.rgb(10, 11, 17)

        projectTreeUri = getPreferences(MODE_PRIVATE)
            .getString(KEY_PROJECT_URI, null)?.let(Uri::parse)

        webView = WebView(this).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.javaScriptCanOpenWindowsAutomatically = false
            webChromeClient = WebChromeClient()
            webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(
                    view: WebView?,
                    request: WebResourceRequest?
                ): WebResourceResponse? {
                    val requestUri = request?.url ?: return null
                    if (requestUri.host != PROJECT_HOST ||
                        requestUri.path?.startsWith("/project/") != true
                    ) return null
                    return serveProjectFile(requestUri)
                }

                @Suppress("DEPRECATION")
                override fun shouldInterceptRequest(
                    view: WebView?,
                    url: String?
                ): WebResourceResponse? {
                    val requestUri = runCatching { Uri.parse(url ?: return null) }.getOrNull()
                        ?: return null
                    if (requestUri.host != PROJECT_HOST ||
                        requestUri.path?.startsWith("/project/") != true
                    ) return null
                    return serveProjectFile(requestUri)
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    loadSavedProjectIntoPage()
                }
            }
            addJavascriptInterface(ProjectPickerBridge(), "CodePreviewBridge")
            setBackgroundColor(android.graphics.Color.rgb(10, 11, 17))
        }

        setContentView(webView)
        webView.loadUrl("file:///android_asset/index.html")
    }

    private inner class ProjectPickerBridge {
        @JavascriptInterface
        fun chooseFolder() {
            runOnUiThread {
                val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
                    addFlags(
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or
                            Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                            Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
                    )
                }
                @Suppress("DEPRECATION")
                startActivityForResult(intent, REQUEST_PROJECT_FOLDER)
            }
        }
    }

    @Deprecated("Deprecated in Android API, retained for broad device compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_PROJECT_FOLDER || resultCode != RESULT_OK) return

        val treeUri = data?.data ?: return
        val grantedFlags = (data.flags and
            (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION))
        runCatching {
            contentResolver.takePersistableUriPermission(treeUri, grantedFlags)
        }
        projectTreeUri = treeUri
        getPreferences(MODE_PRIVATE).edit()
            .putString(KEY_PROJECT_URI, treeUri.toString())
            .apply()

        deliverProjectToPage(treeUri)
    }

    private fun loadSavedProjectIntoPage() {
        val savedUri = projectTreeUri ?: return
        deliverProjectToPage(savedUri)
    }

    private fun deliverProjectToPage(treeUri: Uri) {
        val payload = readProject(treeUri).toString()
        webView.post {
            webView.evaluateJavascript(
                "window.CodePreview && window.CodePreview.onProjectOpened($payload);",
                null
            )
        }
    }

    private fun readProject(treeUri: Uri): JSONObject {
        val result = JSONObject()
        return try {
            val root = DocumentFile.fromTreeUri(this, treeUri)
                ?: return result.put("ok", false).put("error", "Folder tidak dapat dibuka.")

            val entries = JSONArray()
            root.listFiles()
                .sortedWith(compareBy<DocumentFile>({ !it.isDirectory }, { it.name?.lowercase() ?: "" }))
                .forEach { file ->
                    entries.put(
                        JSONObject()
                            .put("name", file.name ?: "Tanpa nama")
                            .put("directory", file.isDirectory)
                    )
                }

            val indexFile = root.listFiles().firstOrNull {
                it.isFile && it.name.equals("index.html", ignoreCase = true)
            } ?: return result
                .put("ok", false)
                .put("folder", root.name ?: "Project")
                .put("error", "File index.html tidak ditemukan di folder utama proyek.")

            val html = contentResolver.openInputStream(indexFile.uri)
                ?.bufferedReader(Charsets.UTF_8)
                ?.use { it.readText() }
                ?: return result.put("ok", false).put("error", "index.html tidak dapat dibaca.")

            result
                .put("ok", true)
                .put("folder", root.name ?: "Project")
                .put("entry", indexFile.name ?: "index.html")
                .put("html", html)
                .put("files", entries)
        } catch (error: Exception) {
            result.put("ok", false)
                .put("error", error.localizedMessage ?: "Gagal membaca folder proyek.")
        }
    }

    private fun serveProjectFile(requestUri: Uri): WebResourceResponse {
        val relativePath = Uri.decode(requestUri.path.orEmpty())
            .removePrefix("/project/")
        val segments = relativePath.split("/")
            .filter { it.isNotBlank() }

        if (segments.isEmpty() || segments.any { it == "." || it == ".." || it.contains('\\') }) {
            return notFoundResponse()
        }

        val rootUri = projectTreeUri ?: return notFoundResponse()
        return try {
            var document = DocumentFile.fromTreeUri(this, rootUri) ?: return notFoundResponse()
            for (segment in segments) {
                document = document.findFile(segment) ?: return notFoundResponse()
            }
            if (!document.isFile) return notFoundResponse()

            val stream: InputStream = contentResolver.openInputStream(document.uri)
                ?: return notFoundResponse()
            val extension = document.name?.substringAfterLast('.', "")?.lowercase().orEmpty()
            val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension)
                ?: when (extension) {
                    "js", "mjs" -> "text/javascript"
                    "json" -> "application/json"
                    "svg" -> "image/svg+xml"
                    "html", "htm" -> "text/html"
                    "css" -> "text/css"
                    else -> "application/octet-stream"
                }
            val charset = if (
                mime.startsWith("text/") || mime.contains("javascript") ||
                mime.contains("json") || mime.contains("xml")
            ) "UTF-8" else null

            WebResourceResponse(mime, charset, stream)
        } catch (_: Exception) {
            notFoundResponse()
        }
    }

    private fun notFoundResponse(): WebResourceResponse {
        return WebResourceResponse(
            "text/plain",
            "UTF-8",
            404,
            "Not Found",
            emptyMap(),
            ByteArrayInputStream("Project asset not found".toByteArray())
        )
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (::webView.isInitialized && webView.canGoBack()) webView.goBack()
        else super.onBackPressed()
    }
}
