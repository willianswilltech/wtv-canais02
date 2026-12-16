package com.wtv.canais.ui

import android.app.AlertDialog
import android.content.Context
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.wtv.canais.R
import com.wtv.canais.data.SessionStore

object PinDialog {
    fun promptPin(
        context: Context,
        title: String = "Conteúdo bloqueado",
        subtitle: String = "Digite o PIN para continuar. (Padrão: ${SessionStore.parentalPin})",
        onSuccess: () -> Unit
    ) {
        val box = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 32, 48, 20)
        }
        val msg = TextView(context).apply {
            text = subtitle
            setTextColor(context.getColor(R.color.muted))
            textSize = 14f
        }
        val input = EditText(context).apply {
            hint = "0000"
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            filters = arrayOf(InputFilter.LengthFilter(4))
            gravity = Gravity.CENTER
            textSize = 22f
            setTextColor(context.getColor(R.color.text))
            setBackgroundResource(R.drawable.bg_search)
            setPadding(24, 20, 24, 20)
        }
        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = 20 }
        box.addView(msg)
        box.addView(input, lp)

        AlertDialog.Builder(context, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(title)
            .setView(box)
            .setPositiveButton("Desbloquear") { _, _ ->
                if (input.text.toString() == SessionStore.parentalPin) {
                    onSuccess()
                } else {
                    Toast.makeText(context, "PIN incorreto", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }
}
