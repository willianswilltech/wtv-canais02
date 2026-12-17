package com.wtv.canais

import android.app.AlertDialog
import android.content.Intent
import android.graphics.drawable.Animatable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import androidx.media3.ui.PlayerView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.wtv.canais.data.AppUpdateManager
import com.wtv.canais.data.ChannelQualityManager
import com.wtv.canais.data.DataRepository
import com.wtv.canais.data.SessionStore
import com.wtv.canais.data.UpdateCheckResult
import com.wtv.canais.model.Category
import com.wtv.canais.model.Channel
import com.wtv.canais.model.ContinueItem
import com.wtv.canais.model.EpgProgram
import com.wtv.canais.model.NavTabId
import com.wtv.canais.model.QualityTier
import com.wtv.canais.model.SportGame
import com.wtv.canais.model.VodItem
import com.wtv.canais.ui.AppUpdateDialog
import com.wtv.canais.ui.NavBarController
import com.wtv.canais.ui.NetworkQualityMonitor
import com.wtv.canais.ui.NetworkStatusSnapshot
import com.wtv.canais.ui.PinDialog
import com.wtv.canais.ui.PlayerHelper
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    companion object {
        const val EXTRA_TAB = "extra_tab"
        const val EXTRA_CHANNEL_ID = "extra_channel_id"
        private const val HERO_ROTATE_MS = 6500L
    }

    private lateinit var navBar: NavBarController
    private lateinit var navBarRoot: View
    private var player: ExoPlayer? = null
    private var trackSelector: DefaultTrackSelector? = null
    private var bandwidthMeter: DefaultBandwidthMeter? = null
    private lateinit var networkMonitor: NetworkQualityMonitor

    private lateinit var playerView: PlayerView
    private lateinit var radioCover: ImageView
    private lateinit var homeScroll: ScrollView
    private lateinit var homeRowsContainer: LinearLayout
    private lateinit var liveDrawer: View
    private lateinit var liveOsd: View
    private lateinit var liveGuidePanel: View
    private lateinit var sportsPanel: View
    private lateinit var qualityModal: View
    private lateinit var qualityContainer: LinearLayout
    private lateinit var statusOverlay: View
    private lateinit var spinnerImg: ImageView
    private lateinit var statusMsg: TextView
    private lateinit var retryBtn: TextView

    private lateinit var catRv: RecyclerView
    private lateinit var chanRv: RecyclerView
    private lateinit var guideRv: RecyclerView
    private lateinit var searchInput: EditText
    private lateinit var guideChannelTitle: TextView

    private lateinit var catAdapter: CategoryAdapter
    private lateinit var chanAdapter: ChannelAdapter
    private lateinit var guideAdapter: GuideAdapter
    private lateinit var sportsGamesAdapter: SportsGamesAdapter

    private var activeTab = NavTabId.HOME
    private var selectedCategory: Category? = null
    private var currentChannel: Channel? = null
    private var currentStreamUrl: String = ""
    private var selectedQualityMode: QualityTier = QualityTier.AUTO
    private var activeQualityTier: QualityTier = QualityTier.FHD
    private var lastQualitySwitchMs: Long = 0L
    private var hasRenderedFrameForChannel: Boolean = false
    private val recentStallTimestamps = ArrayDeque<Long>()
    private val failedUrlsForChannel = mutableSetOf<String>()
    private var consecutiveDowngradeVotes = 0
    private var consecutiveUpgradeVotes = 0
    private var currentEpg: List<EpgProgram> = emptyList()
    private var guidePreviewChannel: Channel? = null
    private var epgPreviewJob: Job? = null
    private var heroSuggestions: List<VodItem> = emptyList()
    private var heroSuggestionIndex = 0
    private var heroEnrichJob: Job? = null
    private var unlockedAdultCats = mutableSetOf<String>()
    private var selectedLeagueFilter = "Todos os esportes"
    private var lastHomeCountsKey = ""
    private var lastLiveSignature = ""
    private val catalogListener: () -> Unit = {
        if (!isFinishing && !isDestroyed) {
            val newKey = "${DataRepository.channels.size}|${DataRepository.getMovies().size}|${DataRepository.getSeries().size}"
            if (activeTab == NavTabId.HOME && newKey != lastHomeCountsKey) {
                val hadRowFocus = homeRowsContainer.hasFocus()
                val hadHeroFocus = !hadRowFocus && homeScroll.hasFocus()
                val savedScrollY = homeScroll.scrollY
                buildHomeContent()
                homeScroll.post {
                    homeScroll.scrollTo(0, savedScrollY)
                    if (hadRowFocus && homeRowsContainer.childCount > 0) {
                        homeRowsContainer.getChildAt(0).requestFocus()
                    } else if (hadHeroFocus) {
                        findViewById<View>(R.id.hero_watch_btn).requestFocus()
                    }
                }
            }
            val newLiveSig = liveSignature()
            if (activeTab == NavTabId.LIVE && newLiveSig != lastLiveSignature) {
                refreshChannelList()
            }
        }
    }

    private fun liveSignature(): String {
        val chs = DataRepository.channels
        return "${DataRepository.categories.size}|${chs.size}|${chs.firstOrNull()?.id}|${chs.lastOrNull()?.id}"
    }

    private val epgListener: () -> Unit = {
        if (!isFinishing && !isDestroyed && activeTab == NavTabId.LIVE) {
            refreshAllEpgUi()
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
    private val hideOsdRunnable = Runnable {
        liveOsd.visibility = View.GONE
    }
    private val epgTickerRunnable = object : Runnable {
        override fun run() {
            if (activeTab == NavTabId.LIVE) refreshAllEpgUi()
            handler.postDelayed(this, 30_000L)
        }
    }
    private val heroCarouselRunnable = object : Runnable {
        override fun run() {
            if (!isFinishing && !isDestroyed && activeTab == NavTabId.HOME && heroSuggestions.size > 1) {
                val nextIdx = (heroSuggestionIndex + 1) % heroSuggestions.size
                showHeroSuggestion(nextIdx, animate = true)
                handler.postDelayed(this, HERO_ROTATE_MS)
            }
        }
    }
    private val adaptiveMonitorRunnable = object : Runnable {
        override fun run() {
            evaluateAdaptiveBandwidth()
            handler.postDelayed(this, 6000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        networkMonitor = NetworkQualityMonitor(this)
        bindViews()
        setupPlayer()
        setupNavBar()
        setupLiveLists()
        setupSports()
        handleIntent(intent)
        DataRepository.addCatalogListener(catalogListener)
        DataRepository.addEpgListener(epgListener)
        checkForUpdatesOnLaunch()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    qualityModal.visibility == View.VISIBLE -> qualityModal.visibility = View.GONE
                    liveGuidePanel.visibility == View.VISIBLE -> liveGuidePanel.visibility = View.GONE
                    activeTab == NavTabId.LIVE && liveDrawer.visibility != View.VISIBLE -> openLiveDrawerOverlay()
                    liveDrawer.visibility == View.VISIBLE -> switchTab(NavTabId.HOME)
                    activeTab != NavTabId.HOME -> switchTab(NavTabId.HOME)
                    else -> showExitConfirm()
                }
            }
        })
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        navBar.refreshBrand()
        if (activeTab == NavTabId.HOME) buildHomeContent()
        if (activeTab == NavTabId.LIVE) {
            refreshChannelList()
            refreshAllEpgUi()
        }
        handler.removeCallbacks(epgTickerRunnable)
        handler.postDelayed(epgTickerRunnable, 30_000L)
        checkForUpdatesOnLaunch()
    }

    override fun onPause() {
        super.onPause()
        handler.removeCallbacks(adaptiveMonitorRunnable)
        handler.removeCallbacks(epgTickerRunnable)
        handler.removeCallbacks(heroCarouselRunnable)
        player?.pause()
    }

    override fun onDestroy() {
        super.onDestroy()
        DataRepository.removeCatalogListener(catalogListener)
        DataRepository.removeEpgListener(epgListener)
        heroEnrichJob?.cancel()
        handler.removeCallbacks(hideOsdRunnable)
        handler.removeCallbacks(adaptiveMonitorRunnable)
        handler.removeCallbacks(epgTickerRunnable)
        handler.removeCallbacks(heroCarouselRunnable)
        navBar.release()
        player?.release()
        player = null
    }

    private fun bindViews() {
        navBarRoot = findViewById(R.id.nav_bar_root)
        playerView = findViewById(R.id.live_player_view)
        playerView.useController = false
        radioCover = findViewById(R.id.radio_cover)
        homeScroll = findViewById(R.id.home_scroll)
        homeRowsContainer = findViewById(R.id.home_rows_container)
        liveDrawer = findViewById(R.id.live_drawer)
        liveOsd = findViewById(R.id.live_osd_root)
        liveGuidePanel = findViewById(R.id.live_guide_panel)
        sportsPanel = findViewById(R.id.sports_panel)
        qualityModal = findViewById(R.id.quality_modal)
        qualityContainer = findViewById(R.id.quality_options_container)
        statusOverlay = findViewById(R.id.live_status_overlay)
        spinnerImg = findViewById(R.id.live_spinner)
        statusMsg = findViewById(R.id.live_status_msg)
        retryBtn = findViewById(R.id.live_retry_btn)

        catRv = findViewById(R.id.live_categories_rv)
        chanRv = findViewById(R.id.live_channels_rv)
        guideRv = findViewById(R.id.live_guide_rv)
        searchInput = findViewById(R.id.live_search_input)
        guideChannelTitle = findViewById(R.id.guide_channel_title)

        playerView.setOnClickListener {
            if (activeTab == NavTabId.LIVE) {
                if (liveDrawer.visibility == View.VISIBLE) {
                    enterLiveFullscreen()
                } else {
                    openLiveDrawerOverlay()
                }
            }
        }

        findViewById<View>(R.id.osd_quality_chip).setOnClickListener {
            openQualitySelector()
        }

        findViewById<View>(R.id.guide_back_btn).setOnClickListener {
            liveGuidePanel.visibility = View.GONE
            chanRv.requestFocus()
        }

        retryBtn.setOnClickListener {
            currentChannel?.let { playChannel(it) }
        }
    }

    private fun setupPlayer() {
        val bundle = PlayerHelper.buildAdaptivePlayer(this)
        val exo = bundle.player
        trackSelector = bundle.trackSelector
        bandwidthMeter = bundle.bandwidthMeter
        playerView.player = exo
        exo.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (activeTab != NavTabId.LIVE) {
                    statusOverlay.visibility = View.GONE
                    return
                }
                when (playbackState) {
                    Player.STATE_BUFFERING -> {
                        statusOverlay.visibility = View.VISIBLE
                        spinnerImg.visibility = View.VISIBLE
                        (spinnerImg.drawable as? Animatable)?.start()
                        statusMsg.visibility = View.GONE
                        retryBtn.visibility = View.GONE
                        if (hasRenderedFrameForChannel) {
                            handlePlaybackStall()
                        }
                    }
                    Player.STATE_READY -> {
                        hasRenderedFrameForChannel = true
                        statusOverlay.visibility = View.GONE
                        (spinnerImg.drawable as? Animatable)?.stop()
                        updateQualityChipLabel()
                    }
                    else -> Unit
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (activeTab != NavTabId.LIVE) return
                failedUrlsForChannel.add(currentStreamUrl)
                val ch = currentChannel
                val lowerTier = networkMonitor.stepDown(activeQualityTier)
                val lowerUrl = if (ch != null && lowerTier != null) {
                    ChannelQualityManager.selectOptionForTier(ch, lowerTier).streamUrl
                } else null
                val backupUrl = when {
                    lowerUrl != null && lowerUrl !in failedUrlsForChannel -> lowerUrl
                    else -> ch?.qualities?.firstOrNull { it.streamUrl !in failedUrlsForChannel }?.streamUrl
                        ?: ch?.backupUrls?.firstOrNull { it.second !in failedUrlsForChannel }?.second
                }
                if (backupUrl != null) {
                    if (lowerTier != null && lowerUrl == backupUrl) {
                        activeQualityTier = lowerTier
                        PlayerHelper.applyQualityConstraint(
                            trackSelector,
                            if (selectedQualityMode == QualityTier.AUTO) QualityTier.AUTO else activeQualityTier
                        )
                    }
                    currentStreamUrl = backupUrl
                    PlayerHelper.playUrl(exo, backupUrl)
                    updateQualityChipLabel()
                    Toast.makeText(
                        this@MainActivity,
                        "Alternando para ${activeQualityTier.shortLabel} para manter estabilidade.",
                        Toast.LENGTH_SHORT
                    ).show()
                } else {
                    statusOverlay.visibility = View.VISIBLE
                    spinnerImg.visibility = View.GONE
                    statusMsg.text = "Canal indisponível ou sem conexão."
                    statusMsg.visibility = View.VISIBLE
                    retryBtn.visibility = View.VISIBLE
                }
            }
        })
        player = exo
    }

    private fun checkForUpdatesOnLaunch() {
        if (!AppUpdateManager.shouldRunAutoCheckThisSession()) return
        if (SessionStore.updateManifestUrl.isBlank()) return
        AppUpdateManager.markAutoCheckDone()
        lifecycleScope.launch {
            val res = AppUpdateManager.checkForUpdate()
            if (res is UpdateCheckResult.Error) {
                AppUpdateManager.resetAutoCheckCooldown()
            } else if (res is UpdateCheckResult.UpdateAvailable) {
                val info = res.info
                if (info.mandatory || info.versionCode <= 0 || info.versionCode != SessionStore.dismissedUpdateVersionCode) {
                    AppUpdateDialog.show(this@MainActivity, info)
                }
            }
        }
    }

    private fun setupNavBar() {
        navBar = NavBarController(this, findViewById(R.id.nav_bar_root), activeTab) { tab ->
            when (tab) {
                NavTabId.HOME, NavTabId.LIVE, NavTabId.SPORTS -> {
                    switchTab(tab)
                    true
                }
                else -> false
            }
        }
        navBar.bind()
    }

    private fun handleIntent(intent: Intent?) {
        val channelId = intent?.getStringExtra(EXTRA_CHANNEL_ID)
        if (!channelId.isNullOrBlank()) {
            val ch = DataRepository.channels.firstOrNull { it.id == channelId }
            if (ch != null) {
                switchTab(NavTabId.LIVE, openDrawer = false)
                playChannel(ch)
                return
            }
        }
        val tabName = intent?.getStringExtra(EXTRA_TAB)
        val target = runCatching { NavTabId.valueOf(tabName ?: "") }.getOrDefault(NavTabId.HOME)
        switchTab(target)
    }

    private fun switchTab(tab: NavTabId, openDrawer: Boolean = true) {
        activeTab = tab
        navBar.setActiveTab(tab)
        qualityModal.visibility = View.GONE

        when (tab) {
            NavTabId.HOME -> {
                navBarRoot.visibility = View.VISIBLE
                homeScroll.visibility = View.VISIBLE
                liveDrawer.visibility = View.GONE
                liveGuidePanel.visibility = View.GONE
                liveOsd.visibility = View.GONE
                sportsPanel.visibility = View.GONE
                statusOverlay.visibility = View.GONE
                radioCover.visibility = View.GONE
                player?.pause()
                buildHomeContent()
            }
            NavTabId.LIVE -> {
                handler.removeCallbacks(heroCarouselRunnable)
                homeScroll.visibility = View.GONE
                sportsPanel.visibility = View.GONE
                if (openDrawer) {
                    openLiveDrawerOverlay()
                    if (currentChannel == null) {
                        val last = SessionStore.lastChannelId?.let { id ->
                            DataRepository.channels.firstOrNull { it.id == id }
                        }
                        val first = last ?: DataRepository.channels.firstOrNull { !it.isAdult }
                        if (first != null) playChannel(first, enterFullscreen = false)
                    } else {
                        currentChannel?.let {
                            if (player?.isPlaying != true) PlayerHelper.playUrl(player!!, currentStreamUrl.ifBlank { it.streamUrl })
                        }
                    }
                } else {
                    enterLiveFullscreen()
                }
                refreshChannelList()
            }
            NavTabId.SPORTS -> {
                handler.removeCallbacks(heroCarouselRunnable)
                navBarRoot.visibility = View.VISIBLE
                homeScroll.visibility = View.GONE
                liveDrawer.visibility = View.GONE
                liveGuidePanel.visibility = View.GONE
                liveOsd.visibility = View.GONE
                statusOverlay.visibility = View.GONE
                sportsPanel.visibility = View.VISIBLE
                player?.pause()
                refreshSports()
            }
            else -> Unit
        }
    }

    private fun enterLiveFullscreen() {
        liveDrawer.visibility = View.GONE
        liveGuidePanel.visibility = View.GONE
        navBarRoot.visibility = View.GONE
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        controller.hide(WindowInsetsCompat.Type.systemBars())
        playerView.requestFocus()
    }

    private fun openLiveDrawerOverlay() {
        navBarRoot.visibility = View.VISIBLE
        liveDrawer.visibility = View.VISIBLE
        showOsd()
        chanRv.requestFocus()
        val initialCh = currentChannel ?: DataRepository.channels.firstOrNull { !it.isAdult }
        if (initialCh != null) previewChannelEpg(initialCh)
    }

    // region HOME
    private fun buildHomeContent() {
        val recentMovies = DataRepository.getRecentReleaseMovies(limit = 10)
        heroSuggestions = recentMovies
        val heroCh = DataRepository.channels.firstOrNull()
        val moviesList = DataRepository.getMovies()
        val seriesList = DataRepository.getSeries()
        lastHomeCountsKey = "${DataRepository.channels.size}|${moviesList.size}|${seriesList.size}"
        val heroTitle = findViewById<TextView>(R.id.hero_title)
        val heroMeta = findViewById<TextView>(R.id.hero_meta)
        val heroDesc = findViewById<TextView>(R.id.hero_desc)
        val heroBackdrop = findViewById<ImageView>(R.id.hero_backdrop)
        val heroBadge = findViewById<TextView>(R.id.hero_badge)
        val heroWatchBtn = findViewById<TextView>(R.id.hero_watch_btn)
        val heroPoster = findViewById<ImageView>(R.id.hero_poster)
        val heroControls = findViewById<View>(R.id.hero_controls_row)

        if (heroSuggestions.isNotEmpty()) {
            heroSuggestionIndex = heroSuggestionIndex.coerceIn(0, heroSuggestions.lastIndex)
            heroControls.visibility = if (heroSuggestions.size > 1) View.VISIBLE else View.GONE
            findViewById<View>(R.id.hero_prev_btn).setOnClickListener { stepHeroSuggestion(-1) }
            findViewById<View>(R.id.hero_next_btn).setOnClickListener { stepHeroSuggestion(1) }
            showHeroSuggestion(heroSuggestionIndex, animate = false)
            scheduleHeroCarousel()
        } else if (heroCh != null) {
            handler.removeCallbacks(heroCarouselRunnable)
            heroPoster.visibility = View.GONE
            heroControls.visibility = View.GONE
            heroBadge.text = "● AO VIVO"
            heroTitle.text = heroCh.name
            heroMeta.text = heroCh.categoryName
            heroDesc.text = heroCh.currentShow
            heroBackdrop.setImageDrawable(null)
            heroWatchBtn.text = "▶  Assistir"
            heroWatchBtn.setOnClickListener {
                switchTab(NavTabId.LIVE, openDrawer = false)
                playChannel(heroCh)
            }
        }

        findViewById<View>(R.id.hero_live_btn).setOnClickListener {
            switchTab(NavTabId.LIVE)
        }

        homeRowsContainer.removeAllViews()
        val cw = SessionStore.getContinueWatching()
        if (cw.isNotEmpty()) {
            addHomeRow("Continuar Assistindo") { rv ->
                rv.adapter = ContinueRowAdapter(cw) { item ->
                    if (item.isChannel) {
                        DataRepository.channels.firstOrNull { it.id == item.id }?.let { ch ->
                            switchTab(NavTabId.LIVE, openDrawer = false)
                            playChannel(ch)
                        }
                    } else {
                        val i = Intent(this, VodActivity::class.java)
                        i.putExtra(VodActivity.EXTRA_VOD_ID, item.id)
                        i.putExtra(VodActivity.EXTRA_IS_SERIES, item.isSeries)
                        startActivity(i)
                    }
                }
            }
        }

        val liveChs = DataRepository.channels.filter { !it.isAdult }.take(15)
        if (liveChs.isNotEmpty()) {
            addHomeRow("Canais ao Vivo") { rv ->
                rv.adapter = HomeChannelRowAdapter(liveChs) { ch ->
                    switchTab(NavTabId.LIVE, openDrawer = false)
                    playChannel(ch)
                }
            }
        }

        val launchRow = DataRepository.getRecentReleaseMovies(limit = 15)
        if (launchRow.isNotEmpty()) {
            addHomeRow("Filmes Recém-Lançados") { rv ->
                rv.adapter = HomePosterRowAdapter(launchRow) { vod -> openMovieFromHero(vod) }
            }
        }

        val movies = moviesList.take(15)
        if (movies.isNotEmpty()) {
            addHomeRow("Filmes em Destaque") { rv ->
                rv.adapter = HomePosterRowAdapter(movies) { vod -> openMovieFromHero(vod) }
            }
        }

        val series = seriesList.take(15)
        if (series.isNotEmpty()) {
            addHomeRow("Séries em Alta") { rv ->
                rv.adapter = HomePosterRowAdapter(series) { vod ->
                    val i = Intent(this, VodActivity::class.java)
                    i.putExtra(VodActivity.EXTRA_VOD_ID, vod.id)
                    i.putExtra(VodActivity.EXTRA_IS_SERIES, true)
                    startActivity(i)
                }
            }
        }
    }

    private fun scheduleHeroCarousel() {
        handler.removeCallbacks(heroCarouselRunnable)
        if (activeTab == NavTabId.HOME && heroSuggestions.size > 1) {
            handler.postDelayed(heroCarouselRunnable, HERO_ROTATE_MS)
        }
    }

    private fun stepHeroSuggestion(delta: Int) {
        val total = heroSuggestions.size
        if (total <= 1) return
        val next = (heroSuggestionIndex + delta + total) % total
        showHeroSuggestion(next, animate = true)
        scheduleHeroCarousel()
    }

    private fun showHeroSuggestion(index: Int, animate: Boolean) {
        val item = heroSuggestions.getOrNull(index) ?: return
        heroSuggestionIndex = index

        val infoCol = findViewById<View>(R.id.hero_info_col)
        val heroBadge = findViewById<TextView>(R.id.hero_badge)
        val heroTitle = findViewById<TextView>(R.id.hero_title)
        val heroMeta = findViewById<TextView>(R.id.hero_meta)
        val heroDesc = findViewById<TextView>(R.id.hero_desc)
        val heroBackdrop = findViewById<ImageView>(R.id.hero_backdrop)
        val heroPoster = findViewById<ImageView>(R.id.hero_poster)
        val heroWatchBtn = findViewById<TextView>(R.id.hero_watch_btn)
        val pageTv = findViewById<TextView>(R.id.hero_page_indicator)
        val dotsBar = findViewById<LinearLayout>(R.id.hero_dots_bar)

        fun bindViews(vod: VodItem) {
            heroBadge.text = if (heroSuggestions.size > 1) {
                "★ RECÉM-LANÇADO · SUGESTÃO ${index + 1}/${heroSuggestions.size}"
            } else {
                "★ RECÉM-LANÇADO"
            }
            heroTitle.text = vod.title
            heroMeta.text = listOfNotNull(
                vod.year.takeIf { it.isNotBlank() },
                vod.genre.takeIf { it.isNotBlank() },
                vod.duration.takeIf { it.isNotBlank() },
                vod.rating.takeIf { it.isNotBlank() }?.let { "★ $it" }
            ).joinToString(" · ")
            heroDesc.text = vod.synopsis.ifBlank { "Sugestão de filme recém-lançado para assistir agora." }

            val bgUrl = vod.backdropUrl.ifBlank { vod.posterUrl }
            if (bgUrl.isNotBlank()) {
                Glide.with(this).load(bgUrl).into(heroBackdrop)
            } else {
                heroBackdrop.setImageDrawable(null)
            }

            val posterUrl = vod.posterUrl.ifBlank { vod.backdropUrl }
            if (posterUrl.isNotBlank()) {
                heroPoster.visibility = View.VISIBLE
                Glide.with(this).load(posterUrl).placeholder(R.drawable.bg_poster_ph).into(heroPoster)
            } else {
                heroPoster.visibility = View.GONE
            }

            heroWatchBtn.text = "▶  Assistir Filme"
            heroWatchBtn.setOnClickListener { openMovieFromHero(vod) }
        }

        if (animate) {
            infoCol.animate().cancel()
            infoCol.alpha = 0.25f
            bindViews(item)
            infoCol.animate().alpha(1f).setDuration(260L).start()
        } else {
            bindViews(item)
        }

        pageTv.text = "${index + 1} / ${heroSuggestions.size}"
        dotsBar.removeAllViews()
        val density = resources.displayMetrics.density
        heroSuggestions.indices.forEach { dotIdx ->
            val active = dotIdx == index
            val dot = View(this).apply {
                val w = ((if (active) 18 else 7) * density).toInt()
                val h = (6 * density).toInt()
                layoutParams = LinearLayout.LayoutParams(w, h).apply {
                    marginEnd = (4 * density).toInt()
                }
                setBackgroundColor(if (active) getColor(R.color.accent) else 0x66FFFFFF)
                isClickable = true
                setOnClickListener {
                    showHeroSuggestion(dotIdx, animate = true)
                    scheduleHeroCarousel()
                }
            }
            dotsBar.addView(dot)
        }

        if (item.synopsis == "Disponível no catálogo sob demanda." && item.id.startsWith("xt_vod_")) {
            heroEnrichJob?.cancel()
            heroEnrichJob = lifecycleScope.launch {
                val enriched = DataRepository.getEnrichedVod(item)
                if (heroSuggestions.getOrNull(heroSuggestionIndex)?.id == enriched.id) {
                    heroSuggestions = heroSuggestions.map { if (it.id == enriched.id) enriched else it }
                    heroDesc.text = enriched.synopsis.ifBlank { heroDesc.text }
                }
            }
        }
    }

    private fun openMovieFromHero(vod: VodItem) {
        val i = Intent(this, VodActivity::class.java)
        i.putExtra(VodActivity.EXTRA_VOD_ID, vod.id)
        i.putExtra(VodActivity.EXTRA_IS_SERIES, false)
        startActivity(i)
    }

    private fun addHomeRow(title: String, configure: (RecyclerView) -> Unit) {
        val row = LayoutInflater.from(this).inflate(R.layout.item_home_row, homeRowsContainer, false)
        row.findViewById<TextView>(R.id.row_title).text = title
        val rv = row.findViewById<RecyclerView>(R.id.row_recycler)
        rv.layoutManager = LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false)
        configure(rv)
        homeRowsContainer.addView(row)
    }
    // endregion

    // region LIVE TV
    private fun setupLiveLists() {
        val cats = DataRepository.categories
        selectedCategory = cats.firstOrNull { it.id == "all" } ?: cats.firstOrNull()

        catRv.layoutManager = LinearLayoutManager(this)
        catRv.itemAnimator = null
        catAdapter = CategoryAdapter(cats, selectedCategory?.id ?: "all") { cat ->
            if (cat.isAdult && !unlockedAdultCats.contains(cat.id)) {
                PinDialog.promptPin(this, "Categoria bloqueada", "Digite o PIN para abrir ${cat.name}") {
                    unlockedAdultCats.add(cat.id)
                    selectCategory(cat)
                }
            } else {
                selectCategory(cat)
            }
        }
        catRv.adapter = catAdapter

        chanRv.layoutManager = LinearLayoutManager(this)
        chanRv.itemAnimator = null
        chanAdapter = ChannelAdapter(
            emptyList(),
            onChannelClick = { ch ->
                if (ch.isAdult && !unlockedAdultCats.contains(ch.categoryId)) {
                    PinDialog.promptPin(this) {
                        unlockedAdultCats.add(ch.categoryId)
                        playChannel(ch)
                    }
                } else {
                    playChannel(ch)
                }
            },
            onChannelFocused = { ch -> previewChannelEpg(ch, focusGuideOnLoad = false) },
            onGuideRight = { ch -> openGuide(ch) },
            onGuideClick = { ch -> openGuide(ch) },
            onFavoriteToggle = { ch ->
                val added = SessionStore.toggleFavoriteChannel(ch.id)
                Toast.makeText(
                    this,
                    if (added) "Adicionado aos favoritos ★" else "Removido dos favoritos",
                    Toast.LENGTH_SHORT
                ).show()
                refreshChannelList()
            }
        )
        chanRv.adapter = chanAdapter
        chanRv.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrolled(rv: RecyclerView, dx: Int, dy: Int) {
                val lm = rv.layoutManager as? LinearLayoutManager ?: return
                val first = lm.findFirstVisibleItemPosition().coerceAtLeast(0)
                val last = lm.findLastVisibleItemPosition().coerceAtLeast(first)
                val slice = chanAdapter.snapshotRange(first, last + 25)
                if (slice.isNotEmpty()) DataRepository.prefetchEpgForChannels(slice, maxFetch = 40)
            }
        })

        guideRv.layoutManager = LinearLayoutManager(this)
        guideRv.itemAnimator = null
        guideAdapter = GuideAdapter(
            onClick = { program ->
                val ch = guidePreviewChannel ?: currentChannel ?: return@GuideAdapter
                if (program.catchupUrl != null) {
                    currentChannel = ch
                    currentStreamUrl = program.catchupUrl
                    player?.let { PlayerHelper.playUrl(it, program.catchupUrl) }
                    Toast.makeText(this, "Reproduzindo replay: ${program.title}", Toast.LENGTH_SHORT).show()
                } else {
                    playChannel(ch)
                }
                enterLiveFullscreen()
            },
            onReturnToChannels = { chanRv.requestFocus() }
        )
        guideRv.adapter = guideAdapter

        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = refreshChannelList()
            override fun afterTextChanged(s: Editable?) = Unit
        })

        refreshChannelList()
    }

    private fun selectCategory(cat: Category) {
        selectedCategory = cat
        catAdapter.setSelected(cat.id)
        refreshChannelList()
    }

    private fun refreshChannelList() {
        lastLiveSignature = liveSignature()
        val cats = DataRepository.categories
        catAdapter.updateCategories(cats, selectedCategory?.id ?: "all")
        val cat = selectedCategory ?: cats.firstOrNull() ?: return
        val filtered = DataRepository.channelsForCategory(cat, searchInput.text?.toString() ?: "")

        val focusedChild = if (chanRv.hasFocus()) chanRv.focusedChild else null
        val focusedPos = focusedChild?.let { chanRv.getChildAdapterPosition(it) } ?: RecyclerView.NO_POSITION
        val focusedChannelId = if (focusedPos in 0 until chanAdapter.itemCount) {
            chanAdapter.channelIdAt(focusedPos)
        } else null

        val didReset = chanAdapter.update(filtered, currentChannel?.id)
        if (didReset && focusedChannelId != null) {
            val newIdx = filtered.indexOfFirst { it.id == focusedChannelId }
            if (newIdx >= 0) {
                chanRv.scrollToPosition(newIdx)
                chanRv.post {
                    chanRv.findViewHolderForAdapterPosition(newIdx)?.itemView?.requestFocus()
                }
            }
        }
        DataRepository.prefetchEpgForChannels(filtered)
    }

    private fun refreshAllEpgUi() {
        chanAdapter.refreshVisibleEpg()
        if (liveGuidePanel.visibility == View.VISIBLE) {
            val guideCh = guidePreviewChannel ?: currentChannel
            if (guideCh != null) {
                val cached = DataRepository.getCachedEpg(guideCh.id)
                if (cached != null) {
                    bindGuidePanelData(guideCh, cached, focusGuideOnLoad = false)
                }
            }
        }
        if (liveOsd.visibility == View.VISIBLE) {
            val ch = currentChannel
            if (ch != null) {
                val epg = DataRepository.getCachedEpg(ch.id) ?: currentEpg
                currentEpg = epg
                updateOsdViews(ch, epg)
            }
        }
    }

    private fun playChannel(ch: Channel, enterFullscreen: Boolean = true) {
        currentChannel = ch
        hasRenderedFrameForChannel = false
        recentStallTimestamps.clear()
        failedUrlsForChannel.clear()
        consecutiveDowngradeVotes = 0
        consecutiveUpgradeVotes = 0

        if (enterFullscreen) {
            enterLiveFullscreen()
        }

        selectedQualityMode = SessionStore.getChannelQualityPref(ch.id)
        val snapshot = networkMonitor.evaluate(bandwidthMeter?.bitrateEstimate ?: -1L)
        activeQualityTier = if (selectedQualityMode == QualityTier.AUTO) {
            snapshot.recommendedTier
        } else {
            selectedQualityMode
        }

        val option = ChannelQualityManager.selectOptionForTier(ch, activeQualityTier)
        currentStreamUrl = option.streamUrl
        lastQualitySwitchMs = System.currentTimeMillis()

        SessionStore.lastChannelId = ch.id
        SessionStore.upsertContinueWatching(
            ContinueItem(
                id = ch.id,
                title = ch.name,
                subtitle = ch.currentShow.ifBlank { ch.categoryName },
                thumbUrl = ch.logoUrl,
                positionMs = 1L,
                durationMs = 10L,
                isChannel = true
            )
        )
        radioCover.visibility = if (ch.isRadio) View.VISIBLE else View.GONE
        PlayerHelper.applyQualityConstraint(
            trackSelector,
            if (selectedQualityMode == QualityTier.AUTO) QualityTier.AUTO else activeQualityTier
        )
        player?.let { PlayerHelper.playUrl(it, option.streamUrl) }
        chanAdapter.setPlayingId(ch.id)
        loadAndShowOsd(ch)
        handler.removeCallbacks(adaptiveMonitorRunnable)
        handler.postDelayed(adaptiveMonitorRunnable, 6000L)
    }

    private fun switchChannelQuality(tier: QualityTier, reasonToast: String? = null) {
        val ch = currentChannel ?: return
        selectedQualityMode = tier
        SessionStore.setChannelQualityPref(ch.id, tier)

        val snapshot = networkMonitor.evaluate(bandwidthMeter?.bitrateEstimate ?: -1L)
        val targetTier = if (tier == QualityTier.AUTO) snapshot.recommendedTier else tier
        applyActiveTierStream(ch, targetTier, fromAutoMode = (tier == QualityTier.AUTO), reasonToast = reasonToast)
    }

    private fun applyActiveTierStream(
        ch: Channel,
        targetTier: QualityTier,
        fromAutoMode: Boolean,
        reasonToast: String? = null
    ) {
        activeQualityTier = targetTier
        val option = ChannelQualityManager.selectOptionForTier(ch, targetTier)
        PlayerHelper.applyQualityConstraint(
            trackSelector,
            if (fromAutoMode) QualityTier.AUTO else targetTier
        )
        if (option.streamUrl != currentStreamUrl) {
            hasRenderedFrameForChannel = false
            recentStallTimestamps.clear()
            currentStreamUrl = option.streamUrl
            player?.let { PlayerHelper.playUrl(it, option.streamUrl) }
        }
        lastQualitySwitchMs = System.currentTimeMillis()
        updateQualityChipLabel()
        if (!reasonToast.isNullOrBlank()) {
            Toast.makeText(this, reasonToast, Toast.LENGTH_SHORT).show()
        }
    }

    private fun handlePlaybackStall() {
        if (selectedQualityMode != QualityTier.AUTO) return
        val ch = currentChannel ?: return
        val now = System.currentTimeMillis()
        recentStallTimestamps.addLast(now)
        while (recentStallTimestamps.isNotEmpty() && now - recentStallTimestamps.first() > 25_000L) {
            recentStallTimestamps.removeFirst()
        }
        if (recentStallTimestamps.size >= 2 && now - lastQualitySwitchMs >= 12_000L) {
            val lower = networkMonitor.stepDown(activeQualityTier) ?: return
            recentStallTimestamps.clear()
            consecutiveDowngradeVotes = 0
            consecutiveUpgradeVotes = 0
            applyActiveTierStream(
                ch = ch,
                targetTier = lower,
                fromAutoMode = true,
                reasonToast = "Internet instável · ajustando para ${lower.shortLabel}"
            )
            showOsd()
        }
    }

    private fun evaluateAdaptiveBandwidth() {
        if (activeTab != NavTabId.LIVE) return
        val ch = currentChannel ?: return
        val exo = player ?: return
        if (!exo.isPlaying && exo.playbackState != Player.STATE_BUFFERING) return

        val snapshot = networkMonitor.evaluate(bandwidthMeter?.bitrateEstimate ?: -1L)
        updateQualityChipLabel(snapshot)

        if (selectedQualityMode != QualityTier.AUTO) return
        val now = System.currentTimeMillis()
        val recommended = snapshot.recommendedTier

        if (recommended.maxHeight < activeQualityTier.maxHeight) {
            consecutiveDowngradeVotes++
            consecutiveUpgradeVotes = 0
            if (consecutiveDowngradeVotes >= 2 && now - lastQualitySwitchMs >= 18_000L) {
                val lower = networkMonitor.stepDown(activeQualityTier) ?: return
                consecutiveDowngradeVotes = 0
                applyActiveTierStream(
                    ch = ch,
                    targetTier = lower,
                    fromAutoMode = true,
                    reasonToast = "Internet ${snapshot.formattedSummary()} · ajustando para ${lower.shortLabel}"
                )
                showOsd()
            }
        } else if (recommended.maxHeight > activeQualityTier.maxHeight) {
            val noRecentStalls = recentStallTimestamps.none { now - it < 30_000L }
            if (noRecentStalls) {
                consecutiveUpgradeVotes++
                consecutiveDowngradeVotes = 0
                if (consecutiveUpgradeVotes >= 3 && now - lastQualitySwitchMs >= 25_000L) {
                    val higher = networkMonitor.stepUp(activeQualityTier) ?: return
                    consecutiveUpgradeVotes = 0
                    applyActiveTierStream(
                        ch = ch,
                        targetTier = higher,
                        fromAutoMode = true,
                        reasonToast = "Conexão estável · melhorando para ${higher.shortLabel}"
                    )
                    showOsd()
                }
            }
        } else {
            consecutiveDowngradeVotes = 0
            consecutiveUpgradeVotes = 0
        }
    }

    private fun updateQualityChipLabel(snapshot: NetworkStatusSnapshot = networkMonitor.evaluate(bandwidthMeter?.bitrateEstimate ?: -1L)) {
        val qualChip = findViewById<TextView>(R.id.osd_quality_chip)
        val netInfo = findViewById<TextView>(R.id.osd_network_info)
        qualChip.text = if (selectedQualityMode == QualityTier.AUTO) {
            "Qualidade: AUTO · ${activeQualityTier.shortLabel} ▾"
        } else {
            "Qualidade: ${activeQualityTier.shortLabel} ▾"
        }
        netInfo.text = snapshot.formattedSummary()
        netInfo.visibility = View.VISIBLE
    }

    private fun loadAndShowOsd(ch: Channel) {
        lifecycleScope.launch {
            currentEpg = DataRepository.getEpgForChannel(ch)
            updateOsdViews(ch, currentEpg)
            showOsd()
            if (liveGuidePanel.visibility == View.VISIBLE) {
                guideChannelTitle.text = ch.name
                guideAdapter.update(currentEpg)
            }
        }
    }

    private fun updateOsdViews(ch: Channel, epg: List<EpgProgram>) {
        val logo = findViewById<ImageView>(R.id.osd_channel_logo)
        Glide.with(this).load(ch.logoUrl).into(logo)
        findViewById<TextView>(R.id.osd_channel_num).text = ch.number.toString()
        findViewById<TextView>(R.id.osd_channel_name).text = ch.name
        findViewById<TextView>(R.id.osd_clock).text = timeFmt.format(Date())

        val now = System.currentTimeMillis()
        val cur = epg.firstOrNull { it.isLive(now) }
        val nxt = epg.firstOrNull { it.startMs > now }
        val titleView = findViewById<TextView>(R.id.osd_program_title)
        val descView = findViewById<TextView>(R.id.osd_program_desc)
        val progBar = findViewById<ProgressBar>(R.id.osd_progress)
        val nextView = findViewById<TextView>(R.id.osd_next_program)
        val qualChip = findViewById<TextView>(R.id.osd_quality_chip)

        if (cur != null) {
            titleView.text = cur.title
            descView.text = cur.description
            descView.visibility = if (cur.description.isNotBlank()) View.VISIBLE else View.GONE
            progBar.visibility = View.VISIBLE
            progBar.progress = cur.progressPercent(now)
        } else {
            titleView.text = ch.currentShow.ifBlank { ch.name }
            descView.visibility = View.GONE
            progBar.visibility = View.GONE
        }

        nextView.text = if (nxt != null) {
            "A seguir (${timeFmt.format(Date(nxt.startMs))}): ${nxt.title}"
        } else {
            ch.nextShow
        }
        updateQualityChipLabel()
    }

    private fun showOsd() {
        liveOsd.visibility = View.VISIBLE
        handler.removeCallbacks(hideOsdRunnable)
        handler.postDelayed(hideOsdRunnable, 5500L)
    }

    private fun openGuide(ch: Channel) {
        previewChannelEpg(ch, focusGuideOnLoad = true)
    }

    private fun previewChannelEpg(ch: Channel, focusGuideOnLoad: Boolean = false) {
        guidePreviewChannel = ch
        guideChannelTitle.text = ch.name
        liveGuidePanel.visibility = View.VISIBLE

        val cached = DataRepository.getCachedEpg(ch.id)
        if (cached != null) {
            bindGuidePanelData(ch, cached, focusGuideOnLoad)
            return
        }

        findViewById<View>(R.id.guide_now_box).visibility = View.GONE
        val emptyView = findViewById<TextView>(R.id.guide_empty_text)
        emptyView.text = "Buscando programação de ${ch.name}…"
        emptyView.visibility = View.VISIBLE
        guideAdapter.update(emptyList())

        epgPreviewJob?.cancel()
        epgPreviewJob = lifecycleScope.launch {
            if (!focusGuideOnLoad) delay(120L)
            val list = DataRepository.getEpgForChannel(ch)
            if (guidePreviewChannel?.id == ch.id) {
                bindGuidePanelData(ch, list, focusGuideOnLoad)
                if (currentChannel?.id == ch.id) {
                    currentEpg = list
                    updateOsdViews(ch, list)
                }
                chanAdapter.notifyChannelEpgUpdated(ch.id)
            }
        }
    }

    private fun bindGuidePanelData(ch: Channel, list: List<EpgProgram>, focusGuideOnLoad: Boolean) {
        val nowBox = findViewById<View>(R.id.guide_now_box)
        val emptyView = findViewById<TextView>(R.id.guide_empty_text)

        if (list.isEmpty()) {
            nowBox.visibility = View.GONE
            emptyView.text = "Este canal não possui programação (EPG) informada pela lista."
            emptyView.visibility = View.VISIBLE
            guideAdapter.update(emptyList())
            if (focusGuideOnLoad) {
                Toast.makeText(this, "Sem guia (EPG) para ${ch.name}", Toast.LENGTH_SHORT).show()
            }
            return
        }

        emptyView.visibility = View.GONE
        val now = System.currentTimeMillis()
        val liveIdx = list.indexOfFirst { it.isLive(now) }
        val activeProg = if (liveIdx >= 0) list[liveIdx] else list.firstOrNull { !it.isPast(now) }

        if (activeProg != null) {
            nowBox.visibility = View.VISIBLE
            findViewById<TextView>(R.id.guide_now_time).text =
                "${timeFmt.format(Date(activeProg.startMs))} - ${timeFmt.format(Date(activeProg.endMs))}"
            findViewById<TextView>(R.id.guide_now_title).text = activeProg.title
            val descTv = findViewById<TextView>(R.id.guide_now_desc)
            descTv.text = activeProg.description
            descTv.visibility = if (activeProg.description.isNotBlank()) View.VISIBLE else View.GONE
            findViewById<ProgressBar>(R.id.guide_now_progress).progress = activeProg.progressPercent(now)
        } else {
            nowBox.visibility = View.GONE
        }

        guideAdapter.update(list)
        val targetPos = (if (liveIdx >= 0) liveIdx else list.indexOfFirst { !it.isPast(now) }).coerceAtLeast(0)
        if (focusGuideOnLoad) {
            guideRv.scrollToPosition(targetPos)
            guideRv.post {
                guideRv.findViewHolderForAdapterPosition(targetPos)?.itemView?.requestFocus()
                    ?: guideRv.requestFocus()
            }
        } else if (liveIdx >= 0 && !guideRv.hasFocus()) {
            guideRv.scrollToPosition(liveIdx)
        }
    }

    private fun openQualitySelector() {
        val ch = currentChannel ?: return
        val snapshot = networkMonitor.evaluate(bandwidthMeter?.bitrateEstimate ?: -1L)

        findViewById<TextView>(R.id.quality_modal_title).text = "Qualidade · ${ch.name}"
        findViewById<TextView>(R.id.quality_modal_subtitle).text =
            "Internet: ${snapshot.formattedSummary()} · Recomendado: ${snapshot.recommendedTier.shortLabel}"

        qualityContainer.removeAllViews()

        val allOptions = buildList {
            add(
                Triple(
                    QualityTier.AUTO,
                    "Auto · Melhor para sua internet (${snapshot.recommendedTier.shortLabel})",
                    null as String?
                )
            )
            QualityTier.selectableManualTiers.forEach { tier ->
                val opt = ch.qualities.firstOrNull { it.tier == tier }
                val sourceHint = if (opt?.isDedicatedStream == true && opt.label != tier.shortLabel) {
                    " · ${opt.label}"
                } else ""
                add(Triple(tier, "${tier.displayLabel}$sourceHint", opt?.streamUrl))
            }
        }

        var focusTarget: View? = null
        allOptions.forEach { (tier, label, _) ->
            val isSelected = selectedQualityMode == tier
            val tv = TextView(this).apply {
                text = if (isSelected) "✓  $label" else "    $label"
                textSize = 14.5f
                setTextColor(getColor(R.color.text))
                setBackgroundResource(R.drawable.item_focus_bg)
                isFocusable = true
                isFocusableInTouchMode = true
                setPadding(22, 20, 22, 20)
                setOnClickListener {
                    switchChannelQuality(tier)
                    qualityModal.visibility = View.GONE
                    showOsd()
                }
            }
            if (isSelected) focusTarget = tv
            qualityContainer.addView(tv)
        }

        // Extra backup streams if present (e.g., Xtream TS Direct)
        val extraBackups = ch.backupUrls.filter { (lbl, url) ->
            ChannelQualityManager.detectTierFromLabel(lbl) == null && url.isNotBlank()
        }
        extraBackups.forEach { (lbl, url) ->
            val isSelected = selectedQualityMode != QualityTier.AUTO && url == currentStreamUrl
            val tv = TextView(this).apply {
                text = if (isSelected) "✓  Fonte extra: $lbl" else "    Fonte extra: $lbl"
                textSize = 14f
                setTextColor(getColor(R.color.muted))
                setBackgroundResource(R.drawable.item_focus_bg)
                isFocusable = true
                isFocusableInTouchMode = true
                setPadding(22, 18, 22, 18)
                setOnClickListener {
                    currentStreamUrl = url
                    player?.let { PlayerHelper.playUrl(it, url) }
                    qualityModal.visibility = View.GONE
                    showOsd()
                }
            }
            qualityContainer.addView(tv)
        }

        qualityModal.visibility = View.VISIBLE
        (focusTarget ?: qualityContainer.getChildAt(0))?.requestFocus()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (activeTab == NavTabId.LIVE && liveDrawer.visibility != View.VISIBLE && qualityModal.visibility != View.VISIBLE) {
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                    val qualChip = findViewById<View>(R.id.osd_quality_chip)
                    if (liveOsd.visibility == View.VISIBLE && qualChip.isFocused) {
                        openQualitySelector()
                        return true
                    }
                    openLiveDrawerOverlay()
                    return true
                }
                KeyEvent.KEYCODE_DPAD_UP -> {
                    stepChannel(-1)
                    return true
                }
                KeyEvent.KEYCODE_DPAD_DOWN -> {
                    stepChannel(1)
                    return true
                }
                KeyEvent.KEYCODE_MENU -> {
                    openQualitySelector()
                    return true
                }
                KeyEvent.KEYCODE_INFO -> {
                    showOsd()
                    findViewById<View>(R.id.osd_quality_chip).requestFocus()
                    return true
                }
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun stepChannel(delta: Int) {
        val list = DataRepository.channels.filter { !it.isAdult }
        if (list.isEmpty()) return
        val idx = list.indexOfFirst { it.id == currentChannel?.id }.coerceAtLeast(0)
        val next = list[(idx + delta + list.size) % list.size]
        playChannel(next)
    }
    // endregion

    // region SPORTS
    private fun setupSports() {
        val gamesRv = findViewById<RecyclerView>(R.id.sports_games_rv)
        gamesRv.layoutManager = LinearLayoutManager(this)
        sportsGamesAdapter = SportsGamesAdapter { game ->
            val ch = DataRepository.channels.firstOrNull { it.id == game.channelId }
                ?: DataRepository.channels.firstOrNull { it.categoryId == "esportes" }
            if (ch != null) {
                switchTab(NavTabId.LIVE, openDrawer = false)
                playChannel(ch)
            } else {
                Toast.makeText(this, "Canal não encontrado", Toast.LENGTH_SHORT).show()
            }
        }
        gamesRv.adapter = sportsGamesAdapter
    }

    private fun refreshSports() {
        val leagues = listOf("Todos os esportes", "Brasileirão Série A", "Champions League", "Premier League", "Copa do Brasil")
        val bar = findViewById<LinearLayout>(R.id.sports_leagues_bar)
        bar.removeAllViews()
        leagues.forEach { lg ->
            val tv = TextView(this).apply {
                text = lg
                textSize = 13.5f
                setTextColor(getColor(R.color.text))
                setBackgroundResource(R.drawable.bg_sport_filter)
                isFocusable = true
                isSelected = lg == selectedLeagueFilter
                setPadding(24, 14, 24, 14)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = 10 }
                setOnClickListener {
                    selectedLeagueFilter = lg
                    refreshSports()
                }
            }
            bar.addView(tv)
        }

        val filteredGames = if (selectedLeagueFilter == "Todos os esportes") {
            DataRepository.sportGames
        } else {
            DataRepository.sportGames.filter { it.league == selectedLeagueFilter }
        }
        sportsGamesAdapter.update(filteredGames)

        val tableLeague = if (DataRepository.standings.containsKey(selectedLeagueFilter)) selectedLeagueFilter else "Brasileirão Série A"
        findViewById<TextView>(R.id.sports_table_league).text = tableLeague
        val standingsBox = findViewById<LinearLayout>(R.id.sports_standings_list)
        standingsBox.removeAllViews()
        DataRepository.standings[tableLeague].orEmpty().forEach { row ->
            val line = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(6, 10, 6, 10)
            }
            val posTv = TextView(this).apply {
                text = "${row.pos}º"
                setTextColor(getColor(R.color.muted))
                textSize = 13f
                layoutParams = LinearLayout.LayoutParams(68, LinearLayout.LayoutParams.WRAP_CONTENT)
            }
            val teamTv = TextView(this).apply {
                text = row.team
                setTextColor(getColor(R.color.text))
                textSize = 13.5f
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val ptsTv = TextView(this).apply {
                text = "${row.points} pts (${row.diff})"
                setTextColor(getColor(R.color.text))
                textSize = 13f
            }
            line.addView(posTv)
            line.addView(teamTv)
            line.addView(ptsTv)
            standingsBox.addView(line)
        }
    }
    // endregion

    private fun showExitConfirm() {
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Sair do ${SessionStore.brandName}?")
            .setMessage("Tem certeza que deseja sair?")
            .setPositiveButton("Sair") { _, _ -> finish() }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    // region ADAPTERS
    private class CategoryAdapter(
        private var items: List<Category>,
        private var selectedId: String,
        private val onClick: (Category) -> Unit
    ) : RecyclerView.Adapter<CategoryAdapter.VH>() {
        class VH(v: View) : RecyclerView.ViewHolder(v) {
            val tv: TextView = v.findViewById(R.id.cat_name)
        }

        fun setSelected(id: String) {
            selectedId = id
            notifyDataSetChanged()
        }

        fun updateCategories(newItems: List<Category>, selId: String) {
            if (items == newItems && selectedId == selId) return
            items = newItems
            selectedId = selId
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
            VH(LayoutInflater.from(parent.context).inflate(R.layout.item_category, parent, false))

        override fun onBindViewHolder(holder: VH, position: Int) {
            val cat = items[position]
            holder.tv.text = cat.name
            holder.tv.isSelected = cat.id == selectedId
            val white = ContextCompat.getColor(holder.tv.context, R.color.text)
            val muted = ContextCompat.getColor(holder.tv.context, R.color.muted)
            holder.tv.setTextColor(if (cat.id == selectedId) white else muted)
            holder.tv.setOnClickListener { onClick(cat) }
        }

        override fun getItemCount(): Int = items.size
    }

    private class ChannelAdapter(
        private var items: List<Channel>,
        private val onChannelClick: (Channel) -> Unit,
        private val onChannelFocused: (Channel) -> Unit,
        private val onGuideRight: (Channel) -> Unit,
        private val onGuideClick: (Channel) -> Unit,
        private val onFavoriteToggle: (Channel) -> Unit
    ) : RecyclerView.Adapter<ChannelAdapter.VH>() {
        private var playingId: String? = null

        class VH(v: View) : RecyclerView.ViewHolder(v) {
            val logo: ImageView = v.findViewById(R.id.ch_logo)
            val name: TextView = v.findViewById(R.id.ch_name)
            val epg: TextView = v.findViewById(R.id.ch_epg)
            val progress: ProgressBar = v.findViewById(R.id.ch_progress)
            val favStar: TextView = v.findViewById(R.id.ch_fav_star)
            val num: TextView = v.findViewById(R.id.ch_number)
            val guideBtn: View = v.findViewById(R.id.ch_guide_btn)
        }

        companion object {
            private const val PAYLOAD_EPG = "epg"
            private const val PAYLOAD_SELECTED = "sel"
        }

        fun channelIdAt(position: Int): String? = items.getOrNull(position)?.id

        fun snapshotRange(fromIndex: Int, toIndexInclusive: Int): List<Channel> {
            if (items.isEmpty() || fromIndex >= items.size) return emptyList()
            val start = fromIndex.coerceAtLeast(0)
            val end = toIndexInclusive.coerceAtMost(items.lastIndex)
            if (end < start) return emptyList()
            return items.subList(start, end + 1).toList()
        }

        fun update(newItems: List<Channel>, activeId: String?): Boolean {
            if (items == newItems) {
                if (activeId != null && playingId != activeId) setPlayingId(activeId) else playingId = activeId
                return false
            }
            if (items.isNotEmpty() && newItems.size > items.size && newItems.subList(0, items.size) == items) {
                val oldSize = items.size
                items = newItems
                notifyItemRangeInserted(oldSize, newItems.size - oldSize)
                if (activeId != null && playingId != activeId) setPlayingId(activeId) else playingId = activeId
                return false
            }
            items = newItems
            playingId = activeId
            notifyDataSetChanged()
            return true
        }

        fun setPlayingId(id: String) {
            if (playingId == id) return
            val prevId = playingId
            playingId = id
            val prevIdx = prevId?.let { p -> items.indexOfFirst { it.id == p } } ?: -1
            val newIdx = items.indexOfFirst { it.id == id }
            if (prevIdx >= 0) notifyItemChanged(prevIdx, PAYLOAD_SELECTED)
            if (newIdx >= 0) notifyItemChanged(newIdx, PAYLOAD_SELECTED)
        }

        fun notifyChannelEpgUpdated(channelId: String) {
            val idx = items.indexOfFirst { it.id == channelId }
            if (idx >= 0) notifyItemChanged(idx, PAYLOAD_EPG)
        }

        fun refreshVisibleEpg() {
            if (items.isNotEmpty()) {
                notifyItemRangeChanged(0, items.size, PAYLOAD_EPG)
            }
        }

        private fun bindEpgSubtitle(holder: VH, ch: Channel) {
            val now = System.currentTimeMillis()
            val cachedEpg = DataRepository.getCachedEpg(ch.id)
            val liveProg = cachedEpg?.firstOrNull { it.isLive(now) }
            val nextProg = if (liveProg == null) cachedEpg?.firstOrNull { !it.isPast(now) } else null
            val showTitle = when {
                liveProg != null && liveProg.title.isNotBlank() -> liveProg.title
                nextProg != null && nextProg.title.isNotBlank() -> "A seguir: ${nextProg.title}"
                else -> ch.currentShow
            }
            if (showTitle.isNotBlank()) {
                holder.epg.visibility = View.VISIBLE
                holder.epg.text = showTitle
                if (liveProg != null || ch.currentShow.isNotBlank()) {
                    holder.progress.visibility = View.VISIBLE
                    holder.progress.progress = liveProg?.progressPercent(now) ?: 420
                } else {
                    holder.progress.visibility = View.GONE
                }
            } else {
                holder.epg.visibility = View.GONE
                holder.progress.visibility = View.GONE
            }
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
            VH(LayoutInflater.from(parent.context).inflate(R.layout.item_channel, parent, false))

        override fun onBindViewHolder(holder: VH, position: Int, payloads: MutableList<Any>) {
            if (payloads.isNotEmpty()) {
                val ch = items[position]
                if (payloads.contains(PAYLOAD_EPG)) bindEpgSubtitle(holder, ch)
                if (payloads.contains(PAYLOAD_SELECTED)) holder.itemView.isSelected = ch.id == playingId
                return
            }
            super.onBindViewHolder(holder, position, payloads)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val ch = items[position]
            val favs = SessionStore.getFavoriteChannelIds()
            holder.itemView.isSelected = ch.id == playingId
            holder.name.text = ch.name
            holder.num.text = ch.number.toString()
            holder.favStar.visibility = if (favs.contains(ch.id)) View.VISIBLE else View.GONE
            bindEpgSubtitle(holder, ch)

            Glide.with(holder.logo).load(ch.logoUrl).placeholder(R.drawable.bg_card_ph).into(holder.logo)
            holder.itemView.setOnFocusChangeListener { _, hasFocus ->
                if (hasFocus) onChannelFocused(ch)
            }
            holder.itemView.setOnHoverListener { _, event ->
                if (event.actionMasked == MotionEvent.ACTION_HOVER_ENTER) {
                    onChannelFocused(ch)
                }
                false
            }
            holder.itemView.setOnKeyListener { _, keyCode, event ->
                if (event.action == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) {
                    onGuideRight(ch)
                    true
                } else {
                    false
                }
            }
            holder.itemView.setOnClickListener { onChannelClick(ch) }
            holder.itemView.setOnLongClickListener {
                onFavoriteToggle(ch)
                true
            }
            holder.guideBtn.setOnClickListener { onGuideClick(ch) }
        }

        override fun getItemCount(): Int = items.size
    }

    private class GuideAdapter(
        private val onClick: (EpgProgram) -> Unit,
        private val onReturnToChannels: () -> Unit
    ) : RecyclerView.Adapter<GuideAdapter.VH>() {
        private var items: List<EpgProgram> = emptyList()
        private val fmt = SimpleDateFormat("HH:mm", Locale.getDefault())
        private val dayFmt = SimpleDateFormat("dd/MM", Locale.getDefault())

        class VH(v: View) : RecyclerView.ViewHolder(v) {
            val dayHeader: TextView = v.findViewById(R.id.guide_day_header)
            val row: View = v.findViewById(R.id.guide_row)
            val time: TextView = v.findViewById(R.id.guide_time)
            val title: TextView = v.findViewById(R.id.guide_title)
            val desc: TextView = v.findViewById(R.id.guide_desc)
            val liveTag: TextView = v.findViewById(R.id.guide_live_tag)
            val replayIcon: View = v.findViewById(R.id.guide_replay_icon)
            val progress: ProgressBar = v.findViewById(R.id.guide_progress)
        }

        fun update(newItems: List<EpgProgram>) {
            if (items == newItems) return
            items = newItems
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
            VH(LayoutInflater.from(parent.context).inflate(R.layout.item_guide, parent, false))

        override fun onBindViewHolder(holder: VH, position: Int) {
            val item = items[position]
            val now = System.currentTimeMillis()
            val curDay = dayFmt.format(Date(item.startMs))
            val prevDay = if (position > 0) dayFmt.format(Date(items[position - 1].startMs)) else null
            val todayStr = dayFmt.format(Date(now))
            if (curDay != prevDay) {
                holder.dayHeader.visibility = View.VISIBLE
                holder.dayHeader.text = if (curDay == todayStr) "Hoje" else curDay
            } else {
                holder.dayHeader.visibility = View.GONE
            }
            holder.time.text = "${fmt.format(Date(item.startMs))} - ${fmt.format(Date(item.endMs))}"
            holder.title.text = item.title
            holder.desc.text = item.description
            holder.desc.visibility = if (item.description.isNotBlank()) View.VISIBLE else View.GONE
            val live = item.isLive(now)
            holder.liveTag.visibility = if (live) View.VISIBLE else View.GONE
            holder.progress.visibility = if (live) View.VISIBLE else View.GONE
            if (live) holder.progress.progress = (item.progressPercent(now) / 10).coerceIn(0, 100)
            holder.replayIcon.visibility = if (item.isPast(now) && item.catchupUrl != null) View.VISIBLE else View.GONE
            holder.row.setOnClickListener { onClick(item) }
            holder.row.setOnKeyListener { _, keyCode, event ->
                if (event.action == KeyEvent.ACTION_DOWN && keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
                    onReturnToChannels()
                    true
                } else {
                    false
                }
            }
        }

        override fun getItemCount(): Int = items.size
    }

    private class HomeChannelRowAdapter(
        private val items: List<Channel>,
        private val onClick: (Channel) -> Unit
    ) : RecyclerView.Adapter<HomeChannelRowAdapter.VH>() {
        class VH(v: View) : RecyclerView.ViewHolder(v) {
            val logo: ImageView = v.findViewById(R.id.card_logo)
            val badge: TextView = v.findViewById(R.id.card_num_badge)
            val progress: ProgressBar = v.findViewById(R.id.card_progress)
            val title: TextView = v.findViewById(R.id.card_title)
            val sub: TextView = v.findViewById(R.id.card_sub)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
            VH(LayoutInflater.from(parent.context).inflate(R.layout.home_channel_card, parent, false))

        override fun onBindViewHolder(holder: VH, position: Int) {
            val ch = items[position]
            holder.badge.text = "CH ${ch.number}"
            holder.title.text = ch.name
            holder.sub.text = ch.currentShow.ifBlank { ch.categoryName }
            holder.progress.progress = 45
            Glide.with(holder.logo).load(ch.logoUrl).into(holder.logo)
            holder.itemView.setOnClickListener { onClick(ch) }
        }

        override fun getItemCount(): Int = items.size
    }

    private class HomePosterRowAdapter(
        private val items: List<VodItem>,
        private val onClick: (VodItem) -> Unit
    ) : RecyclerView.Adapter<HomePosterRowAdapter.VH>() {
        class VH(v: View) : RecyclerView.ViewHolder(v) {
            val img: ImageView = v.findViewById(R.id.poster_img)
            val title: TextView = v.findViewById(R.id.poster_title)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
            VH(LayoutInflater.from(parent.context).inflate(R.layout.item_card_poster, parent, false))

        override fun onBindViewHolder(holder: VH, position: Int) {
            val vod = items[position]
            holder.title.text = vod.title
            Glide.with(holder.img).load(vod.posterUrl).placeholder(R.drawable.bg_poster_ph).into(holder.img)
            holder.itemView.setOnClickListener { onClick(vod) }
        }

        override fun getItemCount(): Int = items.size
    }

    private class ContinueRowAdapter(
        private val items: List<ContinueItem>,
        private val onClick: (ContinueItem) -> Unit
    ) : RecyclerView.Adapter<ContinueRowAdapter.VH>() {
        class VH(v: View) : RecyclerView.ViewHolder(v) {
            val thumb: ImageView = v.findViewById(R.id.cw_thumb)
            val progress: ProgressBar = v.findViewById(R.id.cw_progress)
            val title: TextView = v.findViewById(R.id.cw_title)
            val sub: TextView = v.findViewById(R.id.cw_sub)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
            VH(LayoutInflater.from(parent.context).inflate(R.layout.item_card_cw, parent, false))

        override fun onBindViewHolder(holder: VH, position: Int) {
            val item = items[position]
            holder.title.text = item.title
            holder.sub.text = item.subtitle
            holder.progress.progress = item.progressPercent.coerceAtLeast(10)
            Glide.with(holder.thumb).load(item.thumbUrl).placeholder(R.drawable.bg_poster_ph).into(holder.thumb)
            holder.itemView.setOnClickListener { onClick(item) }
        }

        override fun getItemCount(): Int = items.size
    }

    private class SportsGamesAdapter(
        private val onClick: (SportGame) -> Unit
    ) : RecyclerView.Adapter<SportsGamesAdapter.VH>() {
        private var items: List<SportGame> = emptyList()

        class VH(v: View) : RecyclerView.ViewHolder(v) {
            val home: TextView = v.findViewById(R.id.game_home)
            val league: TextView = v.findViewById(R.id.game_league)
            val score: TextView = v.findViewById(R.id.game_score)
            val status: TextView = v.findViewById(R.id.game_status)
            val away: TextView = v.findViewById(R.id.game_away)
            val channel: TextView = v.findViewById(R.id.game_channel_label)
            val lowDelay: View = v.findViewById(R.id.game_low_delay)
        }

        fun update(newItems: List<SportGame>) {
            items = newItems
            notifyDataSetChanged()
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
            VH(LayoutInflater.from(parent.context).inflate(R.layout.item_game, parent, false))

        override fun onBindViewHolder(holder: VH, position: Int) {
            val g = items[position]
            holder.home.text = g.homeTeam
            holder.away.text = g.awayTeam
            holder.league.text = g.league
            holder.score.text = g.score
            holder.status.text = g.status
            holder.channel.text = g.channelName
            holder.lowDelay.visibility = if (g.isLive) View.VISIBLE else View.GONE
            holder.itemView.setOnClickListener { onClick(g) }
        }

        override fun getItemCount(): Int = items.size
    }
    // endregion
}
