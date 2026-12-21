package offlinepoker.app

import android.Manifest
import android.annotation.SuppressLint
import android.annotation.TargetApi
import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.provider.Settings
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast

/** Shows the host's page. The game itself runs in [GameService], and the interface is a web page. */
class MainActivity : Activity() {
    private lateinit var webView: WebView

    @Volatile
    private var hotspot: LocalHotspot? = null
    private var hostUrl: String? = null

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            val service = binder as GameService.LocalBinder
            hotspot = service.hotspot
            hostUrl = service.hostUrl
            val url = hostUrl
            if (url != null) webView.loadUrl(url)
            else Toast.makeText(this@MainActivity, R.string.start_failed, Toast.LENGTH_LONG).show()
        }

        override fun onServiceDisconnected(name: ComponentName) = Unit
    }

    private val closedReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = finishAndRemoveTask()
    }

    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        showWebView()

        val filter = IntentFilter(GameService.ACTION_CLOSED)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(closedReceiver, filter, RECEIVER_NOT_EXPORTED)
        else registerReceiver(closedReceiver, filter)

        val service = Intent(this, GameService::class.java)
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(service) else startService(service)
        bindService(service, connection, BIND_AUTO_CREATE)
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun showWebView() {
        webView = WebView(this).apply {
            setBackgroundColor(getColor(R.color.felt))
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            // Without a chrome client, JavaScript confirmation dialogs never appear.
            webChromeClient = WebChromeClient()
            webViewClient = PageClient()
            addJavascriptInterface(HostBridge(), "AndroidHost")
        }
        setContentView(webView)
    }

    private inner class PageClient : WebViewClient() {
        /**
         * Android may kill the page's process to free memory. Unless this returns true, it then kills
         * the app too, and the game with it. The game is in the service, so a new page resumes it.
         */
        @TargetApi(26)
        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            if (view === webView) {
                showWebView()
                hostUrl?.let(webView::loadUrl)
            }
            view.destroy()
            return true
        }
    }

    override fun onDestroy() {
        unregisterReceiver(closedReceiver)
        unbindService(connection)
        webView.destroy()
        super.onDestroy()
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        // An empty result means that the request was interrupted.
        if (results.firstOrNull() == PackageManager.PERMISSION_GRANTED) hotspot?.start()
        else hotspot?.permissionDenied()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        AlertDialog.Builder(this)
            .setTitle(R.string.quit_title)
            .setMessage(R.string.quit_message)
            .setPositiveButton(R.string.quit_confirm) { _, _ ->
                stopService(Intent(this, GameService::class.java))
                finishAndRemoveTask()
            }
            .setNegativeButton(R.string.quit_cancel, null)
            .show()
    }

    /** Called by the web page. */
    private inner class HostBridge {
        @JavascriptInterface
        fun hotspot(): String? = hotspot?.description

        @JavascriptInterface
        fun startHotspot() = runOnUiThread {
            if (checkSelfPermission(LocalHotspot.permission) == PackageManager.PERMISSION_GRANTED) hotspot?.start()
            // Android 12 only grants the precise location together with the approximate one.
            else if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(LocalHotspot.permission), 1)
            else requestPermissions(
                arrayOf(LocalHotspot.permission, Manifest.permission.ACCESS_COARSE_LOCATION), 1,
            )
        }

        @JavascriptInterface
        fun openLocationSettings() = runOnUiThread { startActivity(Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)) }

        @JavascriptInterface
        fun openNetworkSettings() = runOnUiThread {
            // The hotspot screen has no official intent, but this one works on most phones.
            val hotspot = Intent().setClassName("com.android.settings", "com.android.settings.TetherSettings")
            try {
                startActivity(hotspot)
            } catch (e: ActivityNotFoundException) {
                startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS))
            } catch (e: SecurityException) {
                startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS))
            }
        }
    }
}
