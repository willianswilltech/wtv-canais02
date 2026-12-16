package com.wtv.canais.ui

import android.app.Activity
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import com.wtv.canais.MainActivity
import com.wtv.canais.R
import com.wtv.canais.RealityActivity
import com.wtv.canais.RenewActivity
import com.wtv.canais.SettingsActivity
import com.wtv.canais.VodActivity
import com.wtv.canais.data.SessionStore
import com.wtv.canais.kids.KidsActivity
import com.wtv.canais.model.NavTab
import com.wtv.canais.model.NavTabId
import com.wtv.canais.profiles.ProfileGateActivity
import com.wtv.canais.search.GlobalSearchActivity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class NavBarController(
    private val activity: Activity,
    private val rootView: View,
    private val activeTab: NavTabId,
    private val onLocalTabSelected: ((NavTabId) -> Boolean)? = null
) {
    private val clockView: TextView = rootView.findViewById(R.id.nav_clock)
    private val brandView: TextView = rootView.findViewById(R.id.nav_brand)
    private val badgeView: TextView = rootView.findViewById(R.id.nav_plan_badge)
    private val tabsContainer: LinearLayout = rootView.findViewById(R.id.nav_tabs_container)
    private val accountBtn: ImageView = rootView.findViewById(R.id.nav_account_btn)
    private val settingsBtn: ImageView = rootView.findViewById(R.id.nav_settings_btn)

    private val handler = Handler(Looper.getMainLooper())
    private val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
    private var currentActive = activeTab

    private val tabs = listOf(
        NavTab(NavTabId.HOME, "Início"),
        NavTab(NavTabId.LIVE, "TV ao Vivo"),
        NavTab(NavTabId.MOVIES, "Filmes"),
        NavTab(NavTabId.SERIES, "Séries"),
        NavTab(NavTabId.SPORTS, "Esportes"),
        NavTab(NavTabId.KIDS, "Kids"),
        NavTab(NavTabId.REALITY, "Reality"),
        NavTab(NavTabId.SEARCH, "Buscar")
    )

    private val clockTick = object : Runnable {
        override fun run() {
            clockView.text = timeFmt.format(Date())
            handler.postDelayed(this, 15_000L)
        }
    }

    fun bind() {
        brandView.text = SessionStore.brandName
        badgeView.text = SessionStore.planLabel
        badgeView.setOnClickListener {
            activity.startActivity(Intent(activity, RenewActivity::class.java))
        }
        accountBtn.setOnClickListener {
            activity.startActivity(Intent(activity, ProfileGateActivity::class.java))
        }
        settingsBtn.setOnClickListener {
            activity.startActivity(Intent(activity, SettingsActivity::class.java))
        }
        renderTabs()
        handler.removeCallbacks(clockTick)
        handler.post(clockTick)
    }

    fun setActiveTab(tab: NavTabId) {
        currentActive = tab
        renderTabs()
    }

    fun refreshBrand() {
        brandView.text = SessionStore.brandName
        badgeView.text = SessionStore.planLabel
    }

    fun release() {
        handler.removeCallbacks(clockTick)
    }

    private fun renderTabs() {
        tabsContainer.removeAllViews()
        val inflater = LayoutInflater.from(activity)
        val white = ContextCompat.getColor(activity, R.color.text)
        val muted = ContextCompat.getColor(activity, R.color.muted)

        tabs.forEach { tab ->
            val v = inflater.inflate(R.layout.item_nav_tab, tabsContainer, false)
            val label = v.findViewById<TextView>(R.id.tab_label)
            label.text = tab.label
            val selected = tab.id == currentActive
            v.isSelected = selected
            label.setTextColor(if (selected) white else muted)
            v.setOnFocusChangeListener { _, hasFocus ->
                label.setTextColor(if (hasFocus || v.isSelected) white else muted)
            }
            v.setOnClickListener { navigate(tab.id) }
            tabsContainer.addView(v)
        }
    }

    private fun navigate(tab: NavTabId) {
        if (onLocalTabSelected?.invoke(tab) == true) {
            setActiveTab(tab)
            return
        }
        when (tab) {
            NavTabId.HOME, NavTabId.LIVE, NavTabId.SPORTS -> {
                val i = Intent(activity, MainActivity::class.java)
                i.putExtra(MainActivity.EXTRA_TAB, tab.name)
                i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                activity.startActivity(i)
            }
            NavTabId.MOVIES -> {
                val i = Intent(activity, VodActivity::class.java)
                i.putExtra(VodActivity.EXTRA_IS_SERIES, false)
                activity.startActivity(i)
            }
            NavTabId.SERIES -> {
                val i = Intent(activity, VodActivity::class.java)
                i.putExtra(VodActivity.EXTRA_IS_SERIES, true)
                activity.startActivity(i)
            }
            NavTabId.KIDS -> activity.startActivity(Intent(activity, KidsActivity::class.java))
            NavTabId.REALITY -> activity.startActivity(Intent(activity, RealityActivity::class.java))
            NavTabId.SEARCH -> activity.startActivity(Intent(activity, GlobalSearchActivity::class.java))
        }
    }
}
