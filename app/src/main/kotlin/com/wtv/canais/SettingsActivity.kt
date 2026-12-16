package com.wtv.canais

import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.wtv.canais.data.AppUpdateManager
import com.wtv.canais.data.DataRepository
import com.wtv.canais.data.SessionStore
import com.wtv.canais.data.UpdateCheckResult
import com.wtv.canais.model.SourceMode
import com.wtv.canais.profiles.ProfileGateActivity
import com.wtv.canais.ui.AppUpdateDialog
import com.wtv.canais.ui.MacReceiveDialog
import kotlinx.coroutines.launch

class SettingsActivity : AppCompatActivity() {

    private lateinit var container: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)

        findViewById<View>(R.id.settings_back_btn).setOnClickListener { finish() }
        container = findViewById(R.id.settings_items_container)
        renderItems()
    }

    private fun renderItems() {
        container.removeAllViews()

        addSectionHeader("Fonte de Canais & Marca")
        addSettingRow(
            title = "Fonte atual: ${sourceLabel(SessionStore.sourceMode)}",
            subtitle = "Configurar lista M3U (URL ou texto), servidor Xtream Codes ou Modo Demo."
        ) { showSourceDialog() }

        addSettingRow(
            title = "Enviar lista por Código MAC (${SessionStore.deviceMacCode})",
            subtitle = "Envie sua lista M3U pelo celular (QR Code / Wi-Fi) ou busque na nuvem pelo MAC."
        ) {
            MacReceiveDialog.show(this) { renderItems() }
        }

        addSettingRow(
            title = "URL do servidor MAC (nuvem)",
            subtitle = SessionStore.macApiUrlTemplate.ifBlank { "Não configurada (use {MAC} para o MAC sem pontos)." }
        ) { showMacServerUrlDialog() }

        addSettingRow(
            title = "Nome da marca: ${SessionStore.brandName}",
            subtitle = "Personalize o nome exibido na barra superior e na tela inicial."
        ) { showBrandDialog() }

        addSectionHeader("Perfis e Acesso")
        addSettingRow(
            title = "Trocar perfil (${SessionStore.getActiveProfile().name})",
            subtitle = "Trocar, criar ou renomear perfis. Favoritos e histórico são separados por perfil."
        ) {
            startActivity(Intent(this, ProfileGateActivity::class.java))
        }

        addSettingRow(
            title = "Assinatura (${SessionStore.planLabel})",
            subtitle = "Renovar plano ou inserir novo código de ativação."
        ) {
            startActivity(Intent(this, RenewActivity::class.java))
        }

        addSectionHeader("Reprodução e Legendas")
        addSettingRow(
            title = "Preferência de áudio: ${SessionStore.audioPreference}",
            subtitle = "Escolha se o VOD toca em Dublado ou Legendado por padrão."
        ) {
            SessionStore.audioPreference = if (SessionStore.audioPreference == "Dublado") "Legendado" else "Dublado"
            renderItems()
        }

        addSettingRow(
            title = "Legendas: ${SessionStore.subtitleSizeSp}sp",
            subtitle = "Alternar tamanho das legendas de filmes e séries."
        ) {
            val sizes = listOf(14, 18, 22, 26)
            val next = sizes[(sizes.indexOf(SessionStore.subtitleSizeSp) + 1) % sizes.size]
            SessionStore.subtitleSizeSp = next
            renderItems()
        }

        addSettingRow(
            title = "Qualidade padrão: ${SessionStore.defaultQuality}",
            subtitle = "Em Auto, o app ajusta entre 4K, FHD, HD e SD conforme a sua internet."
        ) {
            val quals = listOf("Auto", "4K", "FHD", "HD", "SD")
            SessionStore.defaultQuality = quals[(quals.indexOf(SessionStore.defaultQuality) + 1) % quals.size]
            renderItems()
        }

        addSectionHeader("Controle Parental & Sistema")
        addSettingRow(
            title = "Alterar PIN de conteúdo adulto",
            subtitle = "Categorias e canais adultos sempre pedem esse PIN para abrir. Padrão: 0000."
        ) { showChangePinDialog() }

        addSettingRow(
            title = "Limpar \"Continuar assistindo\"",
            subtitle = "Apaga tudo da fileira \"Continuar assistindo\" neste aparelho. Não afeta favoritos."
        ) {
            SessionStore.clearContinueWatching()
            Toast.makeText(this, "Histórico limpo.", Toast.LENGTH_SHORT).show()
        }

        addSettingRow(
            title = "Diagnóstico técnico: ${if (SessionStore.diagnosticsEnabled) "Ativado" else "Desativado"}",
            subtitle = "Registra eventos do player e conexão para análise."
        ) {
            SessionStore.diagnosticsEnabled = !SessionStore.diagnosticsEnabled
            renderItems()
        }

        addSettingRow(
            title = "Sair da conta / Trocar acesso",
            subtitle = "Volta para a tela de ativação para inserir outro código, M3U ou Xtream."
        ) {
            SessionStore.isActivated = false
            val i = Intent(this, ActivationActivity::class.java)
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            startActivity(i)
        }

        addSectionHeader("Atualização do Aplicativo (OTA)")
        addSettingRow(
            title = "Verificar atualizações agora",
            subtitle = "Versão atual: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}). Verifica e instala nova versão."
        ) {
            checkUpdateManually()
        }

        val currentUpdateUrl = SessionStore.updateManifestUrl
        addSettingRow(
            title = "URL de atualização (version.json)",
            subtitle = currentUpdateUrl.ifBlank { "Não configurada (toque para definir URL HTTPS, GitHub Releases ou servidor local)." }
        ) {
            showUpdateUrlDialog()
        }

        addSettingRow(
            title = "Aviso automático ao abrir: ${if (SessionStore.autoCheckUpdates) "Ativado" else "Desativado"}",
            subtitle = "Notifica automaticamente quando houver uma nova versão disponível."
        ) {
            SessionStore.autoCheckUpdates = !SessionStore.autoCheckUpdates
            renderItems()
        }

        addSettingRow(
            title = "Sobre o aplicativo",
            subtitle = "${SessionStore.brandName} · Versão ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · Canais carregados: ${DataRepository.channels.size}"
        ) {}
    }

    private fun sourceLabel(mode: SourceMode): String = when (mode) {
        SourceMode.DEMO -> "Modo Demo (${DataRepository.channels.size} canais)"
        SourceMode.M3U_URL -> "M3U por URL"
        SourceMode.M3U_TEXT -> "M3U colado"
        SourceMode.XTREAM -> "Xtream Codes (${SessionStore.xtreamServer})"
    }

    private fun addSectionHeader(label: String) {
        val tv = TextView(this).apply {
            text = label
            textSize = 13f
            setTextColor(getColor(R.color.accent))
            setPadding(4, 24, 4, 8)
            isAllCaps = true
        }
        container.addView(tv)
    }

    private fun addSettingRow(title: String, subtitle: String, onClick: () -> Unit) {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.item_focus_bg)
            isFocusable = true
            isFocusableInTouchMode = true
            isClickable = true
            setPadding(24, 18, 24, 18)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = 8 }
            setOnClickListener { onClick() }
        }
        val t = TextView(this).apply {
            text = title
            textSize = 16.5f
            setTextColor(getColor(R.color.text))
        }
        val s = TextView(this).apply {
            text = subtitle
            textSize = 13f
            setTextColor(getColor(R.color.muted))
        }
        row.addView(t)
        row.addView(s)
        container.addView(row)
    }

    private fun showMacServerUrlDialog() {
        val input = EditText(this).apply {
            hint = "https://seu-dominio.com/mac/{MAC}.json"
            setText(SessionStore.macApiUrlTemplate)
            setTextColor(getColor(R.color.text))
            setBackgroundResource(R.drawable.bg_search)
            setPadding(24, 18, 24, 18)
        }
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("URL de busca por MAC")
            .setView(input)
            .setPositiveButton("Salvar") { _, _ ->
                SessionStore.macApiUrlTemplate = input.text.toString().trim()
                renderItems()
                Toast.makeText(this, "URL de busca por MAC salva!", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun showUpdateUrlDialog() {
        val input = EditText(this).apply {
            hint = "https://seu-dominio.com/version.json"
            setText(SessionStore.updateManifestUrl)
            setTextColor(getColor(R.color.text))
            setBackgroundResource(R.drawable.bg_search)
            setPadding(24, 18, 24, 18)
        }
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("URL do manifesto OTA (version.json)")
            .setView(input)
            .setPositiveButton("Salvar") { _, _ ->
                SessionStore.updateManifestUrl = input.text.toString().trim()
                renderItems()
                Toast.makeText(this, "URL de atualização salva!", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun checkUpdateManually() {
        if (SessionStore.updateManifestUrl.isBlank()) {
            Toast.makeText(this, "Configure primeiro a URL de atualização (version.json).", Toast.LENGTH_LONG).show()
            showUpdateUrlDialog()
            return
        }
        Toast.makeText(this, "Verificando atualizações…", Toast.LENGTH_SHORT).show()
        lifecycleScope.launch {
            when (val res = AppUpdateManager.checkForUpdate()) {
                is UpdateCheckResult.UpdateAvailable -> AppUpdateDialog.show(this@SettingsActivity, res.info)
                is UpdateCheckResult.UpToDate -> {
                    Toast.makeText(
                        this@SettingsActivity,
                        "Você já está na versão mais recente (${BuildConfig.VERSION_NAME}).",
                        Toast.LENGTH_SHORT
                    ).show()
                }
                is UpdateCheckResult.NotConfigured -> showUpdateUrlDialog()
                is UpdateCheckResult.Error -> {
                    Toast.makeText(
                        this@SettingsActivity,
                        "Erro ao verificar atualização: ${res.message}",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
        }
    }

    private fun showBrandDialog() {
        val input = EditText(this).apply {
            setText(SessionStore.brandName)
            setTextColor(getColor(R.color.text))
            setBackgroundResource(R.drawable.bg_search)
            setPadding(24, 18, 24, 18)
        }
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Nome da marca")
            .setView(input)
            .setPositiveButton("Salvar") { _, _ ->
                SessionStore.brandName = input.text.toString().trim()
                renderItems()
                Toast.makeText(this, "Marca atualizada!", Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun showSourceDialog() {
        val options = arrayOf(
            "Modo Demo (canais e VOD de teste prontos)",
            "Lista M3U via URL",
            "Colar conteúdo M3U",
            "Servidor Xtream Codes (URL + Usuário + Senha)"
        )
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Fonte de Canais")
            .setItems(options) { _, which ->
                when (which) {
                    0 -> {
                        SessionStore.sourceMode = SourceMode.DEMO
                        DataRepository.loadDemo()
                        renderItems()
                        Toast.makeText(this, "Modo Demo ativado!", Toast.LENGTH_SHORT).show()
                    }
                    1 -> showM3uUrlDialog()
                    2 -> showM3uTextDialog()
                    3 -> showXtreamDialog()
                }
            }
            .show()
    }

    private fun showM3uUrlDialog() {
        val input = EditText(this).apply {
            hint = "https://servidor.com/lista.m3u"
            setText(SessionStore.m3uUrl)
            setTextColor(getColor(R.color.text))
            setBackgroundResource(R.drawable.bg_search)
            setPadding(24, 18, 24, 18)
        }
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("URL da Lista M3U")
            .setView(input)
            .setPositiveButton("Carregar") { _, _ ->
                SessionStore.m3uUrl = input.text.toString().trim()
                SessionStore.sourceMode = SourceMode.M3U_URL
                reloadSource()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun showM3uTextDialog() {
        val input = EditText(this).apply {
            hint = "#EXTM3U\n#EXTINF:-1,Canal Exemplo\nhttps://..."
            setText(SessionStore.m3uText)
            minLines = 5
            setTextColor(getColor(R.color.text))
            setBackgroundResource(R.drawable.bg_search)
            setPadding(24, 18, 24, 18)
        }
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Colar Lista M3U")
            .setView(input)
            .setPositiveButton("Importar") { _, _ ->
                SessionStore.m3uText = input.text.toString()
                SessionStore.sourceMode = SourceMode.M3U_TEXT
                reloadSource()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun showXtreamDialog() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 20, 32, 8)
        }
        val srv = EditText(this).apply {
            hint = "http://servidor:8080"
            setText(SessionStore.xtreamServer)
            setTextColor(getColor(R.color.text))
            setBackgroundResource(R.drawable.bg_search)
            setPadding(20, 14, 20, 14)
        }
        val usr = EditText(this).apply {
            hint = "Usuário"
            setText(SessionStore.xtreamUser)
            setTextColor(getColor(R.color.text))
            setBackgroundResource(R.drawable.bg_search)
            setPadding(20, 14, 20, 14)
        }
        val pwd = EditText(this).apply {
            hint = "Senha"
            setText(SessionStore.xtreamPass)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setTextColor(getColor(R.color.text))
            setBackgroundResource(R.drawable.bg_search)
            setPadding(20, 14, 20, 14)
        }
        box.addView(srv)
        box.addView(usr)
        box.addView(pwd)

        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Conectar Xtream Codes")
            .setView(box)
            .setPositiveButton("Conectar") { _, _ ->
                SessionStore.xtreamServer = srv.text.toString().trim()
                SessionStore.xtreamUser = usr.text.toString().trim()
                SessionStore.xtreamPass = pwd.text.toString()
                SessionStore.sourceMode = SourceMode.XTREAM
                reloadSource()
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun reloadSource() {
        Toast.makeText(this, "Carregando catálogo…", Toast.LENGTH_SHORT).show()
        lifecycleScope.launch {
            val res = DataRepository.loadActiveSource(forceRefresh = true)
            renderItems()
            if (res.isSuccess) {
                val movies = DataRepository.getMovies().size
                val series = DataRepository.getSeries().size
                Toast.makeText(
                    this@SettingsActivity,
                    "Carregado: ${DataRepository.channels.size} canais · $movies filmes · $series séries!",
                    Toast.LENGTH_LONG
                ).show()
            } else {
                Toast.makeText(
                    this@SettingsActivity,
                    res.exceptionOrNull()?.message ?: "Erro ao carregar lista.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    private fun showChangePinDialog() {
        val input = EditText(this).apply {
            hint = "Novo PIN (4 dígitos)"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            filters = arrayOf(InputFilter.LengthFilter(4))
            setTextColor(getColor(R.color.text))
            setBackgroundResource(R.drawable.bg_search)
            setPadding(24, 18, 24, 18)
        }
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Novo PIN")
            .setView(input)
            .setPositiveButton("Salvar") { _, _ ->
                val pin = input.text.toString()
                if (pin.length == 4) {
                    SessionStore.parentalPin = pin
                    Toast.makeText(this, "PIN atualizado.", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(this, "Crie um PIN de 4 dígitos.", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }
}
