package com.wtv.canais.ui

import android.app.AlertDialog
import android.view.View
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.wtv.canais.BuildConfig
import com.wtv.canais.R
import com.wtv.canais.data.AppUpdateInfo
import com.wtv.canais.data.AppUpdateManager
import com.wtv.canais.data.SessionStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

object AppUpdateDialog {

    fun show(activity: AppCompatActivity, info: AppUpdateInfo) {
        if (activity.isFinishing || activity.isDestroyed) return

        val container = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 32, 48, 16)
        }

        val versionLine = TextView(activity).apply {
            text = "Versão instalada: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})\nNova versão: ${info.versionName}" +
                if (info.versionCode > 0) " (${info.versionCode})" else ""
            textSize = 14f
            setTextColor(activity.getColor(R.color.text))
        }
        container.addView(versionLine)

        val notesView = TextView(activity).apply {
            text = info.notes
            textSize = 13.5f
            setTextColor(activity.getColor(R.color.muted))
            setPadding(0, 18, 0, 12)
        }
        container.addView(notesView)

        val statusView = TextView(activity).apply {
            text = ""
            textSize = 13f
            setTextColor(activity.getColor(R.color.text))
            visibility = View.GONE
        }
        container.addView(statusView)

        val progressBar = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progress = 0
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = 12 }
        }
        container.addView(progressBar)

        val builder = AlertDialog.Builder(activity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Atualização disponível")
            .setView(container)
            .setCancelable(!info.mandatory)
            .setPositiveButton("Atualizar agora", null)

        if (!info.mandatory) {
            builder.setNegativeButton("Depois") { dialog, _ ->
                if (info.versionCode > 0) {
                    SessionStore.dismissedUpdateVersionCode = info.versionCode
                }
                dialog.dismiss()
            }
        }

        val dialog = builder.create()
        dialog.show()

        val updateBtn = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
        val laterBtn = dialog.getButton(AlertDialog.BUTTON_NEGATIVE)

        updateBtn.setOnClickListener {
            if (!AppUpdateManager.canInstallPackages(activity)) {
                Toast.makeText(
                    activity,
                    "Permita a instalação de fontes desconhecidas para atualizar.",
                    Toast.LENGTH_LONG
                ).show()
                AppUpdateManager.openInstallPermissionSettings(activity)
                return@setOnClickListener
            }

            updateBtn.isEnabled = false
            laterBtn?.isEnabled = false
            statusView.visibility = View.VISIBLE
            statusView.text = "Baixando atualização…"
            progressBar.visibility = View.VISIBLE
            progressBar.progress = 0

            activity.lifecycleScope.launch {
                val res = AppUpdateManager.downloadApk(
                    apkUrl = info.apkUrl,
                    expectedSha256 = info.sha256,
                    cacheDir = activity.cacheDir
                ) { pct ->
                    activity.runOnUiThread {
                        progressBar.progress = pct
                        statusView.text = "Baixando atualização… $pct%"
                    }
                }

                withContext(Dispatchers.Main) {
                    res.onSuccess { file ->
                        statusView.text = "Download concluído. Abrindo instalador…"
                        dialog.dismiss()
                        runCatching {
                            AppUpdateManager.installApk(activity, file)
                        }.onFailure { err ->
                            Toast.makeText(
                                activity,
                                "Erro ao abrir instalador: ${err.message}",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }.onFailure { err ->
                        statusView.text = err.message ?: "Erro ao baixar atualização."
                        progressBar.visibility = View.GONE
                        updateBtn.isEnabled = true
                        updateBtn.text = "Tentar novamente"
                        laterBtn?.isEnabled = true
                    }
                }
            }
        }
    }
}
