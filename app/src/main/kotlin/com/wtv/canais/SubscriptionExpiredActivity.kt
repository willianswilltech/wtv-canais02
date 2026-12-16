package com.wtv.canais

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.wtv.canais.data.SessionStore

class SubscriptionExpiredActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_expired)

        val codeInput = findViewById<EditText>(R.id.exp_code_input)
        findViewById<Button>(R.id.exp_renew_btn).setOnClickListener {
            val code = codeInput.text.toString().trim()
            if (code.length < 4) {
                Toast.makeText(this, "Insira um código válido.", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            SessionStore.activationCode = code
            SessionStore.isActivated = true
            SessionStore.planLabel = "VIP"
            Toast.makeText(this, "Assinatura renovada!", Toast.LENGTH_SHORT).show()
            finish()
        }
        findViewById<Button>(R.id.exp_plans_btn).setOnClickListener {
            startActivity(Intent(this, RenewActivity::class.java))
        }
        findViewById<View>(R.id.exp_back_btn).setOnClickListener { finish() }
    }
}
