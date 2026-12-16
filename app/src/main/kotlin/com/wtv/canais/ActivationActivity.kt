package com.wtv.canais

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.wtv.canais.data.DataRepository
import com.wtv.canais.data.SessionStore
import com.wtv.canais.model.SourceMode
import com.wtv.canais.profiles.ProfileGateActivity
import kotlinx.coroutines.launch

class ActivationActivity : AppCompatActivity() {
    private var userMode = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_activation)

        findViewById<TextView>(R.id.act_brand).text = SessionStore.brandName
        val codeGroup = findViewById<View>(R.id.act_code_group)
        val userGroup = findViewById<View>(R.id.act_user_group)
        val toggleMode = findViewById<TextView>(R.id.act_toggle_mode)
        val errorView = findViewById<TextView>(R.id.act_error)

        val codeInput = findViewById<EditText>(R.id.act_code_input)
        val activateBtn = findViewById<Button>(R.id.act_activate_btn)

        val serverInput = findViewById<EditText>(R.id.act_server_input)
        val userInput = findViewById<EditText>(R.id.act_user_input)
        val passInput = findViewById<EditText>(R.id.act_pass_input)
        val loginBtn = findViewById<Button>(R.id.act_login_btn)
        val demoBtn = findViewById<View>(R.id.act_demo_btn)
        val exitBtn = findViewById<View>(R.id.act_exit_btn)

        findViewById<TextView>(R.id.act_device_info).text =
            "${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} · v${BuildConfig.VERSION_NAME}"

        toggleMode.setOnClickListener {
            userMode = !userMode
            errorView.visibility = View.GONE
            if (userMode) {
                codeGroup.visibility = View.GONE
                userGroup.visibility = View.VISIBLE
                toggleMode.text = "Possui código de ativação? Clique aqui"
                serverInput.requestFocus()
            } else {
                userGroup.visibility = View.GONE
                codeGroup.visibility = View.VISIBLE
                toggleMode.text = "Possui usuário e senha? Clique aqui"
                codeInput.requestFocus()
            }
        }

        activateBtn.setOnClickListener {
            val code = codeInput.text.toString().trim()
            if (code.length < 4) {
                errorView.text = "Insira um código válido (ou use o Modo Demo)."
                errorView.visibility = View.VISIBLE
                return@setOnClickListener
            }
            SessionStore.activationCode = code
            SessionStore.isActivated = true
            SessionStore.planLabel = "VIP"
            SessionStore.sourceMode = SourceMode.DEMO
            DataRepository.loadDemo()
            proceedToApp()
        }

        loginBtn.setOnClickListener {
            val srv = serverInput.text.toString().trim()
            val usr = userInput.text.toString().trim()
            val pwd = passInput.text.toString()

            if (srv.isNotEmpty() && (srv.endsWith(".m3u", true) || srv.endsWith(".m3u8", true) || srv.contains("type=m3u", true))) {
                SessionStore.sourceMode = SourceMode.M3U_URL
                SessionStore.m3uUrl = srv
            } else if (srv.isNotEmpty() && usr.isNotEmpty()) {
                SessionStore.sourceMode = SourceMode.XTREAM
                SessionStore.xtreamServer = srv
                SessionStore.xtreamUser = usr
                SessionStore.xtreamPass = pwd
            } else if (usr.isNotEmpty()) {
                SessionStore.sourceMode = SourceMode.DEMO
            } else {
                errorView.text = "Informe usuário e senha ou URL M3U."
                errorView.visibility = View.VISIBLE
                return@setOnClickListener
            }

            errorView.visibility = View.GONE
            loginBtn.isEnabled = false
            loginBtn.text = "Conectando…"
            lifecycleScope.launch {
                val res = DataRepository.loadActiveSource()
                loginBtn.isEnabled = true
                loginBtn.text = "Entrar"
                if (res.isSuccess) {
                    SessionStore.isActivated = true
                    SessionStore.planLabel = "VIP"
                    proceedToApp()
                } else {
                    errorView.text = res.exceptionOrNull()?.message ?: "Não foi possível entrar."
                    errorView.visibility = View.VISIBLE
                }
            }
        }

        demoBtn.setOnClickListener {
            SessionStore.sourceMode = SourceMode.DEMO
            SessionStore.isActivated = true
            SessionStore.planLabel = "DEMO"
            DataRepository.loadDemo()
            proceedToApp()
        }

        exitBtn.setOnClickListener { finishAffinity() }
    }

    private fun proceedToApp() {
        startActivity(Intent(this, ProfileGateActivity::class.java))
        finish()
    }
}
