package com.webtv.app

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.appcompat.app.AppCompatActivity

/** Imagen de inicio; luego abre directamente la página configurada. */
class SplashActivity : AppCompatActivity() {

    private val handler = Handler(Looper.getMainLooper())
    private val openBrowser = Runnable {
        startActivity(Intent(this, BrowserActivity::class.java).putExtra("url", Store(this).startUrl).putExtra("auto", true))
        finish()
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_splash)
        handler.postDelayed(openBrowser, 1800)
    }

    override fun onDestroy() {
        handler.removeCallbacks(openBrowser)
        super.onDestroy()
    }
}
