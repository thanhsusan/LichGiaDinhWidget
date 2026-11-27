package com.lichgiadinh.widget.ui

import android.content.Intent
import android.graphics.BitmapFactory
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import com.lichgiadinh.widget.R
import com.lichgiadinh.widget.core.ImageFrameHelper

class QrOverlayActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_qr_overlay)

        // Boost window brightness so QR codes scan immediately without manual adjustment
        window.attributes = window.attributes.apply {
            screenBrightness = 0.95f
        }

        val ivFeatured = findViewById<ImageView>(R.id.iv_qr_full)
        val tvEmpty = findViewById<TextView>(R.id.tv_qr_empty)
        val file = ImageFrameHelper.getFeaturedFile(this)
        if (file.exists()) {
            val bmp = BitmapFactory.decodeFile(file.absolutePath)
            if (bmp != null) {
                ivFeatured.setImageBitmap(bmp)
                ivFeatured.visibility = View.VISIBLE
                tvEmpty.visibility = View.GONE
            }
        } else {
            ivFeatured.visibility = View.GONE
            tvEmpty.visibility = View.VISIBLE
        }

        val backdrop = findViewById<View>(R.id.overlay_backdrop)
        val bLeft = backdrop.paddingLeft
        val bTop = backdrop.paddingTop
        val bRight = backdrop.paddingRight
        val bBottom = backdrop.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(backdrop) { v, windowInsets ->
            val bars = windowInsets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            v.setPadding(bLeft + bars.left, bTop + bars.top, bRight + bars.right, bBottom + bars.bottom)
            windowInsets
        }

        backdrop.setOnClickListener { finish() }
        findViewById<Button>(R.id.btn_close_qr).setOnClickListener { finish() }
        findViewById<Button>(R.id.btn_edit_qr).setOnClickListener {
            startActivity(
                Intent(this, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra(MainActivity.EXTRA_TAB_INDEX, 3)
                }
            )
            finish()
        }
    }
}
