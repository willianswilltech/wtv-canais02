package com.wtv.canais

import android.app.Dialog
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.annotation.OptIn
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.wtv.canais.data.DataRepository
import com.wtv.canais.data.SessionStore
import com.wtv.canais.model.ContinueItem
import java.util.Locale
import com.wtv.canais.model.NavTabId
import com.wtv.canais.model.VodEpisode
import com.wtv.canais.model.VodItem
import com.wtv.canais.ui.NavBarController
import com.wtv.canais.ui.PlayerHelper
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class VodActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_IS_SERIES = "extra_is_series"
        const val EXTRA_VOD_ID = "extra_vod_id"
    }

    private lateinit var navBar: NavBarController
    private var isSeriesMode = false
    private var selectedCategory = "Todos"
    private var currentVod: VodItem? = null
    private var currentSeasons: Map<Int, List<VodEpisode>> = emptyMap()
    private var selectedSeason = 1
    private var currentEpisode: VodEpisode? = null
    private var previewedVod: VodItem? = null
    private var previewEnrichJob: Job? = null
    private val catalogListener: () -> Unit = {
        if (!isFinishing && !isDestroyed) {
            refreshBrowseFromRepo()
        }
    }

    private lateinit var catAdapter: VodCatAdapter
    private lateinit var posterAdapter: VodPosterAdapter
    private lateinit var episodeAdapter: EpisodeAdapter

    private lateinit var detailOverlay: View
    private lateinit var playerOverlay: View
    private lateinit var vodPlayerView: PlayerView
    private lateinit var controlsRoot: View
    private var player: ExoPlayer? = null
    private var resizeModeIdx = 0

    private val handler = Handler(Looper.getMainLooper())
    private val progressTicker = object : Runnable {
        override fun run() {
            updatePlayerProgressUi()
            handler.postDelayed(this, 1000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_vod)

        isSeriesMode = intent.getBooleanExtra(EXTRA_IS_SERIES, false)
        findViewById<TextView>(R.id.vod_header_title).text = if (isSeriesMode) "SÉRIES" else "FILMES"

        navBar = NavBarController(
            this,
            findViewById(R.id.nav_bar_root),
            if (isSeriesMode) NavTabId.SERIES else NavTabId.MOVIES
        )
        navBar.bind()

        detailOverlay = findViewById(R.id.vod_detail_overlay)
        playerOverlay = findViewById(R.id.vod_player_overlay)
        vodPlayerView = findViewById(R.id.vod_player_view)
        vodPlayerView.useController = false
        controlsRoot = findViewById(R.id.vod_controls_root)

        setupBrowse()
        setupDetailAndPlayer()
        DataRepository.addCatalogListener(catalogListener)

        val targetId = intent.getStringExtra(EXTRA_VOD_ID)
        if (!targetId.isNullOrBlank()) {
            DataRepository.vods.firstOrNull { it.id == targetId }?.let { openDetail(it) }
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    playerOverlay.visibility == View.VISIBLE -> closeVodPlayer()
                    detailOverlay.visibility == View.VISIBLE -> detailOverlay.visibility = View.GONE
                    else -> finish()
                }
            }
        })
    }

    override fun onDestroy() {
        super.onDestroy()
        DataRepository.removeCatalogListener(catalogListener)
        handler.removeCallbacks(progressTicker)
        navBar.release()
        player?.release()
        player = null
    }

    private fun setupBrowse() {
        val all = if (isSeriesMode) DataRepository.getSeries() else DataRepository.getMovies()
        val cats = buildList {
            add("Todos")
            add("★ Favoritos")
            addAll(all.map { it.categoryName }.distinct())
        }

        val catRv = findViewById<RecyclerView>(R.id.vod_categories_rv)
        catRv.layoutManager = androidx.recyclerview.widget.LinearLayoutManager(this)
        catAdapter = VodCatAdapter(cats, selectedCategory) { c ->
            selectedCategory = c
            catAdapter.setSelected(c)
            refreshGrid()
        }
        catRv.adapter = catAdapter

        val gridRv = findViewById<RecyclerView>(R.id.vod_grid_rv)
        gridRv.layoutManager = GridLayoutManager(this, 5)
        posterAdapter = VodPosterAdapter(
            onClick = { openDetail(it) },
            onFocused = { vod -> updatePreviewBanner(vod) }
        )
        gridRv.adapter = posterAdapter

        findViewById<EditText>(R.id.vod_search_input).addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = refreshGrid()
            override fun afterTextChanged(s: Editable?) = Unit
        })

        refreshGrid()
    }

    private fun refreshBrowseFromRepo() {
        val all = if (isSeriesMode) DataRepository.getSeries() else DataRepository.getMovies()
        val cats = buildList {
            add("Todos")
            add("★ Favoritos")
            addAll(all.map { it.categoryName }.distinct())
        }
        catAdapter.updateCategories(cats)
        refreshGrid()
    }

    private fun refreshGrid() {
        val base = if (isSeriesMode) DataRepository.getSeries() else DataRepository.getMovies()
        val favs = SessionStore.getFavoriteVodIds()
        val byCat = when (selectedCategory) {
            "Todos" -> base
            "★ Favoritos" -> base.filter { favs.contains(it.id) }
            else -> base.filter { it.categoryName == selectedCategory }
        }
        val q = findViewById<EditText>(R.id.vod_search_input).text?.toString()?.trim()?.lowercase().orEmpty()
        val filtered = if (q.isEmpty()) byCat else byCat.filter { it.title.lowercase().contains(q) }
        posterAdapter.update(filtered)
        val emptyView = findViewById<TextView>(R.id.vod_empty_text)
        if (filtered.isEmpty()) {
            emptyView.text = if (DataRepository.isVodLoadingInBackground) {
                "Carregando ${if (isSeriesMode) "séries" else "filmes"} em segundo plano…"
            } else {
                "Nenhum título encontrado."
            }
            emptyView.visibility = View.VISIBLE
        } else {
            emptyView.visibility = View.GONE
        }
        if (previewedVod == null || filtered.none { it.id == previewedVod?.id }) {
            updatePreviewBanner(filtered.firstOrNull())
        }
    }

    private fun updatePreviewBanner(vod: VodItem?) {
        val bar = findViewById<View>(R.id.vod_preview_bar)
        if (vod == null) {
            previewedVod = null
            bar.visibility = View.GONE
            return
        }
        previewedVod = vod
        bar.visibility = View.VISIBLE
        bindPreviewViews(vod)

        if (!vod.isSeries && vod.synopsis == "Disponível no catálogo sob demanda." && vod.id.startsWith("xt_vod_")) {
            previewEnrichJob?.cancel()
            previewEnrichJob = lifecycleScope.launch {
                delay(180L)
                val enriched = DataRepository.getEnrichedVod(vod)
                if (previewedVod?.id == enriched.id) {
                    bindPreviewViews(enriched)
                }
            }
        }
    }

    private fun bindPreviewViews(vod: VodItem) {
        findViewById<TextView>(R.id.vod_preview_title).text = vod.title
        val metaParts = listOfNotNull(
            vod.year.takeIf { it.isNotBlank() },
            vod.genre.takeIf { it.isNotBlank() },
            vod.duration.takeIf { it.isNotBlank() },
            vod.rating.takeIf { it.isNotBlank() }?.let { "★ $it" }
        )
        findViewById<TextView>(R.id.vod_preview_meta).text = metaParts.joinToString(" · ")
        findViewById<TextView>(R.id.vod_preview_synopsis).text =
            vod.synopsis.ifBlank { "Sem sinopse disponível para este título." }
    }

    private fun openDetail(vod: VodItem) {
        currentVod = vod
        detailOverlay.visibility = View.VISIBLE
        findViewById<ScrollView>(R.id.detail_scroll).scrollTo(0, 0)

        fun bindDetailInfo(item: VodItem) {
            findViewById<TextView>(R.id.detail_title).text = item.title
            findViewById<TextView>(R.id.detail_meta).text =
                listOfNotNull(
                    item.year.takeIf { it.isNotBlank() },
                    item.genre.takeIf { it.isNotBlank() },
                    item.duration.takeIf { it.isNotBlank() }
                ).joinToString(" · ")
            findViewById<TextView>(R.id.detail_rating).text = item.rating
            findViewById<TextView>(R.id.detail_synopsis).text =
                item.synopsis.ifBlank { "Sem sinopse disponível para este título." }
            findViewById<View>(R.id.detail_dual_icon).visibility = if (item.isDualAudio) View.VISIBLE else View.GONE
            Glide.with(this).load(item.posterUrl).placeholder(R.drawable.bg_poster_ph).into(findViewById(R.id.detail_poster))
            Glide.with(this).load(item.backdropUrl).into(findViewById(R.id.detail_backdrop))
        }

        bindDetailInfo(vod)
        if (!vod.isSeries && vod.id.startsWith("xt_vod_")) {
            lifecycleScope.launch {
                val enriched = DataRepository.getEnrichedVod(vod)
                if (currentVod?.id == enriched.id && detailOverlay.visibility == View.VISIBLE) {
                    currentVod = enriched
                    bindDetailInfo(enriched)
                }
            }
        }

        val trailerBtn = findViewById<Button>(R.id.detail_trailer_btn)
        trailerBtn.visibility = if (!vod.trailerYoutubeId.isNullOrBlank() || !vod.trailerVideoUrl.isNullOrBlank()) View.VISIBLE else View.GONE
        trailerBtn.setOnClickListener {
            val i = Intent(this, TrailerActivity::class.java)
            i.putExtra(TrailerActivity.EXTRA_YT_ID, vod.trailerYoutubeId)
            i.putExtra(TrailerActivity.EXTRA_VIDEO_URL, vod.trailerVideoUrl)
            startActivity(i)
        }

        val favBtn = findViewById<Button>(R.id.detail_fav_btn)
        fun updateFavText() {
            val isFav = SessionStore.getFavoriteVodIds().contains(vod.id)
            favBtn.text = if (isFav) "♥  Favoritado" else "♡  Favorito"
        }
        updateFavText()
        favBtn.setOnClickListener {
            SessionStore.toggleFavoriteVod(vod.id)
            updateFavText()
        }

        val saved = SessionStore.getVodProgress(vod.id)
        val playBtn = findViewById<Button>(R.id.detail_play_btn)
        val progBox = findViewById<View>(R.id.detail_progress_box)
        if (saved != null && saved.positionMs > 5000L) {
            playBtn.text = "▶  Continuar"
            progBox.visibility = View.VISIBLE
            findViewById<ProgressBar>(R.id.detail_progress_bar).progress = (saved.progressPercent * 10).coerceIn(0, 1000)
            findViewById<TextView>(R.id.detail_progress_text).text =
                "Parado em ${formatMs(saved.positionMs)} (${saved.progressPercent}%)"
        } else {
            playBtn.text = "▶  Assistir"
            progBox.visibility = View.GONE
        }

        val epHeader = findViewById<View>(R.id.detail_episodes_header)
        val epRv = findViewById<RecyclerView>(R.id.detail_episodes_rv)
        val epSyn = findViewById<TextView>(R.id.detail_episode_synopsis)
        if (vod.isSeries) {
            epHeader.visibility = View.VISIBLE
            epRv.visibility = View.VISIBLE
            epSyn.visibility = View.GONE
            lifecycleScope.launch {
                currentSeasons = DataRepository.getSeasonsForSeries(vod)
                selectedSeason = currentSeasons.keys.firstOrNull() ?: 1
                renderSeasonsAndEpisodes()
            }
        } else {
            epHeader.visibility = View.GONE
            epRv.visibility = View.GONE
            epSyn.visibility = View.GONE
        }

        playBtn.setOnClickListener {
            val activeVod = currentVod ?: vod
            if (activeVod.isSeries) {
                val firstEp = currentSeasons[selectedSeason]?.firstOrNull()
                if (firstEp != null) startEpisodeWithResumeCheck(activeVod, firstEp)
                else Toast.makeText(this, "Nenhum episódio disponível", Toast.LENGTH_SHORT).show()
            } else {
                startMovieWithResumeCheck(activeVod)
            }
        }
        playBtn.post { playBtn.requestFocus() }
    }

    private fun renderSeasonsAndEpisodes() {
        val bar = findViewById<LinearLayout>(R.id.detail_seasons_bar)
        bar.removeAllViews()
        currentSeasons.keys.forEach { sNum ->
            val tv = TextView(this).apply {
                text = "Temporada $sNum"
                textSize = 14f
                setTextColor(getColor(R.color.text))
                setBackgroundResource(R.drawable.bg_sport_filter)
                isFocusable = true
                isSelected = sNum == selectedSeason
                setPadding(22, 12, 22, 12)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = 8 }
                setOnClickListener {
                    selectedSeason = sNum
                    renderSeasonsAndEpisodes()
                }
            }
            bar.addView(tv)
        }
        val eps = currentSeasons[selectedSeason].orEmpty()
        episodeAdapter.update(eps)
        updateEpisodeSynopsis(eps.firstOrNull())
    }

    private fun updateEpisodeSynopsis(ep: VodEpisode?) {
        val synView = findViewById<TextView>(R.id.detail_episode_synopsis)
        if (ep == null || ep.synopsis.isBlank()) {
            synView.visibility = View.GONE
            return
        }
        synView.text = "Ep. ${ep.episodeNumber} · ${ep.title}: ${ep.synopsis}"
        synView.visibility = View.VISIBLE
    }

    @OptIn(UnstableApi::class)
    private fun setupDetailAndPlayer() {
        findViewById<View>(R.id.detail_back_btn).setOnClickListener {
            detailOverlay.visibility = View.GONE
        }

        val epRv = findViewById<RecyclerView>(R.id.detail_episodes_rv)
        epRv.layoutManager = GridLayoutManager(this, 3)
        episodeAdapter = EpisodeAdapter(
            onClick = { ep ->
                currentVod?.let { startEpisodeWithResumeCheck(it, ep) }
            },
            onFocused = { ep -> updateEpisodeSynopsis(ep) }
        )
        epRv.adapter = episodeAdapter

        findViewById<View>(R.id.vp_back_btn).setOnClickListener { closeVodPlayer() }
        val playPauseBtn = findViewById<ImageButton>(R.id.vp_play_pause_btn)
        playPauseBtn.setOnClickListener {
            val exo = player ?: return@setOnClickListener
            if (exo.isPlaying) {
                exo.pause()
                playPauseBtn.setImageResource(R.drawable.ic_play)
            } else {
                exo.play()
                playPauseBtn.setImageResource(R.drawable.ic_pause)
            }
        }
        findViewById<View>(R.id.vp_rw_btn).setOnClickListener {
            player?.let { it.seekTo((it.currentPosition - 10_000L).coerceAtLeast(0L)) }
        }
        findViewById<View>(R.id.vp_ff_btn).setOnClickListener {
            player?.let { it.seekTo(it.currentPosition + 10_000L) }
        }
        findViewById<View>(R.id.vp_aspect_btn).setOnClickListener {
            val modes = listOf(
                AspectRatioFrameLayout.RESIZE_MODE_FIT,
                AspectRatioFrameLayout.RESIZE_MODE_ZOOM,
                AspectRatioFrameLayout.RESIZE_MODE_FILL
            )
            resizeModeIdx = (resizeModeIdx + 1) % modes.size
            vodPlayerView.resizeMode = modes[resizeModeIdx]
        }
        findViewById<View>(R.id.vp_audio_btn).setOnClickListener {
            Toast.makeText(this, "Áudio preferido: ${SessionStore.audioPreference}", Toast.LENGTH_SHORT).show()
        }
        findViewById<View>(R.id.vp_subtitle_btn).setOnClickListener {
            Toast.makeText(this, "Legenda: ${SessionStore.subtitleSizeSp}sp", Toast.LENGTH_SHORT).show()
        }

        vodPlayerView.setOnClickListener {
            controlsRoot.visibility = if (controlsRoot.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }

        findViewById<SeekBar>(R.id.vp_seekbar).setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    val dur = player?.duration ?: 0L
                    if (dur > 0) player?.seekTo((dur * progress) / 1000L)
                }
            }
            override fun onStartTrackingTouch(sb: SeekBar?) = Unit
            override fun onStopTrackingTouch(sb: SeekBar?) = Unit
        })
    }

    private fun startMovieWithResumeCheck(vod: VodItem) {
        val saved = SessionStore.getVodProgress(vod.id)
        if (saved != null && saved.positionMs > 10_000L) {
            showResumeDialog(vod.title, saved.positionMs) { resume ->
                openVodPlayer(vod.title, vod.streamUrl, if (resume) saved.positionMs else 0L)
            }
        } else {
            openVodPlayer(vod.title, vod.streamUrl, 0L)
        }
    }

    private fun startEpisodeWithResumeCheck(vod: VodItem, ep: VodEpisode) {
        currentEpisode = ep
        val title = "${vod.title} · T${ep.season} E${ep.episodeNumber} - ${ep.title}"
        val saved = SessionStore.getVodProgress(vod.id)
        if (saved != null && saved.season == ep.season && saved.episode == ep.episodeNumber && saved.positionMs > 10_000L) {
            showResumeDialog(title, saved.positionMs) { resume ->
                openVodPlayer(title, ep.streamUrl, if (resume) saved.positionMs else 0L)
            }
        } else {
            openVodPlayer(title, ep.streamUrl, 0L)
        }
    }

    private fun showResumeDialog(subtitle: String, posMs: Long, onChoice: (Boolean) -> Unit) {
        val dlg = Dialog(this, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar)
        dlg.setContentView(R.layout.dialog_resume)
        dlg.findViewById<TextView>(R.id.resume_subtitle).text = subtitle
        val contBtn = dlg.findViewById<TextView>(R.id.resume_continue_btn)
        contBtn.text = "▶  Continuar (${formatMs(posMs)})"
        contBtn.setOnClickListener { dlg.dismiss(); onChoice(true) }
        dlg.findViewById<View>(R.id.resume_restart_btn).setOnClickListener { dlg.dismiss(); onChoice(false) }
        dlg.show()
        contBtn.post { contBtn.requestFocus() }
    }

    private fun openVodPlayer(title: String, url: String, startMs: Long) {
        if (url.isBlank()) {
            Toast.makeText(this, "Stream indisponível", Toast.LENGTH_SHORT).show()
            return
        }
        findViewById<View>(R.id.nav_bar_root).visibility = View.GONE
        playerOverlay.visibility = View.VISIBLE
        controlsRoot.visibility = View.VISIBLE
        findViewById<TextView>(R.id.vp_top_title).text = title
        findViewById<TextView>(R.id.vp_bottom_title).text = title

        val exo = player ?: PlayerHelper.buildPlayer(this).also { player = it; vodPlayerView.player = it }
        PlayerHelper.playUrl(exo, url)
        if (startMs > 0L) exo.seekTo(startMs)
        handler.removeCallbacks(progressTicker)
        handler.post(progressTicker)
    }

    private fun closeVodPlayer() {
        saveCurrentVodProgress()
        handler.removeCallbacks(progressTicker)
        player?.pause()
        playerOverlay.visibility = View.GONE
        findViewById<View>(R.id.nav_bar_root).visibility = View.VISIBLE
        currentVod?.let { openDetail(it) }
    }

    private fun saveCurrentVodProgress() {
        val vod = currentVod ?: return
        val exo = player ?: return
        val pos = exo.currentPosition
        val dur = exo.duration.coerceAtLeast(1L)
        if (pos > 2000L) {
            val ep = currentEpisode
            SessionStore.upsertContinueWatching(
                ContinueItem(
                    id = vod.id,
                    title = vod.title,
                    subtitle = if (ep != null) "T${ep.season} · Ep. ${ep.episodeNumber}" else vod.genre,
                    thumbUrl = vod.backdropUrl.ifBlank { vod.posterUrl },
                    positionMs = pos,
                    durationMs = dur,
                    isChannel = false,
                    isSeries = vod.isSeries,
                    season = ep?.season ?: 1,
                    episode = ep?.episodeNumber ?: 1
                )
            )
        }
    }

    private fun updatePlayerProgressUi() {
        val exo = player ?: return
        val pos = exo.currentPosition.coerceAtLeast(0L)
        val dur = exo.duration.coerceAtLeast(0L)
        findViewById<TextView>(R.id.vp_pos_text).text = formatMs(pos)
        findViewById<TextView>(R.id.vp_dur_text).text = formatMs(dur)
        val sb = findViewById<SeekBar>(R.id.vp_seekbar)
        if (dur > 0) sb.progress = ((pos * 1000L) / dur).toInt().coerceIn(0, 1000)
    }

    private fun formatMs(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val h = totalSec / 3600L
        val m = (totalSec % 3600L) / 60L
        val s = totalSec % 60L
        return if (h > 0) String.format(Locale.getDefault(), "%d:%02d:%02d", h, m, s)
        else String.format(Locale.getDefault(), "%02d:%02d", m, s)
    }

    // Adapters
    private class VodCatAdapter(
        private var items: List<String>,
        private var selected: String,
        private val onClick: (String) -> Unit
    ) : RecyclerView.Adapter<VodCatAdapter.VH>() {
        class VH(v: View) : RecyclerView.ViewHolder(v) {
            val tv: TextView = v.findViewById(R.id.vod_cat_name)
        }

        fun updateCategories(newItems: List<String>) {
            if (items == newItems) return
            items = newItems
            notifyDataSetChanged()
        }

        fun setSelected(c: String) {
            selected = c
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
            VH(LayoutInflater.from(parent.context).inflate(R.layout.item_vod_category, parent, false))

        override fun onBindViewHolder(holder: VH, position: Int) {
            val c = items[position]
            holder.tv.text = c
            holder.itemView.isSelected = c == selected
            holder.itemView.setOnClickListener { onClick(c) }
        }

        override fun getItemCount(): Int = items.size
    }

    private class VodPosterAdapter(
        private val onClick: (VodItem) -> Unit,
        private val onFocused: (VodItem) -> Unit
    ) : RecyclerView.Adapter<VodPosterAdapter.VH>() {
        private var items: List<VodItem> = emptyList()

        class VH(v: View) : RecyclerView.ViewHolder(v) {
            val img: ImageView = v.findViewById(R.id.vod_poster_img)
            val dual: View = v.findViewById(R.id.vod_dual_badge)
            val title: TextView = v.findViewById(R.id.vod_poster_title)
        }

        fun update(newItems: List<VodItem>) {
            if (items == newItems) return
            if (items.isNotEmpty() && newItems.size > items.size && newItems.subList(0, items.size) == items) {
                val oldSize = items.size
                items = newItems
                notifyItemRangeInserted(oldSize, newItems.size - oldSize)
                return
            }
            items = newItems
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
            VH(LayoutInflater.from(parent.context).inflate(R.layout.item_vod_poster, parent, false))

        override fun onBindViewHolder(holder: VH, position: Int) {
            val v = items[position]
            holder.title.text = v.title
            holder.dual.visibility = if (v.isDualAudio) View.VISIBLE else View.GONE
            Glide.with(holder.img).load(v.posterUrl).placeholder(R.drawable.bg_poster_ph).into(holder.img)
            holder.itemView.setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus) onFocused(v)
            }
            holder.itemView.setOnClickListener { onClick(v) }
        }

        override fun getItemCount(): Int = items.size
    }

    private class EpisodeAdapter(
        private val onClick: (VodEpisode) -> Unit,
        private val onFocused: (VodEpisode) -> Unit
    ) : RecyclerView.Adapter<EpisodeAdapter.VH>() {
        private var items: List<VodEpisode> = emptyList()

        class VH(v: View) : RecyclerView.ViewHolder(v) {
            val thumb: ImageView = v.findViewById(R.id.ep_thumb)
            val badge: TextView = v.findViewById(R.id.ep_num_badge)
            val title: TextView = v.findViewById(R.id.ep_title)
        }

        fun update(newItems: List<VodEpisode>) {
            items = newItems
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
            VH(LayoutInflater.from(parent.context).inflate(R.layout.item_vod_episode, parent, false))

        override fun onBindViewHolder(holder: VH, position: Int) {
            val ep = items[position]
            holder.badge.text = "Ep. ${ep.episodeNumber}"
            holder.title.text = ep.title
            if (ep.thumbUrl.isNotBlank()) Glide.with(holder.thumb).load(ep.thumbUrl).into(holder.thumb)
            holder.itemView.setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus) onFocused(ep)
            }
            holder.itemView.setOnClickListener { onClick(ep) }
        }

        override fun getItemCount(): Int = items.size
    }
}
