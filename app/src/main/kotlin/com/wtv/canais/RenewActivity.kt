package com.wtv.canais

import android.graphics.Bitmap
import android.graphics.Color
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.wtv.canais.data.SessionStore

class RenewActivity : AppCompatActivity() {

    private data class Plan(val id: String, val price: String, val period: String, val name: String, val desc: String)

    private val plans = listOf(
        Plan("mensal", "R$ 29,90", "30 dias", "Plano Mensal", "Acesso completo · Canais + Filmes + Séries + Esportes"),
        Plan("trimestral", "R$ 79,90", "90 dias", "Plano Trimestral", "Economize 11% · 2 telas simultâneas"),
        Plan("anual", "R$ 269,90", "365 dias", "Plano Anual VIP", "Melhor custo-benefício · 3 telas simultâneas")
    )
    private var selectedPlan = plans.first()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_renew)

        findViewById<View>(R.id.renew_back_btn).setOnClickListener { finish() }
        findViewById<Button>(R.id.renew_confirm_demo_btn).setOnClickListener {
            SessionStore.planLabel = "VIP"
            SessionStore.isActivated = true
            Toast.makeText(this, "${selectedPlan.name} ativado com sucesso!", Toast.LENGTH_LONG).show()
            finish()
        }

        renderPlans()
        updatePixCard()
    }

    private fun renderPlans() {
        val box = findViewById<LinearLayout>(R.id.renew_plans_container)
        box.removeAllViews()
        val inflater = LayoutInflater.from(this)
        plans.forEach { p ->
            val v = inflater.inflate(R.layout.item_renew_plan, box, false)
            v.findViewById<TextView>(R.id.plan_price).text = p.price
            v.findViewById<TextView>(R.id.plan_period).text = p.period
            v.findViewById<TextView>(R.id.plan_name).text = p.name
            v.findViewById<TextView>(R.id.plan_desc).text = p.desc
            val sel = p.id == selectedPlan.id
            v.setBackgroundResource(if (sel) R.drawable.bg_renew_plan_sel else R.drawable.bg_renew_plan)
            v.findViewById<View>(R.id.plan_check).visibility = if (sel) View.VISIBLE else View.INVISIBLE
            v.setOnClickListener {
                selectedPlan = p
                renderPlans()
                updatePixCard()
            }
            box.addView(v)
        }
    }

    private fun updatePixCard() {
        findViewById<TextView>(R.id.renew_pix_title).text = "Pix · ${selectedPlan.price}"
        findViewById<TextView>(R.id.renew_pix_sub).text = "${selectedPlan.name} (${selectedPlan.period})"
        findViewById<ImageView>(R.id.renew_pix_qr).setImageBitmap(generatePatternQr(selectedPlan.id))
    }

    private fun generatePatternQr(seed: String): Bitmap {
        val size = 21
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.RGB_565)
        var h = seed.hashCode()
        for (y in 0 until size) {
            for (x in 0 until size) {
                val finder = (x < 7 && y < 7) || (x >= size - 7 && y < 7) || (x < 7 && y >= size - 7)
                val black = if (finder) {
                    val fx = if (x >= size - 7) x - (size - 7) else x
                    val fy = if (y >= size - 7) y - (size - 7) else y
                    fx == 0 || fx == 6 || fy == 0 || fy == 6 || (fx in 2..4 && fy in 2..4)
                } else {
                    h = h * 1103515245 + 12345
                    ((h ushr 16) and 1) == 1
                }
                bmp.setPixel(x, y, if (black) Color.BLACK else Color.WHITE)
            }
        }
        return Bitmap.createScaledBitmap(bmp, 320, 320, false)
    }
}
