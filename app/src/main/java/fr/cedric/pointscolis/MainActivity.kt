package fr.cedric.pointscolis

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.Base64
import android.webkit.JavascriptInterface
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import android.view.WindowInsets
import android.widget.FrameLayout
import android.webkit.GeolocationPermissions
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewAssetLoader

class MainActivity : Activity() {

    private lateinit var web: WebView
    private var geoCallback: GeolocationPermissions.Callback? = null
    private var geoOrigin: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        @Suppress("DEPRECATION")
        window.statusBarColor = Color.parseColor("#1F2A37")
        @Suppress("DEPRECATION")
        window.navigationBarColor = Color.parseColor("#1F2A37")

        web = WebView(this)
        // Conteneur sombre : la zone sous la barre d'état et la barre de navigation reste foncée
        val racine = FrameLayout(this).apply {
            setBackgroundColor(Color.parseColor("#1F2A37"))
            addView(web, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        }
        setContentView(racine)

        // Android 15+ affiche l'appli bord à bord : on décale le contenu des barres système et du clavier
        racine.setOnApplyWindowInsetsListener { v, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val b = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                val ime = insets.getInsets(WindowInsets.Type.ime())
                v.setPadding(b.left, b.top, b.right, maxOf(b.bottom, ime.bottom))
            } else {
                @Suppress("DEPRECATION")
                v.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop,
                    insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            }
            insets
        }

        // Sert les fichiers de assets/ sous une adresse https (nécessaire pour le GPS du WebView)
        val loader = WebViewAssetLoader.Builder()
            .addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this))
            .build()

        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            setGeolocationEnabled(true)
            userAgentString = "$userAgentString PointsColis/0.10"
        }
        web.addJavascriptInterface(Pont(), "Natif")

        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? =
                loader.shouldInterceptRequest(request.url)

            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val url = request.url
                if (url.host == "appassets.androidplatform.net") return false
                // Liens externes (itinéraire, Google Maps…) : ouverts dans l'appli adaptée
                ouvrirExterne(url)
                return true
            }
        }

        web.webChromeClient = object : WebChromeClient() {
            override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) {
                if (hasLocation()) {
                    callback.invoke(origin, true, false)
                } else {
                    geoOrigin = origin
                    geoCallback = callback
                    requestPermissions(
                        arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                        REQ_LOC
                    )
                }
            }
        }

        if (savedInstanceState == null) {
            web.loadUrl("https://appassets.androidplatform.net/assets/index.html")
        } else {
            web.restoreState(savedInstanceState)
        }
    }

    // Ouvre un lien dans l'appli adaptée ; si Google Maps est absent, repli sur l'itinéraire web
    private fun ouvrirExterne(url: Uri) {
        try {
            val intent = Intent(Intent.ACTION_VIEW, url)
            if (url.scheme == "google.navigation") intent.setPackage("com.google.android.apps.maps")
            if (url.scheme == "geo") {
                startActivity(Intent.createChooser(intent, "Naviguer avec…"))
            } else {
                startActivity(intent)
            }
        } catch (_: ActivityNotFoundException) {
            if (url.scheme == "google.navigation") {
                val dest = url.schemeSpecificPart.substringAfter("q=").substringBefore("&")
                val mode = if (url.schemeSpecificPart.contains("mode=w")) "walking" else "driving"
                try {
                    startActivity(Intent(Intent.ACTION_VIEW,
                        Uri.parse("https://www.google.com/maps/dir/?api=1&destination=$dest&travelmode=$mode")))
                } catch (_: ActivityNotFoundException) { }
            }
        }
    }

    // Requêtes HTTP faites par le téléphone (pas de blocage CORS du navigateur intégré)
    inner class Pont {
        @JavascriptInterface
        fun requete(id: String, methode: String, url: String, entetesJson: String, corps: String) {
            Thread {
                var code = 0
                var texte: String
                try {
                    val c = URL(url).openConnection() as HttpURLConnection
                    c.requestMethod = methode
                    c.connectTimeout = 20000
                    c.readTimeout = 30000
                    val entetes = JSONObject(entetesJson)
                    for (k in entetes.keys()) c.setRequestProperty(k, entetes.getString(k))
                    if (methode == "POST") {
                        c.doOutput = true
                        c.outputStream.use { it.write(corps.toByteArray(Charsets.UTF_8)) }
                    }
                    code = c.responseCode
                    val flux = if (code in 200..299) c.inputStream else c.errorStream
                    texte = flux?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
                    c.disconnect()
                } catch (e: Exception) {
                    texte = e.toString()
                }
                val b64 = Base64.encodeToString(texte.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
                web.post { web.evaluateJavascript("window.__reponseNative('$id',$code,'$b64')", null) }
            }.start()
        }
    }

    private fun hasLocation(): Boolean =
        checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_LOC) {
            geoCallback?.invoke(geoOrigin, hasLocation(), false)
            geoCallback = null
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        web.saveState(outState)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        // Ferme d'abord la fiche d'un point si elle est ouverte
        web.evaluateJavascript("window.handleBack ? handleBack() : false") { res ->
            if (res != "true") {
                @Suppress("DEPRECATION")
                super.onBackPressed()
            }
        }
    }

    companion object { private const val REQ_LOC = 42 }
}
