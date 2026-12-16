package com.wtv.canais.ui

import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Typeface
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.wtv.canais.R
import com.wtv.canais.data.DataRepository
import com.wtv.canais.data.DeviceMacHelper
import com.wtv.canais.data.MacFetchResult
import com.wtv.canais.data.MacIncomingPayload
import com.wtv.canais.data.MacPlaylistServer
import com.wtv.canais.data.SessionStore
import kotlinx.coroutines.launch

object MacReceiveDialog {

    fun show(
        activity: AppCompatActivity,
        onPlaylistApplied: () -> Unit
    ) {
        if (activity.isFinishing || activity.isDestroyed) return

        val macCode = SessionStore.deviceMacCode
        var dialogRef: AlertDialog? = null

        lateinit var server: MacPlaylistServer
        server = MacPlaylistServer(
            expectedMac = macCode,
            brandName = SessionStore.brandName
        ) { payload ->
            activity.runOnUiThread {
                applyPayloadAndLoad(activity, payload, dialogRef, server, onPlaylistApplied)
            }
        }

        val port = runCatching { server.start() }.getOrDefault(8765)
        val ip = DeviceMacHelper.getLocalIpv4Address() ?: "127.0.0.1"
        val localUrl = "http://$ip:$port/?mac=$macCode"

        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(40, 28, 40, 24)
        }

        val qrBmp = QrCodeHelper.generateQrBitmap(localUrl, 280)
        if (qrBmp != null) {
            val qrImg = ImageView(activity).apply {
                setImageBitmap(qrBmp)
                layoutParams = LinearLayout.LayoutParams(250, 250).apply {
                    marginEnd = 28
                }
                setBackgroundColor(0xFFFFFFFF.toInt())
                setPadding(12, 12, 12, 12)
            }
            root.addView(qrImg)
        }

        val infoCol = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        infoCol.addView(TextView(activity).apply {
            text = "Código MAC do aparelho:"
            textSize = 13f
            setTextColor(activity.getColor(R.color.muted))
        })

        infoCol.addView(TextView(activity).apply {
            text = macCode
            textSize = 22f
            typeface = Typeface.MONOSPACE
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(0xFFFF6B8B.toInt())
            setPadding(0, 4, 0, 14)
        })

        infoCol.addView(TextView(activity).apply {
            text = "1. Escaneie o QR Code com o celular (no mesmo Wi-Fi) ou abra no navegador:\n$localUrl\n\n2. Confirme o MAC acima, cole o link M3U e clique em Enviar Lista."
            textSize = 13.5f
            setTextColor(activity.getColor(R.color.text))
            setLineSpacing(4f, 1f)
        })

        val statusView = TextView(activity).apply {
            text = "● Aguardando envio da lista…"
            textSize = 13f
            setTextColor(0xFF4ADE80.toInt())
            setPadding(0, 16, 0, 0)
        }
        infoCol.addView(statusView)

        root.addView(infoCol)

        val dialog = AlertDialog.Builder(activity, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Enviar Lista M3U por Código MAC")
            .setView(root)
            .setPositiveButton("Buscar da Nuvem") { _, _ ->
                checkCloudMac(activity, dialogRef, server, onPlaylistApplied)
            }
            .setNeutralButton("Copiar MAC") { _, _ ->
                copyMacToClipboard(activity, macCode)
            }
            .setNegativeButton("Fechar") { d, _ ->
                server.stop()
                d.dismiss()
            }
            .create()

        dialog.setOnDismissListener { server.stop() }
        dialogRef = dialog
        dialog.show()
    }

    fun checkCloudMac(
        activity: AppCompatActivity,
        dialogToClose: AlertDialog? = null,
        serverToStop: MacPlaylistServer? = null,
        onPlaylistApplied: () -> Unit
    ) {
        val macCode = SessionStore.deviceMacCode
        if (SessionStore.macApiUrlTemplate.isBlank()) {
            Toast.makeText(activity, "URL de busca por MAC não configurada nos Ajustes.", Toast.LENGTH_LONG).show()
            return
        }
        Toast.makeText(activity, "Buscando lista para MAC $macCode…", Toast.LENGTH_SHORT).show()
        activity.lifecycleScope.launch {
            when (val res = DeviceMacHelper.fetchPlaylistForMac(macCode)) {
                is MacFetchResult.Found -> {
                    applyPayloadAndLoad(activity, res.payload, dialogToClose, serverToStop, onPlaylistApplied)
                }
                is MacFetchResult.NotFound -> {
                    Toast.makeText(
                        activity,
                        "Nenhuma lista cadastrada ainda para o MAC $macCode.",
                        Toast.LENGTH_LONG
                    ).show()
                }
                is MacFetchResult.NotConfigured -> {
                    Toast.makeText(activity, "Servidor por MAC não configurado.", Toast.LENGTH_SHORT).show()
                }
                is MacFetchResult.Error -> {
                    Toast.makeText(activity, "Erro ao buscar por MAC: ${res.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    fun copyMacToClipboard(context: Context, macCode: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("Código MAC", macCode))
        Toast.makeText(context, "Código MAC copiado: $macCode", Toast.LENGTH_SHORT).show()
    }

    private fun applyPayloadAndLoad(
        activity: AppCompatActivity,
        payload: MacIncomingPayload,
        dialog: AlertDialog?,
        server: MacPlaylistServer?,
        onPlaylistApplied: () -> Unit
    ) {
        Toast.makeText(activity, "Lista recebida! Carregando canais…", Toast.LENGTH_SHORT).show()
        SessionStore.applyMacPayload(payload)
        activity.lifecycleScope.launch {
            val loadRes = DataRepository.loadActiveSource(forceRefresh = true)
            if (loadRes.isSuccess) {
                server?.stop()
                dialog?.dismiss()
                val movies = DataRepository.getMovies().size
                val series = DataRepository.getSeries().size
                Toast.makeText(
                    activity,
                    "Carregado: ${DataRepository.channels.size} canais · $movies filmes · $series séries!",
                    Toast.LENGTH_SHORT
                ).show()
                onPlaylistApplied()
            } else {
                Toast.makeText(
                    activity,
                    loadRes.exceptionOrNull()?.message ?: "Falha ao carregar a lista recebida.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }
}
