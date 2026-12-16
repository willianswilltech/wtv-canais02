package com.wtv.canais

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity

class RechargeActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        startActivity(Intent(this, RenewActivity::class.java))
        finish()
    }
}
