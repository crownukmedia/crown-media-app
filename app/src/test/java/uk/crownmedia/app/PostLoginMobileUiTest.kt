package uk.crownmedia.app

import android.app.AlertDialog
import android.content.res.Configuration
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.EditText
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.card.MaterialCardView
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowAlertDialog
import kotlinx.coroutines.runBlocking
import uk.crownmedia.core.database.CrownDatabase
import uk.crownmedia.core.model.ProviderCredentials
import uk.crownmedia.data.xtream.XtreamItem
import uk.crownmedia.data.xtream.XtreamCategory
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "port")
class PostLoginMobileUiTest {
    private lateinit var activity: MainActivity
    private lateinit var testStore: AppStore

    @Before
    fun setUp() {
        testStore = AppStore(FakeSecureStore()).apply {
            save(
                "Mobile test",
                ProviderCredentials("http://example.invalid", "user", "password"),
                null,
                "ACTIVE",
                0,
                1,
                allowedFormats = listOf("ts", "m3u8"),
            )
        }
        runBlocking {
            CatalogCache(CrownDatabase.get(RuntimeEnvironment.getApplication()).catalogDao())
                .deletePlaylist(testStore.selected()!!.id)
        }
        MainActivity.storeFactory = { testStore }
        activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
    }

    @After
    fun tearDown() {
        activity.finish()
        MainActivity.storeFactory = ::AppStore
    }

    @Test
    fun phoneHomeFooterFitsAboveNavigation() = verifyHomeFooter()

    @Test
    @Config(qualifiers = "sw700dp-w700dp-h1024dp-port")
    fun tabletHomeFooterFitsAboveNavigation() = verifyHomeFooter()

    private fun verifyHomeFooter() {
        shadowOf(Looper.getMainLooper()).idle()
        val footer = activity.findViewById<TextView>(R.id.home_footer)
        val nav = activity.findViewById<View>(R.id.side_nav)
        val grid = activity.findViewById<RecyclerView>(R.id.content_grid)
        assertTrue(footer.isShown)
        assertFalse(footer.isFocusable)
        assertTrue(footer.text.contains("Customer Support: +44 7988 564313"))
        assertTrue(footer.text.contains("© 2027 Crown Media. All rights reserved."))
        assertTrue(footer.height > 0)
        assertTrue(grid.bottom <= footer.top)
        assertTrue(footer.bottom <= nav.top)
        activity.findViewById<View>(R.id.nav_movies).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(View.GONE, footer.visibility)
        activity.findViewById<View>(R.id.nav_home).performClick()
        assertTrue(footer.isShown)
    }

    @Test
    fun authenticatedHeaderUsesCompactProportionalLogo() {
        val density = activity.resources.displayMetrics.density
        val logo = activity.findViewById<ImageView>(R.id.brand_logo)
        val topBar = activity.findViewById<View>(R.id.top_bar)

        assertEquals((58 * density).toInt(), logo.layoutParams.width)
        assertEquals((44 * density).toInt(), logo.layoutParams.height)
        assertEquals((4 * density).toInt(), logo.paddingTop)
        assertEquals(ImageView.ScaleType.FIT_CENTER, logo.scaleType)
        assertEquals((54 * density).toInt(), topBar.minimumHeight)
    }

    @Test
    fun mobileHomePublishesVerifiedCountsWithoutWaitingForProviderRefresh() {
        val playlistId = requireNotNull(testStore.selected()).id
        listOf("live", "movie", "series").forEach {
            testStore.markCatalogRefreshed(playlistId, it, null, at = 100L)
        }
        testStore.saveCatalogContentCountSnapshot(playlistId, "live", includeAdult = true, count = 701)
        testStore.saveCatalogContentCountSnapshot(playlistId, "movie", includeAdult = true, count = 302)
        testStore.saveCatalogContentCountSnapshot(playlistId, "series", includeAdult = true, count = 103)

        MainActivity::class.java.getDeclaredMethod("showHome").apply {
            isAccessible = true
            invoke(activity)
        }

        assertEquals("Live\n(701)", activity.findViewById<TextView>(R.id.nav_live).text.toString())
        assertEquals("Movies\n(302)", activity.findViewById<TextView>(R.id.nav_movies).text.toString())
        assertEquals("Series\n(103)", activity.findViewById<TextView>(R.id.nav_series).text.toString())
        val warmJobs = MainActivity::class.java.getDeclaredField("catalogWarmJobs").apply {
            isAccessible = true
        }.get(activity) as Map<*, *>
        assertTrue("Mobile count badges must stay local-only", warmJobs.isEmpty())
    }

