package io.github.alphanusa.jentera

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.browser.customtabs.CustomTabsIntent
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val model: AppModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Another app's overlay must not trick the user into pressing Izinkan.
        window.decorView.filterTouchesWhenObscured = true
        if (savedInstanceState == null) model.onIntent(intent)
        lifecycleScope.launch {
            model.browser.filterNotNull().collect { address ->
                model.browser.value = null
                openBrowser(address)
            }
        }
        setContent { JenteraTheme { Root(model) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        model.onIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        model.visible.value = true
    }

    override fun onStop() {
        super.onStop()
        model.visible.value = false
    }

    /** A focused terminal takes every key, but the back button always goes back. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode != KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(event)
        if (event.action == KeyEvent.ACTION_UP && !event.isCanceled) onBackPressedDispatcher.onBackPressed()
        return true
    }

    private fun openBrowser(address: String) {
        try {
            CustomTabsIntent.Builder().build().launchUrl(this, Uri.parse(address))
        } catch (_: ActivityNotFoundException) {
            model.notice = Outcome("HP ini tidak punya browser. Pasang satu, lalu coba lagi.", failed = true)
        }
    }
}
