package com.wtv.canais.boot

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.wtv.canais.ActivationActivity
import com.wtv.canais.MainActivity
import com.wtv.canais.R
import com.wtv.canais.data.DataRepository
import com.wtv.canais.data.SessionStore
import com.wtv.canais.profiles.ProfileGateActivity
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class BootActivity : AppCompatActivity() {
    private lateinit var progress: ProgressBar
    private lateinit var statusText: TextView
    private lateinit var loadingBox: View
    private lateinit var errorBox: View
    private lateinit var errorText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_boot)

        findViewById<TextView>(R.id.boot_brand_title).text = SessionStore.brandName
        progress = findViewById(R.id.boot_progress)
        statusText = findViewById(R.id.boot_status)
        loadingBox = findViewById(R.id.boot_loading)
        errorBox = findViewById(R.id.boot_error_box)
        errorText = findViewById(R.id.boot_error_text)

        findViewById<View>(R.id.boot_retry_btn).setOnClickListener { startBoot() }
        startBoot()
    }

    private fun startBoot() {
        loadingBox.visibility = View.VISIBLE
        errorBox.visibility = View.GONE
        lifecycleScope.launch {
            progress.progress = 20
            statusText.text = "Carregando configuração…"
            delay(250)

            progress.progress = 55
            statusText.text = "Carregando canais..."
            val res = DataRepository.loadActiveSource()

            progress.progress = 90
            statusText.text = "Preparando interface…"
            delay(220)
            progress.progress = 100

            if (res.isFailure && DataRepository.channels.isEmpty()) {
                loadingBox.visibility = View.GONE
                errorBox.visibility = View.VISIBLE
                errorText.text = DataRepository.lastLoadError ?: "Sem conexão com o servidor."
                return@launch
            }

            val next = when {
                !SessionStore.isActivated -> Intent(this@BootActivity, ActivationActivity::class.java)
                SessionStore.getProfiles().size > 1 -> Intent(this@BootActivity, ProfileGateActivity::class.java)
                else -> Intent(this@BootActivity, MainActivity::class.java)
            }
            startActivity(next)
            finish()
        }
    }
}
