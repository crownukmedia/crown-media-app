package uk.crownmedia.app

import android.app.AlertDialog
import android.animation.ValueAnimator
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.net.Uri
import android.os.Bundle
import android.os.Parcelable
import android.os.SystemClock
import android.util.Log
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.view.Gravity
import android.view.KeyEvent
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import android.widget.ArrayAdapter
import android.widget.Button
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.constraintlayout.widget.ConstraintSet
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.isVisible
import androidx.core.content.ContextCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.doOnLayout
import androidx.core.view.doOnNextLayout
import androidx.core.view.ViewCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import coil.load
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import uk.crownmedia.app.databinding.ActivityMainBinding
import uk.crownmedia.core.database.CrownDatabase
import uk.crownmedia.core.design.StreamAvailability
import uk.crownmedia.core.model.ProviderCredentials
import uk.crownmedia.data.xtream.XtreamCategory
import uk.crownmedia.data.xtream.XtreamCastMember
import uk.crownmedia.data.xtream.XtreamClient
import uk.crownmedia.data.xtream.XtreamItem
import uk.crownmedia.data.xtream.XtreamProgramme
import uk.crownmedia.data.xtream.XtreamSeriesDetails
import uk.crownmedia.data.xtream.XtreamSubtitle
import uk.crownmedia.data.xtream.preferredLiveExtension
import uk.crownmedia.player.ExternalSubtitle
import uk.crownmedia.player.PlaybackQueueItem
import uk.crownmedia.player.PlayerActivity
import uk.crownmedia.player.InlineLivePreviewController
import uk.crownmedia.player.InlineLivePreviewView
import java.security.MessageDigest
import java.text.DateFormat
import java.util.Date
import kotlin.math.roundToInt
import kotlin.math.abs
import java.util.EnumMap

