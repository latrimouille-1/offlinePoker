package offlinepoker.app

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.ServiceConnection
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.provider.Settings
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.widget.Toast

/** Shows the host's page. The game itself runs in [GameService], and the interface is a web page. */
class MainActivity : Activity() {
    private lateinit var webView: WebView

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            val url = (binder as GameService.LocalBinder).hostUrl
            if (url != null) webView.loadUrl(url)
            else Toast.makeText(this@MainActivity, R.string.start_failed, Toast.LENGTH_LONG).show()
        }

        override fun onServiceDisconnected(name: ComponentName) = Unit
    }

    private val closedReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = finishAndRemoveTask()
    }

    @SuppressLint("SetJavaScriptEnabled", "UnspecifiedRegisterReceiverFlag")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        webView = WebView(this).apply {
            setBackgroundColor(getColor(R.color.felt))
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            // Without a chrome client, JavaScript confirmation dialogs never appear.
            webChromeClient = WebChromeClient()
            addJavascriptInterface(HostBridge(), "AndroidHost")
        }
        setContentView(webView)

        val filter = IntentFilter(GameService.ACTION_CLOSED)
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(closedReceiver, filter, RECEIVER_NOT_EXPORTED)
        else registerReceiver(closedReceiver, filter)

        val service = Intent(this, GameService::class.java)
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(service) else startService(service)
        bindService(service, connection, BIND_AUTO_CREATE)
    }

    override fun onDestroy() {
        unregisterReceiver(closedReceiver)
        unbindService(connection)
        webView.destroy()
        super.onDestroy()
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