    @Test
    fun loadingStateContainsOnlyLoadingLabelAndIndicator() {
        activity.findViewById<View>(R.id.nav_live).performClick()

        val panel = activity.findViewById<ViewGroup>(R.id.state_panel)
        assertEquals("Loading…", activity.findViewById<TextView>(R.id.state_title).text.toString())
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.progress).visibility)
        assertEquals(View.GONE, activity.findViewById<View>(R.id.state_message).visibility)
        assertEquals(View.GONE, activity.findViewById<View>(R.id.state_action).visibility)
        assertFalse((0 until panel.childCount).any { panel.getChildAt(it) is ImageView })
    }

    @Test
    fun mobileCardsAndCategoryActionsKeepCompactTouchFriendlySizing() {
        val density = activity.resources.displayMetrics.density
        val card = LayoutInflater.from(activity).inflate(R.layout.item_content, null, false)
        val artworkContainer = card.findViewById<ImageView>(R.id.artwork).parent as View
        val category = LayoutInflater.from(activity).inflate(R.layout.item_category, null, false)
        val categoryAction = category.findViewById<View>(R.id.category_actions)

        assertEquals((104 * density).toInt(), artworkContainer.layoutParams.height)
        assertEquals((48 * density).toInt(), categoryAction.layoutParams.width)
        assertEquals((48 * density).toInt(), categoryAction.layoutParams.height)
        assertTrue(activity.findViewById<View>(R.id.side_nav).isShown)
        val preview = card.findViewById<View>(R.id.inline_preview)
        assertEquals(View.GONE, preview.visibility)
        assertFalse(preview.isFocusable)
        assertFalse(preview.isClickable)
        assertNull(activity.findViewById<View>(R.id.live_preview_audio_toggle))
    }

    @Test
    fun featureSelectionHubIsSingleColumnOnMobileAndDoesNotExposeCategoryRail() {
        openHomeFeature("favorites")
        val grid = activity.findViewById<RecyclerView>(R.id.content_grid)
        waitForCardCount(grid, 3)

        assertEquals(1, (grid.layoutManager as GridLayoutManager).spanCount)
        assertEquals(View.GONE, activity.findViewById<View>(R.id.category_bar).visibility)
        assertEquals(
            listOf("Live Favourites", "Movie Favourites", "Series Favourites"),
            (grid.adapter as CatalogAdapter).currentItems.map { it.title },
        )
    }

    @Test
    fun homeTileAccentPreservesResponsiveMobileArtworkGeometry() {
        val grid = activity.findViewById<RecyclerView>(R.id.content_grid)
        shadowOf(Looper.getMainLooper()).idle()
        val card = requireNotNull(grid.findViewHolderForAdapterPosition(0)?.itemView) as MaterialCardView
        val artwork = card.findViewById<ImageView>(R.id.artwork)
        val badge = card.findViewById<TextView>(R.id.badge)
        val density = activity.resources.displayMetrics.density

        assertEquals(ImageView.ScaleType.FIT_CENTER, artwork.scaleType)
        assertEquals((8 * density).toInt(), artwork.paddingStart)
        assertEquals((104 * density).toInt(), (artwork.parent as View).layoutParams.height)
        assertEquals(ContextCompat.getColor(activity, R.color.crown_accent_live), badge.backgroundTintList?.defaultColor)
    }

    @Test
    @Config(sdk = [28], qualifiers = "sw600dp-port")
    fun featureSelectionHubUsesTwoColumnsOnTablet() {
        val grid = activity.findViewById<RecyclerView>(R.id.content_grid)
        val homeColumns = (grid.layoutManager as GridLayoutManager).spanCount
        openHomeFeature("favorites")
        waitForCardCount(grid, 3)

        assertEquals(2, (grid.layoutManager as GridLayoutManager).spanCount)
        assertEquals(View.GONE, activity.findViewById<View>(R.id.category_bar).visibility)

        activity.findViewById<View>(R.id.nav_home).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(homeColumns, (grid.layoutManager as GridLayoutManager).spanCount)
        assertEquals(9, (grid.adapter as CatalogAdapter).currentItems.size)
    }

    @Test
    fun contentSectionsExposeScopedSearchWithoutReplacingMasterSearch() {
        activity.findViewById<View>(R.id.nav_live).performClick()

        val search = activity.findViewById<EditText>(R.id.search_box)
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.search_row).visibility)
        assertEquals("Search live channels", search.hint.toString())

        activity.findViewById<View>(R.id.nav_search).performClick()

        assertEquals("Search live TV, movies and series", search.hint.toString())
    }

    @Test
    fun sectionChangesResetDedicatedSearchAndActiveFilterState() {
        activity.findViewById<View>(R.id.nav_live).performClick()
        val search = activity.findViewById<EditText>(R.id.search_box)
        search.setText("sport")

        activity.findViewById<View>(R.id.nav_movies).performClick()
        assertEquals("", search.text.toString())
        assertEquals("Search movies", search.hint.toString())

        search.setText("drama")
        activity.findViewById<View>(R.id.nav_live).performClick()
        assertEquals("", search.text.toString())
        assertEquals("Search live channels", search.hint.toString())

        search.setText("sports")
        activity.findViewById<View>(R.id.nav_home).performClick()
        assertEquals("", search.text.toString())
        activity.findViewById<View>(R.id.nav_live).performClick()
        assertEquals("", search.text.toString())

        activity.findViewById<View>(R.id.nav_search).performClick()
        search.setText("global")
        activity.findViewById<View>(R.id.nav_home).performClick()
        activity.findViewById<View>(R.id.nav_search).performClick()
        assertEquals("", search.text.toString())
    }

    private fun openHomeFeature(id: String) {
        val grid = activity.findViewById<RecyclerView>(R.id.content_grid)
        val card = requireNotNull((grid.adapter as CatalogAdapter).currentItems.firstOrNull { it.id == id })
        MainActivity::class.java.getDeclaredMethod("openCard", CatalogCard::class.java).apply {
            isAccessible = true
            invoke(activity, card)
        }
    }

    private fun waitForCardCount(grid: RecyclerView, count: Int) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
        while ((grid.adapter as CatalogAdapter).currentItems.size != count && System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idleFor(50, TimeUnit.MILLISECONDS)
        }
    }

    @Test
    fun mobileScopedAndMasterSearchResultsSurvivePlaybackReturn() {
        val playlist = requireNotNull(testStore.selected())
        val cache = CatalogCache(CrownDatabase.get(RuntimeEnvironment.getApplication()).catalogDao())
        runBlocking {
            cache.saveItems(
                playlist.id,
                "movie",
                null,
                listOf(
                    searchItem("movie-match", "Needle movie"),
                    searchItem("movie-other", "Unrelated movie"),
                ),
            )
            listOf("live", "movie", "series").forEach {
                testStore.markCatalogRefreshed(playlist.id, it, null)
            }
        }

        val grid = activity.findViewById<RecyclerView>(R.id.content_grid)
        val adapter = grid.adapter as CatalogAdapter
        val search = activity.findViewById<EditText>(R.id.search_box)

        fun awaitUi(condition: () -> Boolean) {
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
            while (!condition() && System.nanoTime() < deadline) {
                Thread.sleep(10)
                shadowOf(Looper.getMainLooper()).idleFor(50, TimeUnit.MILLISECONDS)
            }
            assertTrue(condition())
        }

        activity.findViewById<View>(R.id.nav_movies).performClick()
        awaitUi { adapter.currentItems.size == 2 }
        awaitUi { grid.isShown && grid.bottom == activity.findViewById<View>(R.id.side_nav).top }
        val baseCards = adapter.currentItems.toList()
        search.setText("needle")
        awaitUi { adapter.currentItems.map(CatalogCard::id) == listOf("movie-match") }
        adapter.submit(baseCards)
        awaitUi { adapter.currentItems.size == 2 }
        MainActivity::class.java.getDeclaredMethod("restoreSearchPresentationAfterPlayback").apply {
            isAccessible = true
            invoke(activity)
        }
        awaitUi { adapter.currentItems.map(CatalogCard::id) == listOf("movie-match") }
        assertEquals("needle", search.text.toString())

        activity.findViewById<View>(R.id.nav_search).performClick()
        search.setText("needle")
        awaitUi { adapter.currentItems.map(CatalogCard::id) == listOf("movie-match") }
        adapter.submit(listOf(CatalogCard("reset", "home", "Reset", null, "")))
        awaitUi { adapter.currentItems.singleOrNull()?.id == "reset" }
        MainActivity::class.java.getDeclaredMethod("restoreSearchPresentationAfterPlayback").apply {
            isAccessible = true
            invoke(activity)
        }
        awaitUi { adapter.currentItems.map(CatalogCard::id) == listOf("movie-match") }
        assertEquals("needle", search.text.toString())
    }

    @Test
    fun consecutiveMovieAndLiveFavouritesDoNotReplaceTheBrowsingList() = runBlocking {
        val playlist = requireNotNull(testStore.selected())
        val cache = CatalogCache(CrownDatabase.get(RuntimeEnvironment.getApplication()).catalogDao())
        cache.deletePlaylist(playlist.id)
        val kinds = listOf(
            Triple("movie", R.id.nav_movies, 1),
            Triple("live", R.id.nav_live, 2),
        )
        kinds.forEach { (kind, _, _) ->
            cache.saveCategories(playlist.id, kind, listOf(XtreamCategory("test", "Test")))
            cache.saveItems(
                playlist.id,
                kind,
                null,
                (0 until 60).map { index ->
                    searchItem("$kind-$index", "$kind $index").copy(
                        extension = if (kind == "live") "ts" else "mp4",
                        providerOrder = index,
                        rating = "8.0".takeIf { index == 32 },
                    )
                },
            )
            testStore.markCatalogRefreshed(playlist.id, kind, null)
        }
        testStore.markCatalogRefreshed(playlist.id, "series", null)

        val grid = activity.findViewById<RecyclerView>(R.id.content_grid)
        val adapter = grid.adapter as CatalogAdapter
        val options = MainActivity::class.java.getDeclaredMethod("cardOptions", CatalogCard::class.java).apply {
            isAccessible = true
        }

        kinds.forEach { (kind, destination, favouriteAction) ->
            activity.findViewById<View>(destination).performClick()
            awaitCategoryAdapter("$kind list did not load") {
                adapter.currentItems.size == 60 && adapter.currentItems.all { it.kind == kind }
            }
            val originalIds = adapter.currentItems.map(CatalogCard::id)
            val targets = adapter.currentItems.subList(32, 36).toList()

            targets.forEach { card ->
                options.invoke(activity, card)
                val dialog = ShadowAlertDialog.getLatestAlertDialog() as AlertDialog
                requireNotNull(dialog.listView.onItemClickListener)
                    .onItemClick(dialog.listView, null, favouriteAction, favouriteAction.toLong())
                shadowOf(Looper.getMainLooper()).idle()
            }

            awaitCategoryAdapter("$kind favourite diffs did not commit") {
                adapter.currentItems.filter { it.id in targets.map(CatalogCard::id) }.all { it.badge == "★" }
            }
            assertEquals(originalIds, adapter.currentItems.map(CatalogCard::id))
            assertTrue(targets.all { "$kind:${it.id}" in testStore.favorites(playlist.id) })

            options.invoke(activity, targets.first())
            val removeDialog = ShadowAlertDialog.getLatestAlertDialog() as AlertDialog
            requireNotNull(removeDialog.listView.onItemClickListener)
                .onItemClick(removeDialog.listView, null, favouriteAction, favouriteAction.toLong())
            shadowOf(Looper.getMainLooper()).idle()
            awaitCategoryAdapter("$kind unfavourite did not commit") {
                adapter.currentItems.first { it.id == targets.first().id }.badge != "★"
            }
            assertEquals(originalIds, adapter.currentItems.map(CatalogCard::id))
            assertEquals("★ 8.0", adapter.currentItems.first { it.id == targets.first().id }.badge)
            assertFalse("$kind:${targets.first().id}" in testStore.favorites(playlist.id))
        }
    }

    @Test
    fun mobileBackReturnsFromSectionThenConfirmsExitAtHome() {
        activity.findViewById<View>(R.id.nav_live).performClick()

        activity.onBackPressedDispatcher.onBackPressed()

        assertTrue(activity.findViewById<View>(R.id.nav_home).isSelected)
        assertFalse(activity.isFinishing)

        activity.onBackPressedDispatcher.onBackPressed()
        val dialog = ShadowAlertDialog.getLatestAlertDialog() as AlertDialog
        assertEquals("Exit Crown Media?", shadowOf(dialog).title.toString())
        assertEquals("Cancel", dialog.getButton(AlertDialog.BUTTON_NEGATIVE).text.toString())
        assertFalse(activity.isFinishing)
    }

    @Test
    fun searchAndCategoryRowsHaveIndependentVerticalSpace() {
        val density = activity.resources.displayMetrics.density
        val categoryBar = activity.findViewById<ViewGroup>(R.id.category_bar)
        val categorySearch = activity.findViewById<EditText>(R.id.category_search_box)
        val categoryStrip = activity.findViewById<ViewGroup>(R.id.category_strip)
        val menu = activity.findViewById<View>(R.id.category_menu_button)
        val categories = activity.findViewById<RecyclerView>(R.id.category_list)
        val state = activity.findViewById<View>(R.id.state_panel)

        assertEquals((4 * density).toInt(), (categoryBar.layoutParams as ViewGroup.MarginLayoutParams).topMargin)
        assertEquals((104 * density).toInt(), categoryBar.layoutParams.height)
        assertEquals(categoryBar, categorySearch.parent)
        assertEquals(categoryBar, categoryStrip.parent)
        assertEquals(categoryStrip, menu.parent)
        assertEquals(categoryStrip, categories.parent)
        assertEquals(0, categoryBar.indexOfChild(categorySearch))
        assertEquals(1, categoryBar.indexOfChild(categoryStrip))
        assertEquals(0, categoryStrip.indexOfChild(menu))
        assertEquals(1, categoryStrip.indexOfChild(categories))
        assertEquals(RecyclerView.HORIZONTAL, (categories.layoutManager as LinearLayoutManager).orientation)
        assertEquals(R.id.category_bar, (state.layoutParams as ConstraintLayout.LayoutParams).topToBottom)
    }

    @Test
    fun mobileCategoryButtonsUseCompactContentBasedSizing() {
        val density = activity.resources.displayMetrics.density
        val category = activity.layoutInflater.inflate(R.layout.item_category, FrameLayout(activity), false) as ViewGroup
        val name = category.findViewById<TextView>(R.id.category_name)
        val actions = category.findViewById<View>(R.id.category_actions)
        val menu = activity.findViewById<View>(R.id.category_menu_button)

        assertEquals(ViewGroup.LayoutParams.WRAP_CONTENT, category.layoutParams.width)
        assertEquals(0, category.minimumWidth)
        assertEquals((12 * density).toInt(), name.paddingStart)
        assertEquals((12 * density).toInt(), name.paddingEnd)
        assertEquals((48 * density).toInt(), actions.layoutParams.width)
        assertEquals((48 * density).toInt(), menu.layoutParams.width)
        assertEquals((48 * density).toInt(), activity.findViewById<View>(R.id.category_list).layoutParams.height)
    }

    @Test
    fun phoneLiveStartsWithThirdCategoryChannels() = verifyLiveDefault()

    @Test
    @Config(qualifiers = "sw700dp-port")
    fun tabletLiveStartsWithThirdCategoryChannels() = verifyLiveDefault()

    private fun verifyLiveDefault() = runBlocking {
        val playlist = requireNotNull(testStore.selected())
        val cache = CatalogCache(CrownDatabase.get(RuntimeEnvironment.getApplication()).catalogDao())
        cache.saveCategories(playlist.id, "live", listOf(XtreamCategory("41", "Regional"), XtreamCategory("99", "World")))
        cache.saveItems(playlist.id, "live", null, listOf(
            searchItem("1", "Local news").copy(categoryId = "41"),
            searchItem("2", "International").copy(categoryId = "99"),
        ))
        testStore.markCatalogRefreshed(playlist.id, "live", null)
        testStore.markCatalogRefreshed(playlist.id, "live", "41")
        activity.findViewById<View>(R.id.nav_live).performClick()
        val adapter = activity.findViewById<RecyclerView>(R.id.content_grid).adapter as CatalogAdapter
        awaitCategoryAdapter("Expected only the third category's channels") {
            adapter.currentItems.map { it.title } == listOf("Local news")
        }
    }

    @Test
    @Config(qualifiers = "sw700dp-port")
    fun tabletCategoryNavigationIsCompactAndReusesScopedSearch() {
        val playlist = requireNotNull(testStore.selected())
        runBlocking {
            val cache = CatalogCache(CrownDatabase.get(RuntimeEnvironment.getApplication()).catalogDao())
            cache.saveCategories(
                playlist.id,
                "live",
                listOf(XtreamCategory("sports", "UK Sports"), XtreamCategory("news", "Sky News")),
            )
            testStore.markCatalogRefreshed(playlist.id, "live", null)
        }
        activity.findViewById<View>(R.id.nav_live).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val categories = activity.findViewById<RecyclerView>(R.id.category_list)
        categories.measure(
            View.MeasureSpec.makeMeasureSpec(700, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(48, View.MeasureSpec.EXACTLY),
        )
        categories.layout(0, 0, 700, 48)
        shadowOf(Looper.getMainLooper()).idle()

        val input = activity.findViewById<EditText>(R.id.category_search_box)
        assertTrue(input.isShown)
        assertEquals((44 * activity.resources.displayMetrics.density).toInt(), input.layoutParams.height)
        assertFalse(activity.findViewById<EditText>(R.id.search_box).hasFocus())
        input.setText("news")
        shadowOf(Looper.getMainLooper()).idle()
        val adapter = categories.adapter as CategoryAdapter
        awaitCategoryAdapter("tablet count=${adapter.itemCount}") {
            adapter.positionOf("news") >= 0 && adapter.positionOf("sports") == -1
        }
        assertTrue(adapter.positionOf("news") >= 0)
        assertEquals(-1, adapter.positionOf("sports"))
        val actions = activity.findViewById<LinearLayout>(R.id.live_channel_actions)
        assertEquals(LinearLayout.VERTICAL, actions.orientation)
        listOf(R.id.live_channel_play, R.id.live_channel_favourite, R.id.live_channel_group).forEach { id ->
            val params = activity.findViewById<Button>(id).layoutParams as LinearLayout.LayoutParams
            assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, params.width)
            assertEquals((44 * activity.resources.displayMetrics.density).toInt(), params.height)
            assertEquals(0f, params.weight, 0f)
        }
    }

    @Test
    fun phoneCategorySearchFiltersLiveMoviesAndSeriesWithoutChangingMainSearch() = runBlocking {
        val playlist = requireNotNull(testStore.selected())
        val cache = CatalogCache(CrownDatabase.get(RuntimeEnvironment.getApplication()).catalogDao())
        listOf("live", "movie", "series").forEach { kind ->
            cache.saveCategories(
                playlist.id,
                kind,
                listOf(XtreamCategory("$kind-sports", "Sports"), XtreamCategory("$kind-sky", "Sky $kind")),
            )
            testStore.markCatalogRefreshed(playlist.id, kind, null)
        }
        val destinations = listOf(R.id.nav_live, R.id.nav_movies, R.id.nav_series)
        val categorySearch = activity.findViewById<EditText>(R.id.category_search_box)
        val mainSearch = activity.findViewById<EditText>(R.id.search_box)
        val adapter = activity.findViewById<RecyclerView>(R.id.category_list).adapter as CategoryAdapter

        destinations.zip(listOf("live", "movie", "series")).forEach { (destination, kind) ->
            activity.findViewById<View>(destination).performClick()
            shadowOf(Looper.getMainLooper()).idle()
            assertTrue(categorySearch.isShown)
            awaitCategoryAdapter("$kind categories did not load") {
                adapter.positionOf("$kind-sports") >= 0 && adapter.positionOf("$kind-sky") >= 0
            }
            categorySearch.setText("sky")
            awaitCategoryAdapter("$kind filter was not applied") {
                adapter.positionOf("$kind-sky") >= 0 && adapter.positionOf("$kind-sports") == -1
            }
            assertEquals("", mainSearch.text.toString())
            categorySearch.text.clear()
            awaitCategoryAdapter("$kind original order was not restored") {
                adapter.positionOf("$kind-sports") in 0 until adapter.positionOf("$kind-sky")
            }
        }
    }

    @Test
    fun mobileNavigationShowsNoPlaceholderBeforeCountsAreReady() {
        assertEquals("Live", activity.findViewById<TextView>(R.id.nav_live).text.toString())
        assertEquals("Movies", activity.findViewById<TextView>(R.id.nav_movies).text.toString())
        assertEquals("Series", activity.findViewById<TextView>(R.id.nav_series).text.toString())
    }

    @Test
    @Config(sdk = [28], qualifiers = "land")
    fun compactHeaderAndNavigationRemainVisibleInMobileLandscape() {
        val density = activity.resources.displayMetrics.density
        val logo = activity.findViewById<ImageView>(R.id.brand_logo)

        assertEquals(Configuration.ORIENTATION_LANDSCAPE, activity.resources.configuration.orientation)
        assertEquals((44 * density).toInt(), logo.layoutParams.height)
        assertTrue(logo.isShown)
        assertTrue(activity.findViewById<View>(R.id.side_nav).isShown)
        assertTrue(activity.findViewById<View>(R.id.content_grid).isShown)
    }

    private fun awaitCategoryAdapter(message: String, condition: () -> Boolean) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
        while (!condition() && System.nanoTime() < deadline) {
            Thread.sleep(10)
            shadowOf(Looper.getMainLooper()).idle()
        }
        assertTrue(message, condition())
    }

    private class FakeSecureStore : CrownSecureStore {
        private val strings = mutableMapOf<String, String?>()
        private val sets = mutableMapOf<String, Set<String>>()
        override fun getString(key: String, fallback: String?): String? = strings[key] ?: fallback
        override fun putString(key: String, value: String?) { strings[key] = value }
        override fun getStringSet(key: String): Set<String> = sets[key].orEmpty()
        override fun putStringSet(key: String, value: Set<String>) { sets[key] = value }
    }

    private fun searchItem(id: String, title: String) = XtreamItem(
        id = id,
        categoryId = "test",
        name = title,
        imageUrl = null,
        rating = null,
        addedEpochSeconds = null,
        extension = "mp4",
        epgChannelId = null,
        catchUp = false,
        catchUpDays = 0,
    )

    private fun findEditText(view: View): EditText? {
        if (view is EditText) return view
        if (view !is ViewGroup) return null
        return (0 until view.childCount).firstNotNullOfOrNull { findEditText(view.getChildAt(it)) }
    }
}
