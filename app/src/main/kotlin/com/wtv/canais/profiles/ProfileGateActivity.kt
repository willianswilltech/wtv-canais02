package com.wtv.canais.profiles

import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.wtv.canais.MainActivity
import com.wtv.canais.R
import com.wtv.canais.data.SessionStore
import com.wtv.canais.kids.KidsActivity
import com.wtv.canais.model.UserProfile

class ProfileGateActivity : AppCompatActivity() {
    private lateinit var recycler: RecyclerView
    private lateinit var manageBtn: Button
    private var editMode = false
    private lateinit var adapter: ProfileAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_profiles)

        findViewById<TextView>(R.id.profiles_brand).text = SessionStore.brandName
        recycler = findViewById(R.id.profiles_recycler)
        manageBtn = findViewById(R.id.profiles_manage_btn)

        recycler.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        adapter = ProfileAdapter(SessionStore.getProfiles()) { profile ->
            if (editMode) {
                showEditDialog(profile)
            } else {
                SessionStore.setActiveProfileId(profile.id)
                val target = if (profile.isKids) KidsActivity::class.java else MainActivity::class.java
                val i = Intent(this, target)
                i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
                startActivity(i)
                finish()
            }
        }
        recycler.adapter = adapter

        findViewById<Button>(R.id.profiles_add_btn).setOnClickListener {
            showEditDialog(null)
        }

        manageBtn.setOnClickListener {
            editMode = !editMode
            manageBtn.text = if (editMode) "Concluir edição" else "Editar perfis"
            findViewById<TextView>(R.id.profiles_title).text =
                if (editMode) "Escolha um perfil para editar" else "Quem está assistindo?"
        }
    }

    private fun showEditDialog(existing: UserProfile?) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 28, 48, 12)
        }
        val nameInput = EditText(this).apply {
            hint = "Nome do perfil"
            setText(existing?.name ?: "")
            setTextColor(getColor(R.color.text))
            setBackgroundResource(R.drawable.bg_search)
            setPadding(24, 18, 24, 18)
        }
        val kidsCheck = CheckBox(this).apply {
            text = "Perfil Kids (somente conteúdo infantil)"
            isChecked = existing?.isKids ?: false
            setTextColor(getColor(R.color.text))
        }
        var selectedAvatar = existing?.avatarKey ?: SessionStore.avatarKeys.random().first
        val avatarLabel = TextView(this).apply {
            text = "Avatar: ${SessionStore.avatarKeys.firstOrNull { it.first == selectedAvatar }?.second ?: "Arara Azul"} (toque para trocar)"
            setTextColor(getColor(R.color.muted))
            setPadding(8, 20, 8, 10)
            setOnClickListener {
                val idx = SessionStore.avatarKeys.indexOfFirst { it.first == selectedAvatar }.coerceAtLeast(0)
                val next = SessionStore.avatarKeys[(idx + 1) % SessionStore.avatarKeys.size]
                selectedAvatar = next.first
                text = "Avatar: ${next.second} (toque para trocar)"
            }
        }
        box.addView(nameInput)
        box.addView(avatarLabel)
        box.addView(kidsCheck)

        val dlg = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle(if (existing == null) "Novo perfil" else "Editar perfil")
            .setView(box)
            .setPositiveButton("Salvar") { _, _ ->
                val name = nameInput.text.toString().trim()
                if (name.isEmpty()) {
                    Toast.makeText(this, "Informe o nome do perfil.", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val list = SessionStore.getProfiles().toMutableList()
                if (existing == null) {
                    list.add(UserProfile("p_${System.currentTimeMillis()}", name, selectedAvatar, kidsCheck.isChecked))
                } else {
                    val idx = list.indexOfFirst { it.id == existing.id }
                    if (idx >= 0) list[idx] = existing.copy(name = name, avatarKey = selectedAvatar, isKids = kidsCheck.isChecked)
                }
                SessionStore.saveProfiles(list)
                adapter.update(list)
            }
            .setNegativeButton("Cancelar", null)

        if (existing != null && SessionStore.getProfiles().size > 1) {
            dlg.setNeutralButton("Excluir") { _, _ ->
                val list = SessionStore.getProfiles().filterNot { it.id == existing.id }
                SessionStore.saveProfiles(list)
                if (SessionStore.getActiveProfileId() == existing.id) {
                    SessionStore.setActiveProfileId(list.first().id)
                }
                adapter.update(list)
            }
        }
        dlg.show()
    }

    private class ProfileAdapter(
        private var items: List<UserProfile>,
        private val onClick: (UserProfile) -> Unit
    ) : RecyclerView.Adapter<ProfileAdapter.VH>() {

        class VH(v: View) : RecyclerView.ViewHolder(v) {
            val avatar: ImageView = v.findViewById(R.id.profile_avatar)
            val name: TextView = v.findViewById(R.id.profile_name)
            val badge: TextView = v.findViewById(R.id.profile_badge)
        }

        fun update(newItems: List<UserProfile>) {
            items = newItems
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.item_profile, parent, false)
            return VH(v)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val item = items[position]
            holder.avatar.setImageResource(SessionStore.avatarDrawable(item.avatarKey))
            holder.name.text = item.name
            holder.badge.visibility = if (item.isKids) View.VISIBLE else View.GONE
            holder.itemView.setOnClickListener { onClick(item) }
        }

        override fun getItemCount(): Int = items.size
    }
}
