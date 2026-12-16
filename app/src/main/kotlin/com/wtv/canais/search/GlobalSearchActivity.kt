package com.wtv.canais.search

import android.content.Intent
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.wtv.canais.MainActivity
import com.wtv.canais.R
import com.wtv.canais.VodActivity
import com.wtv.canais.data.DataRepository
import com.wtv.canais.model.Channel
import com.wtv.canais.model.VodItem

class GlobalSearchActivity : AppCompatActivity() {

    private lateinit var input: EditText
    private lateinit var statusView: TextView
    private lateinit var resultsContainer: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_search)

        input = findViewById(R.id.search_input)
        statusView = findViewById(R.id.search_status)
        resultsContainer = findViewById(R.id.search_results_container)

        findViewById<View>(R.id.search_back_btn).setOnClickListener { finish() }
        findViewById<View>(R.id.search_clear_btn).setOnClickListener {
            input.setText("")
            input.requestFocus()
        }

        input.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = performSearch(s?.toString() ?: "")
            override fun afterTextChanged(s: Editable?) = Unit
        })
        input.requestFocus()
    }

    private fun performSearch(raw: String) {
        val q = raw.trim().lowercase()
        resultsContainer.removeAllViews()
        if (q.length < 2) {
            statusView.text = "Digite para buscar canais, filmes e séries."
            return
        }

        val chMatches = DataRepository.channels.filter {
            !it.isAdult && (it.name.lowercase().contains(q) || it.categoryName.lowercase().contains(q))
        }
        val movieMatches = DataRepository.getMovies().filter {
            it.title.lowercase().contains(q) || it.genre.lowercase().contains(q)
        }
        val seriesMatches = DataRepository.getSeries().filter {
            it.title.lowercase().contains(q) || it.genre.lowercase().contains(q)
        }

        val total = chMatches.size + movieMatches.size + seriesMatches.size
        statusView.text = if (total == 0) "Nenhum resultado para \"$raw\"." else "$total resultados para \"$raw\""

        if (chMatches.isNotEmpty()) {
            addRow("Canais ao Vivo (${chMatches.size})") { rv ->
                rv.adapter = ChannelResultAdapter(chMatches) { ch ->
                    val i = Intent(this, MainActivity::class.java)
                    i.putExtra(MainActivity.EXTRA_CHANNEL_ID, ch.id)
                    i.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    startActivity(i)
                    finish()
                }
            }
        }
        if (movieMatches.isNotEmpty()) {
            addRow("Filmes (${movieMatches.size})") { rv ->
                rv.adapter = VodResultAdapter(movieMatches) { vod -> openVod(vod) }
            }
        }
        if (seriesMatches.isNotEmpty()) {
            addRow("Séries (${seriesMatches.size})") { rv ->
                rv.adapter = VodResultAdapter(seriesMatches) { vod -> openVod(vod) }
            }
        }
    }

    private fun openVod(vod: VodItem) {
        val i = Intent(this, VodActivity::class.java)
        i.putExtra(VodActivity.EXTRA_VOD_ID, vod.id)
        i.putExtra(VodActivity.EXTRA_IS_SERIES, vod.isSeries)
        startActivity(i)
    }

    private fun addRow(title: String, configure: (RecyclerView) -> Unit) {
        val row = LayoutInflater.from(this).inflate(R.layout.item_home_row, resultsContainer, false)
        row.setPadding(0, 16, 0, 0)
        row.findViewById<TextView>(R.id.row_title).text = title
        val rv = row.findViewById<RecyclerView>(R.id.row_recycler)
        rv.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        configure(rv)
        resultsContainer.addView(row)
    }

    private class ChannelResultAdapter(
        private val items: List<Channel>,
        private val onClick: (Channel) -> Unit
    ) : RecyclerView.Adapter<ChannelResultAdapter.VH>() {
        class VH(v: View) : RecyclerView.ViewHolder(v) {
            val logo: ImageView = v.findViewById(R.id.card_logo)
            val badge: TextView = v.findViewById(R.id.card_num_badge)
            val title: TextView = v.findViewById(R.id.card_title)
            val sub: TextView = v.findViewById(R.id.card_sub)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
            VH(LayoutInflater.from(parent.context).inflate(R.layout.home_channel_card, parent, false))

        override fun onBindViewHolder(holder: VH, position: Int) {
            val ch = items[position]
            holder.badge.text = "CH ${ch.number}"
            holder.title.text = ch.name
            holder.sub.text = ch.categoryName
            Glide.with(holder.logo).load(ch.logoUrl).into(holder.logo)
            holder.itemView.setOnClickListener { onClick(ch) }
        }

        override fun getItemCount(): Int = items.size
    }

    private class VodResultAdapter(
        private val items: List<VodItem>,
        private val onClick: (VodItem) -> Unit
    ) : RecyclerView.Adapter<VodResultAdapter.VH>() {
        class VH(v: View) : RecyclerView.ViewHolder(v) {
            val img: ImageView = v.findViewById(R.id.poster_img)
            val title: TextView = v.findViewById(R.id.poster_title)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
            VH(LayoutInflater.from(parent.context).inflate(R.layout.item_card_poster, parent, false))

        override fun onBindViewHolder(holder: VH, position: Int) {
            val v = items[position]
            holder.title.text = v.title
            Glide.with(holder.img).load(v.posterUrl).placeholder(R.drawable.bg_poster_ph).into(holder.img)
            holder.itemView.setOnClickListener { onClick(v) }
        }

        override fun getItemCount(): Int = items.size
    }
}
