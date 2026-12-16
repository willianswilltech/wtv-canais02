package com.wtv.canais

import android.app.AlertDialog
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.wtv.canais.data.DataRepository
import com.wtv.canais.data.DeviceMacHelper
import com.wtv.canais.data.MacFetchResult
import com.wtv.canais.data.SessionStore
import com.wtv.canais.model.SourceMode
import com.wtv.canais.profiles.ProfileGateActivity
import com.wtv.canais.ui.MacReceiveDialog
import kotlinx.coroutines.launch

class ActivationActivity : AppCompatActivity() {

    private lateinit var errorView: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_activation)

        findViewById<TextView>(R.id.act_brand).text = SessionStore.brandName
        errorView = findViewById(R.id.act_error)

        // Highlighted M3U section
        val m3uUrlInput = findViewById<EditText>(R.id.act_m3u_url_input)
        val m3uLoadBtn = findViewById<Button>(R.id.act_m3u_load_btn)
        val m3uPasteBtn = findViewById<Button>(R.id.act_m3u_paste_btn)
        if (SessionStore.m3uUrl.isNotBlank()) {
            m3uUrlInput.setText(SessionStore.m3uUrl)
        }
        m3uUrlInput.requestFocus()

        // MAC section
        val macCodeView = findViewById<TextView>(R.id.act_mac_code_value)
        val macWifiBtn = findViewById<Button>(R.id.act_mac_wifi_btn)
        val macCloudBtn = findViewById<Button>(R.id.act_mac_cloud_btn)
        val macCode = SessionStore.deviceMacCode
        macCodeView.text = macCode
        macCodeView.setOnClickListener {
            MacReceiveDialog.copyMacToClipboard(this, macCode)
        }

        // Secondary Xtream & Activation Code panels
        val userGroup = findViewById<View>(R.id.act_user_group)
        val codeGroup = findViewById<View>(R.id.act_code_group)
        val toggleXtream = findViewById<View>(R.id.act_toggle_xtream)
        val toggleCode = findViewById<View>(R.id.act_toggle_code)

        val serverInput = findViewById<EditText>(R.id.act_server_input)
        val userInput = findViewById<EditText>(R.id.act_user_input)
        val passInput = findViewById<EditText>(R.id.act_pass_input)
        val loginBtn = findViewById<Button>(R.id.act_login_btn)

        val codeInput = findViewById<EditText>(R.id.act_code_input)
        val activateBtn = findViewById<Button>(R.id.act_activate_btn)

        val demoBtn = findViewById<View>(R.id.act_demo_btn)
        val exitBtn = findViewById<View>(R.id.act_exit_btn)

        findViewById<TextView>(R.id.act_device_info).text =
            "${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} · MAC $macCode · v${BuildConfig.VERSION_NAME}"

        m3uLoadBtn.setOnClickListener {
            val url = m3uUrlInput.text.toString().trim()
            if (url.isBlank() || (!url.startsWith("http://", true) && !url.startsWith("https://", true))) {
                showError("Informe uma URL M3U válida (ex.: https://servidor.com/lista.m3u).")
                return@setOnClickListener
            }
            SessionStore.m3uUrl = url
            SessionStore.sourceMode = SourceMode.M3U_URL
            loadSourceAndEnter(m3uLoadBtn, "Carregar Lista M3U")
        }

        m3uPasteBtn.setOnClickListener {
            showPasteM3uDialog()
        }

        macWifiBtn.setOnClickListener {
            errorView.visibility = View.GONE
            MacReceiveDialog.show(this) { proceedToApp() }
        }

        macCloudBtn.setOnClickListener {
            errorView.visibility = View.GONE
            MacReceiveDialog.checkCloudMac(this) { proceedToApp() }
        }

        toggleXtream.setOnClickListener {
            errorView.visibility = View.GONE
            val show = userGroup.visibility != View.VISIBLE
            userGroup.visibility = if (show) View.VISIBLE else View.GONE
            codeGroup.visibility = View.GONE
            if (show) serverInput.requestFocus()
        }

        toggleCode.setOnClickListener {
            errorView.visibility = View.GONE
            val show = codeGroup.visibility != View.VISIBLE
            codeGroup.visibility = if (show) View.VISIBLE else View.GONE
            userGroup.visibility = View.GONE
            if (show) codeInput.requestFocus()
        }

        activateBtn.setOnClickListener {
            val code = codeInput.text.toString().trim()
            if (code.length < 4) {
                showError("Insira um código válido (ou carregue sua lista M3U).")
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
            } else {
                showError("Informe servidor e usuário Xtream (ou cole uma URL M3U).")
                return@setOnClickListener
            }
            loadSourceAndEnter(loginBtn, "Entrar com Xtream")
        }

        demoBtn.setOnClickListener {
            SessionStore.sourceMode = SourceMode.DEMO
            SessionStore.isActivated = true
            SessionStore.planLabel = "DEMO"
            DataRepository.loadDemo()
            proceedToApp()
        }

        exitBtn.setOnClickListener { finishAffinity() }

        // Automatically check if a playlist was pre-registered remotely for this device's MAC
        autoCheckCloudMacOnLaunch(macCode)
    }

    private fun autoCheckCloudMacOnLaunch(macCode: String) {
        if (SessionStore.macApiUrlTemplate.isBlank()) return
        lifecycleScope.launch {
            val res = DeviceMacHelper.fetchPlaylistForMac(macCode)
            if (res is MacFetchResult.Found && !isFinishing && !isDestroyed) {
                AlertDialog.Builder(this@ActivationActivity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                    .setTitle("Lista encontrada para seu MAC")
                    .setMessage("Encontramos uma lista cadastrada para o aparelho $macCode. Deseja carregar agora?")
                    .setPositiveButton("Carregar agora") { _, _ ->
                        SessionStore.applyMacPayload(res.payload)
                        lifecycleScope.launch {
                            val load = DataRepository.loadActiveSource()
                            if (load.isSuccess) {
                                proceedToApp()
                            } else {
                                showError(load.exceptionOrNull()?.message ?: "Erro ao carregar lista do MAC.")
                            }
                        }
                    }
                    .setNegativeButton("Depois", null)
                    .show()
            }
        }
    }

    private fun showPasteM3uDialog() {
        val input = EditText(this).apply {
            hint = "#EXTM3U\n#EXTINF:-1,Globo SP\nhttps://..."
            setText(SessionStore.m3uText)
            minLines = 6
            setTextColor(getColor(R.color.text))
            setBackgroundResource(R.drawable.bg_search)
            setPadding(24, 18, 24, 18)
        }
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Colar Lista M3U")
            .setView(input)
            .setPositiveButton("Carregar") { _, _ ->
                val raw = input.text.toString().trim()
                if (raw.isBlank()) {
                    showError("Cole o conteúdo M3U antes de carregar.")
                    return@setPositiveButton
                }
                SessionStore.m3uText = raw
                SessionStore.sourceMode = SourceMode.M3U_TEXT
                loadSourceAndEnter(null, "")
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun loadSourceAndEnter(btn: Button?, idleLabel: String) {
        errorView.visibility = View.GONE
        btn?.isEnabled = false
        btn?.text = "Carregando…"
        lifecycleScope.launch {
            val res = DataRepository.loadActiveSource(forceRefresh = true) { lp ->
                runOnUiThread {
                    val summary = "Canais: ${lp.channelsCount} · Filmes: ${lp.moviesCount} · Séries: ${lp.seriesCount}"
                    if (btn != null) btn.text = "${lp.percent}% · $summary"
                    errorView.setTextColor(getColor(R.color.text))
                    errorView.text = "${lp.stage} ($summary)"
                    errorView.visibility = View.VISIBLE
                }
            }
            btn?.isEnabled = true
            if (btn != null && idleLabel.isNotBlank()) btn.text = idleLabel
            errorView.setTextColor(0xFFFF6B7A.toInt())
            if (res.isSuccess) {
                errorView.visibility = View.GONE
                SessionStore.isActivated = true
                SessionStore.planLabel = "VIP"
                val movies = DataRepository.getMovies().size
                val series = DataRepository.getSeries().size
                Toast.makeText(
                    this@ActivationActivity,
                    "Carregado: ${DataRepository.channels.size} canais · $movies filmes · $series séries!",
                    Toast.LENGTH_SHORT
                ).show()
                proceedToApp()
            } else {
                showError(res.exceptionOrNull()?.message ?: "Não foi possível carregar a lista.")
            }
        }
    }

    private fun showError(msg: String) {
        errorView.text = msg
        errorView.visibility = View.VISIBLE
    }

    private fun proceedToApp() {
        startActivity(Intent(this, ProfileGateActivity::class.java))
        finish()
    }
}