class MainActivity : AppCompatActivity() {
    private val internalPlayer = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (::store.isInitialized) {
            restoreSearchPresentationAfterPlayback()
            binding.contentGrid.post(::scheduleCurrentLivePreview)
        }
    }
    private lateinit var binding: ActivityMainBinding
    private lateinit var store: AppStore
    private lateinit var cache: CatalogCache
    private lateinit var streamAvailability: StreamAvailability
    private lateinit var analytics: UsageAnalytics
    private lateinit var layoutSelection: LayoutSelection
    private lateinit var activeLayout: AppLayout
    private var detectedDeviceClass: DeviceClass = DeviceClass.PHONE
    private val api = XtreamClient()
    private lateinit var categoriesAdapter: CategoryAdapter
    private lateinit var catalogAdapter: CatalogAdapter
    private lateinit var contentLayoutManager: GridLayoutManager
    private lateinit var inlinePreviewController: InlineLivePreviewController
    private var inlinePreviewJob: Job? = null
    private var pendingInlinePreview: InlinePreviewTarget? = null
    private var activeInlinePreview: InlinePreviewTarget? = null
    private var standardContentColumnCount = 1
    private var section = Section.HOME
    private var currentCategory = "all"
    private var loadJob: Job? = null
    private var loginJob: Job? = null
    private var searchJob: Job? = null
    private var scopedSearchJob: Job? = null
    private var countJob: Job? = null
    private var categoryCountJob: Job? = null
    private var categoryCountJobKey: String? = null
    private var healthJob: Job? = null
    private var liveRankingJob: Job? = null
    private var playlistRefreshJob: Job? = null
    private var detailJob: Job? = null
    private var searchWarmJob: Deferred<Result<Unit>>? = null
    private var searchWarmCompletedFor: String? = null
    private val catalogWarmJobs = mutableMapOf<String, Deferred<Result<Int>>>()
    private val contentCounts = EnumMap<Section, ContentCountState>(Section::class.java)
    private val sectionStates = EnumMap<Section, SectionState>(Section::class.java)
    private val refreshJobs = mutableMapOf<RefreshKey, Job>()
    private val catalogWork = CatalogWorkCoordinator()
    private var activePlaylistId: String? = null
    private var nestedSeries: SeriesDetailState? = null
    private var nestedSeriesOriginSection = Section.SERIES
    private var stateRetry: (() -> Unit)? = null
    private var loginGeneration = 0L
    private var loginService = CrownService.default
    private var updatingLoginForm = false
    private var adultUnlockedUntil = 0L
    private var lastBroadHealthSampleAt = 0L
    private var pendingContentFocusKey: String? = null
    private var searchShouldFocusResults = false
    private var masterSearchQuery = ""
    private var updatingSearchBox = false
    private var contentRequestGeneration = 0L
    private var lastTrackedSearch: Int? = null
    private var categoryMenuDialog: AlertDialog? = null
    private var tvNavigationExpanded = false
    private var tvNavigationFocusEnabled = false
    private var tvNavigationAnimator: ValueAnimator? = null
    private val tvNavigationLabels = mutableMapOf<Int, CharSequence>()
    private val pendingTvFocusMoves = mutableSetOf<Int>()
    private val epgCache = mutableMapOf<String, List<XtreamProgramme>>()
    private var liveChannelBrowserOpen = false
    private var liveChannelSelection: CatalogCard? = null
    private var liveChannelEpgJob: Job? = null
    private var livePreviewMuted = true
    private var livePreviewAudioControlEnabled = false
    private var livePreviewUnavailable = false
    private val categorySearchQueries = EnumMap<Section, String>(Section::class.java)
    private val categorySearchContextIds = EnumMap<Section, String>(Section::class.java)
    private var updatingCategorySearchBox = false

    // Size proportional rails from the original width so they shrink with the other controls.
    private var originalWidthDp = 0

    override fun attachBaseContext(newBase: Context) {
        detectedDeviceClass = newBase.deviceClass()
        originalWidthDp = newBase.resources.configuration.screenWidthDp
        val selectedLayout = LayoutSelection(newBase).resolve(detectedDeviceClass)
        if (selectedLayout == AppLayout.TELEVISION) {
            super.attachBaseContext(TvUiScale.wrap(newBase))
        } else {
            val configuration = Configuration(newBase.resources.configuration).apply {
                uiMode = (uiMode and Configuration.UI_MODE_TYPE_MASK.inv()) or Configuration.UI_MODE_TYPE_NORMAL
            }
            super.attachBaseContext(newBase.createConfigurationContext(configuration))
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        layoutSelection = LayoutSelection(this)
        activeLayout = layoutSelection.resolve(detectedDeviceClass)
        val launchLayout = layoutInflater.inflate(activeLayout.startupLayoutResource(), null, false)
        binding = ActivityMainBinding.bind(launchLayout)
        setContentView(binding.root)
        analytics = (application as CrownMediaApplication).usageAnalytics
        analytics.setDeviceClass(detectedDeviceClass)
        store = storeFactory(this)
        cache = CatalogCache(CrownDatabase.get(this).catalogDao())
        streamAvailability = StreamAvailability(this)
        inlinePreviewController = InlineLivePreviewController(this) {
            activeInlinePreview = null
            livePreviewMuted = true
            livePreviewUnavailable = true
            livePreviewAudioControlEnabled = liveChannelBrowserOpen && liveChannelSelection != null
            updateLivePreviewAudioControl()
            if (liveChannelBrowserOpen && !isFinishing) {
                findViewById<TextView>(R.id.live_channel_status).text = "Preview unavailable  •  Press OK to play"
            }
        }
        configureLogin()
        configureLists()
        configureCategorySearch()
        configureNavigation()
        configureSearch()
        configureLiveChannelDetails()
        ViewCompat.setAccessibilityHeading(binding.stateTitle, true)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (categoryMenuDialog?.isShowing == true) {
                    categoryMenuDialog?.dismiss()
                } else if (liveChannelBrowserOpen) {
                    closeLiveChannelBrowser()
                } else if (tvNavigationExpanded) {
                    setTvNavigationExpanded(false)
                    focusCurrentSectionContent()
                } else if (binding.loginPanel.root.isVisible && store.selected() != null) {
                    cancelLogin()
                    open(Section.HOME)
                } else if (nestedSeries != null) {
                    closeSeriesDetails()
                } else if (section in PAGED_SECTIONS && sectionState(section).searchQuery.isNotEmpty()) {
                    binding.searchBox.text.clear()
                    binding.searchBox.requestFocus()
                } else if (section == Section.SEARCH) {
                    hideKeyboard()
                    open(Section.HOME)
                } else if (section in FEATURE_SECTIONS && !sectionState(section).featureRoot) {
                    showFeatureRoot(section)
                } else if (section in PAGED_SECTIONS || section in FEATURE_SECTIONS) {
                    open(Section.HOME)
                } else {
                    confirmExit()
                }
            }
        })
        val selectedPlaylist = store.selected()
        if (selectedPlaylist == null) showWelcome() else {
            refreshPlaybackCapabilitiesIfNeeded(selectedPlaylist)
            open(Section.HOME)
        }
        confirmDetectedTelevisionLayout(detectedDeviceClass)
    }

    private fun confirmDetectedTelevisionLayout(detectedDeviceClass: DeviceClass) {
        if (detectedDeviceClass != DeviceClass.TELEVISION || layoutSelection.hasUserChoice || isFinishing) return
        binding.root.post {
            if (isFinishing || isDestroyed || layoutSelection.hasUserChoice) return@post
            AlertDialog.Builder(this)
                .setTitle(R.string.tv_layout_detected)
                .setMessage(R.string.tv_layout_confirmation)
                .setPositiveButton(R.string.use_tv_layout) { _, _ ->
                    layoutSelection.select(AppLayout.TELEVISION)
                }
                .setNegativeButton(R.string.use_mobile_layout) { _, _ ->
                    layoutSelection.select(AppLayout.MOBILE)
                    recreate()
                }
                .setCancelable(false)
                .showCrown()
        }
    }

    private fun isTelevisionLayout(): Boolean = activeLayout == AppLayout.TELEVISION

    private fun configureLists() {
        val television = isTelevisionLayout()
        categoriesAdapter = CategoryAdapter(
            ::selectCategory,
            ::hideCategory,
            ::handleCategoryDpad,
            ::categoryNavigationItems,
        )
        binding.categoryList.layoutManager = LinearLayoutManager(
            this,
            if (television) RecyclerView.VERTICAL else RecyclerView.HORIZONTAL,
            false,
        ).apply {
            initialPrefetchItemCount = if (television) 8 else 12
        }
        binding.categoryList.adapter = categoriesAdapter
        if (television) {
            configureTvCategoryJumps()
            binding.categoryBar.layoutParams = binding.categoryBar.layoutParams.apply {
                width = dp(responsiveTvCategoryNavigationWidthDp(originalWidthDp))
            }
        }
        binding.categoryMenuButton.setOnClickListener {
            if (nestedSeries != null) closeSeriesDetails() else showCategoryMenu()
        }
        if (television) {
            binding.categoryMenuButton.setOnKeyListener { view, keyCode, event ->
                if (event.action != KeyEvent.ACTION_DOWN || keyCode !in TV_DPAD_KEYS) {
                    false
                } else {
                    when (keyCode) {
                        KeyEvent.KEYCODE_DPAD_LEFT -> navigationView(section).requestFocus()
                        KeyEvent.KEYCODE_DPAD_RIGHT -> focusVisibleCatalogDestination(view)
                        // Back is the logical first row in the nested Series rail.
                        KeyEvent.KEYCODE_DPAD_DOWN -> requestRecyclerItemFocus(binding.categoryList, 0)
                        else -> view.requestFocus()
                    }
                    true
                }
            }
        }
        catalogAdapter = CatalogAdapter(
            ::openCard,
            ::cardOptions,
            ::handleCatalogDpad,
            ::onLivePreviewFocusChanged,
            ::onLivePreviewHostAvailability,
        )
        val initialColumns = when {
            television -> tvGridColumns()
            resources.configuration.smallestScreenWidthDp >= 600 -> 4
            else -> 1
        }
        standardContentColumnCount = initialColumns
        contentLayoutManager = GridLayoutManager(this, initialColumns)
        binding.contentGrid.layoutManager = contentLayoutManager
        binding.contentGrid.adapter = catalogAdapter
        binding.contentGrid.setHasFixedSize(true)
        binding.contentGrid.setItemViewCacheSize(8)
        // RecyclerView's default change/removal animations can keep outgoing Home holders drawn
        // after a destination list has committed on slower TVs. The TV shell uses immediate,
        // frame-synchronised route swaps instead; Mobile retains its existing animations.
        if (television) binding.contentGrid.itemAnimator = null
        contentLayoutManager.initialPrefetchItemCount = 8
        binding.contentGrid.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(recyclerView: RecyclerView, newState: Int) {
                if (isTelevisionLayout() || section != Section.LIVE) return
                if (newState == RecyclerView.SCROLL_STATE_IDLE) {
                    recyclerView.post(::schedulePrimaryVisibleLivePreview)
                } else {
                    stopInlinePreview()
                }
            }

            override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                if (dy <= 0 || section !in (PAGED_SECTIONS + PAGINATED_FEATURE_SECTIONS)) return
                val lastVisible = contentLayoutManager.findLastVisibleItemPosition()
                if (lastVisible >= catalogAdapter.itemCount - PREFETCH_DISTANCE) {
                    if (section in PAGED_SECTIONS) loadNextPage() else loadNextFeaturePage()
                }
            }
        })
        binding.categoryList.setHasFixedSize(true)
        binding.categoryList.setItemViewCacheSize(10)
        if (!television) binding.contentGrid.doOnLayout { grid ->
            val available = grid.width - grid.paddingStart - grid.paddingEnd
            val minimumCardWidth = (if (resources.configuration.smallestScreenWidthDp >= 600) 190 else 164) * resources.displayMetrics.density
            if (available > 0) {
                standardContentColumnCount = (available / minimumCardWidth).toInt().coerceIn(1, 6)
            }
            if (!isFeatureRoot()) contentLayoutManager.spanCount = standardContentColumnCount
        }
    }

    private fun supportsLiveChannelBrowser(): Boolean =
        isTelevisionLayout() || (!isTelevisionLayout() && deviceClass() == DeviceClass.TABLET)

    private fun configureLiveChannelDetails() {
        val play = findViewById<Button>(R.id.live_channel_play)
        val favourite = findViewById<Button>(R.id.live_channel_favourite)
        val group = findViewById<Button>(R.id.live_channel_group)
        val previewAudio = findViewById<Button?>(R.id.live_preview_audio_toggle)
        play.setOnClickListener { liveChannelSelection?.let { play(it, live = true) } }
        favourite.setOnClickListener { toggleLiveChannelFavourite() }
        group.setOnClickListener { liveChannelSelection?.let(::showChannelGroups) }
        previewAudio?.apply {
            setOnClickListener { toggleLivePreviewAudio() }
            nextFocusLeftId = binding.contentGrid.id
            nextFocusRightId = play.id
            nextFocusUpId = id
            nextFocusDownId = play.id
            setOnKeyListener { view, keyCode, event ->
                if (keyCode in TV_ACTIVATION_KEYS) {
                    if (event.action == KeyEvent.ACTION_UP && event.repeatCount == 0) view.performClick()
                    return@setOnKeyListener true
                }
                if (event.action != KeyEvent.ACTION_DOWN || keyCode !in TV_DPAD_KEYS) return@setOnKeyListener false
                when (keyCode) {
                    KeyEvent.KEYCODE_DPAD_LEFT -> focusSelectedLiveChannel()
                    KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_DOWN -> play.requestFocus()
                    KeyEvent.KEYCODE_DPAD_UP -> view.requestFocus()
                }
                true
            }
        }
        updateLivePreviewAudioControl()
        val actions = listOf(play, favourite, group)
        val vertical = useVerticalLiveChannelActions(resources.configuration.screenWidthDp, isTelevisionLayout(), originalWidthDp)
        findViewById<LinearLayout>(R.id.live_channel_actions).orientation =
            if (vertical) LinearLayout.VERTICAL else LinearLayout.HORIZONTAL
        actions.forEachIndexed { index, action ->
            action.layoutParams = LinearLayout.LayoutParams(
                if (vertical) LinearLayout.LayoutParams.MATCH_PARENT else 0,
                dp(if (isTelevisionLayout()) 46 else 44),
                if (vertical) 0f else 1f,
            ).apply {
                if (vertical && index > 0) topMargin = dp(6)
                if (!vertical && index > 0) marginStart = dp(6)
            }
            action.nextFocusLeftId = if (index == 0 && previewAudio != null) previewAudio.id else if (vertical) binding.contentGrid.id else {
                actions.getOrNull(index - 1)?.id ?: binding.contentGrid.id
            }
            action.nextFocusRightId = if (vertical) action.id else actions.getOrNull(index + 1)?.id ?: action.id
            action.nextFocusUpId = if (index == 0 && previewAudio != null) previewAudio.id else if (vertical) {
                actions.getOrNull(index - 1)?.id ?: action.id
            } else action.id
            action.nextFocusDownId = if (vertical) actions.getOrNull(index + 1)?.id ?: action.id else action.id
            action.setOnKeyListener { view, keyCode, event ->
                if (event.action != KeyEvent.ACTION_DOWN || keyCode !in TV_DPAD_KEYS) return@setOnKeyListener false
                when (keyCode) {
                    KeyEvent.KEYCODE_DPAD_LEFT -> if (index == 0 && previewAudio != null) {
                        previewAudio.requestFocus()
                    } else if (vertical) {
                        requestRecyclerItemFocus(
                            binding.contentGrid,
                            liveChannelSelection?.let { selected ->
                                catalogAdapter.currentItems.indexOfFirst { it.kind == selected.kind && it.id == selected.id }
                            }?.takeIf { it >= 0 } ?: 0,
                        )
                    } else actions.getOrNull(index - 1)?.requestFocus() ?: focusSelectedLiveChannel()
                    KeyEvent.KEYCODE_DPAD_RIGHT -> if (vertical) view.requestFocus()
                    else actions.getOrNull(index + 1)?.requestFocus() ?: view.requestFocus()
                    KeyEvent.KEYCODE_DPAD_UP -> if (index == 0 && previewAudio != null) previewAudio.requestFocus()
                    else if (vertical) actions.getOrNull(index - 1)?.requestFocus() ?: view.requestFocus()
                    KeyEvent.KEYCODE_DPAD_DOWN -> if (vertical) actions.getOrNull(index + 1)?.requestFocus() ?: view.requestFocus()
                }
                true
            }
        }
    }

    private fun focusSelectedLiveChannel() {
        requestRecyclerItemFocus(
            binding.contentGrid,
            liveChannelSelection?.let { selected ->
                catalogAdapter.currentItems.indexOfFirst { it.kind == selected.kind && it.id == selected.id }
            }?.takeIf { it >= 0 } ?: 0,
        )
    }

    private fun toggleLivePreviewAudio() {
        if (!isTelevisionLayout() || !livePreviewAudioControlEnabled) return
        val control = findViewById<Button?>(R.id.live_preview_audio_toggle)
        if (livePreviewUnavailable) {
            control?.announceForAccessibility(getString(R.string.preview_unavailable))
            control?.post { if (liveChannelBrowserOpen && !isFinishing) control.requestFocus() }
            return
        }
        livePreviewMuted = !livePreviewMuted
        inlinePreviewController.setMuted(livePreviewMuted)
        updateLivePreviewAudioControl()
        liveChannelSelection?.let { updateLivePreviewStatus(it, activeInlinePreview != null) }
        control?.announceForAccessibility(
            getString(if (livePreviewMuted) R.string.muted_preview else R.string.preview_audio_on),
        )
        control?.post { if (liveChannelBrowserOpen && !isFinishing) control.requestFocus() }
    }

    private fun updateLivePreviewAudioControl() {
        findViewById<Button?>(R.id.live_preview_audio_toggle)?.apply {
            isEnabled = livePreviewAudioControlEnabled
            alpha = if (isEnabled) 1f else 0.56f
            isSelected = !livePreviewMuted
            text = getString(if (livePreviewMuted) R.string.unmute else R.string.mute)
            contentDescription = getString(
                if (livePreviewMuted) R.string.unmute_live_preview else R.string.mute_live_preview,
            )
            setCompoundDrawablesRelativeWithIntrinsicBounds(
                if (livePreviewMuted) R.drawable.ic_volume_off else R.drawable.ic_volume_on,
                0,
                0,
                0,
            )
            compoundDrawablePadding = dp(8)
        }
    }

    private fun updateLivePreviewStatus(card: CatalogCard, includeFullscreenHint: Boolean) {
        findViewById<TextView>(R.id.live_channel_status).text = listOfNotNull(
            getString(if (livePreviewMuted) R.string.muted_preview else R.string.preview_audio_on),
            "Catch-Up".takeIf { card.catchUpDays > 0 },
            "Press OK for full screen".takeIf { includeFullscreenHint },
        ).joinToString("  •  ")
    }

    private fun configureNavigation() {
        binding.navHome.setOnClickListener { openFromNavigation(Section.HOME) }
        binding.navLive.setOnClickListener { openFromNavigation(Section.LIVE) }
        binding.navMovies.setOnClickListener { openFromNavigation(Section.MOVIES) }
        binding.navSeries.setOnClickListener { openFromNavigation(Section.SERIES) }
        binding.navSearch.setOnClickListener { openFromNavigation(Section.SEARCH) }
        binding.navAccount.setOnClickListener { showAccount() }
        binding.navSettings.setOnClickListener { showSettings() }
        binding.navExit.setOnClickListener { confirmExit() }
        binding.actionReload.setOnClickListener { if (section == Section.HOME) refreshAllCatalogs() else load(force = true) }
        binding.actionPlaylist.setOnClickListener { showPlaylists() }
        binding.actionMore.setOnClickListener(::showMobileMenu)
        binding.actionSearchClear.setOnClickListener {
            if (binding.searchBox.text.isNotEmpty()) binding.searchBox.text.clear()
            else if (section == Section.SEARCH) open(Section.HOME)
            else if (isTelevisionLayout()) restoreCategoryFocus(activeCategoryFocusId())
            else binding.categoryList.requestFocus()
        }
        binding.stateAction.setOnClickListener {
            val retry = stateRetry
            stateRetry = null
            if (retry != null) retry() else if (store.selected() == null) showManualPlaylist() else load(true)
        }
        if (isTelevisionLayout()) {
            binding.stateAction.setOnKeyListener { _, keyCode, event ->
                if (
                    event.action == KeyEvent.ACTION_DOWN &&
                    keyCode == KeyEvent.KEYCODE_DPAD_LEFT &&
                    section in CATEGORY_SECTIONS &&
                    binding.categoryList.isVisible &&
                    categoriesAdapter.itemCount > 0
                ) {
                    restoreCategoryFocus(activeCategoryFocusId())
                    true
                } else false
            }
            configureTvNavigationRail()
        }
    }

    private fun openFromNavigation(target: Section) {
        open(target)
        if (!isTelevisionLayout()) return
        setTvNavigationExpanded(false)
        binding.root.post(::focusCurrentSectionContent)
    }

    private fun configureTvNavigationRail() {
        val buttons = tvNavigationButtons()
        // Some high-density 720p boxes expose less height than the full stack of buttons.
        binding.sideNav.doOnLayout { rail ->
            val panel = findViewById<View>(R.id.tv_nav_panel)
            val logo = findViewById<View>(R.id.brand_logo)
            val margins = buttons.sumOf { (it.layoutParams as ViewGroup.MarginLayoutParams).bottomMargin }
            val available = rail.height - panel.paddingTop - panel.paddingBottom - logo.height -
                (logo.layoutParams as ViewGroup.MarginLayoutParams).bottomMargin - margins
            val height = available / buttons.size
            if (height in 1 until buttons.first().layoutParams.height) {
                buttons.forEach { button -> button.layoutParams = button.layoutParams.apply { this.height = height } }
            }
        }
        buttons.forEachIndexed { index, button ->
            tvNavigationLabels[button.id] = button.text
            button.contentDescription = button.text
            button.setOnFocusChangeListener { view, focused ->
                (view as? MaterialButton)?.strokeWidth =
                    ((if (focused) 3 else 1) * resources.displayMetrics.density).toInt().coerceAtLeast(1)
                view.animate().scaleX(if (focused) 1.03f else 1f).scaleY(if (focused) 1.03f else 1f)
                    .translationZ(if (focused) 10f else 0f).setDuration(120).start()
                if (focused && tvNavigationFocusEnabled) {
                    val closedChannelBrowser = liveChannelBrowserOpen
                    if (closedChannelBrowser) resetLiveChannelBrowser(renderGrid = true)
                    setTvNavigationExpanded(true)
                    // ConstraintSet application can temporarily detach focus while Navbar 3 is
                    // removed. Return it to the explicitly selected primary destination rather
                    // than allowing spatial search to choose an unrelated category or channel.
                    if (closedChannelBrowser) view.post { if (!binding.sideNav.hasFocus()) view.requestFocus() }
                } else {
                    binding.root.post {
                        if (buttons.none(View::hasFocus)) setTvNavigationExpanded(false)
                    }
                }
            }
            button.setOnKeyListener { _, keyCode, event ->
                if (event.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
                // Spatial search can cross the flexible spacer into a nearby category.
                if (keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
                    val step = if (keyCode == KeyEvent.KEYCODE_DPAD_UP) -1 else 1
                    var next = index + step
                    while (next in buttons.indices && !buttons[next].requestFocus()) next += step
                    return@setOnKeyListener true
                }
                if (
                    keyCode == KeyEvent.KEYCODE_DPAD_RIGHT &&
                    section in CATEGORY_SECTIONS &&
                    binding.categoryBar.isVisible &&
                    categoriesAdapter.itemCount > 0
                ) {
                    setTvNavigationExpanded(false)
                    restoreCategoryFocus(activeCategoryFocusId())
                    true
                } else false
            }
        }
        applyTvNavigationLabels(expanded = false)
    }

    private fun setTvNavigationExpanded(expanded: Boolean) {
        if (!isTelevisionLayout() || tvNavigationExpanded == expanded) return
        val rail = binding.sideNav
        tvNavigationExpanded = expanded
        applyTvNavigationLabels(expanded)
        tvNavigationAnimator?.cancel()
        val collapsedWidth = dp(TV_NAV_COLLAPSED_WIDTH_DP)
        val responsiveExpandedDp = responsiveTvNavigationWidthDp(originalWidthDp)
        val targetWidth = if (expanded) dp(responsiveExpandedDp) else collapsedWidth
        tvNavigationAnimator = ValueAnimator.ofInt(rail.width.takeIf { it > 0 } ?: rail.layoutParams.width, targetWidth).apply {
            duration = TV_NAV_ANIMATION_MS
            addUpdateListener { animator ->
                rail.layoutParams = rail.layoutParams.apply { width = animator.animatedValue as Int }
            }
            start()
        }
    }

    private fun collapseTvNavigationImmediately() {
        if (!isTelevisionLayout()) return
        tvNavigationAnimator?.cancel()
        tvNavigationAnimator = null
        tvNavigationExpanded = false
        applyTvNavigationLabels(expanded = false)
        binding.sideNav.layoutParams = binding.sideNav.layoutParams.apply {
            width = dp(TV_NAV_COLLAPSED_WIDTH_DP)
        }
    }

    private fun applyTvNavigationLabels(expanded: Boolean) {
        tvNavigationButtons().forEach { button ->
            button.text = if (expanded) tvNavigationLabels[button.id] ?: "" else ""
            button.gravity = if (expanded) Gravity.START or Gravity.CENTER_VERTICAL else Gravity.CENTER
            button.iconPadding = if (expanded) dp(TV_NAV_ICON_PADDING_DP) else 0
            val horizontalPadding = if (expanded) dp(TV_NAV_BUTTON_PADDING_DP) else 0
            button.setPadding(horizontalPadding, button.paddingTop, horizontalPadding, button.paddingBottom)
            button.contentDescription = tvNavigationLabels[button.id] ?: ""
        }
    }

    private fun focusCurrentSectionContent() {
        when {
            binding.contentGrid.isVisible && catalogAdapter.itemCount > 0 -> restoreCardFocus(sectionState(section).focusedCardKey)
            section in CATEGORY_SECTIONS && binding.categoryList.isVisible && categoriesAdapter.itemCount > 0 -> restoreCategoryFocus(activeCategoryFocusId())
            section in CATEGORY_SECTIONS && binding.categoryMenuButton.isVisible -> binding.categoryMenuButton.requestFocus()
            section == Section.SEARCH -> binding.searchBox.requestFocus()
            binding.searchBox.isVisible -> binding.searchBox.requestFocus()
            binding.stateAction.isVisible -> binding.stateAction.requestFocus()
            else -> binding.contentGrid.requestFocus()
        }
    }

    private fun handleCatalogDpad(view: View, position: Int, keyCode: Int, event: KeyEvent): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN) return false
        if (keyCode !in TV_DPAD_KEYS) return false
        if (!isTelevisionLayout() && !liveChannelBrowserOpen) return false
        // Held remotes can deliver repeats faster than RecyclerView can lay out the next row.
        // Consume repeats while one frame-bounded focus transition is pending instead of stacking
        // scroll/focus callbacks against stale adapter positions.
        if (binding.contentGrid.id in pendingTvFocusMoves) return true
        if (liveChannelBrowserOpen) {
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_UP -> if (position == 0 && binding.searchBox.isVisible) {
                    binding.searchBox.requestFocus()
                } else requestRecyclerItemFocus(binding.contentGrid, (position - 1).coerceAtLeast(0))
                KeyEvent.KEYCODE_DPAD_DOWN -> requestRecyclerItemFocus(binding.contentGrid, (position + 1).coerceAtMost(catalogAdapter.itemCount - 1))
                KeyEvent.KEYCODE_DPAD_LEFT -> restoreCategoryFocus(activeCategoryFocusId())
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    findViewById<Button?>(R.id.live_preview_audio_toggle)?.requestFocus()
                        ?: findViewById<Button>(R.id.live_channel_play).requestFocus()
                }
            }
            return true
        }
        val move = tvContentFocusMove(
            position,
            catalogAdapter.itemCount,
            contentLayoutManager.spanCount,
            keyCode,
            section in CATEGORY_SECTIONS && binding.categoryBar.isVisible,
            binding.searchRow.isVisible,
        )
        when (move.region) {
            TvFocusRegion.ITEM -> requestRecyclerItemFocus(binding.contentGrid, move.position)
            TvFocusRegion.SIDEBAR -> navigationView(section).requestFocus()
            TvFocusRegion.CATEGORIES -> restoreCategoryFocus(activeCategoryFocusId())
            TvFocusRegion.SEARCH -> binding.searchBox.requestFocus()
            else -> view.requestFocus()
        }
        return true
    }

    private fun configureTvCategoryJumps() {
        val first = findViewById<View>(R.id.category_first)
        val last = findViewById<View>(R.id.category_last)
        listOf(first, last).forEach { button ->
            button.setOnClickListener {
                val list = binding.categoryList
                if (categoriesAdapter.itemCount == 0 || list.id in pendingTvFocusMoves) return@setOnClickListener
                val position = if (button === first) 0 else categoriesAdapter.itemCount - 1
                // Keep focus on a fixed control while the old rows are recycled, including
                // when a remote's Page key invoked this action from the middle of the list.
                button.requestFocus()
                list.stopScroll()
                if (list.findViewHolderForAdapterPosition(position)?.itemView?.requestFocus() == true) return@setOnClickListener
                pendingTvFocusMoves.add(list.id)
                list.doOnNextLayout {
                    pendingTvFocusMoves.remove(list.id)
                    if (button.hasFocus()) list.findViewHolderForAdapterPosition(position)?.itemView?.requestFocus()
                }
                list.scrollToPosition(position)
            }
            button.setOnKeyListener { _, code, event ->
                if (event.action != KeyEvent.ACTION_DOWN || code !in TV_DPAD_KEYS) return@setOnKeyListener false
                when (code) {
                    KeyEvent.KEYCODE_DPAD_LEFT -> first.requestFocus()
                    KeyEvent.KEYCODE_DPAD_RIGHT -> last.requestFocus()
                    KeyEvent.KEYCODE_DPAD_UP -> binding.categorySearchBox.requestFocus()
                    KeyEvent.KEYCODE_DPAD_DOWN -> focusFirstCategorySearchResult()
                }
                true
            }
        }
    }

    private fun handleCategoryDpad(view: View, position: Int, keyCode: Int, event: KeyEvent): Boolean {
        if (!isTelevisionLayout() || event.action != KeyEvent.ACTION_DOWN) return false
        if (binding.categorySearchBox.isVisible) {
            when (keyCode) {
                KeyEvent.KEYCODE_PAGE_UP -> return findViewById<View>(R.id.category_first).performClick()
                KeyEvent.KEYCODE_PAGE_DOWN -> return findViewById<View>(R.id.category_last).performClick()
            }
        }
        if (keyCode !in TV_DPAD_KEYS) return false
        if (binding.categoryList.id in pendingTvFocusMoves) return true
        if (
            keyCode == KeyEvent.KEYCODE_DPAD_UP &&
            position == 0 &&
            nestedSeries == null &&
            binding.categorySearchBox.isVisible
        ) {
            findViewById<View>(R.id.category_last).requestFocus()
            return true
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN && position == categoriesAdapter.itemCount - 1 &&
            binding.categorySearchBox.isVisible
        ) {
            findViewById<View>(R.id.category_first).requestFocus()
            return true
        }
        val move = tvCategoryFocusMove(
            position,
            categoriesAdapter.itemCount,
            keyCode,
            binding.categoryMenuButton.isVisible,
            catalogAdapter.itemCount > 0,
        )
        when (move.region) {
            TvFocusRegion.ITEM -> requestRecyclerItemFocus(binding.categoryList, move.position)
            TvFocusRegion.CATEGORY_MENU -> binding.categoryMenuButton.requestFocus()
            TvFocusRegion.SIDEBAR -> navigationView(section).requestFocus()
            TvFocusRegion.CONTENT -> focusVisibleCatalogDestination(view)
            else -> view.requestFocus()
        }
        return true
    }

    private fun focusVisibleCatalogDestination(fallback: View) {
        when {
            binding.contentGrid.isVisible && catalogAdapter.itemCount > 0 -> {
                val key = if (nestedSeries != null) null else sectionState(section).focusedCardKey
                val position = key?.let { requested ->
                    catalogAdapter.currentItems.indexOfFirst { "${it.kind}:${it.id}" == requested }
                        .takeIf { it >= 0 }
                } ?: 0
                requestRecyclerItemFocus(binding.contentGrid, position)
            }
            binding.stateAction.isVisible -> binding.stateAction.requestFocus()
            else -> fallback.requestFocus()
        }
    }

    private fun requestRecyclerItemFocus(recyclerView: RecyclerView, position: Int) {
        val itemCount = recyclerView.adapter?.itemCount ?: 0
        if (itemCount == 0 || position !in 0 until itemCount) return
        // Adjacent TV rows are normally already attached. Focus them synchronously so a second
        // deliberate D-pad press is never mistaken for a stale repeat while waiting for another
        // animation frame. Off-screen targets retain the bounded async scroll/layout path below.
        if (recyclerView.findViewHolderForAdapterPosition(position)?.itemView?.requestFocus() == true) return
        if (!pendingTvFocusMoves.add(recyclerView.id)) return
        val target = position

        fun focusAfterLayout(remainingAttempts: Int) {
            recyclerView.postOnAnimation {
                val currentCount = recyclerView.adapter?.itemCount ?: 0
                if (!recyclerView.isAttachedToWindow || currentCount == 0 || (tvNavigationExpanded && binding.sideNav.hasFocus())) {
                    pendingTvFocusMoves.remove(recyclerView.id)
                    return@postOnAnimation
                }
                val safeTarget = target.coerceIn(0, currentCount - 1)
                recyclerView.scrollToPosition(safeTarget)
                val focused = recyclerView.findViewHolderForAdapterPosition(safeTarget)
                    ?.itemView
                    ?.requestFocus() == true
                if (focused || remainingAttempts == 0) {
                    pendingTvFocusMoves.remove(recyclerView.id)
                } else {
                    focusAfterLayout(remainingAttempts - 1)
                }
            }
        }

        focusAfterLayout(2)
    }

    private fun restoreCategoryFocus(categoryId: String) {
        // Resolve against the adapter's active list. Nested Series replaces the provider
        // categories with seasons, so consulting SectionState here would incorrectly map every
        // Content -> Seasons transition back to the parent category list.
        val position = categoriesAdapter.positionOf(categoryId).coerceAtLeast(0)
        requestRecyclerItemFocus(binding.categoryList, position)
    }

    private fun activeCategoryFocusId(): String =
        nestedSeries?.let { "season:${it.season}" } ?: currentCategory

    private fun tvNavigationButtons(): List<MaterialButton> = listOf(
        binding.navHome,
        binding.navLive,
        binding.navMovies,
        binding.navSeries,
        binding.navSearch,
        binding.navAccount,
        binding.navSettings,
        binding.navExit,
    ).mapNotNull { it as? MaterialButton }

    private fun dp(value: Int): Int {
        val pixels = value * resources.displayMetrics.density
        return if (isTelevisionLayout()) pixels.roundToInt() else pixels.toInt()
    }

    private fun tvGridColumns() =
        responsiveTvContentColumnCount(resources.configuration.screenWidthDp, originalWidthDp)

    private fun showMobileMenu(anchor: View) {
        if (store.selected() == null) return
        PopupMenu(this, anchor).apply {
            menu.add(0, 1, 0, "Reload content")
            menu.add(0, 2, 1, "Change playlist")
            menu.add(0, 3, 2, "Account")
            menu.add(0, 4, 3, "Settings")
            menu.add(0, 5, 4, "Exit")
            setOnMenuItemClickListener {
                when (it.itemId) {
                    1 -> if (section == Section.HOME) refreshAllCatalogs() else load(true)
                    2 -> showPlaylists()
                    3 -> showAccount()
                    4 -> showSettings()
                    5 -> confirmExit()
                }
                true
            }
            show()
        }
    }

    private fun configureSearch() {
        binding.searchBox.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_SEARCH) {
                searchJob?.cancel()
                searchShouldFocusResults = true
                runActiveSearch(binding.searchBox.text.toString())
                hideKeyboard(clearFocus = false)
                true
            } else false
        }
        binding.searchBox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                if (updatingSearchBox || (section != Section.SEARCH && section !in PAGED_SECTIONS)) return
                val query = s?.toString().orEmpty()
                if (section == Section.SEARCH) masterSearchQuery = query else sectionState(section).searchQuery = query
                searchJob?.cancel()
                searchJob = lifecycleScope.launch { delay(350); runActiveSearch(query) }
            }
            override fun afterTextChanged(s: Editable?) = Unit
        })
        if (isTelevisionLayout()) {
            binding.searchBox.setOnKeyListener { view, keyCode, event ->
                if (event.action != KeyEvent.ACTION_DOWN || keyCode !in TV_DPAD_KEYS) return@setOnKeyListener false
                when (keyCode) {
                    KeyEvent.KEYCODE_DPAD_LEFT -> navigationView(section).requestFocus()
                    KeyEvent.KEYCODE_DPAD_RIGHT -> if (binding.actionSearchClear.isVisible) {
                        binding.actionSearchClear.requestFocus()
                    } else view.requestFocus()
                    KeyEvent.KEYCODE_DPAD_DOWN -> if (binding.categorySearchBox.isVisible) {
                        binding.categorySearchBox.requestFocus()
                    } else if (section in PAGED_SECTIONS && binding.categoryList.isVisible && categoriesAdapter.itemCount > 0) {
                        restoreCategoryFocus(activeCategoryFocusId())
                    } else focusVisibleCatalogDestination(view)
                    else -> view.requestFocus()
                }
                true
            }
            binding.actionSearchClear.setOnKeyListener { view, keyCode, event ->
                if (event.action != KeyEvent.ACTION_DOWN || keyCode !in TV_DPAD_KEYS) return@setOnKeyListener false
                when (keyCode) {
                    KeyEvent.KEYCODE_DPAD_LEFT -> binding.searchBox.requestFocus()
                    KeyEvent.KEYCODE_DPAD_DOWN -> if (binding.categorySearchBox.isVisible) {
                        binding.categorySearchBox.requestFocus()
                    } else if (section in PAGED_SECTIONS && binding.categoryList.isVisible && categoriesAdapter.itemCount > 0) {
                        restoreCategoryFocus(activeCategoryFocusId())
                    } else focusVisibleCatalogDestination(view)
                    else -> view.requestFocus()
                }
                true
            }
        }
    }

    private fun configureCategorySearch() {
        binding.categorySearchBox.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit

            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                if (updatingCategorySearchBox || section !in PAGED_SECTIONS || nestedSeries != null) return
                val query = s?.toString().orEmpty().trim()
                if (query.isBlank()) {
                    categorySearchQueries.remove(section)
                    categorySearchContextIds.remove(section)
                } else {
                    categorySearchQueries[section] = query
                    categorySearchContextIds.remove(section)
                }
                categoriesAdapter.submit(sectionState(section).categories, currentCategory)
            }

            override fun afterTextChanged(s: Editable?) = Unit
        })
        binding.categorySearchBox.setOnEditorActionListener { _, actionId, event ->
            val submitted = actionId == EditorInfo.IME_ACTION_SEARCH ||
                actionId == EditorInfo.IME_ACTION_DONE ||
                (event?.action == KeyEvent.ACTION_DOWN && event.keyCode == KeyEvent.KEYCODE_ENTER)
            if (!submitted) return@setOnEditorActionListener false
            hideKeyboard(clearFocus = false)
            focusFirstCategorySearchResult()
            true
        }
        if (isTelevisionLayout()) {
            binding.categorySearchBox.setOnKeyListener { view, keyCode, event ->
                if (event.action != KeyEvent.ACTION_DOWN || keyCode !in TV_DPAD_KEYS) return@setOnKeyListener false
                when (keyCode) {
                    KeyEvent.KEYCODE_DPAD_LEFT -> navigationView(section).requestFocus()
                    KeyEvent.KEYCODE_DPAD_RIGHT -> focusVisibleCatalogDestination(view)
                    KeyEvent.KEYCODE_DPAD_UP -> if (binding.searchBox.isVisible) binding.searchBox.requestFocus() else view.requestFocus()
                    KeyEvent.KEYCODE_DPAD_DOWN -> findViewById<View>(R.id.category_first).requestFocus()
                }
                true
            }
        }
    }

    private fun syncCategorySearchBox(target: Section = section) {
        if (target != section) return
        val expected = categorySearchQueries[target].orEmpty()
        if (binding.categorySearchBox.text.toString() == expected) return
        updatingCategorySearchBox = true
        binding.categorySearchBox.setText(expected)
        binding.categorySearchBox.setSelection(binding.categorySearchBox.text.length)
        updatingCategorySearchBox = false
    }

    private fun runActiveSearch(query: String) {
        val normalized = query.trim()
        if (normalized.length >= MIN_SEARCH_LENGTH) {
            val signature = 31 * section.hashCode() + normalized.hashCode()
            if (signature != lastTrackedSearch) {
                lastTrackedSearch = signature
                analytics.trackSearch(section.name.lowercase())
            }
        }
        if (section == Section.SEARCH) search(query)
        else if (section in PAGED_SECTIONS) searchCategory(section, query)
    }

    private fun activeSearchQuery(): String = when {
        section == Section.SEARCH -> masterSearchQuery
        section in PAGED_SECTIONS -> sectionState(section).searchQuery
        else -> ""
    }

    private fun restoreSearchPresentationAfterPlayback() {
        if (nestedSeries != null) return
        val query = activeSearchQuery()
        when {
            section == Section.SEARCH && query.trim().length >= MIN_SEARCH_LENGTH -> search(query)
            section in PAGED_SECTIONS && query.trim().length >= MIN_SEARCH_LENGTH -> searchCategory(section, query)
            section == Section.LIVE -> store.selected()?.let { playlist ->
                lifecycleScope.launch { renderCachedLive(playlist) }
            }
        }
    }

    private fun bindSearchBox(target: Section) {
        val query = if (target == Section.SEARCH) masterSearchQuery else sectionState(target).searchQuery
        updatingSearchBox = true
        binding.searchBox.setText(query)
        binding.searchBox.setSelection(query.length)
        binding.searchBox.hint = when (target) {
            Section.LIVE -> getString(R.string.search_live)
            Section.MOVIES -> getString(R.string.search_movies)
            Section.SERIES -> getString(R.string.search_series)
            else -> getString(R.string.search_everything)
        }
        updatingSearchBox = false
    }

    private fun hideKeyboard(clearFocus: Boolean = true) {
        (getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager)
            ?.hideSoftInputFromWindow(binding.searchBox.windowToken, 0)
        if (clearFocus) binding.searchBox.clearFocus()
    }

    private fun resetSearchAfterLeavingSection(previous: Section) {
        searchJob?.cancel()
        scopedSearchJob?.cancel()
        searchShouldFocusResults = false
        lastTrackedSearch = null
        if (previous == Section.SEARCH) masterSearchQuery = ""
        if (previous in PAGED_SECTIONS) {
            sectionState(previous).searchQuery = ""
            resetCategorySearch(previous)
        }
        updatingSearchBox = true
        binding.searchBox.text?.clear()
        updatingSearchBox = false
        binding.searchBox.clearFocus()
        binding.categorySearchBox.clearFocus()
        hideKeyboard()
    }

    private fun open(value: Section) {
        if (store.selected() == null) {
            showWelcome()
            return
        }
        ensurePlaylistState()
        val changingTopLevelSection = section != value
        if (changingTopLevelSection) resetSearchAfterLeavingSection(section)
        if (changingTopLevelSection || value != Section.LIVE) resetLiveChannelBrowser(renderGrid = false)
        if (changingTopLevelSection || value != Section.LIVE) stopInlinePreview()
        captureSectionState()
        detailJob?.cancel()
        detailJob = null
        nestedSeries = null
        nestedSeriesOriginSection = Section.SERIES
        stateRetry = null
        loadJob?.cancel()
        scopedSearchJob?.cancel()
        searchJob?.cancel()
        if (changingTopLevelSection) {
            contentRequestGeneration++
            if (value in PAGED_SECTIONS) {
                cancelSectionRefreshes(value)
                sectionState(value).resetForTopLevelEntry()
            }
        }
        if (value != Section.LIVE) {
            healthJob?.cancel()
            liveRankingJob?.cancel()
        }
        val navigationStarted = SystemClock.elapsedRealtime()
        showAuthenticatedShell()
        section = value
        // Supersede any pending AsyncListDiffer commit from a Home count update before the
        // destination begins loading. Otherwise the old Home tiles can flash over the new route.
        if (changingTopLevelSection && value != Section.HOME) catalogAdapter.submit(emptyList())
        binding.pageProgress.isVisible = false
        val state = sectionState(value)
        currentCategory = state.categoryId
        val searchVisible = value == Section.SEARCH || value in PAGED_SECTIONS
        binding.searchRow.isVisible = searchVisible
        binding.actionSearchClear.isVisible = searchVisible
        if (searchVisible) bindSearchBox(value)
        val television = isTelevisionLayout()
        binding.actionMore.isVisible = !television && value != Section.SEARCH
        binding.actionReload.isVisible = !television
        binding.actionPlaylist.isVisible = !television
        setCategoryNavigationVisible(value in CATEGORY_SECTIONS && !isFeatureRoot(value, state))
        if (value in PAGED_SECTIONS) {
            // Search is a local navigation action and must be available immediately, including
            // while a cold provider category list is still loading.
            categoriesAdapter.submit(if (value == Section.LIVE && currentCategory.isEmpty()) emptyList() else state.categories, currentCategory)
        }
        binding.screenTitle.text = when (value) {
            Section.HOME -> "Welcome to Crown Media"
            Section.LIVE -> "Live TV"
            Section.MOVIES -> "Movies"
            Section.SERIES -> "Series"
            Section.SEARCH -> "Search"
            Section.EPG -> "EPG / TV Guide"
            Section.FAVORITES -> "Favourites"
            Section.CATCH_UP -> "Catch Up"
        }
        binding.screenSubtitle.text = store.selected()?.name ?: "Your world. One screen."
        updateSelectedNavigation(value)
        configureTvPresentation(value)
        configureFeaturePresentation(value, state)
        if (changingTopLevelSection && value in CATEGORY_SECTIONS) {
            // Keep the previous route hidden until AsyncListDiffer commits the destination rows.
            // Showing the destination loader here prevents Home/last-section cards flashing while
            // the background diff is still replacing them.
            showState("Loading", "", true, false, keepCategories = true)
        }
        if (value == Section.SEARCH) {
            val query = binding.searchBox.text.toString()
            if (query.trim().length >= 2) search(query)
            else {
                catalogAdapter.submit(emptyList())
                showState("Find anything", "Search live channels, movies, and series from your current playlist.", false, false)
            }
            binding.searchBox.requestFocus()
            binding.searchBox.post {
                (getSystemService(INPUT_METHOD_SERVICE) as? InputMethodManager)?.showSoftInput(binding.searchBox, InputMethodManager.SHOW_IMPLICIT)
            }
        } else if (value == Section.HOME) {
            showHome()
        } else if (value in FEATURE_SECTIONS) {
            loadFeatureSection()
        } else if (state.cards.isNotEmpty()) {
            if (state.searchQuery.trim().length >= MIN_SEARCH_LENGTH) searchCategory(value, state.searchQuery)
            else renderSectionState(state, restoreScroll = true)
            startCatalogRefresh(store.selected() ?: return, value, force = false, hadContent = true)
        } else {
            load()
        }
        if (BuildConfig.DEBUG) Log.d("CrownPerformance", "tab_${value.name.lowercase()}_render_ms=${SystemClock.elapsedRealtime() - navigationStarted}")
        analytics.trackScreen(value.name.lowercase())
    }

    private fun openFeature(target: Section) {
        val state = sectionState(target)
        state.featureRoot = true
        state.categoryId = "all"
        state.categories = emptyList()
        state.cards = state.featureRootCards
        state.scrollState = null
        state.categoryScrollState = null
        state.focusedCardKey = null
        open(target)
    }

    private fun showFeatureRoot(target: Section) {
        val state = sectionState(target)
        contentRequestGeneration++
        loadJob?.cancel()
        state.featureRoot = true
        state.categoryId = "all"
        state.categories = emptyList()
        state.cards = state.featureRootCards
        state.scrollState = null
        state.categoryScrollState = null
        currentCategory = "all"
        setCategoryNavigationVisible(false)
        configureTvPresentation(target)
        configureFeaturePresentation(target, state)
        loadFeatureSection()
    }

    private fun selectFeatureCategory(card: CatalogCard) {
        val target = section.takeIf { it in FEATURE_SECTIONS } ?: return
        if (card.isAdult && store.parentalPin != null && !adultSessionUnlocked()) {
            verifyPin { selectFeatureCategory(card.copy(isAdult = false)) }
            return
        }
        val state = sectionState(target)
        state.featureRoot = false
        state.categoryId = card.categoryId
        state.categories = emptyList()
        state.cards = emptyList()
        state.scrollState = null
        state.categoryScrollState = null
        state.focusedCardKey = null
        currentCategory = card.categoryId
        configureTvPresentation(target)
        configureFeaturePresentation(target, state)
        setCategoryNavigationVisible(true)
        analytics.trackCategorySelected(target.name.lowercase())
        loadFeatureSection()
    }

    private fun isFeatureRoot(target: Section = section, state: SectionState = sectionState(target)): Boolean =
        target in FEATURE_SECTIONS && state.featureRoot

    private fun configureFeaturePresentation(target: Section, state: SectionState) {
        if (isTelevisionLayout()) return
        val featureRoot = target in FEATURE_SECTIONS && state.featureRoot
        contentLayoutManager.spanCount = if (featureRoot) {
            if (resources.configuration.smallestScreenWidthDp >= 600) 2 else 1
        } else standardContentColumnCount
        catalogAdapter.setUniformLandscapeCards(target == Section.HOME || target == Section.SEARCH || featureRoot)
    }

    private fun updateSelectedNavigation(value: Section) {
        binding.homeFooter.isVisible = value == Section.HOME
        if (value == Section.HOME) {
            val separator = if (isTelevisionLayout() || resources.configuration.screenWidthDp >= 600) " • " else "\n"
            binding.homeFooter.text = getString(R.string.home_support) + separator +
                getString(R.string.home_copyright, getString(R.string.app_name))
        }
        binding.navHome.isSelected = value == Section.HOME || value in FEATURE_SECTIONS
        binding.navLive.isSelected = value == Section.LIVE
        binding.navMovies.isSelected = value == Section.MOVIES
        binding.navSeries.isSelected = value == Section.SERIES
        binding.navSearch.isSelected = value == Section.SEARCH
        binding.sideNav.contentDescription = getString(R.string.selected_destination, value.displayName)
        updateCountNavigation()
    }

    private fun configureTvPresentation(value: Section) {
        if (!isTelevisionLayout()) return
        val featureRoot = value in FEATURE_SECTIONS && sectionState(value).featureRoot
        contentLayoutManager.spanCount = if (value == Section.HOME) 3 else if (featureRoot) 2 else {
            tvGridColumns()
        }
        catalogAdapter.setUniformLandscapeCards(value == Section.HOME || value == Section.SEARCH || featureRoot)
        val activeNav = navigationView(value)
        val primaryTarget = when (value) {
            Section.HOME -> binding.contentGrid
            Section.SEARCH -> binding.searchBox
            in FEATURE_SECTIONS -> if (featureRoot) binding.contentGrid else binding.categoryList
            else -> binding.categoryList
        }
        listOf(binding.navHome, binding.navLive, binding.navMovies, binding.navSeries, binding.navSearch).forEach {
            it.nextFocusRightId = primaryTarget.id
        }
        binding.categoryMenuButton.nextFocusLeftId = activeNav.id
        binding.categoryMenuButton.nextFocusRightId = binding.contentGrid.id
        binding.categoryMenuButton.nextFocusUpId = binding.searchBox.id
        binding.categoryMenuButton.nextFocusDownId = binding.categoryList.id
        binding.categorySearchBox.nextFocusLeftId = activeNav.id
        binding.categorySearchBox.nextFocusRightId = binding.contentGrid.id
        binding.categorySearchBox.nextFocusUpId = binding.searchBox.id
        binding.categorySearchBox.nextFocusDownId = R.id.category_first
        binding.categoryList.nextFocusLeftId = activeNav.id
        binding.categoryList.nextFocusRightId = binding.contentGrid.id
        binding.contentGrid.nextFocusLeftId = if (value in CATEGORY_SECTIONS && !featureRoot) binding.categoryList.id else activeNav.id
        binding.contentGrid.nextFocusUpId = if (value in PAGED_SECTIONS) binding.searchBox.id else binding.topBar.id
        binding.searchBox.nextFocusLeftId = activeNav.id
        binding.searchBox.nextFocusDownId = if (value in PAGED_SECTIONS) binding.categorySearchBox.id else binding.contentGrid.id
        binding.actionSearchClear.nextFocusLeftId = binding.searchBox.id
        binding.actionSearchClear.nextFocusDownId = binding.contentGrid.id
        binding.stateAction.nextFocusLeftId = if (value in CATEGORY_SECTIONS && !featureRoot) binding.categoryList.id else activeNav.id
    }

    private fun navigationView(value: Section): View = when (value) {
        Section.HOME -> binding.navHome
        Section.LIVE -> binding.navLive
        Section.MOVIES -> binding.navMovies
        Section.SERIES -> binding.navSeries
        Section.SEARCH -> binding.navSearch
        Section.EPG, Section.FAVORITES, Section.CATCH_UP -> binding.navHome
    }

    private fun load(force: Boolean = false) {
        val playlist = store.selected() ?: run { showWelcome(); return }
        if (section == Section.HOME) { showHome(); return }
        if (section == Section.SEARCH) { search(binding.searchBox.text.toString()); return }
        if (section in FEATURE_SECTIONS) { loadFeatureSection(); return }
        val target = section
        val state = sectionState(target)
        if (force && state.cards.isNotEmpty()) {
            binding.screenSubtitle.text = getString(R.string.updating_in_background, playlist.name)
            startCatalogRefresh(playlist, target, force = true, hadContent = true)
            return
        }
        loadJob?.cancel()
        val requestGeneration = contentRequestGeneration
        val initialLive = target == Section.LIVE && state.categoryId.isEmpty()
        if (initialLive) cancelCatalogWarmup(playlist.id, target.cardKind)
        if (state.cards.isEmpty()) {
            if (target == Section.LIVE && liveChannelBrowserOpen) openLiveChannelBrowser(emptyList(), restoreFocus = false)
            else showState("Loading", "", true, false, keepCategories = target in PAGED_SECTIONS)
        }
        loadJob = lifecycleScope.launch {
            val cacheStarted = SystemClock.elapsedRealtime()
            fun isCurrent() = coroutineContext[Job]?.isCancelled != true &&
                section == target && requestGeneration == contentRequestGeneration &&
                sectionStates[target] === state && store.selected()?.id == playlist.id
            var providerCategories = runCatching { cache.categories(playlist.id, target.cardKind) }.getOrDefault(emptyList())
            if (!isCurrent()) return@launch
            val fetchCategories = initialLive && providerCategories.isEmpty()
            if (fetchCategories) {
                try {
                    providerCategories = api.categories(playlist.credentials, target.apiKind)
                    cache.saveCategories(playlist.id, target.cardKind, providerCategories)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Throwable) {
                    // A previously downloaded, ungrouped catalog remains usable offline.
                    if (!store.catalogComplete(playlist.id, target.cardKind, null)) {
                        if (isCurrent()) showFailure(error)
                        return@launch
                    }
                }
            }
            val displayed = if (target == Section.LIVE) {
                liveCategories(playlist, providerCategories)
            } else baseCategories(providerCategories, playlist.id)
            if (!isCurrent()) return@launch
            state.categories = displayed
            if (initialLive) {
                // Resolve after provider filtering and custom groups, before reading any channel page.
                val category = initialLiveCategory(categoryNavigationItems(displayed))
                if (category == null || requiresPin(category.name)) {
                    categoriesAdapter.submit(displayed, "")
                    showState("Choose a category", "Select a category to view channels.", false, false)
                    if (category != null) verifyPin {
                        if (isCurrent() && state.categoryId.isEmpty()) selectCategory(category)
                    }
                    return@launch
                }
                if (category.id.startsWith(CUSTOM_GROUP_CATEGORY_PREFIX)) {
                    selectCustomChannelGroup(category)
                    return@launch
                }
                state.categoryId = category.id
                currentCategory = category.id
                pendingContentFocusKey = null
                categoriesAdapter.submit(displayed, category.id) {
                    if (isCurrent() && state.categoryId == category.id) {
                        if (isTelevisionLayout() && !tvNavigationExpanded && !binding.categorySearchBox.hasFocus() &&
                            binding.searchBox.text.isNullOrEmpty()
                        ) restoreCategoryFocus(category.id)
                        else if (!isTelevisionLayout()) scrollCategoryIntoView(category.id)
                    }
                }
            }
            // TV-009 safety net: a category preserved from a previous visit may no longer
            // exist after a catalog refresh — fall back to "All" instead of a stuck empty state.
            if (state.categories.none { it.id == state.categoryId } && !state.categoryId.startsWith(CUSTOM_GROUP_CATEGORY_PREFIX)) {
                state.categoryId = "all"
                currentCategory = state.categoryId
                state.cards = emptyList()
                state.nextOffset = 0
                state.endReached = false
                state.scrollState = null
                state.categoryScrollState = null
            }
            val requestedCategory = state.categoryId
            val page = runCatching { cachedPage(playlist, target, requestedCategory, 0) }.getOrDefault(CatalogPage.EMPTY)
            if (!isCurrent() || state.categoryId != requestedCategory) return@launch
            if (!initialLive && nestedSeries == null) categoriesAdapter.submit(state.categories, state.categoryId)
            state.cards = page.cards
            state.nextOffset = page.consumed
            state.endReached = page.endReached
            if (state.cards.isNotEmpty()) {
                if (state.searchQuery.trim().length >= MIN_SEARCH_LENGTH) searchCategory(target, state.searchQuery)
                else renderSectionState(state, restoreScroll = false)
                if (BuildConfig.DEBUG) Log.d("CrownPerformance", "${target.name.lowercase()}_cache_first_page_ms=${SystemClock.elapsedRealtime() - cacheStarted}")
                binding.screenSubtitle.text = getString(R.string.updating_in_background, playlist.name)
                if (target == Section.LIVE) {
                    scheduleLiveHealthRefresh(playlist, state.cards)
                    refreshLiveCategoryRanking(playlist)
                }
            } else if (state.searchQuery.trim().length >= MIN_SEARCH_LENGTH) {
                searchCategory(target, state.searchQuery)
            }
            startCatalogRefresh(
                playlist,
                target,
                // A fresh Live entry already requested missing categories. Respect the channel
                // cache's normal expiry when the provider has no groups or is offline.
                force = force || (providerCategories.isEmpty() && !fetchCategories),
                hadContent = state.cards.isNotEmpty(),
                loadedCategories = if (fetchCategories) providerCategories else null,
            )
        }
    }

    private fun selectCategory(category: XtreamCategory) {
        if (category.id == CATEGORY_SEARCH_ID) {
            binding.categorySearchBox.requestFocus()
            return
        }
        if (category.id.startsWith("season:")) {
            selectSeriesSeason(category.id.substringAfter(':').toIntOrNull() ?: return)
            return
        }
        if (requiresPin(category.name)) { verifyPin { selectCategory(category) }; return }
        updateCategorySearchContext(category.id)
        if (category.id == currentCategory) {
            if (section == Section.LIVE && supportsLiveChannelBrowser() && !liveChannelBrowserOpen) {
                openLiveChannelBrowser(sectionState(Section.LIVE).cards, restoreFocus = true)
                return
            }
            scrollCategoryIntoView(category.id)
            return
        }
        if (section == Section.LIVE && category.id.startsWith(CUSTOM_GROUP_CATEGORY_PREFIX)) {
            selectCustomChannelGroup(category)
            return
        }
        val restoreTvCategoryFocus = isTelevisionLayout() && binding.categoryList.hasFocus()
        contentRequestGeneration++
        val state = sectionState(section)
        state.searchQuery = ""
        bindSearchBox(section)
        state.apply {
            scrollState = null
            cards = emptyList()
            nextOffset = 0
            endReached = false
            categoryId = category.id
            generation++
        }
        currentCategory = category.id
        if (section == Section.LIVE && supportsLiveChannelBrowser()) {
            openLiveChannelBrowser(emptyList(), restoreFocus = false)
        }
        categoriesAdapter.submit(state.categories, currentCategory) {
            scrollCategoryIntoView(currentCategory)
            if (restoreTvCategoryFocus) restoreCategoryFocus(activeCategoryFocusId())
        }
        if (restoreTvCategoryFocus) setTvNavigationExpanded(false)
        cancelSectionRefreshes(section)
        analytics.trackCategorySelected(section.name.lowercase())
        load()
    }

    private fun categoryNavigationItems(values: List<XtreamCategory>): List<XtreamCategory> {
        if (nestedSeries != null || section !in PAGED_SECTIONS) return values
        val groups = if (
            section == Section.LIVE && (isTelevisionLayout() || deviceClass() == DeviceClass.TABLET)
        ) {
            store.selected()?.let { playlist ->
                store.customChannelGroups(playlist.id).map {
                    XtreamCategory("$CUSTOM_GROUP_CATEGORY_PREFIX${it.id}", it.name)
                }
            }.orEmpty()
        } else emptyList()
        val query = categorySearchQueries[section].orEmpty().trim()
        val candidates = (groups + values.filterNot { it.id == CATEGORY_SEARCH_ID })
            .distinctBy(XtreamCategory::id)
        val filtered = if (query.isBlank()) candidates else candidates.filter {
            it.name.contains(query, ignoreCase = true)
        }
        return filtered
    }

    private fun focusFirstCategorySearchResult() {
        if (categoriesAdapter.itemCount == 0) {
            binding.categorySearchBox.requestFocus()
        } else if (isTelevisionLayout()) {
            requestRecyclerItemFocus(binding.categoryList, 0)
        } else {
            binding.categoryList.requestFocus()
        }
    }

    private fun updateCategorySearchContext(categoryId: String) {
        val query = categorySearchQueries[section].orEmpty().trim()
        if (query.isBlank()) return
        val contextId = categorySearchContextIds[section]
        if (contextId == null) categorySearchContextIds[section] = categoryId
        else if (contextId != categoryId) resetCategorySearch(section)
    }

    private fun resetCategorySearch(target: Section) {
        categorySearchQueries.remove(target)
        categorySearchContextIds.remove(target)
        syncCategorySearchBox(target)
    }

    private fun focusDialogInput(dialog: AlertDialog, input: EditText) {
        input.id = input.id.takeIf { it != View.NO_ID } ?: View.generateViewId()
        input.isFocusable = true
        input.isFocusableInTouchMode = true
        input.showSoftInputOnFocus = true
        val window = dialog.window ?: return
        window.clearFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM)
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE)
        val positive = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
        val negative = dialog.getButton(AlertDialog.BUTTON_NEGATIVE)
        val neutral = dialog.getButton(AlertDialog.BUTTON_NEUTRAL)
        val buttons = listOfNotNull(positive, negative, neutral)
        input.nextFocusDownId = buttons.firstOrNull()?.id ?: input.id
        buttons.forEachIndexed { index, button ->
            button.nextFocusUpId = input.id
            button.nextFocusLeftId = buttons.getOrNull(index - 1)?.id ?: button.id
            button.nextFocusRightId = buttons.getOrNull(index + 1)?.id ?: button.id
        }
        input.requestFocus()
        var initialActivationPending = true
        val activateEditor = {
            if (
                dialog.isShowing &&
                (initialActivationPending || dialog.currentFocus == null || dialog.currentFocus === input)
            ) {
                initialActivationPending = false
                input.requestFocus()
                input.setSelection(input.text.length)
                (getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager)?.let { manager ->
                    manager.restartInput(input)
                    manager.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT)
                }
            }
        }
        window.decorView.post(activateEditor)
        window.decorView.postDelayed(activateEditor, TV_INPUT_FOCUS_RETRY_MS)
    }

    private fun selectCustomChannelGroup(category: XtreamCategory) {
        val playlist = store.selected() ?: return
        val groupId = category.id.removePrefix(CUSTOM_GROUP_CATEGORY_PREFIX)
        val group = store.customChannelGroups(playlist.id).firstOrNull { it.id == groupId } ?: return
        val state = sectionState(Section.LIVE)
        contentRequestGeneration++
        state.categoryId = category.id
        state.cards = emptyList()
        state.nextOffset = 0
        state.endReached = true
        currentCategory = category.id
        categoriesAdapter.submit(state.categories, currentCategory)
        openLiveChannelBrowser(emptyList(), restoreFocus = false)
        loadJob?.cancel()
        loadJob = lifecycleScope.launch {
            val items = cache.favoriteItemPage(
                playlist.id,
                Section.LIVE.cardKind,
                group.channelIds.toList(),
                CUSTOM_GROUP_RESULT_LIMIT,
                0,
                "provider",
            )
            if (section != Section.LIVE || currentCategory != category.id) return@launch
            val favourites = store.favorites(playlist.id)
            state.cards = items.filter { includeAdultContent() || !it.isAdult }
                .map { it.toCard(Section.LIVE.cardKind, favourites) }
            renderSectionState(state, restoreScroll = false)
        }
    }

    private fun scrollCategoryIntoView(categoryId: String) {
        categoriesAdapter.positionOf(categoryId)
            .takeIf { it != RecyclerView.NO_POSITION }
            ?.let(binding.categoryList::smoothScrollToPosition)
    }

    private fun showCategoryMenu() {
        if (section !in CATEGORY_SECTIONS || nestedSeries != null || isFinishing) return
        val choices = sectionState(section).categories
        if (choices.isEmpty()) {
            Toast.makeText(this, "No categories available", Toast.LENGTH_SHORT).show()
            return
        }
        categoryMenuDialog?.dismiss()
        val selected = choices.indexOfFirst { it.id == currentCategory }
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.all_categories)
            .setSingleChoiceItems(choices.map { it.name }.toTypedArray(), selected) { activeDialog, which ->
                val chosen = choices.getOrNull(which) ?: return@setSingleChoiceItems
                activeDialog.dismiss()
                selectCategory(chosen)
            }
            .setNegativeButton("Close", null)
            .showCrown(preferredButton = null)
        categoryMenuDialog = dialog
        if (selected >= 0) dialog.listView.setSelection(selected)
        dialog.setOnDismissListener { if (categoryMenuDialog === dialog) categoryMenuDialog = null }
    }

    private fun ensurePlaylistState() {
        val playlistId = store.selected()?.id ?: return
        if (activePlaylistId == playlistId) return
        loadJob?.cancel()
        refreshJobs.values.forEach(Job::cancel)
        refreshJobs.clear()
        playlistRefreshJob?.cancel()
        healthJob?.cancel()
        liveRankingJob?.cancel()
        scopedSearchJob?.cancel()
        countJob?.cancel()
        categoryCountJob?.cancel()
        categoryCountJobKey = null
        catalogWarmJobs.values.forEach { it.cancel() }
        catalogWarmJobs.clear()
        sectionStates.clear()
        contentCounts.clear()
        categorySearchQueries.clear()
        categorySearchContextIds.clear()
        searchWarmJob = null
        searchWarmCompletedFor = null
        masterSearchQuery = ""
        epgCache.clear()
        activePlaylistId = playlistId
        updateCountNavigation()
    }

    private fun sectionState(value: Section): SectionState =
        sectionStates.getOrPut(value) {
            // An unresolved Live entry is distinct from a user explicitly choosing All.
            if (value == Section.LIVE) SectionState(categoryId = "") else SectionState()
        }

    private fun captureSectionState() {
        if (nestedSeries != null) return
        if (section !in CATEGORY_SECTIONS && section != Section.HOME) return
        sectionState(section).apply {
            if (section != Section.LIVE) categoryId = currentCategory
            scrollState = binding.contentGrid.layoutManager?.onSaveInstanceState()
            categoryScrollState = binding.categoryList.layoutManager?.onSaveInstanceState()
            focusedCardKey = focusedCardKey()
        }
    }

    private fun renderSectionState(state: SectionState, restoreScroll: Boolean) {
        if (section in CATEGORY_SECTIONS && sectionStates[section] !== state) return
        val target = section
        categoriesAdapter.submit(state.categories, state.categoryId) {
            if (restoreScroll) state.categoryScrollState?.let { binding.categoryList.layoutManager?.onRestoreInstanceState(it) }
        }
        if (target in PAGED_SECTIONS) store.selected()?.let { loadCategoryCounts(it, target) }
        val channelBrowser = target == Section.LIVE && liveChannelBrowserOpen && supportsLiveChannelBrowser()
        catalogAdapter.setLiveChannelNavigation(channelBrowser)
        catalogAdapter.submit(state.cards) {
            if (section != target || sectionStates[target] !== state) return@submit
            val revealDestination = reveal@{
                if (section != target || sectionStates[target] !== state) return@reveal
                hideState()
                if (restoreScroll) state.scrollState?.let { binding.contentGrid.layoutManager?.onRestoreInstanceState(it) }
                val focusKey = pendingContentFocusKey ?: if (binding.contentGrid.hasFocus()) focusedCardKey() else null
                pendingContentFocusKey = null
                if (focusKey != null && isTelevisionLayout() && !tvNavigationExpanded) restoreCardFocus(focusKey)
                if (channelBrowser) {
                    applyLiveChannelBrowserLayout()
                    val selected = liveChannelSelection?.let { active ->
                        state.cards.firstOrNull { it.id == active.id }
                    } ?: state.cards.firstOrNull()
                    selected?.let { showLiveChannelDetails(it, startPreview = false) }
                    if (isTelevisionLayout() && selected != null) restoreCardFocus("${selected.kind}:${selected.id}")
                } else if (target == Section.LIVE && !isTelevisionLayout()) {
                    binding.contentGrid.post(::schedulePrimaryVisibleLivePreview)
                }
            }
            // AsyncListDiffer commits before RecyclerView completes the layout/draw frame. Keep
            // the TV grid invisible for that frame so outgoing Home/last-route holders can never
            // flash between the loader and destination content.
            if (isTelevisionLayout() && binding.contentGrid.visibility != View.VISIBLE) {
                binding.contentGrid.postOnAnimation { revealDestination() }
            } else revealDestination()
        }
    }

    private fun focusedCardKey(): String? {
        val child = binding.contentGrid.focusedChild ?: return null
        val position = binding.contentGrid.getChildAdapterPosition(child)
        return catalogAdapter.itemAt(position)?.let { "${it.kind}:${it.id}" }
    }

    private fun restoreCardFocus(key: String?) {
        if (catalogAdapter.itemCount == 0) return
        val position = key?.let { requested ->
            catalogAdapter.currentItems.indexOfFirst { "${it.kind}:${it.id}" == requested }.takeIf { it >= 0 }
        } ?: 0
        if (isTelevisionLayout() && section == Section.MOVIES) {
            requestRecyclerItemFocus(binding.contentGrid, position)
            return
        }
        binding.contentGrid.scrollToPosition(position)
        binding.contentGrid.post {
            binding.contentGrid.findViewHolderForAdapterPosition(position)?.itemView?.requestFocus()
                ?: binding.contentGrid.requestFocus()
        }
    }

    private fun baseCategories(providerCategories: List<XtreamCategory>, playlistId: String): List<XtreamCategory> {
        return displayedCategoryList(providerCategories, store.hiddenCategories(playlistId))
    }

    private suspend fun liveCategories(playlist: SavedPlaylist, provider: List<XtreamCategory>): List<XtreamCategory> {
        val kind = Section.LIVE.cardKind
        val complete = store.catalogComplete(playlist.id, kind, null)
        val nonEmpty = if (complete) {
            runCatching { cache.nonEmptyCategoryIds(playlist.id, kind) }
                .onFailure { if (it is CancellationException) throw it }
                .getOrDefault(emptySet())
        } else emptySet()
        // An empty index provides no evidence for hiding individual provider categories.
        val available = availableCategoriesInProviderOrder(provider, nonEmpty, complete && nonEmpty.isNotEmpty())
        return baseCategories(available, playlist.id)
    }

    private suspend fun cachedPage(
        playlist: SavedPlaylist,
        target: Section,
        categoryId: String,
        offset: Int,
        limit: Int = PAGE_SIZE,
    ): CatalogPage {
        val actualCategory = categoryId.takeUnless { it == "all" || it == "favorites" }
        val favorites = store.favorites(playlist.id)
        val favoriteIds = favorites.asSequence()
            .mapNotNull { key -> key.substringAfter(':').takeIf { key.startsWith("${target.cardKind}:") } }
            .toList()
        val cards = mutableListOf<CatalogCard>()
        var consumed = 0
        var endReached = false
        while (cards.size < limit && !endReached) {
            val requested = limit - cards.size
            val raw = if (categoryId == "favorites") {
                cache.favoriteItemPage(playlist.id, target.cardKind, favoriteIds, requested, offset + consumed, store.sort)
            } else {
                cache.itemPage(playlist.id, target.cardKind, actualCategory, requested, offset + consumed, store.sort)
            }
            consumed += raw.size
            endReached = raw.size < requested
            if (raw.isEmpty()) break
            val usable = withContext(Dispatchers.Default) {
                val mapped = raw.map { it.toCard(target.cardKind, favorites) }
                val parentalSafe = if (store.parentalPin != null && !adultSessionUnlocked()) mapped.filterNot { it.isAdult } else mapped
                // Health affects rank only. Every stream remains directly playable, including
                // unknown and repeatedly failed content, because provider failures can recover.
                if (target == Section.LIVE) sort(parentalSafe) else parentalSafe
            }
            cards += usable
        }
        return CatalogPage(cards, consumed, endReached)
    }

    private fun loadNextPage() {
        // Nested Series owns the grid with its complete in-memory episode list. Running the
        // parent Series pagination path while that grid scrolls can replace episodes with
        // provider Series cards and lets focus escape the active season.
        if (nestedSeries != null) return
        val target = section
        if (target !in PAGED_SECTIONS) return
        val state = sectionState(target)
        if (state.searchQuery.isNotBlank()) return
        if (state.loadingPage || state.endReached) return
        val playlist = store.selected() ?: return
        val categoryId = state.categoryId
        state.loadingPage = true
        binding.pageProgress.isVisible = true
        lifecycleScope.launch {
            val page = runCatching { cachedPage(playlist, target, categoryId, state.nextOffset) }.getOrNull()
            state.loadingPage = false
            if (section == target) binding.pageProgress.isVisible = false
            if (page == null || state.categoryId != categoryId) return@launch
            state.nextOffset += page.consumed
            state.endReached = page.endReached
            if (page.cards.isNotEmpty()) {
                val known = state.cards.asSequence().mapTo(HashSet()) { "${it.kind}:${it.id}" }
                val combined = state.cards + page.cards.filter { known.add("${it.kind}:${it.id}") }
                state.cards = if (target == Section.LIVE) sort(combined) else combined
                if (section == target && currentCategory == categoryId) {
                    if (target == Section.LIVE && liveChannelBrowserOpen) renderSectionState(state, restoreScroll = true)
                    else catalogAdapter.submit(state.cards)
                }
            }
        }
    }

    private fun startCatalogRefresh(
        playlist: SavedPlaylist,
        target: Section,
        force: Boolean,
        hadContent: Boolean,
        loadedCategories: List<XtreamCategory>? = null,
    ) {
        if (target !in PAGED_SECTIONS) return
        // Interactive category work must never queue behind background count/index warm-up.
        cancelCatalogWarmup(playlist.id, target.cardKind)
        val state = sectionState(target)
        if (playlistRefreshJob?.isActive == true) {
            if (hadContent) return
            playlistRefreshJob?.cancel()
        }
        val persistedRefreshAt = store.catalogRefreshAt(playlist.id, target.cardKind, state.categoryId.takeUnless { it == "all" || it == "favorites" })
        state.lastRefreshAt = maxOf(state.lastRefreshAt, persistedRefreshAt)
        if (!force && hadContent && System.currentTimeMillis() - state.lastRefreshAt < REFRESH_TTL_MS) {
            if (isTelevisionLayout() && section == target) binding.screenSubtitle.text = playlist.name
            return
        }
        // TV-002: key refreshes by (target, categoryId, generation) so a category switch or a
        // top-level re-entry supersedes any stale in-flight refresh instead of being silently
        // swallowed by an unrelated active job (which left the UI stuck in a loading state).
        val refreshKey = RefreshKey(target, state.categoryId, state.generation)
        val activeForSection = refreshJobs.filterKeys { it.target == target }
        activeForSection.keys
            .firstOrNull { it.categoryId == refreshKey.categoryId && it.generation == refreshKey.generation }
            ?.let { if (refreshJobs[it]?.isActive == true) return }
        if (activeForSection.isNotEmpty()) {
            activeForSection.values.forEach(Job::cancel)
            refreshJobs.keys.removeAll { it.target == target }
        }
        if (!hadContent) {
            healthJob?.cancel()
        }
        val refreshCategory = state.categoryId
        val job = lifecycleScope.launch {
            try {
                catalogWork.interactive {
                    refreshCatalog(playlist, target, refreshCategory, hadContent, loadedCategories)
                }
            } catch (_: CancellationException) {
                return@launch
            } catch (error: Throwable) {
                if ((refreshCategory == "all" || refreshCategory == "favorites") &&
                    !store.catalogComplete(playlist.id, target.cardKind, null)
                ) {
                    updateContentCount(target, ContentCountState.Unavailable)
                }
                // Only surface errors for a refresh that still owns the current category/generation.
                if (section == target && state.categoryId == refreshCategory && state.generation == refreshKey.generation) {
                    if (state.cards.isEmpty()) showFailure(error)
                    else binding.screenSubtitle.text = getString(R.string.offline_catalog, playlist.name)
                }
            }
        }
        refreshJobs[refreshKey] = job
        job.invokeOnCompletion { if (refreshJobs[refreshKey] === job) refreshJobs.remove(refreshKey) }
    }

    /** Cancel every in-flight refresh scoped to [target]; used on category switch / top-level re-entry. */
    private fun cancelSectionRefreshes(target: Section) {
        refreshJobs.filterKeys { it.target == target }.values.forEach(Job::cancel)
        refreshJobs.keys.removeAll { it.target == target }
    }

    private suspend fun refreshCatalog(
        playlist: SavedPlaylist,
        target: Section,
        refreshCategory: String,
        hadContent: Boolean,
        loadedCategories: List<XtreamCategory>? = null,
    ) {
        val refreshStarted = SystemClock.elapsedRealtime()
        val actualCategory = refreshCategory.takeUnless { it == "all" || it == "favorites" }
        val providerCategories = loadedCategories ?: api.categories(playlist.credentials, target.apiKind).also {
            cache.saveCategories(playlist.id, target.cardKind, it)
        }
        if (actualCategory == null) {
            store.markCatalogRefreshing(playlist.id, target.cardKind, null)
            updateContentCount(target, ContentCountState.Loading)
        }
        val state = sectionState(target)
        state.categories = if (target == Section.LIVE) liveCategories(playlist, providerCategories)
            else baseCategories(providerCategories, playlist.id)
        if (section == target && state.categoryId == refreshCategory) {
            categoriesAdapter.submit(state.categories, state.categoryId)
            store.selected()?.let { loadCategoryCounts(it, target) }
        }
        val refreshMarker = System.currentTimeMillis()
        val favorites = store.favorites(playlist.id)
        var received = 0
        var firstBatchRendered = hadContent
        api.catalogBatches(
            playlist.credentials,
            target.cardKind,
            actualCategory,
            NETWORK_BATCH_SIZE,
        ).collect { batch ->
            cache.saveItemBatch(playlist.id, target.cardKind, refreshMarker, batch, received)
            received += batch.size
            if (!firstBatchRendered && state.categoryId == refreshCategory) {
                val firstCards = withContext(Dispatchers.Default) {
                    val mapped = batch.map { it.toCard(target.cardKind, favorites) }
                    val selected = if (refreshCategory == "favorites") mapped.filter {
                        "${it.kind}:${it.id}" in favorites
                    } else mapped
                    val parentalSafe = if (store.parentalPin != null && !adultSessionUnlocked()) selected.filterNot { it.isAdult } else selected
                    (if (target == Section.LIVE) sort(parentalSafe) else parentalSafe).take(PAGE_SIZE)
                }
                if (firstCards.isNotEmpty()) {
                    state.cards = firstCards
                    state.nextOffset = if (refreshCategory == "favorites") firstCards.size else received
                    state.endReached = false
                    if (section == target && currentCategory == refreshCategory) {
                        if (state.searchQuery.isBlank()) renderSectionState(state, restoreScroll = false)
                        binding.screenSubtitle.text = getString(R.string.updating_in_background, playlist.name)
                    }
                    if (BuildConfig.DEBUG) Log.d("CrownPerformance", "${target.name.lowercase()}_network_first_page_ms=${SystemClock.elapsedRealtime() - refreshStarted}")
                    firstBatchRendered = true
                }
            }
        }
        cache.finishItemRefresh(playlist.id, target.cardKind, actualCategory, refreshMarker, received)
        state.lastRefreshAt = System.currentTimeMillis()
        if (received > 0) store.markCatalogRefreshed(playlist.id, target.cardKind, actualCategory, state.lastRefreshAt)
        if (section == target) loadCategoryCounts(playlist, target, force = true)
        if (store.catalogComplete(playlist.id, target.cardKind, null)) {
            val includeAdult = includeAdultContent()
            val count = cache.accessibleCount(playlist.id, target.cardKind, includeAdult)
            store.saveCatalogContentCountSnapshot(playlist.id, target.cardKind, includeAdult, count)
            updateContentCount(target, ContentCountState.Ready(count))
        } else if (actualCategory == null) {
            updateContentCount(target, ContentCountState.Unavailable)
        }
        if (BuildConfig.DEBUG) Log.d("CrownPerformance", "${target.name.lowercase()}_refresh_total_ms=${SystemClock.elapsedRealtime() - refreshStarted};items=$received")
        if (state.categoryId == refreshCategory) {
            val visibleCount = state.cards.size.coerceAtLeast(PAGE_SIZE)
            val refreshed = cachedPage(playlist, target, refreshCategory, 0, visibleCount)
            state.cards = refreshed.cards
            state.nextOffset = refreshed.consumed
            state.endReached = refreshed.endReached
        }
        if (section == target && state.categoryId == refreshCategory) {
            currentCategory = state.categoryId
            if (state.searchQuery.trim().length >= MIN_SEARCH_LENGTH) {
                searchCategory(target, state.searchQuery)
                binding.screenSubtitle.text = playlist.name
            } else if (state.cards.isEmpty()) {
                stateRetry = { binding.categoryList.requestFocus() }
                showState(
                    "Nothing here",
                    "This category does not contain any available content. Choose another category to continue.",
                    false,
                    true,
                    getString(R.string.choose_another_category),
                    keepCategories = true,
                )
            } else {
                renderSectionState(state, restoreScroll = hadContent)
                binding.screenSubtitle.text = playlist.name
                if (target == Section.LIVE) {
                    scheduleLiveHealthRefresh(playlist, state.cards)
                    refreshLiveCategoryRanking(playlist)
                }
            }
        }
    }

    private fun refreshAllCatalogs() {
        val playlist = store.selected() ?: return
        if (playlistRefreshJob?.isActive == true) return
        binding.screenSubtitle.text = getString(R.string.updating_in_background, playlist.name)
        playlistRefreshJob = lifecycleScope.launch {
            var failures = 0
            for (target in PAGED_SECTIONS) {
                try {
                    catalogWork.interactive {
                        refreshCatalog(playlist, target, "all", hadContent = true)
                    }
                } catch (_: CancellationException) {
                    return@launch
                } catch (_: Throwable) {
                    failures++
                    if (!store.catalogComplete(playlist.id, target.cardKind, null)) {
                        updateContentCount(target, ContentCountState.Unavailable)
                    }
                }
            }
            if (section == Section.HOME) {
                binding.screenSubtitle.text = playlist.name
                Toast.makeText(
                    this@MainActivity,
                    if (failures == 0) "Content updated" else "Update failed for $failures section(s). Showing saved content.",
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
    }

    private fun hideCategory(category: XtreamCategory) {
        if (section in FEATURE_SECTIONS) return
        if (category.id == "all" || category.id == "favorites") return
        val playlist = store.selected() ?: return
        AlertDialog.Builder(this).setTitle("Hide ${category.name}?")
            .setMessage("You can restore hidden categories from Settings.")
            .setPositiveButton("Hide") { _, _ ->
                store.setHiddenCategories(playlist.id, store.hiddenCategories(playlist.id) + category.id)
                currentCategory = "all"
                sectionState(section).apply {
                    categoryId = "all"; cards = emptyList(); nextOffset = 0; endReached = false; scrollState = null
                }
                load()
            }.setNegativeButton("Cancel", null).showCrown()
    }

    private fun showHome() {
        hideState()
        categoriesAdapter.submit(emptyList())
        val p = store.selected() ?: return
        PAGED_SECTIONS.forEach { contentCounts.putIfAbsent(it, ContentCountState.Loading) }
        renderHome(p, focusContent = isTelevisionLayout())
        loadContentCounts(p)
    }

    private fun renderHome(p: SavedPlaylist, focusContent: Boolean = false) {
        val expiry = p.expiresAt?.let { DateFormat.getDateInstance().format(Date(it * 1000)) } ?: "No expiry reported"
        val cards = listOf(
            CatalogCard("live", "home", "Live TV", null, countState(Section.LIVE).homeTileDescription("channels", "EPG & catch-up"), "WATCH", localArtwork = R.drawable.home_live_icon),
            CatalogCard("movies", "home", "Movies", null, countState(Section.MOVIES).homeTileDescription("movies", "Details & resume"), "EXPLORE", localArtwork = R.drawable.home_movies_icon),
            CatalogCard("series", "home", "Series", null, countState(Section.SERIES).homeTileDescription("series", "Seasons & episodes"), "BINGE", localArtwork = R.drawable.home_series_icon),
            CatalogCard("epg", "home", "EPG / TV Guide", null, "Current and upcoming Live TV programmes", "GUIDE", localArtwork = R.drawable.home_epg_icon),
            CatalogCard("favorites", "home", "Favourites", null, "Live TV, movies and series in one place", "SAVED", localArtwork = R.drawable.home_favorites_icon),
            CatalogCard("catch_up", "home", "Catch Up", null, "Provider TV archive and replay", "REPLAY", localArtwork = R.drawable.home_catch_up_icon),
            CatalogCard("account", "home", "${p.name} account", null, "${p.status} • $expiry", "ACTIVE", localArtwork = R.drawable.home_account_icon),
            CatalogCard("reload", "home", "Reload content", null, "Refresh provider catalogs", "SYNC", localArtwork = R.drawable.home_reload_icon),
            CatalogCard("playlist", "home", "Change playlist", null, "${store.playlists().size} playlist(s)", "SWITCH", localArtwork = R.drawable.home_playlist_icon),
        )
        val state = sectionState(Section.HOME).apply { this.cards = cards; categories = emptyList() }
        catalogAdapter.submit(cards) {
            state.scrollState?.let { binding.contentGrid.layoutManager?.onRestoreInstanceState(it) }
            if (focusContent && section == Section.HOME && isTelevisionLayout()) {
                restoreCardFocus(state.focusedCardKey)
                binding.contentGrid.post { tvNavigationFocusEnabled = true }
            }
        }
    }

    /** Reuses the existing category rail and catalog grid for the three v0.4 destinations. */
    private fun loadFeatureSection() {
        val playlist = store.selected() ?: return
        val target = section.takeIf { it in FEATURE_SECTIONS } ?: return
        val state = sectionState(target)
        val requestedCategory = state.categoryId
        val requestGeneration = ++contentRequestGeneration
        loadJob?.cancel()
        if (state.cards.isNotEmpty()) {
            if (state.featureRoot) {
                categoriesAdapter.submit(emptyList())
                setCategoryNavigationVisible(false)
                catalogAdapter.submit(state.cards) { if (section == target && state.featureRoot) hideState() }
            } else {
                renderSectionState(state, restoreScroll = true)
            }
        } else {
            showState(getString(R.string.loading), "", true, false, keepCategories = !state.featureRoot)
        }
        loadJob = lifecycleScope.launch {
            runCatching {
                ensureFeatureCatalogs(playlist, target)
                when (target) {
                    Section.EPG -> loadEpgFeature(playlist, state, requestedCategory)
                    Section.FAVORITES -> loadFavoritesFeature(playlist, state, requestedCategory)
                    Section.CATCH_UP -> loadCatchUpFeature(playlist, state, requestedCategory)
                    else -> error("Unsupported feature section")
                }
            }.onFailure { error ->
                if (error !is CancellationException && section == target && requestGeneration == contentRequestGeneration) {
                    showFailure(error)
                }
            }
        }
    }

    private suspend fun ensureFeatureCatalogs(playlist: SavedPlaylist, target: Section) {
        val requiredKinds = when (target) {
            Section.EPG, Section.CATCH_UP -> listOf("live")
            // A favourite can only be created from an item already available in the local catalog.
            // Never hold this local destination behind a complete provider catalog warm-up.
            Section.FAVORITES -> emptyList()
            else -> emptyList()
        }
        coroutineScope {
            requiredKinds.filterNot { store.catalogComplete(playlist.id, it, null) }
                .map { kind -> async { awaitCatalogWarmResult(playlist, kind).getOrThrow() } }
                .awaitAll()
        }
    }

    private suspend fun loadEpgFeature(playlist: SavedPlaylist, state: SectionState, requestedCategory: String) {
        val includeAdult = store.parentalPin == null || adultSessionUnlocked()
        val (providerCategories, available) = coroutineScope {
            val categories = async { cache.categories(playlist.id, Section.LIVE.cardKind) }
            val counts = async { cache.accessibleCategoryCounts(playlist.id, Section.LIVE.cardKind, includeAdult) }
            categories.await() to counts.await()
        }
        val categories = displayedCategoryList(
            providerCategories = availableCategoriesInProviderOrder(
                providerCategories,
                available.keys,
                store.catalogComplete(playlist.id, Section.LIVE.cardKind, null),
            ),
            hiddenIds = store.hiddenCategories(playlist.id),
            includeFavorites = false,
        )
        if (state.featureRoot) {
            val total = available.values.sum()
            val cards = if (total == 0) emptyList() else categories.mapNotNull { category ->
                val count = if (category.id == "all") total else available[category.id] ?: return@mapNotNull null
                featureCategoryCard(
                    id = category.id,
                    title = if (category.id == "all") getString(R.string.all_live_channels) else category.name,
                    count = count,
                    artwork = R.drawable.home_epg_icon,
                    isAdult = requiresPin(category.name),
                )
            }
            publishFeatureRoot(state, cards, R.string.choose_epg_category, R.string.no_epg_channels)
            return
        }
        val selected = requestedCategory.takeIf { id -> categories.any { it.id == id } } ?: "all"
        val items = cache.accessibleItemPage(
            playlist.id,
            Section.LIVE.cardKind,
            selected.takeUnless { it == "all" },
            includeAdult,
            FEATURE_PAGE_SIZE,
            0,
            store.sort,
        )
        val favorites = store.favorites(playlist.id)
        val initialCards = items.map { item ->
            item.toCard(Section.LIVE.cardKind, favorites).copy(meta = getString(R.string.loading_programme_guide))
        }
        publishFeatureState(state, categories, selected, initialCards, available)
        state.nextOffset = items.size
        state.endReached = items.size < FEATURE_PAGE_SIZE

        val limiter = Semaphore(EPG_CONCURRENCY)
        val guides = coroutineScope {
            items.map { item ->
                async {
                    limiter.withPermit {
                        item.id to epgFor(playlist, item.id)
                    }
                }
            }.awaitAll().toMap()
        }
        if (section != Section.EPG || sectionState(Section.EPG) !== state || state.categoryId != selected) return
        state.cards = items.map { item ->
            val guide = guides[item.id].orEmpty()
            val card = item.toCard(Section.LIVE.cardKind, favorites)
            card.copy(
                meta = epgSummary(guide, playlist.serverTimezone),
                badge = if (guide.any(::isCurrentProgramme)) getString(R.string.now).uppercase(java.util.Locale.ROOT) else card.badge,
            )
        }
        renderSectionState(state, restoreScroll = false)
    }

    private suspend fun loadFavoritesFeature(playlist: SavedPlaylist, state: SectionState, requestedCategory: String) {
        val favoriteKeys = store.favorites(playlist.id)
        val includeAdult = store.parentalPin == null || adultSessionUnlocked()
        val kindLabels = linkedMapOf("live" to "Live TV", "movie" to "Movies", "series" to "Series")
        val localByKind = coroutineScope {
            kindLabels.keys.map { kind ->
                async {
                    val ids = favoriteKeys.asSequence()
                        .filter { it.startsWith("$kind:") }
                        .map { it.substringAfter(':') }
                        .toList()
                    val categories = async { cache.categories(playlist.id, kind).associate { it.id to it.name } }
                    val items = async {
                        cache.favoriteItemPage(playlist.id, kind, ids, FEATURE_FAVORITES_LIMIT, 0, store.sort)
                            .filterNot { it.isAdult && !includeAdult }
                    }
                    kind to (categories.await() to items.await())
                }
            }.awaitAll().toMap()
        }
        val categoryNames = localByKind.mapValues { it.value.first }
        val itemsByKind = localByKind.mapValues { it.value.second }
        if (state.featureRoot) {
            val artwork = mapOf(
                "live" to R.drawable.home_live_icon,
                "movie" to R.drawable.home_movies_icon,
                "series" to R.drawable.home_series_icon,
            )
            val titles = mapOf(
                "live" to R.string.live_favourites,
                "movie" to R.string.movie_favourites,
                "series" to R.string.series_favourites,
            )
            val cards = kindLabels.keys.map { kind ->
                featureCategoryCard(
                    id = "favorite:$kind",
                    title = getString(requireNotNull(titles[kind])),
                    count = itemsByKind[kind].orEmpty().size,
                    artwork = requireNotNull(artwork[kind]),
                    favourites = true,
                )
            }
            publishFeatureRoot(state, cards, R.string.choose_favourite_type, R.string.no_favourites, showEmptyCards = true)
            return
        }
        val selectedKind = requestedCategory.substringAfter("favorite:", "").substringBefore(':')
            .takeIf { it in kindLabels.keys } ?: "live"
        val typeRoot = "favorite:$selectedKind"
        val categories = buildList {
            add(XtreamCategory(typeRoot, "All ${kindLabels.getValue(selectedKind)} favourites"))
            itemsByKind[selectedKind].orEmpty().map { it.categoryId }.distinct().forEach categoryLoop@{ categoryId ->
                val name = categoryNames[selectedKind]?.get(categoryId) ?: return@categoryLoop
                add(XtreamCategory("favorite:$selectedKind:$categoryId", name))
            }
        }
        val selected = requestedCategory.takeIf { id -> categories.any { it.id == id } } ?: typeRoot
        val selectedParts = selected.split(':', limit = 3)
        val cards = itemsByKind[selectedKind].orEmpty()
            .asSequence()
            .filter { selectedParts.size < 3 || it.categoryId == selectedParts[2] }
            .map { it.toCard(selectedKind, favoriteKeys) }
            .toList()
        val counts = categories.associate { category ->
            category.id to if (category.id == typeRoot) itemsByKind[selectedKind].orEmpty().size
            else itemsByKind[selectedKind].orEmpty().count { it.categoryId == category.id.substringAfterLast(':') }
        }
        publishFeatureState(state, categories, selected, cards, counts)
    }

    private fun loadNextFeaturePage() {
        val target = section.takeIf { it in PAGINATED_FEATURE_SECTIONS } ?: return
        val state = sectionState(target)
        if (state.loadingPage || state.endReached) return
        val playlist = store.selected() ?: return
        val category = state.categoryId.takeUnless { it == "all" }
        state.loadingPage = true
        binding.pageProgress.isVisible = true
        lifecycleScope.launch {
            try {
                val includeAdult = store.parentalPin == null || adultSessionUnlocked()
                val items = when (target) {
                    Section.EPG -> cache.accessibleItemPage(playlist.id, "live", category, includeAdult, FEATURE_PAGE_SIZE, state.nextOffset, store.sort)
                    Section.CATCH_UP -> cache.catchUpItemPage(playlist.id, category, includeAdult, FEATURE_PAGE_SIZE, state.nextOffset)
                    else -> emptyList()
                }
                if (section != target || state.categoryId.takeUnless { it == "all" } != category) return@launch
                val favorites = store.favorites(playlist.id)
                val nextCards = if (target == Section.EPG) {
                    val limiter = Semaphore(EPG_CONCURRENCY)
                    val guides = coroutineScope {
                        items.map { item -> async { limiter.withPermit { item.id to epgFor(playlist, item.id) } } }.awaitAll().toMap()
                    }
                    items.map { item ->
                        val card = item.toCard("live", favorites)
                        val guide = guides[item.id].orEmpty()
                        card.copy(
                            meta = epgSummary(guide, playlist.serverTimezone),
                            badge = if (guide.any(::isCurrentProgramme)) getString(R.string.now).uppercase(java.util.Locale.ROOT) else card.badge,
                        )
                    }
                } else {
                    items.map { item ->
                        item.toCard("live", favorites).copy(
                            meta = resources.getQuantityString(R.plurals.catch_up_days_available, item.catchUpDays, item.catchUpDays),
                            badge = getString(R.string.catch_up_badge),
                        )
                    }
                }
                state.cards = state.cards + nextCards
                state.nextOffset += items.size
                state.endReached = items.size < FEATURE_PAGE_SIZE
                catalogAdapter.submit(state.cards)
            } finally {
                state.loadingPage = false
                if (section == target) binding.pageProgress.isVisible = false
            }
        }
    }

    private suspend fun loadCatchUpFeature(playlist: SavedPlaylist, state: SectionState, requestedCategory: String) {
        val includeAdult = store.parentalPin == null || adultSessionUnlocked()
        val (counts, providerCategories) = coroutineScope {
            val available = async { cache.catchUpCategoryCounts(playlist.id, includeAdult) }
            val categories = async { cache.categories(playlist.id, Section.LIVE.cardKind) }
            available.await() to categories.await()
        }
        val categories = displayedCategoryList(
            providerCategories = providerCategories.filter { it.id in counts },
            hiddenIds = store.hiddenCategories(playlist.id),
            includeFavorites = false,
        )
        if (state.featureRoot) {
            val total = counts.values.sum()
            val cards = if (total == 0) emptyList() else categories.mapNotNull { category ->
                val count = if (category.id == "all") total else counts[category.id] ?: return@mapNotNull null
                featureCategoryCard(
                    id = category.id,
                    title = if (category.id == "all") getString(R.string.all_catch_up_channels) else category.name,
                    count = count,
                    artwork = R.drawable.home_catch_up_icon,
                    isAdult = requiresPin(category.name),
                )
            }
            publishFeatureRoot(state, cards, R.string.choose_catch_up_category, R.string.no_catch_up_channels)
            return
        }
        val selected = requestedCategory.takeIf { id -> categories.any { it.id == id } } ?: "all"
        val items = cache.catchUpItemPage(
            playlist.id,
            selected.takeUnless { it == "all" },
            includeAdult,
            FEATURE_PAGE_SIZE,
            0,
        )
        val favorites = store.favorites(playlist.id)
        val cards = items.map { item ->
            item.toCard(Section.LIVE.cardKind, favorites).copy(
                meta = resources.getQuantityString(R.plurals.catch_up_days_available, item.catchUpDays, item.catchUpDays),
                badge = getString(R.string.catch_up_badge),
            )
        }
        publishFeatureState(state, categories, selected, cards, counts)
        state.endReached = items.size < FEATURE_PAGE_SIZE
    }

    private fun featureCategoryCard(
        id: String,
        title: String,
        count: Int,
        artwork: Int,
        isAdult: Boolean = false,
        favourites: Boolean = false,
    ) = CatalogCard(
        id = "feature:$id",
        kind = FEATURE_CATEGORY_KIND,
        title = title,
        imageUrl = null,
        meta = resources.getQuantityString(
            if (favourites) R.plurals.feature_favourite_count else R.plurals.feature_channel_count,
            count,
            count,
        ),
        badge = getString(R.string.open_section),
        categoryId = id,
        localArtwork = artwork,
        isAdult = isAdult,
    )

    private fun publishFeatureRoot(
        state: SectionState,
        cards: List<CatalogCard>,
        subtitle: Int,
        emptyMessage: Int,
        showEmptyCards: Boolean = false,
    ) {
        if (section !in FEATURE_SECTIONS || sectionStates[section] !== state || !state.featureRoot) return
        state.categories = emptyList()
        state.cards = cards
        state.featureRootCards = cards
        state.categoryId = "all"
        state.nextOffset = 0
        state.endReached = true
        currentCategory = "all"
        categoriesAdapter.updateCounts(emptyMap())
        categoriesAdapter.submit(emptyList())
        setCategoryNavigationVisible(false)
        binding.screenSubtitle.text = getString(subtitle)
        if (cards.isEmpty() && !showEmptyCards) {
            catalogAdapter.submit(emptyList())
            showState(getString(R.string.no_content_available), getString(emptyMessage), false, false)
        } else {
            catalogAdapter.submit(cards) {
                if (section in FEATURE_SECTIONS && sectionState(section) === state && state.featureRoot) {
                    hideState()
                    if (isTelevisionLayout()) restoreCardFocus(state.focusedCardKey)
                }
            }
        }
    }

    private fun publishFeatureState(
        state: SectionState,
        categories: List<XtreamCategory>,
        selected: String,
        cards: List<CatalogCard>,
        counts: Map<String, Int>,
    ) {
        if (section !in FEATURE_SECTIONS || sectionStates[section] !== state) return
        state.categories = categories
        state.categoryId = selected
        state.cards = cards
        state.nextOffset = cards.size
        state.endReached = true
        currentCategory = selected
        categoriesAdapter.updateCounts(counts)
        binding.screenSubtitle.text = store.selected()?.name.orEmpty()
        if (cards.isEmpty()) {
            categoriesAdapter.submit(categories, selected)
            catalogAdapter.submit(emptyList())
            showState(
                getString(R.string.no_content_available),
                getString(
                    when (section) {
                        Section.EPG -> R.string.no_epg_channels
                        Section.FAVORITES -> R.string.no_favourites
                        Section.CATCH_UP -> R.string.no_catch_up_channels
                        else -> R.string.no_content_available
                    },
                ),
                false,
                false,
                keepCategories = true,
            )
        } else renderSectionState(state, restoreScroll = false)
    }

    private suspend fun epgFor(playlist: SavedPlaylist, streamId: String): List<XtreamProgramme> {
        val key = "${playlist.id}:$streamId"
        epgCache[key]?.let { return it }
        return runCatching { api.shortEpg(playlist.credentials, streamId, EPG_ENTRY_LIMIT) }
            .getOrDefault(emptyList())
            .also { epgCache[key] = it }
    }

    private fun epgSummary(entries: List<XtreamProgramme>, providerTimezone: String?): String {
        val now = System.currentTimeMillis() / 1000
        val current = entries.firstOrNull(::isCurrentProgramme)
        val next = entries.firstOrNull { (it.startTimestamp ?: Long.MIN_VALUE) > now }
        if (current == null && next == null) return getString(R.string.epg_unavailable)
        return listOfNotNull(
            current?.let { "${getString(R.string.now)} ${programmeTime(it.startTimestamp, providerTimezone)}  ${it.title}" },
            next?.let { "${getString(R.string.next)} ${programmeTime(it.startTimestamp, providerTimezone)}  ${it.title}" },
        ).joinToString("  •  ")
    }

    private fun epgDetailsSummary(entries: List<XtreamProgramme>, providerTimezone: String?): String {
        val now = System.currentTimeMillis() / 1000
        val current = entries.firstOrNull(::isCurrentProgramme)
        val next = entries.firstOrNull { (it.startTimestamp ?: Long.MIN_VALUE) > now }
        if (current == null && next == null) return getString(R.string.epg_unavailable)
        return listOfNotNull(
            current?.let {
                val range = "${programmeTime(it.startTimestamp, providerTimezone)}–${programmeTime(it.stopTimestamp, providerTimezone)}"
                listOfNotNull("${getString(R.string.now)} $range  ${it.title}", it.description?.takeIf(String::isNotBlank)).joinToString("\n")
            },
            next?.let { "${getString(R.string.next)} ${programmeTime(it.startTimestamp, providerTimezone)}  ${it.title}" },
        ).joinToString("\n")
    }

    private fun isCurrentProgramme(programme: XtreamProgramme): Boolean {
        val start = programme.startTimestamp ?: return false
        val stop = programme.stopTimestamp ?: return false
        return System.currentTimeMillis() / 1000 in start until stop
    }

    private fun programmeTime(epochSeconds: Long?, providerTimezone: String?): String {
        val value = epochSeconds ?: return ""
        val formatter = java.time.format.DateTimeFormatter.ofPattern("HH:mm")
        val zone = runCatching { java.time.ZoneId.of(providerTimezone) }.getOrDefault(java.time.ZoneId.systemDefault())
        return java.time.Instant.ofEpochSecond(value).atZone(zone).format(formatter)
    }

    private fun countState(target: Section): ContentCountState =
        contentCounts[target] ?: ContentCountState.Loading

    private fun updateCountNavigation() {
        if (!::binding.isInitialized) return
        val television = isTelevisionLayout()
        updateNavigationText(binding.navLive, countState(Section.LIVE).navigationLabel(getString(R.string.nav_live), television = television))
        updateNavigationText(binding.navMovies, countState(Section.MOVIES).navigationLabel(getString(R.string.nav_movies), television = television))
        updateNavigationText(binding.navSeries, countState(Section.SERIES).navigationLabel(getString(R.string.nav_series), television = television))
    }

    private fun updateNavigationText(view: TextView, label: CharSequence) {
        if (!isTelevisionLayout()) {
            view.text = label
            return
        }
        tvNavigationLabels[view.id] = label
        view.contentDescription = label
        view.text = if (tvNavigationExpanded) label else ""
    }

    private fun updateContentCount(target: Section, value: ContentCountState) {
        updateContentCounts(mapOf(target to value))
    }

    /** Publishes a count snapshot with one navigation update and at most one Home list diff. */
    private fun updateContentCounts(values: Map<Section, ContentCountState>) {
        if (values.none { (target, value) -> contentCounts[target] != value }) return
        values.forEach { (target, value) -> contentCounts[target] = value }
        updateCountNavigation()
        if (section == Section.HOME) store.selected()?.let(::renderHome)
    }

    private fun loadContentCounts(playlist: SavedPlaylist) {
        countJob?.cancel()
        val television = isTelevisionLayout()
        val initialIncludeAdult = includeAdultContent()
        val immediateSnapshot = PAGED_SECTIONS.mapNotNull { target ->
            store.catalogContentCountSnapshot(playlist.id, target.cardKind, initialIncludeAdult)
                ?.let { target to ContentCountState.Ready(it) }
        }.toMap()
        if (immediateSnapshot.isNotEmpty()) updateContentCounts(immediateSnapshot)
        countJob = lifecycleScope.launch {
            val includeAdult = includeAdultContent()
            val cachedSnapshot = coroutineScope {
                PAGED_SECTIONS.map { target ->
                    async {
                        val complete = store.catalogComplete(playlist.id, target.cardKind, null)
                        val verifiedSnapshot = store.catalogContentCountSnapshot(
                            playlist.id,
                            target.cardKind,
                            includeAdult,
                        )
                        val cachedCount = if (complete) {
                            runCatching {
                                cache.accessibleCount(playlist.id, target.cardKind, includeAdult)
                            }.getOrDefault(verifiedSnapshot ?: 0)
                        } else 0
                        if (complete) {
                            store.saveCatalogContentCountSnapshot(
                                playlist.id,
                                target.cardKind,
                                includeAdult,
                                cachedCount,
                            )
                        }
                        target to cachedContentCountState(complete, cachedCount)
                    }
                }.awaitAll().toMap()
            }
            if (activePlaylistId != playlist.id) return@launch
            // This path is intentionally local-only. Catalog downloads are owned by explicit
            // content/search refreshes and must never compete with a TV decoder just for badges.
            updateContentCounts(cachedSnapshot)
            if (television) {
                PAGED_SECTIONS.filter {
                    store.catalogComplete(playlist.id, it.cardKind, null) &&
                        store.catalogCategoryCountSnapshot(playlist.id, it.cardKind, includeAdult) == null
                }.forEach { target ->
                    launch {
                        val counts = runCatching {
                            cache.accessibleCategoryCounts(playlist.id, target.cardKind, includeAdult)
                        }.getOrDefault(emptyMap())
                        store.saveCatalogCategoryCountSnapshot(
                            playlist.id,
                            target.cardKind,
                            includeAdult,
                            counts,
                        )
                    }
                }
            }
        }
    }

    private suspend fun awaitCatalogWarmResult(playlist: SavedPlaylist, kind: String): Result<Int> = try {
        warmCatalogKind(playlist, kind).await()
    } catch (error: CancellationException) {
        if (!currentCoroutineContext().isActive) throw error
        // An interactive visit intentionally supersedes the same background warm-up. Other
        // catalog counts must continue rather than losing the whole three-kind snapshot.
        Result.failure(error)
    }

    /** TV-004: load per-category counts on a background dispatcher, independent of catalog indexing. */
    private fun loadCategoryCounts(playlist: SavedPlaylist, target: Section, force: Boolean = false) {
        if (target !in PAGED_SECTIONS) return
        val includeAdult = includeAdultContent()
        val television = isTelevisionLayout()
        if (television) {
            store.catalogCategoryCountSnapshot(playlist.id, target.cardKind, includeAdult)
                ?.let(categoriesAdapter::updateCounts)
        }
        val key = "${playlist.id}:${target.cardKind}:$includeAdult"
        if (!force && categoryCountJobKey == key && categoryCountJob?.isActive == true) return
        categoryCountJob?.cancel()
        val playlistId = playlist.id
        categoryCountJobKey = key
        val job = lifecycleScope.launch {
            val counts = withContext(Dispatchers.Default) {
                runCatching {
                    cache.accessibleCategoryCounts(playlistId, target.cardKind, includeAdult)
                }.getOrDefault(emptyMap())
            }
            if (television) {
                store.saveCatalogCategoryCountSnapshot(playlistId, target.cardKind, includeAdult, counts)
            }
            if (section == target && activePlaylistId == playlistId) {
                categoriesAdapter.updateCounts(counts)
            }
        }
        categoryCountJob = job
        job.invokeOnCompletion {
            if (categoryCountJob === job) {
                categoryCountJob = null
                categoryCountJobKey = null
            }
        }
    }

    private fun openCard(card: CatalogCard) {
        if (card.isAdult && store.parentalPin != null && !adultSessionUnlocked()) {
            verifyPin { openCardUnlocked(card) }
            return
        }
        openCardUnlocked(card)
    }

    private fun openCardUnlocked(card: CatalogCard) {
        if (card.kind == "home") {
            when (card.id) {
                "live" -> openFromNavigation(Section.LIVE)
                "movies" -> openFromNavigation(Section.MOVIES)
                "series" -> openFromNavigation(Section.SERIES)
                "epg" -> openFeature(Section.EPG)
                "favorites" -> openFeature(Section.FAVORITES)
                "catch_up" -> openFeature(Section.CATCH_UP)
                "account" -> showAccount(); "reload" -> refreshAllCatalogs(); "playlist" -> showPlaylists()
            }; return
        }
        if (card.kind == FEATURE_CATEGORY_KIND) {
            selectFeatureCategory(card)
            return
        }
        analytics.trackContentOpened(card.kind)
        when (card.kind) {
            "live" -> when (section) {
                Section.EPG -> showEpg(card)
                Section.CATCH_UP -> showCatchUp(card)
                else -> play(card, live = true)
            }
            "movie" -> showMovie(card)
            "series" -> showSeries(card)
            "episode" -> play(card, live = false)
        }
    }

    private fun cardOptions(card: CatalogCard) {
        if (card.kind == "home" || card.kind == FEATURE_CATEGORY_KIND) return
        val playlist = store.selected() ?: return
        val actions = if (card.kind == "live") arrayOf("Play", "Programme guide", "Favorite / unfavorite") else arrayOf("Details / play", "Favorite / unfavorite")
        AlertDialog.Builder(this).setTitle(card.title).setItems(actions) { _, which ->
            when {
                which == 0 -> openCard(card)
                card.kind == "live" && which == 1 -> showEpg(card)
                else -> toggleCardFavourite(playlist, card)
            }
        }.showCrown(preferredButton = null)
    }

    /**
     * Persists and renders a favourite toggle as a one-row diff. The previous implementation
     * called [load], which re-read page one after the dialog had taken focus and therefore lost
     * both the current scroll anchor and TV focus (and could truncate already loaded pages).
     */
    private fun toggleCardFavourite(playlist: SavedPlaylist, card: CatalogCard): Boolean {
        val added = store.toggleFavorite(playlist.id, "${card.kind}:${card.id}")
        val updatedCard: (CatalogCard) -> CatalogCard = { current ->
            current.copy(
                badge = if (added) "★" else current.badgeWhenNotFavourite,
                badgeWhenNotFavourite = if (added && current.badge != "★") {
                    current.badge
                } else current.badgeWhenNotFavourite,
            )
        }
        val browsingFilteredFavourites = !added && (
            section == Section.FAVORITES ||
                (section in PAGED_SECTIONS && sectionState(section).categoryId == "favorites")
            )

        sectionStates.forEach { (target, state) ->
            state.cards = if (!added && (
                    target == Section.FAVORITES ||
                        (target in PAGED_SECTIONS && state.categoryId == "favorites")
                    )) {
                state.cards.filterNot { it.kind == card.kind && it.id == card.id }
            } else {
                state.cards.map { current ->
                    if (current.kind == card.kind && current.id == card.id) updatedCard(current) else current
                }
            }
        }
        sectionStates[Section.FAVORITES]?.featureRootCards = emptyList()

        if (browsingFilteredFavourites) catalogAdapter.removeItem(card.kind, card.id)
        else catalogAdapter.updateItem(card.kind, card.id, updatedCard)

        if (!added && section == Section.FAVORITES) {
            categoriesAdapter.adjustCounts(
                setOf(
                    "favorite:${card.kind}",
                    "favorite:${card.kind}:${card.categoryId}",
                ),
                delta = -1,
            )
        }

        if (card.kind == "live" && liveChannelSelection?.id == card.id) {
            findViewById<Button?>(R.id.live_channel_favourite)?.text = getString(
                if (added) R.string.remove_favourite else R.string.favourite,
            )
        }
        return added
    }

    private fun openLiveChannelBrowser(cards: List<CatalogCard>, restoreFocus: Boolean) {
        if (!supportsLiveChannelBrowser() || section != Section.LIVE) return
        liveChannelBrowserOpen = true
        catalogAdapter.setLiveChannelNavigation(true)
        contentLayoutManager.spanCount = 1
        applyLiveChannelBrowserLayout()
        if (cards.isEmpty()) {
            livePreviewAudioControlEnabled = false
            updateLivePreviewAudioControl()
            findViewById<TextView>(R.id.live_channel_title).text = getString(R.string.loading)
            findViewById<TextView>(R.id.live_channel_epg).text = ""
            findViewById<TextView>(R.id.live_channel_status).text = getString(R.string.channel_preview_loading)
        } else {
            catalogAdapter.submit(cards) {
                val selected = liveChannelSelection?.let { previous -> cards.firstOrNull { it.id == previous.id } }
                    ?: cards.first()
                showLiveChannelDetails(selected, startPreview = false)
                if (restoreFocus) restoreCardFocus("${selected.kind}:${selected.id}")
            }
        }
    }

    private fun applyLiveChannelBrowserLayout() {
        if (!liveChannelBrowserOpen || !supportsLiveChannelBrowser()) return
        if (isTelevisionLayout()) collapseTvNavigationImmediately()
        val set = ConstraintSet().apply { clone(binding.root) }
        val channelWidthDp = responsiveLiveChannelNavigationWidthDp(
            if (isTelevisionLayout()) originalWidthDp else resources.configuration.screenWidthDp,
            isTelevisionLayout(),
        )
        set.constrainWidth(R.id.content_grid, dp(channelWidthDp))
        set.clear(R.id.content_grid, ConstraintSet.END)
        set.connect(R.id.content_grid, ConstraintSet.START, R.id.category_bar, ConstraintSet.END)
        set.setVisibility(R.id.live_channel_details, View.VISIBLE)
        if (isTelevisionLayout()) {
            set.setVisibility(R.id.side_nav, View.VISIBLE)
            set.clear(R.id.category_bar, ConstraintSet.START)
            set.connect(R.id.category_bar, ConstraintSet.START, R.id.side_nav, ConstraintSet.END)
        }
        set.applyTo(binding.root)
        binding.contentGrid.setPadding(dp(5), dp(5), dp(5), dp(10))
        binding.contentGrid.isVisible = true
        binding.statePanel.isVisible = false
        findViewById<View>(R.id.live_channel_details).isVisible = true
    }

    private fun closeLiveChannelBrowser() {
        if (!liveChannelBrowserOpen) return
        val categoryId = currentCategory
        // Move ownership away from the channel rail before the normal grid is rebound. Otherwise
        // renderSectionState can correctly restore the previously focused channel after this
        // method has restored Navbar 2, stealing focus back from the category hierarchy.
        if (isTelevisionLayout()) binding.categoryList.requestFocus()
        resetLiveChannelBrowser(renderGrid = true)
        if (isTelevisionLayout()) restoreCategoryFocus(categoryId)
        else binding.categoryList.requestFocus()
    }

    private fun resetLiveChannelBrowser(renderGrid: Boolean) {
        if (!liveChannelBrowserOpen && !findViewById<View>(R.id.live_channel_details).isVisible) return
        liveChannelBrowserOpen = false
        liveChannelEpgJob?.cancel()
        liveChannelEpgJob = null
        liveChannelSelection = null
        livePreviewMuted = true
        livePreviewAudioControlEnabled = false
        livePreviewUnavailable = false
        updateLivePreviewAudioControl()
        stopInlinePreview()
        catalogAdapter.setLiveChannelNavigation(false)
        if (isTelevisionLayout()) collapseTvNavigationImmediately()
        val set = ConstraintSet().apply { clone(binding.root) }
        set.constrainWidth(R.id.content_grid, ConstraintSet.MATCH_CONSTRAINT)
        set.connect(R.id.content_grid, ConstraintSet.END, ConstraintSet.PARENT_ID, ConstraintSet.END)
        set.setVisibility(R.id.live_channel_details, View.GONE)
        if (isTelevisionLayout()) {
            set.setVisibility(R.id.side_nav, View.VISIBLE)
            set.clear(R.id.category_bar, ConstraintSet.START)
            set.connect(R.id.category_bar, ConstraintSet.START, R.id.side_nav, ConstraintSet.END)
        }
        set.applyTo(binding.root)
        if (isTelevisionLayout()) {
            binding.contentGrid.setPadding(dp(20), dp(16), dp(40), dp(28))
            configureTvPresentation(section)
        } else {
            binding.contentGrid.setPadding(dp(8), dp(8), dp(8), dp(8))
            contentLayoutManager.spanCount = standardContentColumnCount
        }
        if (renderGrid && section == Section.LIVE) renderSectionState(sectionState(Section.LIVE), restoreScroll = true)
    }

    private fun showLiveChannelDetails(card: CatalogCard, startPreview: Boolean) {
        if (!liveChannelBrowserOpen || section != Section.LIVE) return
        val selectionChanged = liveChannelSelection?.id != card.id
        liveChannelSelection = card
        if (selectionChanged) {
            livePreviewMuted = true
            livePreviewAudioControlEnabled = true
            livePreviewUnavailable = false
            inlinePreviewController.setMuted(true)
            updateLivePreviewAudioControl()
        }
        val playlist = store.selected() ?: return
        val number = card.channelNumber?.let { "$it  |  " }.orEmpty()
        findViewById<TextView>(R.id.live_channel_title).text = "$number${card.title}"
        findViewById<TextView>(R.id.live_channel_epg).text = getString(R.string.channel_epg_loading)
        updateLivePreviewStatus(card, includeFullscreenHint = activeInlinePreview?.card?.id == card.id)
        findViewById<Button>(R.id.live_channel_favourite).text = getString(
            if ("live:${card.id}" in store.favorites(playlist.id)) R.string.remove_favourite else R.string.favourite,
        )
        findViewById<ImageView>(R.id.live_channel_artwork).load(card.preferredArtworkSource()) {
            crossfade(false)
            placeholder(R.drawable.crown_media_logo_header)
            error(R.drawable.crown_media_logo_header)
        }
        findViewById<ImageView>(R.id.live_channel_logo).isVisible = false
        liveChannelEpgJob?.cancel()
        liveChannelEpgJob = lifecycleScope.launch {
            val entries = runCatching { epgFor(playlist, card.id) }.getOrDefault(emptyList())
            val summary = epgDetailsSummary(entries, playlist.serverTimezone)
            if (liveChannelBrowserOpen && liveChannelSelection?.id == card.id) {
                findViewById<TextView>(R.id.live_channel_epg).text = summary
                validRemoteImageUrl(entries.firstOrNull(::isCurrentProgramme)?.imageUrl)?.let { image ->
                    findViewById<ImageView>(R.id.live_channel_logo).apply {
                        isVisible = true
                        load(card.preferredArtworkSource()) {
                            crossfade(false)
                            placeholder(R.drawable.crown_media_logo_header)
                            error(R.drawable.crown_media_logo_header)
                        }
                    }
                    findViewById<ImageView>(R.id.live_channel_artwork).load(image) {
                        crossfade(true)
                        error(card.preferredArtworkSource())
                    }
                }
            }
        }
        if (startPreview) {
            val focused = binding.contentGrid.focusedChild ?: return
            scheduleInlinePreview(
                InlinePreviewTarget(card, focused, findViewById(R.id.live_channel_preview)),
                LIVE_CHANNEL_BROWSER_PREVIEW_DELAY_MS,
            )
        }
    }

    private fun toggleLiveChannelFavourite() {
        val playlist = store.selected() ?: return
        val card = liveChannelSelection ?: return
        val added = toggleCardFavourite(playlist, card)
        findViewById<Button>(R.id.live_channel_favourite).text = getString(
            if (added) R.string.remove_favourite else R.string.favourite,
        )
    }

    private fun showChannelGroups(card: CatalogCard) {
        val playlist = store.selected() ?: return
        val groups = store.customChannelGroups(playlist.id)
        val checked = groups.map { card.id in it.channelIds }.toBooleanArray()
        AlertDialog.Builder(this)
            .setTitle(R.string.add_to_group)
            .setMultiChoiceItems(groups.map(CustomChannelGroup::name).toTypedArray(), checked) { _, which, selected ->
                groups.getOrNull(which)?.let { group ->
                    store.setChannelInCustomGroup(playlist.id, group.id, card.id, selected)
                }
            }
            .setNeutralButton(R.string.create_group) { _, _ -> promptCreateChannelGroup(card) }
            .setPositiveButton("Done", null)
            .showCrown(preferredButton = null)
    }

    private fun promptCreateChannelGroup(card: CatalogCard) {
        val playlist = store.selected() ?: return
        val input = EditText(this).apply {
            hint = getString(R.string.new_group_name)
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_DONE
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.create_group)
            .setView(input)
            .setPositiveButton("Create") { _, _ ->
                store.createCustomChannelGroup(playlist.id, input.text.toString())?.let { group ->
                    store.setChannelInCustomGroup(playlist.id, group.id, card.id, true)
                    categoriesAdapter.submit(sectionState(Section.LIVE).categories, currentCategory)
                }
            }
            .setNegativeButton("Cancel", null)
            .showCrown(preferredButton = null)
        input.setOnEditorActionListener { _, actionId, event ->
            val submitted = actionId == EditorInfo.IME_ACTION_DONE ||
                (event?.action == KeyEvent.ACTION_DOWN && event.keyCode == KeyEvent.KEYCODE_ENTER)
            if (!submitted) return@setOnEditorActionListener false
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            true
        }
        focusDialogInput(dialog, input)
    }

    private fun play(card: CatalogCard, live: Boolean) {
        val playlist = store.selected() ?: return
        stopInlinePreview()
        if (nestedSeries == null && activeSearchQuery().trim().length >= MIN_SEARCH_LENGTH) {
            pendingContentFocusKey = "${card.kind}:${card.id}"
        }
        healthJob?.cancel()
        liveRankingJob?.cancel()
        // A catalog response can contain tens of thousands of rows. Do not let a content refresh
        // or count warm-up keep parsing/indexing behind PlayerActivity on low-memory TV devices.
        // The visible cached page remains intact and an explicit/next section load can resume it.
        loadJob?.cancel()
        countJob?.cancel()
        categoryCountJob?.cancel()
        categoryCountJobKey = null
        refreshJobs.values.forEach { it.cancel() }
        refreshJobs.clear()
        playlistRefreshJob?.cancel()
        searchWarmJob?.cancel()
        searchWarmJob = null
        catalogWarmJobs.values.forEach { it.cancel() }
        catalogWarmJobs.clear()
        val extension = if (live) preferredLiveExtension(playlist.allowedFormats) else card.extension
        val url = api.streamUrl(playlist.credentials, card.kind, card.id, extension)
        val fallbackUrl = if (live) {
            val allowed = playlist.allowedFormats.map { it.trim().trimStart('.').lowercase() }
            val fallbackExtension = when (extension?.lowercase()) {
                "m3u8" -> "ts".takeIf { it in allowed }
                "ts" -> "m3u8".takeIf { it in allowed }
                else -> null
            }
            fallbackExtension?.let { api.streamUrl(playlist.credentials, card.kind, card.id, it) }
        } else null
        val episodeQueue = if (!live && card.kind == "episode") {
            nestedSeries?.details?.let { details ->
                orderedSeriesEpisodes(details).map { episode ->
                    PlaybackQueueItem(
                        url = api.streamUrl(
                            playlist.credentials,
                            "episode",
                            episode.id,
                            episode.extension,
                        ),
                        title = episode.title,
                        streamId = episode.id,
                        externalSubtitles = episode.subtitles.mapNotNull { it.toExternalSubtitle() },
                    )
                }
            }.orEmpty()
        } else emptyList()
        val episodeQueueIndex = episodeQueue.indexOfFirst { it.streamId == card.id }
        analytics.trackPlaybackRequested(card.kind, store.player, live)
        // Release the preview decoder and its Surface before another player is launched. Waiting
        // for MainActivity.onStop() briefly overlaps two decoder/buffer pipelines on low-memory TV
        // devices and can make the OS kill/restart the process during Preview -> Full screen.
        stopInlinePreview(releasePlayer = true)
        when (store.player) {
            "vlc" -> external(url, card.title, "org.videolan.vlc")
            "mx" -> if (!PlayerActivity.launchExternal(this, url, card.title, "com.mxtech.videoplayer.ad")) external(url, card.title, "com.mxtech.videoplayer.pro")
            "chooser" -> external(url, card.title, null)
            else -> internalPlayer.launch(
                PlayerActivity.internalIntent(
                    this,
                    url,
                    card.title,
                    live,
                    store.buffer,
                    playlist.id,
                    card.id,
                    card.kind,
                    fallbackUrl,
                    card.externalSubtitles,
                    episodeQueue.takeIf { episodeQueueIndex >= 0 }.orEmpty(),
                    episodeQueueIndex.coerceAtLeast(0),
                ),
            )
        }
    }

    private fun external(url: String, title: String, packageName: String?) {
        if (!PlayerActivity.launchExternal(this, url, title, packageName)) {
            Toast.makeText(this, "Selected external player is not installed", Toast.LENGTH_LONG).show()
        }
    }

    override fun onStart() {
        super.onStart()
        if (::binding.isInitialized) binding.contentGrid.post(::scheduleCurrentLivePreview)
    }

    override fun onStop() {
        stopInlinePreview(releasePlayer = true)
        super.onStop()
    }

    private fun onLivePreviewFocusChanged(
        card: CatalogCard,
        cardView: View,
        host: InlineLivePreviewView,
        focused: Boolean,
    ) {
        if (section != Section.LIVE) return
        if (liveChannelBrowserOpen && supportsLiveChannelBrowser()) {
            val target = InlinePreviewTarget(card, cardView, findViewById(R.id.live_channel_preview))
            if (focused) {
                showLiveChannelDetails(card, startPreview = false)
                scheduleInlinePreview(target, LIVE_CHANNEL_BROWSER_PREVIEW_DELAY_MS)
            } else {
                binding.root.post {
                    if (
                        !findViewById<View>(R.id.live_channel_details).hasFocus() &&
                        (pendingInlinePreview.matches(target) || activeInlinePreview.matches(target))
                    ) {
                        stopInlinePreview()
                    }
                }
            }
            return
        }
        if (!isTelevisionLayout()) return
        val target = InlinePreviewTarget(card, cardView, host)
        if (focused) scheduleInlinePreview(target, TV_PREVIEW_DELAY_MS)
        else if (pendingInlinePreview.matches(target) || activeInlinePreview.matches(target)) stopInlinePreview()
    }

    private fun onLivePreviewHostAvailability(
        card: CatalogCard,
        cardView: View,
        host: InlineLivePreviewView,
        available: Boolean,
    ) {
        val target = InlinePreviewTarget(card, cardView, host)
        if (liveChannelBrowserOpen) {
            if (!available && (pendingInlinePreview?.cardView === cardView || activeInlinePreview?.cardView === cardView)) stopInlinePreview()
            return
        }
        if (!available) {
            if (pendingInlinePreview.matches(target) || activeInlinePreview.matches(target)) stopInlinePreview()
            return
        }
        if (!isTelevisionLayout() && section == Section.LIVE && binding.contentGrid.scrollState == RecyclerView.SCROLL_STATE_IDLE) {
            binding.contentGrid.post(::schedulePrimaryVisibleLivePreview)
        }
    }

    private fun scheduleCurrentLivePreview() {
        if (section != Section.LIVE || !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return
        if (liveChannelBrowserOpen) {
            val focused = binding.contentGrid.focusedChild ?: return
            val position = binding.contentGrid.getChildAdapterPosition(focused)
            val card = catalogAdapter.itemAt(position)?.takeIf { it.kind == "live" } ?: return
            showLiveChannelDetails(card, startPreview = true)
            return
        }
        if (isTelevisionLayout()) {
            val focused = binding.contentGrid.focusedChild ?: return
            val position = binding.contentGrid.getChildAdapterPosition(focused)
            val card = catalogAdapter.itemAt(position)?.takeIf { it.kind == "live" } ?: return
            val host = focused.findViewById<InlineLivePreviewView>(R.id.inline_preview) ?: return
            scheduleInlinePreview(InlinePreviewTarget(card, focused, host), TV_PREVIEW_DELAY_MS)
        } else schedulePrimaryVisibleLivePreview()
    }

    private fun schedulePrimaryVisibleLivePreview() {
        if (
            isTelevisionLayout() || section != Section.LIVE ||
            binding.contentGrid.scrollState != RecyclerView.SCROLL_STATE_IDLE ||
            !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
        ) return
        val target = primaryVisibleLivePreviewTarget() ?: run {
            stopInlinePreview()
            return
        }
        scheduleInlinePreview(target, MOBILE_PREVIEW_DELAY_MS)
    }

    private fun primaryVisibleLivePreviewTarget(): InlinePreviewTarget? {
        val grid = binding.contentGrid
        if (grid.width <= 0 || grid.height <= 0) return null
        val viewportCenter = (grid.paddingTop + grid.height - grid.paddingBottom) / 2
        val targets = mutableMapOf<Int, InlinePreviewTarget>()
        val visibility = buildList {
            repeat(grid.childCount) { childIndex ->
                val child = grid.getChildAt(childIndex)
                val position = grid.getChildAdapterPosition(child)
                val card = catalogAdapter.itemAt(position)?.takeIf { it.kind == "live" } ?: return@repeat
                val visibleRect = Rect()
                if (!child.getLocalVisibleRect(visibleRect) || child.width <= 0 || child.height <= 0) return@repeat
                val visibleArea = visibleRect.width().toLong() * visibleRect.height().toLong()
                val totalArea = child.width.toLong() * child.height.toLong()
                val host = child.findViewById<InlineLivePreviewView>(R.id.inline_preview) ?: return@repeat
                targets[position] = InlinePreviewTarget(card, child, host)
                add(
                    LivePreviewVisibility(
                        adapterPosition = position,
                        visibleFraction = visibleArea.toFloat() / totalArea.toFloat(),
                        centerDistancePx = abs((child.top + child.bottom) / 2 - viewportCenter),
                    ),
                )
            }
        }
        return primaryLivePreviewPosition(visibility)?.let(targets::get)
    }

    private fun scheduleInlinePreview(target: InlinePreviewTarget, delayMs: Long) {
        if (target.card.kind != "live" || section != Section.LIVE) return
        if (activeInlinePreview.matches(target) || pendingInlinePreview.matches(target)) return
        inlinePreviewJob?.cancel()
        inlinePreviewJob = null
        pendingInlinePreview = target
        if (activeInlinePreview != null) {
            inlinePreviewController.stop()
            activeInlinePreview = null
        }
        inlinePreviewJob = lifecycleScope.launch {
            delay(delayMs)
            if (!currentCoroutineContext().isActive || pendingInlinePreview !== target) return@launch
            pendingInlinePreview = null
            inlinePreviewJob = null
            if (!target.cardView.isAttachedToWindow || section != Section.LIVE) return@launch
            val stillSelected = if (liveChannelBrowserOpen) {
                liveChannelSelection?.id == target.card.id &&
                    (target.cardView.hasFocus() || findViewById<View>(R.id.live_channel_details).hasFocus())
            } else if (isTelevisionLayout()) {
                target.cardView.hasFocus()
            } else {
                binding.contentGrid.scrollState == RecyclerView.SCROLL_STATE_IDLE &&
                    primaryVisibleLivePreviewTarget()?.matches(target) == true
            }
            if (!stillSelected || !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return@launch
            val playlist = store.selected() ?: return@launch
            val extension = preferredLiveExtension(playlist.allowedFormats)
            val url = api.streamUrl(playlist.credentials, "live", target.card.id, extension)
            healthJob?.cancel()
            activeInlinePreview = target
            if (liveChannelBrowserOpen) {
                livePreviewAudioControlEnabled = true
                livePreviewUnavailable = false
                updateLivePreviewAudioControl()
                updateLivePreviewStatus(target.card, includeFullscreenHint = true)
            }
            inlinePreviewController.start(target.host, url, muted = livePreviewMuted)
        }
    }

    private fun stopInlinePreview(releasePlayer: Boolean = false) {
        inlinePreviewJob?.cancel()
        inlinePreviewJob = null
        pendingInlinePreview = null
        activeInlinePreview = null
        if (!::inlinePreviewController.isInitialized) return
        if (releasePlayer) {
            livePreviewMuted = true
            livePreviewAudioControlEnabled = liveChannelSelection != null && liveChannelBrowserOpen
            livePreviewUnavailable = false
            updateLivePreviewAudioControl()
            inlinePreviewController.release()
        } else inlinePreviewController.stop()
    }

    private fun showMovie(card: CatalogCard) {
        val playlist = store.selected() ?: return
        showState("Loading movie", card.title, true, false)
        detailJob?.cancel()
        detailJob = lifecycleScope.launch {
            runCatching { api.movieInfo(playlist.credentials, card.id) }.onSuccess { movie ->
                if (section !in setOf(Section.MOVIES, Section.SEARCH, Section.FAVORITES) || store.selected()?.id != playlist.id) return@onSuccess
                showMovieDetails(playlist, card, movie)
            }.onFailure { error ->
                if (error !is CancellationException && section in setOf(Section.MOVIES, Section.SEARCH, Section.FAVORITES)) {
                    showOperationFailure(error) { showMovie(card) }
                }
            }
        }
    }

    private fun showMovieDetails(playlist: SavedPlaylist, card: CatalogCard, movie: XtreamItem) {
        hideState()
        val message = listOfNotNull(
            listOfNotNull(movie.releaseDate ?: movie.year, movie.rating?.let { "★ $it" }, movie.duration).joinToString("  •  ").takeIf(String::isNotBlank),
            movie.genre?.let { "Genre  $it" },
            movie.director?.let { "Director  $it" },
            listOfNotNull(movie.language?.let { "Language  $it" }, movie.country?.let { "Country  $it" }).joinToString("  •  ").takeIf(String::isNotBlank),
            movie.plot,
        ).joinToString("\n\n")
        val builder = AlertDialog.Builder(this@MainActivity).setTitle(movie.name)
        if (isTelevisionLayout() && section == Section.MOVIES) {
            val key = "${card.kind}:${card.id}"
            pendingContentFocusKey = null
            builder.setOnDismissListener {
                if (!isFinishing && !isDestroyed && section == Section.MOVIES &&
                    store.selected()?.id == playlist.id && !binding.sideNav.hasFocus()
                ) restoreCardFocus(key)
            }
        }
        builder.setView(contentDetailsView(card.copy(imageUrl = movie.imageUrl ?: card.imageUrl), message, movie.backdropUrl, movie.castMembers))
        builder
            .setPositiveButton("Play") { _, _ ->
                play(
                    card.copy(
                        extension = movie.extension,
                        externalSubtitles = movie.subtitles.mapNotNull { it.toExternalSubtitle() },
                    ),
                    false,
                )
            }
            .setNeutralButton(if (movie.trailer.isNullOrBlank()) "Favorite" else "Trailer") { _, _ ->
                movie.trailer?.takeIf { it.isNotBlank() }?.let(::openTrailer) ?: run {
                    toggleCardFavourite(playlist, card)
                }
            }.setNegativeButton("Close", null).showCrown()
    }

    private fun showSeries(card: CatalogCard) {
        val playlist = store.selected() ?: return
        showState("Loading series", card.title, true, false)
        detailJob?.cancel()
        detailJob = lifecycleScope.launch {
            runCatching { api.seriesInfo(playlist.credentials, card.id) }.onSuccess { details ->
                if (section !in setOf(Section.SERIES, Section.SEARCH, Section.FAVORITES) || store.selected()?.id != playlist.id) return@onSuccess
                showSeriesOverview(card, details)
            }.onFailure { error ->
                if (error !is CancellationException && section in setOf(Section.SERIES, Section.SEARCH, Section.FAVORITES)) {
                    showOperationFailure(error) { showSeries(card) }
                }
            }
        }
    }

    private fun showSeriesOverview(card: CatalogCard, details: XtreamSeriesDetails) {
        hideState()
        if (details.episodes.values.all { it.isEmpty() }) {
            val builder = AlertDialog.Builder(this).setTitle(details.name)
            builder.setView(contentDetailsView(card.copy(imageUrl = details.cover ?: card.imageUrl), seriesMetadata(details).ifBlank { "No episodes supplied." }, details.backdrop, details.castMembers))
            builder.setPositiveButton("Close", null).showCrown()
            return
        }
        val openEpisodes = {
            nestedSeriesOriginSection = section
            nestedSeries = SeriesDetailState(card, details, details.episodes.keys.minOrNull() ?: 1)
            renderSeriesDetails()
        }
        AlertDialog.Builder(this)
            .setTitle(details.name)
            .setView(contentDetailsView(card.copy(imageUrl = details.cover ?: card.imageUrl), seriesMetadata(details), details.backdrop, details.castMembers))
            .setPositiveButton("Browse episodes") { _, _ -> openEpisodes() }
            .setNegativeButton("Back", null)
            .showCrown()
    }

    private fun renderSeriesDetails() {
        val nested = nestedSeries ?: return
        val seasons = nested.details.episodes.keys.sorted().map { XtreamCategory("season:$it", "Season $it") }
        val episodes = nested.details.episodes[nested.season].orEmpty().sortedBy { it.episodeNumber }.map { episode ->
            val meta = listOf("S${nested.season} E${episode.episodeNumber}", episode.releaseDate, episode.rating?.let { "★ $it" }, episode.duration).filterNotNull().filter(String::isNotBlank).joinToString(" • ")
            CatalogCard(
                episode.id,
                "episode",
                episode.title,
                episode.imageUrl,
                meta,
                "S${nested.season}",
                episode.extension,
                externalSubtitles = episode.subtitles.mapNotNull { it.toExternalSubtitle() },
            )
        }
        binding.screenTitle.text = nested.details.name
        binding.screenSubtitle.text = listOfNotNull(nested.details.genre, "Season ${nested.season}", "Back returns to Series").joinToString("  •  ")
        setCategoryNavigationVisible(true)
        // Commit the season rail before exposing/focusing its episode content. On slower TVs an
        // immediate Left press could previously arrive while AsyncListDiffer still contained the
        // parent Series categories, leaving the remote with no valid season target.
        categoriesAdapter.submit(seasons, "season:${nested.season}", committed = categoryCommit@{
            if (nestedSeries !== nested || section != nestedSeriesOriginSection) return@categoryCommit
            if (episodes.isEmpty()) {
                catalogAdapter.submit(emptyList())
                stateRetry = { closeSeriesDetails() }
                showState(
                    "No episodes",
                    "This season does not contain any episodes. Choose another season above or return to Series.",
                    false,
                    true,
                    getString(R.string.back_to_series),
                    keepCategories = true,
                )
            } else {
                catalogAdapter.submit(episodes, committed = episodeCommit@{
                    if (nestedSeries !== nested || section != nestedSeriesOriginSection) return@episodeCommit
                    hideState()
                    if (isTelevisionLayout()) restoreCardFocus(null)
                })
            }
        })
    }

    private fun selectSeriesSeason(season: Int) {
        val nested = nestedSeries ?: return
        nested.season = season
        renderSeriesDetails()
    }

    private fun closeSeriesDetails() {
        val previous = nestedSeries ?: return
        val origin = nestedSeriesOriginSection
        nestedSeries = null
        nestedSeriesOriginSection = Section.SERIES
        detailJob?.cancel()
        detailJob = null
        pendingContentFocusKey = "${previous.card.kind}:${previous.card.id}"
        if (origin == Section.SEARCH) {
            binding.screenTitle.text = "Search"
            binding.screenSubtitle.text = store.selected()?.name.orEmpty()
            setCategoryNavigationVisible(false)
            bindSearchBox(Section.SEARCH)
            search(masterSearchQuery)
        } else if (origin == Section.FAVORITES) {
            binding.screenTitle.text = getString(R.string.favourites)
            binding.screenSubtitle.text = store.selected()?.name.orEmpty()
            setCategoryNavigationVisible(true)
            loadFeatureSection()
        } else {
            binding.screenTitle.text = "Series"
            binding.screenSubtitle.text = store.selected()?.name.orEmpty()
            setCategoryNavigationVisible(true)
            val state = sectionState(Section.SERIES)
            if (state.searchQuery.trim().length >= MIN_SEARCH_LENGTH) {
                searchCategory(Section.SERIES, state.searchQuery)
            } else renderSectionState(state, restoreScroll = true)
        }
        if (isTelevisionLayout()) {
            binding.root.post {
                if (section == origin && nestedSeries == null && !isFinishing) {
                    showSeriesOverview(previous.card, previous.details)
                }
            }
        }
    }

    private fun showEpg(card: CatalogCard) {
        val playlist = store.selected() ?: return
        detailJob?.cancel()
        detailJob = lifecycleScope.launch {
            runCatching { epgFor(playlist, card.id) }.onSuccess { entries ->
                if (section !in setOf(Section.LIVE, Section.EPG) || store.selected()?.id != playlist.id) return@onSuccess
                val labels = entries.map { entry ->
                    "${entry.start.orEmpty()}–${entry.end.orEmpty()}  ${entry.title}\n${entry.description.orEmpty()}"
                }.toTypedArray()
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("${card.title} programme guide")
                    .setItems(if (labels.isEmpty()) arrayOf("No EPG supplied") else labels) { _, which ->
                        val entry = entries.getOrNull(which) ?: return@setItems
                        val startTimestamp = entry.startTimestamp
                        val stopTimestamp = entry.stopTimestamp
                        if (
                            card.catchUpDays > 0 && startTimestamp != null && stopTimestamp != null &&
                            stopTimestamp <= System.currentTimeMillis() / 1000
                        ) playCatchUp(playlist, card, entry)
                        else play(card, live = true)
                    }
                    .setPositiveButton(R.string.play_channel) { _, _ -> play(card, live = true) }
                    .setNegativeButton("Close", null)
                    .showCrown()
            }.onFailure { error ->
                if (error !is CancellationException && section in setOf(Section.LIVE, Section.EPG)) showOperationFailure(error) { showEpg(card) }
            }
        }
    }

    private fun showCatchUp(card: CatalogCard) {
        val playlist = store.selected() ?: return
        detailJob?.cancel()
        detailJob = lifecycleScope.launch {
            runCatching { api.catchUpEpg(playlist.credentials, card.id) }.onSuccess { entries ->
                if (section != Section.CATCH_UP || store.selected()?.id != playlist.id) return@onSuccess
                val now = System.currentTimeMillis() / 1000
                val archiveFloor = now - card.catchUpDays.coerceAtLeast(1) * 86_400L
                val archived = entries.filter { entry ->
                    val start = entry.startTimestamp
                    val stop = entry.stopTimestamp
                    start != null && stop != null && stop <= now && start >= archiveFloor
                }.sortedByDescending { it.startTimestamp }
                val labels = archived.map { entry ->
                    val duration = (((entry.stopTimestamp ?: 0) - (entry.startTimestamp ?: 0)) / 60).coerceAtLeast(1)
                    "${entry.start.orEmpty()}  ${entry.title}\n${resources.getQuantityString(R.plurals.minutes_duration, duration.toInt(), duration.toInt())}"
                }.toTypedArray()
                AlertDialog.Builder(this@MainActivity)
                    .setTitle("${card.title} catch up")
                    .setItems(if (labels.isEmpty()) arrayOf(getString(R.string.catch_up_programmes_unavailable)) else labels) { _, which ->
                        val entry = archived.getOrNull(which) ?: return@setItems
                        playCatchUp(playlist, card, entry)
                    }
                    .setNegativeButton("Close", null)
                    .showCrown(preferredButton = null)
            }.onFailure { error ->
                if (error !is CancellationException && section == Section.CATCH_UP) showOperationFailure(error) { showCatchUp(card) }
            }
        }
    }

    private fun playCatchUp(playlist: SavedPlaylist, card: CatalogCard, entry: XtreamProgramme) {
        val startTimestamp = entry.startTimestamp ?: return
        val stopTimestamp = entry.stopTimestamp ?: return
        val duration = ((stopTimestamp - startTimestamp) / 60).toInt().coerceAtLeast(1)
        val start = formatCatchUpStart(startTimestamp, playlist.serverTimezone)
        val url = api.catchUpUrl(playlist.credentials, card.id, start, duration)
        stopInlinePreview(releasePlayer = true)
        internalPlayer.launch(
            PlayerActivity.internalIntent(
                this,
                url,
                entry.title,
                false,
                store.buffer,
                playlist.id,
                card.id,
                "live",
            ),
        )
    }

    private fun seriesMetadata(details: XtreamSeriesDetails): String = listOfNotNull(
        listOfNotNull(details.releaseDate, details.rating?.let { "★ $it" }, details.duration).joinToString("  •  ").takeIf(String::isNotBlank),
        details.genre?.let { "Genre  $it" },
        details.director?.let { "Director  $it" },
        listOfNotNull(details.language?.let { "Language  $it" }, details.country?.let { "Country  $it" }).joinToString("  •  ").takeIf(String::isNotBlank),
        details.plot,
    ).joinToString("\n\n")

    private fun XtreamSubtitle.toExternalSubtitle(): ExternalSubtitle? = ExternalSubtitle.fromProvider(
        uri = url,
        format = format,
        language = language,
        label = label,
        isDefault = isDefault,
        isForced = isForced,
    )

    private fun contentDetailsView(
        card: CatalogCard,
        body: String,
        backdropUrl: String? = null,
        castMembers: List<XtreamCastMember> = emptyList(),
    ): View {
        val view = layoutInflater.inflate(R.layout.dialog_content_details, FrameLayout(this), false)
        view.findViewById<TextView>(R.id.detail_body).text = body.ifBlank { "No metadata supplied." }
        val validBackdrop = validRemoteImageUrl(backdropUrl)
        view.findViewById<ImageView>(R.id.detail_backdrop).apply {
            isVisible = validBackdrop != null
            if (isVisible) load(validBackdrop) { crossfade(true); error(null) }
        }
        val castContainer = view.findViewById<LinearLayout>(R.id.detail_cast)
        castMembers.forEach { member ->
            val item = layoutInflater.inflate(R.layout.item_cast_member, castContainer, false)
            item.findViewById<TextView>(R.id.cast_name).text = member.name
            validRemoteImageUrl(member.imageUrl)?.let { imageUrl ->
                item.findViewById<ImageView>(R.id.cast_image).apply {
                    isVisible = true
                    load(imageUrl) { crossfade(true); error(null) }
                }
            }
            castContainer.addView(item)
        }
        val hasCast = castMembers.isNotEmpty()
        view.findViewById<View>(R.id.detail_cast_label).isVisible = hasCast
        view.findViewById<View>(R.id.detail_cast_scroll).isVisible = hasCast
        val artwork = view.findViewById<ImageView>(R.id.detail_artwork)
        val source = card.preferredArtworkSource()
        val inset = (12 * resources.displayMetrics.density).toInt()
        val showBrand = {
            artwork.scaleType = ImageView.ScaleType.FIT_CENTER
            artwork.setPadding(inset, inset, inset, inset)
        }
        showBrand()
        if (source is Int) {
            artwork.setImageResource(source)
        } else {
            artwork.load(source) {
                placeholder(R.drawable.crown_media_logo_header)
                error(R.drawable.crown_media_logo_header)
                crossfade(false)
                listener(
                    onSuccess = { _, _ ->
                        artwork.scaleType = if (card.kind == "live") ImageView.ScaleType.CENTER_INSIDE else ImageView.ScaleType.CENTER_CROP
                        artwork.setPadding(0, 0, 0, 0)
                    },
                    onError = { _, _ -> showBrand() },
                )
            }
        }
        return view
    }

    private fun validRemoteImageUrl(value: String?): String? = value?.trim()?.takeIf { candidate ->
        runCatching { Uri.parse(candidate) }.getOrNull()?.scheme?.lowercase() in setOf("http", "https")
    }

    private fun search(query: String) {
        if (query.trim().length < MIN_SEARCH_LENGTH) {
            searchShouldFocusResults = false
            showState("Type at least 2 characters", "Results will include live TV, movies, and series.", false, false)
            binding.searchBox.requestFocus()
            return
        }
        val p = store.selected() ?: return
        loadJob?.cancel()
        loadJob = lifecycleScope.launch {
            val normalizedQuery = query.trim()
            var cached = runCatching { cache.search(p.id, normalizedQuery).map { (kind, item) ->
                item.toCard(kind, store.favorites(p.id))
            }.filterNot { it.isAdult && store.parentalPin != null && !adultSessionUnlocked() } }.getOrDefault(emptyList())
            if (cached.isNotEmpty()) {
                hideState()
                submitSearchResults(sort(cached))
                binding.screenSubtitle.text = getString(R.string.saved_results, p.name)
            } else {
                showState("Searching", "Looking across your saved catalog…", true, false)
            }

            if (searchWarmCompletedFor != p.id) {
                val missingKinds = listOf("live", "movie", "series").filter { !store.catalogComplete(p.id, it, null) }
                if (missingKinds.isNotEmpty()) {
                    val warm = searchWarmJob?.takeIf { it.isActive } ?: lifecycleScope.async {
                        warmSearchCatalogs(p, missingKinds) {
                            if (section == Section.SEARCH && binding.searchBox.text.toString().trim() == normalizedQuery) {
                                val partial = cache.search(p.id, normalizedQuery).map { (kind, item) -> item.toCard(kind, store.favorites(p.id)) }
                                    .filterNot { it.isAdult && store.parentalPin != null && !adultSessionUnlocked() }
                                hideState()
                                submitSearchResults(sort(partial))
                                binding.screenSubtitle.text = getString(R.string.saved_results, p.name)
                            }
                        }
                    }.also { searchWarmJob = it }
                    val result = warm.await()
                    if (result.isFailure && cached.isEmpty()) {
                        showFailure(result.exceptionOrNull() ?: IllegalStateException("Catalog sync failed"))
                        return@launch
                    }
                }
                searchWarmCompletedFor = p.id
                cached = cache.search(p.id, normalizedQuery).map { (kind, item) ->
                    item.toCard(kind, store.favorites(p.id))
                }.filterNot { it.isAdult && store.parentalPin != null && !adultSessionUnlocked() }
            }

            hideState()
            submitSearchResults(sort(cached))
            binding.screenSubtitle.text = p.name
            if (cached.isEmpty()) {
                searchShouldFocusResults = false
                stateRetry = { binding.searchBox.requestFocus() }
                showState("No results", "Try a different title or channel name.", false, true, "EDIT SEARCH")
            }
        }
    }

    private fun submitSearchResults(cards: List<CatalogCard>) {
        catalogAdapter.submit(cards) {
            val restoreKey = pendingContentFocusKey
            if (restoreKey != null && cards.isNotEmpty() && section == Section.SEARCH) {
                pendingContentFocusKey = null
                restoreCardFocus(restoreKey)
            } else if (searchShouldFocusResults && cards.isNotEmpty() && section == Section.SEARCH) {
                searchShouldFocusResults = false
                binding.searchBox.clearFocus()
                restoreCardFocus(null)
            }
        }
    }

    private fun searchCategory(target: Section, query: String) {
        if (target !in PAGED_SECTIONS || section != target) return
        val normalizedQuery = query.trim()
        if (normalizedQuery.isEmpty()) {
            scopedSearchJob?.cancel()
            searchShouldFocusResults = false
            renderSectionState(sectionState(target), restoreScroll = true)
            return
        }
        if (normalizedQuery.length < MIN_SEARCH_LENGTH) {
            scopedSearchJob?.cancel()
            searchShouldFocusResults = false
            showState(
                "Type at least $MIN_SEARCH_LENGTH characters",
                "Search is limited to ${target.displayName.lowercase()}.",
                false,
                false,
                keepCategories = true,
            )
            binding.searchBox.requestFocus()
            return
        }
        val playlist = store.selected() ?: return
        scopedSearchJob?.cancel()
        scopedSearchJob = lifecycleScope.launch {
            suspend fun cachedResults(): List<CatalogCard> = cache.search(
                playlist.id,
                normalizedQuery,
                kind = target.cardKind,
                limit = SEARCH_RESULT_LIMIT,
            ).map { (_, item) -> item.toCard(target.cardKind, store.favorites(playlist.id)) }
                .filterNot { it.isAdult && store.parentalPin != null && !adultSessionUnlocked() }

            var cards = runCatching { cachedResults() }.getOrDefault(emptyList())
            if (!isCurrentCategorySearch(target, normalizedQuery)) return@launch
            if (cards.isNotEmpty()) {
                hideState()
                submitScopedSearchResults(target, cards)
                binding.screenSubtitle.text = getString(R.string.saved_results, playlist.name)
            } else {
                showState("Searching ${target.displayName}", "Looking through your saved ${target.displayName.lowercase()} catalog…", true, false, keepCategories = true)
            }

            if (!store.catalogComplete(playlist.id, target.cardKind, null)) {
                val warmResult = warmCatalogKind(playlist, target.cardKind).await()
                if (!isCurrentCategorySearch(target, normalizedQuery)) return@launch
                if (warmResult.isFailure && cards.isEmpty()) {
                    showState("Search unavailable", "Couldn’t finish loading ${target.displayName.lowercase()}. Try again when the provider is reachable.", false, true, keepCategories = true)
                    return@launch
                }
                cards = runCatching { cachedResults() }.getOrDefault(cards)
            }

            if (!isCurrentCategorySearch(target, normalizedQuery)) return@launch
            hideState()
            submitScopedSearchResults(target, cards)
            binding.screenSubtitle.text = playlist.name
            if (cards.isEmpty()) {
                searchShouldFocusResults = false
                stateRetry = { binding.searchBox.text.clear(); binding.searchBox.requestFocus() }
                showState(
                    "No ${target.displayName} results",
                    "No titles match “$normalizedQuery” in ${target.displayName.lowercase()}.",
                    false,
                    true,
                    "CLEAR SEARCH",
                    keepCategories = true,
                )
            }
        }
    }

    private fun isCurrentCategorySearch(target: Section, query: String): Boolean =
        section == target && sectionState(target).searchQuery.trim() == query

    private fun submitScopedSearchResults(target: Section, cards: List<CatalogCard>) {
        catalogAdapter.submit(sort(cards)) {
            val restoreKey = pendingContentFocusKey
            if (restoreKey != null && cards.isNotEmpty() && section == target) {
                pendingContentFocusKey = null
                restoreCardFocus(restoreKey)
            } else if (searchShouldFocusResults && cards.isNotEmpty() && section == target) {
                searchShouldFocusResults = false
                binding.searchBox.clearFocus()
                restoreCardFocus(null)
            }
        }
    }

    private suspend fun warmSearchCatalogs(
        playlist: SavedPlaylist,
        missingKinds: List<String>,
        onKindComplete: suspend () -> Unit = {},
    ): Result<Unit> = runCatching {
        for (kind in missingKinds) {
            warmCatalogKind(playlist, kind).await().getOrThrow()
            onKindComplete()
        }
        Unit
    }

    private fun warmCatalogKind(playlist: SavedPlaylist, kind: String): Deferred<Result<Int>> {
        val key = "${playlist.id}:$kind"
        catalogWarmJobs[key]?.takeIf { it.isActive }?.let { return it }
        val job = lifecycleScope.async {
            val result = catalogWork.background {
                runCatching {
                    val target = PAGED_SECTIONS.firstOrNull { it.cardKind == kind }
                        ?: error("Unsupported catalog kind: $kind")
                    if (cache.categories(playlist.id, kind).isEmpty()) {
                        runCatching { api.categories(playlist.credentials, target.apiKind) }
                            .getOrNull()
                            ?.let { cache.saveCategories(playlist.id, kind, it) }
                    }
                    if (store.catalogComplete(playlist.id, kind, null)) return@runCatching cache.count(playlist.id, kind)
                    val refreshMarker = System.currentTimeMillis()
                    var received = 0
                    api.catalogBatches(playlist.credentials, kind, batchSize = NETWORK_BATCH_SIZE).collect { batch ->
                        cache.saveItemBatch(playlist.id, kind, refreshMarker, batch, received)
                        received += batch.size
                    }
                    cache.finishItemRefresh(playlist.id, kind, null, refreshMarker, received)
                    if (received > 0) store.markCatalogRefreshed(playlist.id, kind, null)
                    val includeAdult = includeAdultContent()
                    val count = cache.accessibleCount(playlist.id, kind, includeAdult)
                    store.saveCatalogContentCountSnapshot(playlist.id, kind, includeAdult, count)
                    if (isTelevisionLayout()) {
                        val categories = cache.accessibleCategoryCounts(playlist.id, kind, includeAdult)
                        store.saveCatalogCategoryCountSnapshot(playlist.id, kind, includeAdult, categories)
                    }
                    count
                }
            }
            result
        }
        catalogWarmJobs[key] = job
        job.invokeOnCompletion { if (catalogWarmJobs[key] === job) catalogWarmJobs.remove(key) }
        return job
    }

    private fun cancelCatalogWarmup(playlistId: String, kind: String) {
        catalogWarmJobs.remove("$playlistId:$kind")?.cancel()
    }

    private fun configureLogin() = with(binding.loginPanel) {
        fun selectService(position: Int, moveToCredentials: Boolean) {
            val selectedName = serviceDropdown.adapter?.getItem(position)?.toString() ?: return
            serviceDropdown.setText(selectedName, false)
            serviceDropdown.dismissDropDown()
            val selected = CrownService.fromDisplayName(selectedName)
            if (selected != loginService) {
                loginService = selected
                restoreSavedLoginDetails(selected)
            }
            updateSelectedService()
            if (moveToCredentials && isTelevisionLayout()) username.requestFocus()
        }

        val openServiceDropdown = {
            if (serviceDropdown.isEnabled) {
                serviceDropdown.requestFocus()
                serviceDropdown.showDropDown()
                val selectedPosition = CrownService.displayNames.indexOf(serviceDropdown.text.toString())
                    .coerceAtLeast(0)
                serviceDropdown.setListSelection(selectedPosition)
            }
        }
        serviceLayout.setOnClickListener { openServiceDropdown() }
        serviceDropdown.setOnClickListener { openServiceDropdown() }
        serviceDropdown.setOnKeyListener { _, keyCode, event ->
            when {
                keyCode in TV_ACTIVATION_KEYS -> {
                    if (event.action == KeyEvent.ACTION_UP && event.repeatCount == 0) {
                        if (serviceDropdown.isPopupShowing) {
                            val selectedPosition = serviceDropdown.listSelection.takeIf { it >= 0 }
                                ?: CrownService.displayNames.indexOf(serviceDropdown.text.toString()).coerceAtLeast(0)
                            selectService(selectedPosition, moveToCredentials = true)
                        } else {
                            openServiceDropdown()
                        }
                    }
                    true
                }
                serviceDropdown.isPopupShowing && keyCode in setOf(
                    KeyEvent.KEYCODE_DPAD_UP,
                    KeyEvent.KEYCODE_DPAD_DOWN,
                ) -> {
                    if (event.action == KeyEvent.ACTION_DOWN) {
                        val currentPosition = serviceDropdown.listSelection.takeIf { it >= 0 }
                            ?: CrownService.displayNames.indexOf(serviceDropdown.text.toString()).coerceAtLeast(0)
                        val direction = if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) 1 else -1
                        serviceDropdown.setListSelection(
                            (currentPosition + direction).coerceIn(0, serviceDropdown.adapter.count - 1),
                        )
                    }
                    true
                }
                serviceDropdown.isPopupShowing && keyCode == KeyEvent.KEYCODE_BACK -> {
                    if (event.action == KeyEvent.ACTION_UP) serviceDropdown.dismissDropDown()
                    true
                }
                else -> false
            }
        }
        serviceDropdown.setOnItemClickListener { _, _, position, _ ->
            selectService(position, moveToCredentials = true)
        }
        connectButton.setOnClickListener { connectPlaylist() }
        qrButton.setOnClickListener { showDeviceActivation() }
        qrButton.isVisible = QR_CONNECT_UI_ENABLED
        qrButton.isEnabled = QR_CONNECT_UI_ENABLED && BuildConfig.ACTIVATION_BASE_URL.isNotBlank()
        connectButton.nextFocusDownId = if (QR_CONNECT_UI_ENABLED && BuildConfig.ACTIVATION_BASE_URL.isNotBlank()) qrButton.id else View.NO_ID
        if (BuildConfig.ACTIVATION_BASE_URL.isBlank()) qrButton.text = getString(R.string.connect_via_qr_unavailable)
        loginCancel.setOnClickListener { cancelLogin(); open(Section.HOME) }
        password.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                connectPlaylist()
                true
            } else false
        }
        if (isTelevisionLayout()) {
            password.setOnKeyListener { _, keyCode, event ->
                if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN && event.action == KeyEvent.ACTION_DOWN) {
                    hideKeyboard(clearFocus = false)
                    saveLogin.requestFocus()
                    true
                } else false
            }
            saveLogin.setOnKeyListener { _, keyCode, event ->
                if (keyCode !in setOf(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER)) {
                    false
                } else if (event.action == KeyEvent.ACTION_UP) {
                    saveLogin.isChecked = !saveLogin.isChecked
                    true
                } else true
            }
        }
        saveLogin.setOnCheckedChangeListener { _, checked ->
            if (!updatingLoginForm) {
                store.setSaveLoginEnabled(loginService, checked)
                if (!checked) store.saveLoginDetails(loginService, null)
            }
        }
        reloadLoginServices(resetSelection = true)
    }

    private fun reloadLoginServices(resetSelection: Boolean) = with(binding.loginPanel) {
        val currentService = CrownService.entries.firstOrNull {
            it.displayName == serviceDropdown.text?.toString()
        }
        val selectedService = currentService.takeUnless { resetSelection } ?: CrownService.default
        serviceDropdown.setAdapter(
            ArrayAdapter(
                this@MainActivity,
                android.R.layout.simple_list_item_1,
                CrownService.displayNames,
            ),
        )
        serviceDropdown.setText(selectedService.displayName, false)
        loginService = selectedService
        restoreSavedLoginDetails(selectedService)
        updateSelectedService()
    }

    private fun restoreSavedLoginDetails(service: CrownService) = with(binding.loginPanel) {
        val saved = store.savedLoginDetails(service)
        updatingLoginForm = true
        playlistName.setText(saved?.playlistName.orEmpty())
        username.setText(saved?.username.orEmpty())
        password.setText(saved?.password.orEmpty())
        saveLogin.isChecked = store.saveLoginEnabled(service)
        updatingLoginForm = false
    }

    private fun showWelcome() {
        catalogAdapter.submit(emptyList())
        showLogin(canGoBack = false, resetService = true)
        analytics.trackScreen("login")
    }

    private fun showManualPlaylist() {
        showLogin(canGoBack = store.selected() != null, resetService = true)
    }

    private fun showLogin(canGoBack: Boolean, resetService: Boolean) = with(binding.loginPanel) {
        loginJob?.cancel()
        setLoginLoading(false)
        clearLoginErrors()
        reloadLoginServices(resetSelection = resetService)
        binding.topBar.isVisible = false
        binding.actionMore.isVisible = false
        binding.sideNav.isVisible = false
        binding.homeFooter.isVisible = false
        binding.searchRow.isVisible = false
        setCategoryNavigationVisible(false)
        binding.contentGrid.isVisible = false
        binding.statePanel.isVisible = false
        root.isVisible = true
        loginCancel.isVisible = canGoBack
        loginCancel.isEnabled = canGoBack
        if (isTelevisionLayout()) serviceDropdown.requestFocus() else playlistName.requestFocus()
    }

    private fun showAuthenticatedShell() {
        binding.loginPanel.root.isVisible = false
        binding.topBar.isVisible = true
        binding.sideNav.isVisible = true
    }

    private fun updateSelectedService() = with(binding.loginPanel) {
        val service = CrownService.fromDisplayName(serviceDropdown.text.toString())
        loginService = service
        serviceLayout.error = if (service.isAvailable) null else getString(R.string.service_coming_soon)
        connectButton.isEnabled = service.isAvailable && loginJob?.isActive != true
        if (service.isAvailable && formError.text == getString(R.string.service_coming_soon)) formError.isVisible = false
    }

    private fun connectPlaylist(): Unit = with(binding.loginPanel) {
        if (loginJob?.isActive == true) return
        clearLoginErrors()
        val service = CrownService.fromDisplayName(serviceDropdown.text.toString())
        if (!service.isAvailable) {
            serviceLayout.error = getString(R.string.service_coming_soon)
            formError.text = getString(R.string.service_coming_soon)
            formError.isVisible = true
            serviceDropdown.requestFocus()
            return
        }
        val usernameValue = username.text?.toString().orEmpty().trim()
        val passwordValue = password.text?.toString().orEmpty()
        val firstInvalid: com.google.android.material.textfield.TextInputLayout? = when {
            usernameValue.isBlank() -> usernameLayout.apply { error = "Username is required" }
            passwordValue.isBlank() -> passwordLayout.apply { error = "Password is required" }
            else -> null
        }
        if (firstInvalid != null) {
            firstInvalid.editText?.requestFocus()
            return
        }

        val name = playlistName.text?.toString().orEmpty().trim().ifBlank { service.displayName }
        val credentials = ProviderCredentials(requireNotNull(service.serverUrl), usernameValue, passwordValue)
        setLoginLoading(true)
        val generation = ++loginGeneration
        loginJob = lifecycleScope.launch {
            runCatching { api.authenticate(credentials) }.onSuccess { account ->
                if (generation != loginGeneration || !binding.loginPanel.root.isVisible) return@onSuccess
                if (account.status.name != "ACTIVE") {
                    analytics.trackLogin("inactive", service)
                    setLoginLoading(false)
                    formError.text = getString(R.string.inactive_account, account.status.name.lowercase())
                    formError.isVisible = true
                } else {
                    analytics.trackLogin("success", service)
                    store.setSaveLoginEnabled(service, saveLogin.isChecked)
                    if (saveLogin.isChecked) {
                        store.saveLoginDetails(
                            service,
                            SavedLoginDetails(playlistName.text?.toString().orEmpty().trim(), service, usernameValue, passwordValue),
                        )
                    } else {
                        store.saveLoginDetails(service, null)
                    }
                    store.save(
                        name, credentials, account.expiresAtEpochSeconds, account.status.name,
                        account.activeConnections, account.maximumConnections,
                        allowedFormats = account.allowedFormats,
                        serverTimezone = account.serverTimezone,
                        persist = saveLogin.isChecked,
                    )
                    setLoginLoading(false)
                    open(Section.HOME)
                }
            }.onFailure { error ->
                if (error is CancellationException || generation != loginGeneration) return@onFailure
                analytics.trackLogin("failure", service)
                setLoginLoading(false)
                formError.text = friendly(error)
                formError.isVisible = true
            }
        }
    }

    private fun cancelLogin() {
        loginGeneration++
        loginJob?.cancel()
        loginJob = null
        if (::binding.isInitialized) setLoginLoading(false)
    }

    private fun clearLoginErrors() = with(binding.loginPanel) {
        serviceLayout.error = null
        usernameLayout.error = null
        passwordLayout.error = null
        formError.text = ""
        formError.isVisible = false
    }

    private fun setLoginLoading(loading: Boolean) = with(binding.loginPanel) {
        playlistNameLayout.isEnabled = !loading
        serviceLayout.isEnabled = !loading
        usernameLayout.isEnabled = !loading
        passwordLayout.isEnabled = !loading
        saveLogin.isEnabled = !loading
        qrButton.isEnabled = QR_CONNECT_UI_ENABLED && !loading && BuildConfig.ACTIVATION_BASE_URL.isNotBlank()
        loginCancel.isEnabled = !loading && loginCancel.isVisible
        loginProgress.isVisible = loading
        connectStatus.isVisible = loading
        connectButton.isEnabled = !loading && CrownService.fromDisplayName(serviceDropdown.text.toString()).isAvailable
    }

    private fun showPlaylists() {
        val values = store.playlists()
        val builder = AlertDialog.Builder(this).setTitle("Change playlist")
            .setItems(values.map { "${if (it.id == store.selectedId) "✓ " else ""}${it.name}  •  ${it.status}" }.toTypedArray()) { _, index ->
                store.selectedId = values[index].id; open(Section.HOME)
            }.setPositiveButton("Add manually") { _, _ -> showManualPlaylist() }
            .setNegativeButton("Close", null)
        if (QR_CONNECT_UI_ENABLED && BuildConfig.ACTIVATION_BASE_URL.isNotBlank()) {
            builder.setNeutralButton("Device activation") { _, _ -> showDeviceActivation() }
        }
        builder.showCrown(preferredButton = null)
    }

    private fun showDeviceActivation() {
        if (BuildConfig.ACTIVATION_BASE_URL.isBlank()) {
            Toast.makeText(this, getString(R.string.activation_unavailable), Toast.LENGTH_LONG).show()
            return
        }
        val key = deviceKey()
        val base = BuildConfig.ACTIVATION_BASE_URL.trimEnd('/')
        val activationUrl = if (base.isBlank()) "https://crownmedia.tv/activate?device=$key" else "$base/activate?device=$key"
        val density = resources.displayMetrics.density
        val maximumQrDp = if (isTelevisionLayout()) 360 else 300
        val qrDp = (resources.configuration.screenWidthDp - 96).coerceIn(220, maximumQrDp)
        val qrPx = (qrDp * density).toInt()
        Toast.makeText(this, "Preparing QR code…", Toast.LENGTH_SHORT).show()
        lifecycleScope.launch {
            val bitmap = withContext(Dispatchers.Default) { qr(activationUrl, qrPx) }
            val horizontalPadding = (20 * density).toInt()
            val layout = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.VERTICAL; gravity = android.view.Gravity.CENTER; setPadding(horizontalPadding, (12 * density).toInt(), horizontalPadding, (8 * density).toInt()) }
            val image = ImageView(this@MainActivity).apply { setImageBitmap(bitmap); contentDescription = getString(R.string.activation_qr_description) }
            val text = TextView(this@MainActivity).apply { this.text = getString(R.string.activation_instructions, key); gravity = android.view.Gravity.CENTER; setTextColor(Color.WHITE); textSize = 16f; setPadding(0, (12 * density).toInt(), 0, 0) }
            layout.addView(image, LinearLayout.LayoutParams(qrPx, qrPx)); layout.addView(text)
            AlertDialog.Builder(this@MainActivity).setTitle("Connect via QR Code").setView(layout).setMessage(getString(R.string.activation_waiting))
                .setPositiveButton("Close", null).showCrown()
        }
    }

    private fun showAccount() {
        val p = store.selected() ?: run { showWelcome(); return }
        analytics.trackScreen("account")
        val expiry = p.expiresAt?.let { DateFormat.getDateTimeInstance().format(Date(it * 1000)) } ?: "Not supplied"
        val dialog = AlertDialog.Builder(this).setTitle(p.name).setMessage(
            "STATUS\n${p.status}\n\nEXPIRY\n$expiry\n\nCONNECTIONS\n${p.activeConnections ?: "Not supplied"} active of ${p.maximumConnections ?: "Not supplied"} maximum\n\nSERVER\n${Uri.parse(p.credentials.serverUrl).host ?: "Configured"}\n\nUSERNAME\nSaved securely"
        ).setPositiveButton("Refresh account") { _, _ -> refreshAccount(p) }
            .setNeutralButton("Remove playlist") { _, _ -> confirmRemove(p) }
            .setNegativeButton("Close", null).showCrown()
        if (isTelevisionLayout()) {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL)?.setTextColor(ContextCompat.getColor(this, R.color.crown_error))
        }
    }

    private fun refreshAccount(p: SavedPlaylist) {
        lifecycleScope.launch {
            runCatching { api.authenticate(p.credentials) }.onSuccess { a ->
                store.save(
                    p.name, p.credentials, a.expiresAtEpochSeconds, a.status.name,
                    a.activeConnections, a.maximumConnections, id = p.id,
                    allowedFormats = a.allowedFormats,
                    serverTimezone = a.serverTimezone,
                )
                Toast.makeText(this@MainActivity, "Account refreshed", Toast.LENGTH_SHORT).show(); showAccount()
            }.onFailure { error ->
                if (error !is CancellationException) Toast.makeText(this@MainActivity, friendly(error), Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun refreshPlaybackCapabilitiesIfNeeded(selectedPlaylist: SavedPlaylist? = store.selected()) {
        val playlist = selectedPlaylist?.takeIf {
            it.allowedFormats.isEmpty() || it.serverTimezone.isNullOrBlank()
        } ?: return
        lifecycleScope.launch {
            runCatching { api.authenticate(playlist.credentials) }.onSuccess { account ->
                store.save(
                    playlist.name, playlist.credentials, account.expiresAtEpochSeconds, account.status.name,
                    account.activeConnections, account.maximumConnections, id = playlist.id,
                    allowedFormats = account.allowedFormats,
                    serverTimezone = account.serverTimezone,
                )
            }
        }
    }

    private fun confirmRemove(p: SavedPlaylist) {
        AlertDialog.Builder(this).setTitle("Remove ${p.name}?").setMessage("Cached preferences and credentials for this playlist will be removed from this device.")
            .setPositiveButton("Remove") { _, _ -> removePlaylist(p) }
            .setNegativeButton("Cancel", null).showCrown()
    }

    private fun removePlaylist(p: SavedPlaylist) {
        // Stop every producer before removing the selected account. Otherwise an in-flight
        // catalog refresh can hold the Room writer, make removal appear frozen, and repopulate
        // rows after the delete transaction completes.
        loadJob?.cancel()
        detailJob?.cancel()
        searchJob?.cancel()
        scopedSearchJob?.cancel()
        refreshJobs.values.forEach(Job::cancel)
        refreshJobs.clear()
        playlistRefreshJob?.cancel()
        healthJob?.cancel()
        liveRankingJob?.cancel()
        countJob?.cancel()
        categoryCountJob?.cancel()
        categoryCountJobKey = null
        searchWarmJob?.cancel()
        searchWarmJob = null
        catalogWarmJobs.values.forEach { it.cancel() }
        catalogWarmJobs.clear()
        pendingTvFocusMoves.clear()
        contentRequestGeneration++

        // Credentials and selection disappear immediately; cache cleanup is secondary and must
        // not block navigation back to Login or the next saved playlist.
        store.remove(p.id)
        activePlaylistId = null
        sectionStates.clear()
        contentCounts.clear()
        nestedSeries = null
        stateRetry = null
        currentCategory = "all"
        if (store.selected() == null) showWelcome() else open(Section.HOME)
        Toast.makeText(this, "Playlist removed", Toast.LENGTH_SHORT).show()

        lifecycleScope.launch {
            try {
                cache.deletePlaylist(p.id)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Throwable) {
                if (!isFinishing) {
                    Toast.makeText(
                        this@MainActivity,
                        "Playlist removed. Cached content could not be cleared.",
                        Toast.LENGTH_LONG,
                    ).show()
                }
            }
        }
    }

    private fun showSettings() {
        analytics.trackScreen("settings")
        val playerLabel = when (store.player) { "vlc" -> "VLC"; "mx" -> "MX Player"; "chooser" -> "System chooser"; else -> "Internal Crown Player" }
        val bufferLabel = when (store.buffer) { "low" -> "Low latency"; "resilient" -> "Resilient"; else -> "Normal" }
        val sortLabel = when (store.sort) { "asc" -> "Name A–Z"; "desc" -> "Name Z–A"; else -> "Provider order" }
        val labels = arrayOf(
            "Playback player  •  $playerLabel",
            "Buffer profile  •  $bufferLabel",
            "Content sorting  •  $sortLabel",
            "Parental controls  •  ${if (store.parentalPin == null) "Off" else "On"}",
            "Restore hidden categories",
            "Share usage and playback error  •  ${when { !analytics.isConfigured -> "Unavailable"; analytics.isEnabled -> "On"; else -> "Off" }}",
            getString(R.string.app_layout_setting, getString(layoutSelection.preference.labelResource)),
        ) + if (isTelevisionLayout()) arrayOf(getString(R.string.tv_appearance)) else emptyArray()
        AlertDialog.Builder(this).setTitle("Settings").setItems(labels) { _, which ->
            when (which) {
                0 -> showPlayerChoice()
                1 -> showBufferChoice()
                2 -> showSortChoice()
                3 -> setParentalPin()
                4 -> {
                    store.selected()?.let { store.setHiddenCategories(it.id, emptySet()) }
                    Toast.makeText(this, getString(R.string.settings_updated), Toast.LENGTH_SHORT).show()
                    showSettings()
                }
                5 -> showUsageAnalyticsChoice()
                6 -> showLayoutChoice()
                7 -> showTvAppearance()
            }
        }.setNegativeButton("Close", null).showCrown(preferredButton = null)
    }

    private fun showTvAppearance() {
        val scale = TvUiScale.read(this)
        val label = getString(R.string.tv_ui_scale_current, (scale * 100).roundToInt())
        AlertDialog.Builder(this)
            .setTitle(R.string.tv_appearance)
            .setItems(arrayOf(label)) { _, _ -> showTvScaleChoice(scale) }
            .setNegativeButton(R.string.back, null)
            .showCrown(preferredButton = null)
    }

    private fun showTvScaleChoice(current: Float) {
        val selected = TvUiScale.options.indexOf(current)
        val names = resources.getStringArray(R.array.tv_ui_scale_names)
        val labels = TvUiScale.options.mapIndexed { index, scale ->
            getString(R.string.tv_ui_scale_option, names[index], (scale * 100).roundToInt())
        }.toTypedArray()
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.tv_ui_scale)
            .setSingleChoiceItems(labels, selected) { choice, which ->
                choice.dismiss()
                if (which != selected) {
                    TvUiScale.save(this, TvUiScale.options[which])
                    recreate()
                }
            }
            .setNegativeButton(R.string.back, null)
            .showCrown(preferredButton = null)
        dialog.listView.setSelection(selected)
    }

    private fun showLayoutChoice() {
        val preferences = AppLayoutPreference.entries
        val labels = preferences.map { getString(it.labelResource) }.toTypedArray()
        val selected = preferences.indexOf(layoutSelection.preference).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle(R.string.app_layout)
            .setSingleChoiceItems(labels, selected) { dialog, which ->
                val preference = preferences.getOrNull(which) ?: return@setSingleChoiceItems
                layoutSelection.select(preference)
                dialog.dismiss()
                recreate()
            }
            .setNegativeButton(R.string.back, null)
            .showCrown(preferredButton = null)
    }

    private fun showUsageAnalyticsChoice() {
        if (!analytics.isConfigured) {
            Toast.makeText(this, "Usage analytics is not configured in this build", Toast.LENGTH_SHORT).show()
            return
        }
        val options = arrayOf("On", "Off")
        AlertDialog.Builder(this)
            .setTitle("Share usage and playback error")
            .setSingleChoiceItems(options, if (analytics.isEnabled) 0 else 1) { dialog, which ->
                analytics.updateConsent(which == 0)
                if (which == 0) analytics.setDeviceClass(deviceClass())
                dialog.dismiss()
                showSettings()
            }
            .setNegativeButton("Back", null)
            .showCrown(preferredButton = null)
    }

    private fun showPlayerChoice() {
        val labels = arrayOf("Internal Crown Player", "VLC", "MX Player", "System chooser")
        val values = arrayOf("internal", "vlc", "mx", "chooser")
        AlertDialog.Builder(this).setTitle("Playback player")
            .setSingleChoiceItems(labels, values.indexOf(store.player).coerceAtLeast(0)) { dialog, which ->
                store.player = values[which]
                dialog.dismiss()
                showSettings()
            }
            .setNegativeButton("Back", null)
            .showCrown(preferredButton = null)
    }

    private fun showBufferSettings() {
        val bufferLabel = when (store.buffer) { "low" -> "Low latency"; "resilient" -> "Resilient"; else -> "Normal" }
        val sortLabel = when (store.sort) { "asc" -> "Name A–Z"; "desc" -> "Name Z–A"; else -> "Provider order" }
        val labels = arrayOf("Buffer profile: $bufferLabel", "Content sorting: $sortLabel", "Restore hidden categories")
        AlertDialog.Builder(this).setTitle("Buffer and content").setItems(labels) { _, which ->
            when (which) {
                0 -> showBufferChoice()
                1 -> showSortChoice()
                2 -> store.selected()?.let { store.setHiddenCategories(it.id, emptySet()) }
            }
        }.setNegativeButton("Back", null).showCrown(preferredButton = null)
    }

    private fun showBufferChoice() {
        val labels = arrayOf("Low latency", "Normal", "Resilient")
        val values = arrayOf("low", "normal", "resilient")
        AlertDialog.Builder(this).setTitle("Buffer profile")
            .setSingleChoiceItems(labels, values.indexOf(store.buffer).coerceAtLeast(1)) { dialog, which ->
                store.buffer = values[which]
                dialog.dismiss()
                showSettings()
            }.setNegativeButton("Back", null).showCrown(preferredButton = null)
    }

    private fun showSortChoice() {
        val labels = arrayOf("Provider order", "Name A–Z", "Name Z–A")
        val values = arrayOf("provider", "asc", "desc")
        AlertDialog.Builder(this).setTitle("Content sorting")
            .setSingleChoiceItems(labels, values.indexOf(store.sort).coerceAtLeast(0)) { dialog, which ->
                store.sort = values[which]
                sectionStates.filterKeys { it in PAGED_SECTIONS }.values.forEach { state ->
                    state.cards = emptyList(); state.nextOffset = 0; state.endReached = false; state.scrollState = null
                }
                if (section in PAGED_SECTIONS) load()
                dialog.dismiss()
                showSettings()
            }.setNegativeButton("Back", null).showCrown(preferredButton = null)
    }

    private fun setParentalPin() {
        val horizontalPadding = (24 * resources.displayMetrics.density).toInt()
        val input = EditText(this).apply { hint = "4–8 digit PIN"; inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD; setPadding(horizontalPadding, 16, horizontalPadding, 16) }
        val dialog = AlertDialog.Builder(this).setTitle("Parental controls").setMessage("Adult-labelled categories will require this PIN. Leave blank to disable.").setView(input)
            .setPositiveButton("Save", null)
            .setNegativeButton("Cancel", null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val value = input.text.toString()
                if (value.isBlank() || value.length in 4..8) {
                    store.parentalPin = value.takeIf { it.isNotBlank() }
                    dialog.dismiss()
                } else {
                    input.error = "PIN must contain 4–8 digits"
                    input.requestFocus()
                }
            }
        }
        dialog.show()
        prepareCrownDialog(dialog)
    }

    private fun requiresPin(name: String): Boolean = store.parentalPin != null && !adultSessionUnlocked() && listOf("adult", "xxx", "18+").any { name.contains(it, true) }
    private fun adultSessionUnlocked(): Boolean = System.currentTimeMillis() < adultUnlockedUntil
    private fun includeAdultContent(): Boolean = store.parentalPin == null || adultSessionUnlocked()
    private fun verifyPin(after: () -> Unit) {
        val input = EditText(this).apply { inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD }
        val dialog = AlertDialog.Builder(this).setTitle("Enter parental PIN").setView(input).setPositiveButton("Unlock", null).setNegativeButton("Cancel", null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                if (input.text.toString() == store.parentalPin) {
                    adultUnlockedUntil = System.currentTimeMillis() + 15L * 60 * 1000
                    dialog.dismiss(); after()
                }
                else { input.error = "Incorrect PIN"; input.requestFocus() }
            }
        }
        dialog.show()
        prepareCrownDialog(dialog)
    }

    private fun confirmExit() {
        AlertDialog.Builder(this)
            .setTitle("Exit Crown Media?")
            .setMessage("Are you sure you want to exit the app?")
            .setPositiveButton("Exit") { _, _ -> finishAffinity() }
            .setNegativeButton("Cancel", null)
            .showCrown()
    }
    private fun openTrailer(value: String) {
        val url = if (value.startsWith("http")) value else "https://www.youtube.com/watch?v=$value"
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }.onFailure { Toast.makeText(this, "No browser or YouTube app found", Toast.LENGTH_LONG).show() }
    }

    private fun sort(cards: List<CatalogCard>): List<CatalogCard> {
        // Stream health remains recorded for diagnostics and recovery, but it must never mutate
        // visible channel order while a user is browsing.
        return orderedCatalogCards(cards, store.sort)
    }

    private fun scheduleLiveHealthRefresh(
        playlist: SavedPlaylist,
        visibleCards: List<CatalogCard>,
        categoryPool: List<CatalogCard> = visibleCards,
    ) {
        if (section != Section.LIVE || visibleCards.isEmpty()) return
        // Playback is the strongest health signal and always has priority. Accounts with a single
        // connection cannot safely run a sampler beside playback, so learn from player outcomes.
        val maximumConnections = playlist.maximumConnections ?: 1
        if (maximumConnections <= 1) return
        if (categoryPool.size > visibleCards.size) {
            if (healthJob?.isActive == true) return
            val now = System.currentTimeMillis()
            if (now - lastBroadHealthSampleAt < 6L * 60 * 60 * 1000) return
            lastBroadHealthSampleAt = now
        }
        healthJob?.cancel()
        val orderedCandidates = sort(visibleCards).filter { streamAvailability.shouldProbe(playlist.id, it.id) }
        val connectionLimit = (maximumConnections - 1).coerceIn(1, 2)
        val maximumProbes = if (connectionLimit == 1) 8 else 18
        val leading = orderedCandidates.take(if (connectionLimit == 1) 6 else 12)
        val leadingIds = leading.mapTo(mutableSetOf()) { it.id }
        val rotationBucket = System.currentTimeMillis() / (24L * 60 * 60 * 1000)
        val categorySamples = categoryPool.asSequence()
            .filter { it.id !in leadingIds && it.categoryId.isNotBlank() }
            .filter { streamAvailability.shouldProbe(playlist.id, it.id) }
            .distinctBy { it.categoryId }
            .sortedBy { "${it.categoryId}:$rotationBucket".hashCode() }
            .take(maximumProbes - leading.size)
            .toList()
        val candidates = leading + categorySamples
        if (candidates.isEmpty()) return
        healthJob = lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                val permits = Semaphore(connectionLimit)
                coroutineScope {
                    candidates.map { card ->
                        async {
                            val available = permits.withPermit { probeLiveStream(playlist, card.id) }
                            if (available) streamAvailability.recordSuccess(playlist.id, card.id)
                            else streamAvailability.recordProbeFailure(playlist.id, card.id)
                        }
                    }.awaitAll()
                }
                // Health observations are intentionally not rendered back into the catalog.
                // Repainting here previously reordered active channels/categories after a probe.
            }
        }
    }

    private suspend fun probeLiveStream(playlist: SavedPlaylist, streamId: String): Boolean {
        val preferred = preferredLiveExtension(playlist.allowedFormats)
        if (api.probeLiveStream(playlist.credentials, streamId, preferred)) return true
        val alternate = when {
            preferred != "m3u8" && playlist.allowedFormats.any { it.equals("m3u8", true) } -> "m3u8"
            preferred != "ts" && playlist.allowedFormats.any { it.equals("ts", true) } -> "ts"
            else -> null
        }
        return alternate != null && api.probeLiveStream(playlist.credentials, streamId, alternate)
    }

    private suspend fun renderCachedLive(playlist: SavedPlaylist) {
        val state = sectionState(Section.LIVE)
        state.cards = withContext(Dispatchers.Default) {
            sort(state.cards)
        }
        if (section == Section.LIVE) {
            if (state.searchQuery.trim().length >= MIN_SEARCH_LENGTH) {
                searchCategory(Section.LIVE, state.searchQuery)
            } else catalogAdapter.submit(state.cards)
        }
        refreshLiveCategoryRanking(playlist)
    }

    private fun refreshLiveCategoryRanking(playlist: SavedPlaylist) {
        liveRankingJob?.cancel()
        liveRankingJob = lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                delay(750)
                val providerCategories = cache.categories(playlist.id, Section.LIVE.cardKind)
                val favorites = store.favorites(playlist.id)
                // TV-001/TV-006: never materialize the full Live catalog into memory. Use the SQL
                // aggregate for empty-category filtering and a bounded per-category sample for
                // health/quality ranking — ranking stays proportional to visible candidates.
                val visibleState = sectionState(Section.LIVE)
                val visibleCards = visibleState.cards
                val sampleCards = withContext(Dispatchers.Default) {
                    cache.categorySamples(playlist.id, Section.LIVE.cardKind, perCategory = 8)
                        .map { it.toCard(Section.LIVE.cardKind, favorites) }
                }
                val displayed = liveCategories(playlist, providerCategories)
                val state = sectionState(Section.LIVE)
                if (state !== visibleState || state.categoryId.isEmpty()) return@repeatOnLifecycle
                // Ranking refreshes the rows only. It must never change the user's channel scope.
                state.categories = displayed
                if (section == Section.LIVE) {
                    currentCategory = state.categoryId
                    categoriesAdapter.submit(displayed, currentCategory)
                    loadCategoryCounts(playlist, Section.LIVE)
                    scheduleLiveHealthRefresh(playlist, visibleCards, sampleCards + visibleCards)
                }
            }
        }
    }

    private fun XtreamItem.toCard(kind: String, favorites: Set<String>): CatalogCard {
        val itemKind = kind
        val favorite = "$itemKind:$id" in favorites
        val badgeWhenNotFavourite = when { catchUp -> "CATCH-UP"; !rating.isNullOrBlank() -> "★ $rating"; else -> "" }
        val badge = if (favorite) "★" else badgeWhenNotFavourite
        val healthHint = (if (catchUp) 4 else 0) + (if (!epgChannelId.isNullOrBlank()) 2 else 0) + (if (!imageUrl.isNullOrBlank()) 1 else 0)
        return CatalogCard(
            id, itemKind, name, imageUrl,
            listOfNotNull(year, genre, rating?.let { "Rating $it" }).joinToString(" • ").ifBlank { itemKind.uppercase() },
            badge, extension, categoryId, healthHint = healthHint,
            isAdult = isAdult, catchUpDays = catchUpDays, channelNumber = providerOrder,
            badgeWhenNotFavourite = badgeWhenNotFavourite,
        )
    }

    private fun showState(
        title: String,
        message: String,
        loading: Boolean,
        action: Boolean,
        actionLabel: String = "TRY AGAIN",
        keepCategories: Boolean = false,
    ) {
        if (isTelevisionLayout() && binding.contentGrid.hasFocus()) {
            pendingContentFocusKey = focusedCardKey()
            // Explicitly transfer focus before hiding the focused grid. Otherwise Android's
            // spatial fallback can choose the navigation rail and expand it during details,
            // playback preparation, or a route transition.
            when {
                section in CATEGORY_SECTIONS && binding.categoryList.isVisible && categoriesAdapter.itemCount > 0 -> restoreCategoryFocus(activeCategoryFocusId())
                section in CATEGORY_SECTIONS && binding.categoryMenuButton.isVisible -> binding.categoryMenuButton.requestFocus()
                binding.searchBox.isVisible -> binding.searchBox.requestFocus()
            }
        }
        binding.statePanel.isVisible = true
        binding.progress.isVisible = loading
        binding.stateTitle.text = if (loading) getString(R.string.loading) else title
        binding.stateMessage.text = message
        binding.stateMessage.isVisible = !loading && message.isNotBlank()
        binding.stateAction.isVisible = !loading && action
        binding.stateAction.text = actionLabel
        binding.contentGrid.visibility = if (isTelevisionLayout() && section in CATEGORY_SECTIONS) {
            // INVISIBLE keeps RecyclerView measured so destination children are laid out behind
            // the loader before the next-frame reveal.
            View.INVISIBLE
        } else View.GONE
        // In paged destinations the header/category bar is a fixed sibling of the scrolling grid.
        // Keep it mounted through loading, empty, error, and detail-fetch states so it remains
        // sticky and D-pad reachable. Home and global Search intentionally have no category bar.
        setCategoryNavigationVisible(
            (keepCategories || section in CATEGORY_SECTIONS) &&
                section != Section.HOME && section != Section.SEARCH && !isFeatureRoot(),
        )
        binding.contentGrid.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        if (action && isTelevisionLayout()) binding.stateAction.post {
            if (!binding.sideNav.hasFocus()) binding.stateAction.requestFocus()
        }
    }
    private fun hideState() {
        binding.statePanel.isVisible = false
        binding.contentGrid.isVisible = true
        setCategoryNavigationVisible(section != Section.HOME && section != Section.SEARCH && !isFeatureRoot())
        binding.contentGrid.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
    }

    private fun setCategoryNavigationVisible(visible: Boolean) {
        binding.categoryBar.isVisible = visible
        val nested = nestedSeries != null
        binding.categorySearchBox.isVisible = visible && !nested && section in PAGED_SECTIONS
        if (isTelevisionLayout()) findViewById<View>(R.id.category_jumps).isVisible = binding.categorySearchBox.isVisible
        if (binding.categorySearchBox.isVisible) syncCategorySearchBox()
        binding.categoryMenuButton.isVisible = visible && section in CATEGORY_SECTIONS && (!isTelevisionLayout() || nested)
        binding.root.findViewById<TextView>(R.id.category_panel_title)?.text =
            getString(if (nested) R.string.seasons else R.string.categories)
        binding.categoryMenuButton.setImageResource(if (nested) R.drawable.ic_arrow_back else R.drawable.ic_categories_menu)
        binding.categoryMenuButton.contentDescription = getString(
            when {
                !nested -> R.string.open_all_categories
                isTelevisionLayout() -> R.string.back_to_series_details
                else -> R.string.back_to_series_listing
            },
        )
    }
    private fun showFailure(error: Throwable) {
        if (error is CancellationException) return
        stateRetry = null
        showState(
            "Couldn’t load content",
            friendly(error),
            false,
            true,
            keepCategories = section in CATEGORY_SECTIONS,
        )
    }
    private fun showOperationFailure(error: Throwable, retry: () -> Unit) {
        stateRetry = null
        if (section in PAGED_SECTIONS) {
            val state = sectionState(section)
            if (state.searchQuery.trim().length >= MIN_SEARCH_LENGTH) searchCategory(section, state.searchQuery)
            else renderSectionState(state, restoreScroll = true)
        } else if (section in FEATURE_SECTIONS) loadFeatureSection() else hideState()
        AlertDialog.Builder(this)
            .setTitle("Couldn’t load content")
            .setMessage(friendly(error))
            .setPositiveButton("Try again") { _, _ -> retry() }
            .setNegativeButton("Back", null)
            .showCrown()
    }

    private fun AlertDialog.Builder.showCrown(preferredButton: Int? = AlertDialog.BUTTON_POSITIVE): AlertDialog {
        val dialog = show()
        prepareCrownDialog(dialog, preferredButton)
        return dialog
    }

    private fun prepareCrownDialog(dialog: AlertDialog, preferredButton: Int? = AlertDialog.BUTTON_POSITIVE) {
        if (!isTelevisionLayout()) return
        val buttons = listOfNotNull(
            dialog.getButton(AlertDialog.BUTTON_POSITIVE),
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE),
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL),
        )
        val textColors = ContextCompat.getColorStateList(this, R.color.tv_button_text)
        val backgroundColors = ContextCompat.getColorStateList(this, R.color.tv_button_background)
        val strokeColors = ContextCompat.getColorStateList(this, R.color.tv_button_stroke)
        buttons.forEach { button ->
            button.setTextColor(textColors)
            ViewCompat.setBackgroundTintList(button, backgroundColors)
            (button as? MaterialButton)?.strokeColor = strokeColors
            button.setOnFocusChangeListener { view, focused ->
                view.animate().scaleX(if (focused) 1.03f else 1f).scaleY(if (focused) 1.03f else 1f)
                    .translationZ(if (focused) 10f else 0f).setDuration(120).start()
            }
        }
        dialog.window?.decorView?.post {
            val target = preferredButton?.let(dialog::getButton) ?: dialog.listView
            target?.requestFocus()
        }
    }
    private fun friendly(error: Throwable): String = when (error) {
        is SecurityException -> "The server rejected the username or password."
        is java.net.UnknownHostException -> "The selected Crown service could not be reached. Check your internet connection and try again."
        is java.net.SocketTimeoutException -> "The server took too long to respond. Try again."
        is java.io.IOException -> when {
            error.message.orEmpty().startsWith("Server returned HTTP ") -> error.message.orEmpty().take(80)
            error.message == "Empty server response" -> "The provider returned an empty response. Try again."
            else -> "The provider connection failed. Check your connection and try again."
        }
        else -> "Unexpected provider response."
    }

    private fun deviceKey(): String {
        val digest = MessageDigest.getInstance("SHA-256").digest((packageName + store.installationId).toByteArray())
        return digest.take(6).joinToString("") { "%02X".format(it) }.chunked(4).joinToString("-")
    }
    private fun qr(value: String, size: Int): Bitmap {
        val matrix = QRCodeWriter().encode(value, BarcodeFormat.QR_CODE, size, size)
        val pixels = IntArray(size * size)
        for (y in 0 until size) for (x in 0 until size) pixels[y * size + x] = if (matrix[x, y]) Color.BLACK else Color.WHITE
        return Bitmap.createBitmap(size, size, Bitmap.Config.RGB_565).apply { setPixels(pixels, 0, size, 0, 0, size, size) }
    }

    private enum class Section(val apiKind: String, val cardKind: String, val displayName: String) {
        HOME("", "", "Home"),
        LIVE("live", "live", "Live TV"),
        MOVIES("vod", "movie", "Movies"),
        SERIES("series", "series", "Series"),
        SEARCH("", "", "Search"),
        EPG("", "live", "EPG / TV Guide"),
        FAVORITES("", "", "Favourites"),
        CATCH_UP("", "live", "Catch Up"),
    }


    private data class SeriesDetailState(
        val card: CatalogCard,
        val details: XtreamSeriesDetails,
        var season: Int,
    )

    private data class CatalogPage(
        val cards: List<CatalogCard>,
        val consumed: Int,
        val endReached: Boolean,
    ) {
        companion object { val EMPTY = CatalogPage(emptyList(), 0, true) }
    }

    /** Ownership key for a catalog refresh: scoped to (section, categoryId, generation) so a
     *  category switch or top-level re-entry invalidates any in-flight stale refresh. */
    private data class RefreshKey(val target: Section, val categoryId: String, val generation: Long)

    private data class SectionState(
        var categoryId: String = "all",
        var generation: Long = 0L,
        var categories: List<XtreamCategory> = emptyList(),
        var cards: List<CatalogCard> = emptyList(),
        var nextOffset: Int = 0,
        var endReached: Boolean = false,
        var loadingPage: Boolean = false,
        var scrollState: Parcelable? = null,
        var categoryScrollState: Parcelable? = null,
        var focusedCardKey: String? = null,
        var lastRefreshAt: Long = 0L,
        var searchQuery: String = "",
        var featureRoot: Boolean = true,
        var featureRootCards: List<CatalogCard> = emptyList(),
    ) {
        fun resetForTopLevelEntry() {
            // TV-009: preserve category selection, cards, and scroll position when returning
            // to a top-level section; only transient search/loading state resets.
            searchQuery = ""
            loadingPage = false
        }
    }

    private data class InlinePreviewTarget(
        val card: CatalogCard,
        val cardView: View,
        val host: InlineLivePreviewView,
    )

    private fun InlinePreviewTarget?.matches(other: InlinePreviewTarget): Boolean =
        this != null &&
            card.kind == other.card.kind &&
            card.id == other.card.id &&
            cardView === other.cardView &&
            host === other.host

    companion object {
        private const val PAGE_SIZE = 60
        private const val NETWORK_BATCH_SIZE = 240
        private const val PREFETCH_DISTANCE = 12
        private const val REFRESH_TTL_MS = 15L * 60 * 1000
        private const val MIN_SEARCH_LENGTH = 2
        private const val SEARCH_RESULT_LIMIT = 500
        private const val QR_CONNECT_UI_ENABLED = false
        private const val TV_NAV_COLLAPSED_WIDTH_DP = 72
        private const val TV_NAV_MIN_EXPANDED_WIDTH_DP = 184
        private const val TV_NAV_MAX_EXPANDED_WIDTH_DP = 216
        private const val TV_NAV_ANIMATION_MS = 180L
        private const val TV_NAV_ICON_PADDING_DP = 12
        private const val TV_NAV_BUTTON_PADDING_DP = 10
        private const val TV_INPUT_FOCUS_RETRY_MS = 120L
        private const val TV_CATEGORY_MIN_WIDTH_DP = 168
        private const val TV_CATEGORY_MAX_WIDTH_DP = 216
        private const val TV_CONTENT_MIN_CARD_WIDTH_DP = 145
        private const val TV_SAFE_AREA_START_DP = 16
        private const val LIVE_ACTIONS_HORIZONTAL_MIN_WIDTH_DP = 520
        internal const val TV_PREVIEW_DELAY_MS = 350L
        internal const val MOBILE_PREVIEW_DELAY_MS = 450L
        internal const val LIVE_CHANNEL_BROWSER_PREVIEW_DELAY_MS = 140L
        private const val CUSTOM_GROUP_RESULT_LIMIT = 2_000
        private val TV_DPAD_KEYS = setOf(
            KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_DOWN,
        )
        private val TV_ACTIVATION_KEYS = setOf(
            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_NUMPAD_ENTER,
            KeyEvent.KEYCODE_BUTTON_A,
        )
        private val PAGED_SECTIONS = setOf(Section.LIVE, Section.MOVIES, Section.SERIES)
        private val FEATURE_SECTIONS = setOf(Section.EPG, Section.FAVORITES, Section.CATCH_UP)
        private val CATEGORY_SECTIONS = PAGED_SECTIONS + FEATURE_SECTIONS
        private val PAGINATED_FEATURE_SECTIONS = setOf(Section.EPG, Section.CATCH_UP)
        private const val FEATURE_PAGE_SIZE = 48
        private const val FEATURE_FAVORITES_LIMIT = 2_000
        private const val EPG_ENTRY_LIMIT = 24
        private const val EPG_CONCURRENCY = 6
        private const val FEATURE_CATEGORY_KIND = "feature_category"
        internal var storeFactory: (android.content.Context) -> AppStore = ::AppStore

        internal fun responsiveTvNavigationWidthDp(screenWidthDp: Int): Int =
            (screenWidthDp * 0.2875f).toInt()
                .coerceIn(TV_NAV_MIN_EXPANDED_WIDTH_DP, TV_NAV_MAX_EXPANDED_WIDTH_DP)

        internal fun responsiveTvCategoryNavigationWidthDp(screenWidthDp: Int): Int =
            (screenWidthDp * 0.20f).toInt()
                .coerceIn(TV_CATEGORY_MIN_WIDTH_DP, TV_CATEGORY_MAX_WIDTH_DP)

        internal fun responsiveLiveChannelNavigationWidthDp(screenWidthDp: Int, television: Boolean): Int =
            (screenWidthDp * if (television) 0.22f else 0.30f).roundToInt()
                .coerceIn(if (television) 220 else 200, if (television) 300 else 260)

        internal fun useVerticalLiveChannelActions(screenWidthDp: Int, television: Boolean, originalWidthDp: Int = screenWidthDp): Boolean {
            val railViewport = if (television) originalWidthDp else screenWidthDp
            val reservedNavigation = responsiveLiveChannelNavigationWidthDp(railViewport, television) +
                if (television) {
                    TV_SAFE_AREA_START_DP + TV_NAV_COLLAPSED_WIDTH_DP +
                        responsiveTvCategoryNavigationWidthDp(railViewport)
                } else 0
            return screenWidthDp - reservedNavigation < LIVE_ACTIONS_HORIZONTAL_MIN_WIDTH_DP
        }

        internal fun responsiveTvContentColumnCount(screenWidthDp: Int, originalWidthDp: Int = screenWidthDp): Int {
            val available = screenWidthDp - TV_SAFE_AREA_START_DP - TV_NAV_COLLAPSED_WIDTH_DP -
                responsiveTvCategoryNavigationWidthDp(originalWidthDp) - 60
            // Let the existing five-column limit grow in proportion to the extra viewport.
            val maxColumns = kotlin.math.ceil(5.0 * screenWidthDp / originalWidthDp.coerceAtLeast(1)).toInt().coerceAtLeast(5)
            return (available.toFloat() / TV_CONTENT_MIN_CARD_WIDTH_DP).roundToInt().coerceIn(2, maxColumns)
        }
    }
}
