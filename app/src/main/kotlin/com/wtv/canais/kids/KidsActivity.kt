package com.wtv.canais.kids

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.wtv.canais.R
import com.wtv.canais.VodActivity
import com.wtv.canais.data.DataRepository
import com.wtv.canais.data.SessionStore
import com.wtv.canais.model.ContinueItem
import com.wtv.canais.model.VodItem

class KidsActivity : AppCompatActivity() {

    private var selectedCategory = "Todos os desenhos"
    private lateinit var gridAdapter: KidsGridAdapter

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_kids)

        findViewById<View>(R.id.kids_back_btn).setOnClickListener { finish() }

        val gridRv = findViewById<RecyclerView>(R.id.kids_grid_rv)
        gridRv.layoutManager = GridLayoutManager(this, 5)
        gridAdapter = KidsGridAdapter { vod ->
            val i = Intent(this, VodActivity::class.java)
            i.putExtra(VodActivity.EXTRA_VOD_ID, vod.id)
            i.putExtra(VodActivity.EXTRA_IS_SERIES, vod.isSeries)
            startActivity(i)
        }
        gridRv.adapter = gridAdapter

        setupResumeRow()
        setupCategories()
        refreshGrid()
    }

    private fun setupResumeRow() {
        val cw = SessionStore.getContinueWatching().filter { !it.isChannel }
        val heading = findViewById<View>(R.id.kids_resume_heading)
        val rv = findViewById<RecyclerView>(R.id.kids_resume_rv)
        if (cw.isEmpty()) {
            heading.visibility = View.GONE
            rv.visibility = View.GONE
            return
        }
        heading.visibility = View.VISIBLE
        rv.visibility = View.VISIBLE
        rv.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        rv.adapter = KidsResumeAdapter(cw) { item ->
            val i = Intent(this, VodActivity::class.java)
            i.putExtra(VodActivity.EXTRA_VOD_ID, item.id)
            i.putExtra(VodActivity.EXTRA_IS_SERIES, item.isSeries)
            startActivity(i)
        }
    }

    private fun setupCategories() {
        val kidsItems = DataRepository.getKidsItems()
        val cats = buildList {
            add("Todos os desenhos")
            addAll(kidsItems.map { it.categoryName }.distinct())
        }
        val bar = findViewById<LinearLayout>(R.id.kids_categories_bar)
        bar.removeAllViews()
        val inflater = LayoutInflater.from(this)
        cats.forEach { cat ->
            val tv = inflater.inflate(R.layout.item_kids_category, bar, false) as TextView
            tv.text = cat
            tv.isSelected = cat == selectedCategory
            tv.setOnClickListener {
                selectedCategory = cat
                setupCategories()
                refreshGrid()
            }
            bar.addView(tv)
        }
    }

    private fun refreshGrid() {
        val all = DataRepository.getKidsItems()
        val filtered = if (selectedCategory == "Todos os desenhos") all else all.filter { it.categoryName == selectedCategory }
        findViewById<TextView>(R.id.kids_catalog_heading).text = selectedCategory
        gridAdapter.update(filtered)
    }

    private class KidsResumeAdapter(
        private val items: List<ContinueItem>,
        private val onClick: (ContinueItem) -> Unit
    ) : RecyclerView.Adapter<KidsResumeAdapter.VH>() {
        class VH(v: View) : RecyclerView.ViewHolder(v) {
            val thumb: ImageView = v.findViewById(R.id.kr_thumb)
            val title: TextView = v.findViewById(R.id.kr_title)
            val sub: TextView = v.findViewById(R.id.kr_sub)
            val progress: ProgressBar = v.findViewById(R.id.kr_progress)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
            VH(LayoutInflater.from(parent.context).inflate(R.layout.kids_resume_card, parent, false))

        override fun onBindViewHolder(holder: VH, position: Int) {
            val item = items[position]
            holder.title.text = item.title
            holder.sub.text = item.subtitle
            holder.progress.progress = item.progressPercent.coerceAtLeast(10)
            Glide.with(holder.thumb).load(item.thumbUrl).placeholder(R.drawable.bg_card_ph).into(holder.thumb)
            holder.itemView.setOnClickListener { onClick(item) }
        }

        override fun getItemCount(): Int = items.size
    }

    private class KidsGridAdapter(
        private val onClick: (VodItem) -> Unit
    ) : RecyclerView.Adapter<KidsGridAdapter.VH>() {
        private var items: List<VodItem> = emptyList()

        class VH(v: View) : RecyclerView.ViewHolder(v) {
            val img: ImageView = v.findViewById(R.id.vod_poster_img)
            val title: TextView = v.findViewById(R.id.vod_poster_title)
        }

        fun update(newItems: List<VodItem>) {
            items = newItems
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
            VH(LayoutInflater.from(parent.context).inflate(R.layout.item_vod_poster, parent, false))

        override fun onBindViewHolder(holder: VH, position: Int) {
            val v = items[position]
            holder.title.text = v.title
            Glide.with(holder.img).load(v.posterUrl).placeholder(R.drawable.bg_poster_ph).into(holder.img)
            holder.itemView.setOnClickListener { onClick(v) }
        }

        override fun getItemCount(): Int = items.size
    }
}
