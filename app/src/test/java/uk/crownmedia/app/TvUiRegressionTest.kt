package uk.crownmedia.app

import android.app.UiModeManager
import android.app.AlertDialog
import android.content.Context
import android.content.res.Configuration
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.text.TextUtils
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.constraintlayout.widget.ConstraintSet
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.textfield.MaterialAutoCompleteTextView
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.materialswitch.MaterialSwitch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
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
import uk.crownmedia.core.database.CrownDatabase
import uk.crownmedia.core.model.ProviderCredentials
import uk.crownmedia.data.xtream.XtreamEpisode
import uk.crownmedia.data.xtream.XtreamItem
import uk.crownmedia.data.xtream.XtreamCategory
import uk.crownmedia.data.xtream.XtreamSeriesDetails
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], qualifiers = "w960dp-h540dp-television-xhdpi")
class TvUiRegressionTest {
    private lateinit var activity: MainActivity
    private lateinit var testStore: AppStore

    @Before
    fun setUp() {
        setTelevisionMode()
        LayoutSelection(RuntimeEnvironment.getApplication()).select(AppLayout.TELEVISION)
        testStore = AppStore(FakeSecureStore()).apply {
            save(
                "TV test",
                ProviderCredentials("http://example.invalid", "user", "password"),
                null,
                "ACTIVE",
                0,
                1,
                allowedFormats = listOf("ts", "m3u8"),
            )
        }
        MainActivity.storeFactory = { testStore }
        activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
    }

    @After
    fun tearDown() {
        if (::activity.isInitialized) activity.finish()
        LayoutSelection(RuntimeEnvironment.getApplication()).clear()
        MainActivity.storeFactory = ::AppStore
    }

    @Test
    fun homeUsesBalancedThreeColumnCompositionAndPersistentSelection() {
        val grid = activity.findViewById<RecyclerView>(R.id.content_grid)
        val sideNav = activity.findViewById<View>(R.id.side_nav)

        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(3, (grid.layoutManager as GridLayoutManager).spanCount)
        assertEquals(9, grid.adapter?.itemCount)
        assertTrue(activity.findViewById<View>(R.id.nav_home).isSelected)
        assertEquals(dp(72), sideNav.layoutParams.width)
        assertTrue(grid.hasFocus())
        assertFalse(activity.findViewById<View>(R.id.nav_home).hasFocus())
        assertEquals(View.GONE, activity.findViewById<View>(R.id.action_reload).visibility)
        assertEquals(View.GONE, activity.findViewById<View>(R.id.action_playlist).visibility)
    }

    @Test
    fun compactLongTitlesMarqueeOnlyWhileTheirTvItemIsFocused() {
        val title = TextView(activity).apply {
            text = "VIP UK SPORTS DOLBY AUDIO 4K ULTRA HIGH DEFINITION"
            maxLines = 1
        }

        title.showFocusedMarquee(false)
        assertFalse(title.isSelected)
        assertEquals(TextUtils.TruncateAt.END, title.ellipsize)

        title.showFocusedMarquee(true)
        assertTrue(title.isSelected)
        assertEquals(TextUtils.TruncateAt.MARQUEE, title.ellipsize)
        assertEquals(-1, title.marqueeRepeatLimit)

        title.showFocusedMarquee(false)
        assertFalse(title.isSelected)
        assertEquals(TextUtils.TruncateAt.END, title.ellipsize)
    }

    @Test
    fun fullScreenLaunchReleasesLivePreviewBeforeThePlayerActivityStarts() {
        val controller = MainActivity::class.java.getDeclaredField("inlinePreviewController").apply {
            isAccessible = true
        }.get(activity)
        val host = activity.findViewById<uk.crownmedia.player.InlineLivePreviewView>(R.id.live_channel_preview)
        controller.javaClass.getDeclaredMethod(
            "start",
            uk.crownmedia.player.InlineLivePreviewView::class.java,
            String::class.java,
            Boolean::class.javaPrimitiveType,
        ).apply { isAccessible = true }.invoke(controller, host, "http://127.0.0.1/live.ts", true)
        val playerField = controller.javaClass.getDeclaredField("player").apply { isAccessible = true }
        assertNotNull(playerField.get(controller))

        MainActivity::class.java.getDeclaredMethod(
            "play",
            CatalogCard::class.java,
            Boolean::class.javaPrimitiveType,
        ).apply { isAccessible = true }.invoke(
            activity,
            CatalogCard("42", "live", "Stress channel", null, ""),
            true,
        )

        assertNull(playerField.get(controller))
        assertNotNull(shadowOf(activity).nextStartedActivityForResult)
    }

    @Test
    fun homeUsesDedicatedCategoryIconsInExistingTileOrder() {
        val grid = activity.findViewById<RecyclerView>(R.id.content_grid)
        val adapter = activity.findViewById<RecyclerView>(R.id.content_grid).adapter as CatalogAdapter

        assertEquals(
            listOf(
                R.drawable.home_live_icon,
                R.drawable.home_movies_icon,
                R.drawable.home_series_icon,
                R.drawable.home_epg_icon,
                R.drawable.home_favorites_icon,
                R.drawable.home_catch_up_icon,
                R.drawable.home_account_icon,
                R.drawable.home_reload_icon,
                R.drawable.home_playlist_icon,
            ),
            adapter.currentItems.map { it.localArtwork },
        )
        shadowOf(Looper.getMainLooper()).idle()
        val artwork = requireNotNull(grid.findViewHolderForAdapterPosition(0)?.itemView)
            .findViewById<ImageView>(R.id.artwork)
        assertEquals(ImageView.ScaleType.FIT_CENTER, artwork.scaleType)
        assertTrue(artwork.paddingStart > 0)
    }

    @Test
    fun rapidFavouriteRowDiffsPreserveTvFocusAndListIdentity() {
        val grid = activity.findViewById<RecyclerView>(R.id.content_grid)
        val adapter = grid.adapter as CatalogAdapter
        val cards = (0 until 40).map { index ->
            CatalogCard("movie-$index", "movie", "Movie $index", null, "MOVIE")
        }
        adapter.submit(cards)
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
        while (adapter.currentItems.size != cards.size && System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idleFor(25, TimeUnit.MILLISECONDS)
        }
        grid.measure(
            View.MeasureSpec.makeMeasureSpec(dp(720), View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(dp(420), View.MeasureSpec.EXACTLY),
        )
        grid.layout(0, 0, dp(720), dp(420))
        (grid.layoutManager as GridLayoutManager).scrollToPositionWithOffset(24, dp(12))
        shadowOf(Looper.getMainLooper()).idle()
        val focused = requireNotNull(grid.findViewHolderForAdapterPosition(24)?.itemView)
        assertTrue(focused.requestFocus())
        val focusedId = adapter.currentItems[24].id
        val firstVisible = (grid.layoutManager as GridLayoutManager).findFirstVisibleItemPosition()

        (24..27).forEach { position ->
            adapter.updateItem("movie", "movie-$position") { it.copy(badge = "★") }
        }
        val updateDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
        while (adapter.currentItems.slice(24..27).any { it.badge != "★" } && System.nanoTime() < updateDeadline) {
            shadowOf(Looper.getMainLooper()).idleFor(25, TimeUnit.MILLISECONDS)
        }

        assertEquals(cards.map(CatalogCard::id), adapter.currentItems.map(CatalogCard::id))
        assertEquals(focusedId, adapter.itemAt(grid.getChildAdapterPosition(grid.focusedChild))?.id)
        assertEquals(firstVisible, (grid.layoutManager as GridLayoutManager).findFirstVisibleItemPosition())
        assertTrue(grid.focusedChild?.hasFocus() == true)
    }

    @Test
    fun launcherForegroundCompensatesForBrandAssetsTransparentSafeMargin() {
        val foreground = requireNotNull(ContextCompat.getDrawable(activity, R.drawable.ic_launcher_foreground))
        val legacyBrand = requireNotNull(ContextCompat.getDrawable(activity, R.drawable.crown_media_brand))

        assertEquals(820, foreground.intrinsicWidth)
        assertEquals(820, foreground.intrinsicHeight)
        assertEquals(820, legacyBrand.intrinsicWidth)
        assertEquals(820, legacyBrand.intrinsicHeight)
    }

    @Test
    fun liveCategoryOpensCompactChannelRailAndBackRestoresCategoryHierarchy() = runBlocking {
        val playlist = requireNotNull(testStore.selected())
        val cache = CatalogCache(CrownDatabase.get(RuntimeEnvironment.getApplication()).catalogDao())
        cache.deletePlaylist(playlist.id)
        cache.saveCategories(playlist.id, "live", listOf(XtreamCategory("sports", "Sports")))
        cache.saveItems(
            playlist.id,
            "live",
            null,
            listOf(searchItem("401", "Sky Sports Main Event").copy(categoryId = "sports", extension = "ts", providerOrder = 401)),
        )
        testStore.markCatalogRefreshed(playlist.id, "live", null)
        testStore.markCatalogRefreshed(playlist.id, "live", "sports")

        activity.findViewById<View>(R.id.nav_live).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        activity.findViewById<View>(R.id.nav_live).requestFocus()
        shadowOf(Looper.getMainLooper()).idleFor(250, TimeUnit.MILLISECONDS)
        MainActivity::class.java.getDeclaredMethod("selectCategory", XtreamCategory::class.java).apply {
            isAccessible = true
            invoke(activity, XtreamCategory("sports", "Sports"))
        }
        val grid = activity.findViewById<RecyclerView>(R.id.content_grid)
        waitForTitles(grid, setOf("Sky Sports Main Event"))
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.live_channel_details).visibility)
        assertNotNull(activity.findViewById<ImageView>(R.id.live_channel_logo))
        assertEquals(4, activity.findViewById<TextView>(R.id.live_channel_epg).maxLines)
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.side_nav).visibility)
        assertEquals(dp(72), activity.findViewById<View>(R.id.side_nav).layoutParams.width)
        assertEquals(1, (grid.layoutManager as GridLayoutManager).spanCount)
        val categoryBar = activity.findViewById<View>(R.id.category_bar)
        val browserParams = categoryBar.layoutParams as ConstraintLayout.LayoutParams
        assertEquals(R.id.side_nav, browserParams.startToEnd)
        assertTrue(activity.findViewById<TextView>(R.id.live_channel_title).text.toString().startsWith("401  |"))
        val channel = requireNotNull(grid.findViewHolderForAdapterPosition(0)?.itemView)
        assertEquals(View.GONE, (channel.findViewById<ImageView>(R.id.artwork).parent as View).visibility)

        val categories = activity.findViewById<RecyclerView>(R.id.category_list)
        activity.onBackPressedDispatcher.onBackPressed()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(View.GONE, activity.findViewById<View>(R.id.live_channel_details).visibility)
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.side_nav).visibility)
        assertEquals(dp(72), activity.findViewById<View>(R.id.side_nav).layoutParams.width)
        assertFalse(activity.findViewById<View>(R.id.side_nav).hasFocus())
        assertTrue(categories.hasFocus())
        val restoredParams = categoryBar.layoutParams as ConstraintLayout.LayoutParams
        assertEquals(R.id.side_nav, restoredParams.startToEnd)
        assertTrue((categories.adapter as CategoryAdapter).positionOf("sports") >= 0)

        MainActivity::class.java.getDeclaredMethod("selectCategory", XtreamCategory::class.java).apply {
            isAccessible = true
            invoke(activity, XtreamCategory("sports", "Sports"))
        }
        waitForTitles(grid, setOf("Sky Sports Main Event"))
        val selectedCategory = requireNotNull(categories.findViewHolderForAdapterPosition(1)).itemView
        selectedCategory.requestFocus()
        assertTrue(selectedCategory.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT)))
        shadowOf(Looper.getMainLooper()).idleFor(250, TimeUnit.MILLISECONDS)
        assertTrue(activity.findViewById<View>(R.id.nav_live).hasFocus())
        assertEquals(View.GONE, activity.findViewById<View>(R.id.live_channel_details).visibility)
        assertTrue(activity.findViewById<View>(R.id.side_nav).layoutParams.width > dp(72))
    }

    @Test
    fun liveBrowserDpadReachesTopSearchCategoriesChannelsAndEveryAction() = runBlocking {
        val playlist = requireNotNull(testStore.selected())
        val cache = CatalogCache(CrownDatabase.get(RuntimeEnvironment.getApplication()).catalogDao())
        cache.deletePlaylist(playlist.id)
        cache.saveCategories(playlist.id, "live", listOf(XtreamCategory("sports", "Sports")))
        cache.saveItems(
            playlist.id,
            "live",
            null,
            listOf(
                searchItem("401", "Sky Sports Main Event").copy(categoryId = "sports", providerOrder = 401),
                searchItem("402", "Sky Sports Football").copy(categoryId = "sports", providerOrder = 402),
            ),
        )
        testStore.markCatalogRefreshed(playlist.id, "live", null)
        testStore.markCatalogRefreshed(playlist.id, "live", "sports")
        activity.findViewById<View>(R.id.nav_live).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        MainActivity::class.java.getDeclaredMethod("selectCategory", XtreamCategory::class.java).apply {
            isAccessible = true
            invoke(activity, XtreamCategory("sports", "Sports"))
        }

        val grid = activity.findViewById<RecyclerView>(R.id.content_grid)
        val categories = activity.findViewById<RecyclerView>(R.id.category_list)
        val search = activity.findViewById<EditText>(R.id.search_box)
        val categorySearch = activity.findViewById<EditText>(R.id.category_search_box)
        val previewAudio = activity.findViewById<Button>(R.id.live_preview_audio_toggle)
        val play = activity.findViewById<Button>(R.id.live_channel_play)
        val favourite = activity.findViewById<Button>(R.id.live_channel_favourite)
        val group = activity.findViewById<Button>(R.id.live_channel_group)
        waitForTitles(grid, setOf("Sky Sports Main Event", "Sky Sports Football"))
        val channel = requireNotNull(grid.findViewHolderForAdapterPosition(0)?.itemView)

        channel.requestFocus()
        assertTrue(channel.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        assertTrue(search.hasFocus())
        assertTrue(search.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        assertTrue(categorySearch.hasFocus())
        assertTrue(categorySearch.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        val firstJump = activity.findViewById<View>(R.id.category_first)
        assertTrue(firstJump.hasFocus())
        assertTrue(firstJump.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        assertTrue(categories.hasFocus())
        assertTrue(requireNotNull(categories.focusedChild).dispatchKeyEvent(
            KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT),
        ))
        assertTrue(grid.hasFocus())

        assertTrue(requireNotNull(grid.focusedChild).dispatchKeyEvent(
            KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT),
        ))
        assertTrue(previewAudio.hasFocus())
        assertEquals(activity.getString(R.string.unmute), previewAudio.text.toString())
        assertEquals(activity.getString(R.string.unmute_live_preview), previewAudio.contentDescription)
        assertTrue(previewAudio.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)))
        assertTrue(previewAudio.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER)))
        assertTrue(previewAudio.hasFocus())
        assertTrue(previewAudio.isSelected)
        assertEquals(activity.getString(R.string.mute), previewAudio.text.toString())
        assertTrue(activity.findViewById<TextView>(R.id.live_channel_status).text.toString().startsWith("Preview audio on"))

        // A preview timeout/error used to disable the focused button. Android then reassigned
        // focus to the first primary-nav item, so the matching remote key-up could open Home.
        val controller = MainActivity::class.java.getDeclaredField("inlinePreviewController").apply {
            isAccessible = true
        }.get(activity)
        val ended = controller.javaClass.getDeclaredField("onPreviewEnded").apply { isAccessible = true }
            .get(controller) as Function0<*>
        ended.invoke()
        assertTrue(previewAudio.isEnabled)
        assertTrue(previewAudio.hasFocus())
        assertTrue(activity.findViewById<View>(R.id.nav_live).isSelected)
        assertFalse(activity.findViewById<View>(R.id.nav_home).isSelected)
        assertTrue(previewAudio.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER)))
        assertTrue(previewAudio.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER)))
        assertTrue(previewAudio.hasFocus())
        assertTrue(activity.findViewById<View>(R.id.nav_live).isSelected)

        assertTrue(previewAudio.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)))
        assertTrue(play.hasFocus())
        val verticalActions = activity.findViewById<LinearLayout>(R.id.live_channel_actions).orientation == LinearLayout.VERTICAL
        val forwardActionKey = if (verticalActions) KeyEvent.KEYCODE_DPAD_DOWN else KeyEvent.KEYCODE_DPAD_RIGHT
        val backwardActionKey = if (verticalActions) KeyEvent.KEYCODE_DPAD_UP else KeyEvent.KEYCODE_DPAD_LEFT
        assertTrue(play.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, forwardActionKey)))
        assertTrue(favourite.hasFocus())
        assertTrue(favourite.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, forwardActionKey)))
        assertTrue(group.hasFocus())
        assertTrue(group.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, backwardActionKey)))
        assertTrue(favourite.hasFocus())
        assertTrue(favourite.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, backwardActionKey)))
        assertTrue(play.hasFocus())
        assertTrue(play.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT)))
        assertTrue(previewAudio.hasFocus())
        assertTrue(previewAudio.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_LEFT)))
        assertTrue(grid.hasFocus())
        assertTrue(requireNotNull(grid.focusedChild).dispatchKeyEvent(
            KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN),
        ))
        assertEquals(activity.getString(R.string.unmute), previewAudio.text.toString())
        assertFalse(previewAudio.isSelected)
        assertTrue(activity.findViewById<TextView>(R.id.live_channel_status).text.toString().startsWith("Muted preview"))

        val firstCategory = requireNotNull(categories.findViewHolderForAdapterPosition(0)?.itemView)
        firstCategory.requestFocus()
        assertTrue(firstCategory.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        val last = activity.findViewById<View>(R.id.category_last)
        assertTrue(last.hasFocus())
        assertTrue(last.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        assertTrue(categorySearch.hasFocus())
        assertTrue(categorySearch.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        assertTrue(search.hasFocus())
    }

    @Test
    fun tvPrimaryRailStaysInOrderAcrossCatalogsAndHome() {
        val ids = listOf(R.id.nav_home, R.id.nav_live, R.id.nav_movies, R.id.nav_series,
            R.id.nav_search, R.id.nav_account, R.id.nav_settings, R.id.nav_exit)
        val footer = activity.findViewById<TextView>(R.id.home_footer)
        assertTrue(footer.isShown)
        assertTrue(footer.text.contains("+44 7988 564313"))
        assertTrue(footer.text.contains("© 2027 Crown Media. All rights reserved."))
        assertFalse(footer.isFocusable)
        ids.take(4).forEach { section ->
            activity.findViewById<View>(section).performClick()
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(section == R.id.nav_home, footer.isShown)
            assertTrue(activity.findViewById<View>(ids.first()).requestFocus())
            fun move(code: Int, expected: Int) {
                val rail = activity.findViewById<View>(R.id.side_nav)
                assertTrue(requireNotNull(rail.findFocus()).dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code)))
                assertTrue(activity.findViewById<View>(expected).hasFocus())
            }
            (ids.drop(1) + ids.last()).forEach { move(KeyEvent.KEYCODE_DPAD_DOWN, it) }
            (ids.reversed().drop(1) + ids.first()).forEach { move(KeyEvent.KEYCODE_DPAD_UP, it) }
        }
    }

    @Test
    fun tvCategoryJumpsFocusBothEndsAndKeepSelection() = runBlocking {
        val playlist = requireNotNull(testStore.selected())
        val cache = CatalogCache(CrownDatabase.get(RuntimeEnvironment.getApplication()).catalogDao())
        cache.deletePlaylist(playlist.id)
        val list = activity.findViewById<RecyclerView>(R.id.category_list)
        val adapter = list.adapter as CategoryAdapter
        fun press(code: Int) {
            val view = requireNotNull(activity.findViewById<View>(R.id.category_bar).findFocus())
            assertTrue(view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code)))
            view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
            shadowOf(Looper.getMainLooper()).idleFor(100, TimeUnit.MILLISECONDS)
        }
        for ((nav, kind) in listOf(R.id.nav_live to "live", R.id.nav_movies to "movie", R.id.nav_series to "series")) {
            val values = (1..40).map { XtreamCategory("$kind-$it", "Category $it") }
            cache.saveCategories(playlist.id, kind, values)
            cache.saveItems(playlist.id, kind, null, values.mapIndexed { index, category ->
                searchItem("$index", "Test $index").copy(categoryId = category.id)
            })
            testStore.markCatalogRefreshed(playlist.id, kind, null)
            activity.findViewById<View>(nav).performClick()
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (adapter.positionOf(values.last().id) < 0 && System.nanoTime() < deadline) {
                shadowOf(Looper.getMainLooper()).idleFor(50, TimeUnit.MILLISECONDS)
            }
            shadowOf(Looper.getMainLooper()).idleFor(200, TimeUnit.MILLISECONDS)
            assertTrue(adapter.itemCount >= 40)
            assertFalse(activity.findViewById<TextView>(R.id.screen_subtitle).text.contains("Hold OK"))
            val first = requireNotNull(list.findViewHolderForAdapterPosition(0)?.itemView)
            assertTrue(first.requestFocus())
            press(KeyEvent.KEYCODE_DPAD_UP)
            assertTrue(activity.findViewById<View>(R.id.category_last).hasFocus())
            press(KeyEvent.KEYCODE_DPAD_CENTER)
            assertEquals(adapter.itemCount - 1, list.getChildAdapterPosition(requireNotNull(list.focusedChild)))
            press(KeyEvent.KEYCODE_DPAD_UP)
            assertEquals(adapter.itemCount - 2, list.getChildAdapterPosition(requireNotNull(list.focusedChild)))
            press(KeyEvent.KEYCODE_DPAD_DOWN)
            press(KeyEvent.KEYCODE_DPAD_DOWN)
            assertTrue(activity.findViewById<View>(R.id.category_first).hasFocus())
            press(KeyEvent.KEYCODE_DPAD_CENTER)
            assertEquals(0, list.getChildAdapterPosition(requireNotNull(list.focusedChild)))
            val selected = if (kind == "live") 2 else 0
            assertTrue(requireNotNull(list.findViewHolderForAdapterPosition(selected)).itemView.isSelected)
            press(KeyEvent.KEYCODE_DPAD_DOWN)
            assertEquals(1, list.getChildAdapterPosition(requireNotNull(list.focusedChild)))
        }
    }

    @Test
    fun coldLiveRequestsOnlyTheThirdDisplayedCategory() {
        val server = java.net.ServerSocket(0, 4, java.net.InetAddress.getByName("127.0.0.1"))
        val channelRequests = java.util.concurrent.CopyOnWriteArrayList<String>()
        fun reply(query: String): String =
            when {
                "action=get_live_categories" in query ->
                    """[{"category_id":"0","category_name":"All Channels"},{"category_id":"52","category_name":"Regional"},{"category_id":"71","category_name":"Music"}]"""
                "action=get_live_streams" in query -> {
                    channelRequests.add(query)
                    """[{"stream_id":42,"name":"Local channel","category_id":"52"}]"""
                }
                else -> "[]"
            }
        val worker = kotlin.concurrent.thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = try { server.accept() } catch (_: java.net.SocketException) { break }
                socket.use {
                    it.soTimeout = 3000
                    val input = it.getInputStream().bufferedReader()
                    val query = input.readLine().substringBefore(" HTTP/").substringAfter('?')
                    while (!input.readLine().isNullOrEmpty()) Unit
                    val body = reply(query).toByteArray()
                    val headers = "HTTP/1.1 200 OK\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n"
                    it.getOutputStream().write(headers.toByteArray() + body)
                }
            }
        }
        try {
            testStore.save("Cold", ProviderCredentials("http://127.0.0.1:${server.localPort}", "user", "pass"), null, "ACTIVE", 0, 1)
            activity.findViewById<View>(R.id.nav_live).performClick()
            val grid = activity.findViewById<RecyclerView>(R.id.content_grid)
            waitForTitles(grid, setOf("Local channel"))
            assertEquals(1, channelRequests.size)
            assertTrue("category_id=52" in channelRequests.single().split('&'))
            assertEquals("Local channel", (grid.adapter as CatalogAdapter).currentItems.single().title)
        } finally {
            server.close()
            worker.join(3000)
        }
    }

    @Test
    fun freshLiveUsesThirdVisibleRowAndRemembersExplicitAllUntilPlaylistChanges() = runBlocking {
        val playlist = requireNotNull(testStore.selected())
        val cache = CatalogCache(CrownDatabase.get(RuntimeEnvironment.getApplication()).catalogDao())
        val grid = activity.findViewById<RecyclerView>(R.id.content_grid)
        val list = activity.findViewById<RecyclerView>(R.id.category_list)
        suspend fun seed(id: String, first: String) {
            cache.saveCategories(id, "live", listOf(
                XtreamCategory("0", "All Channels"), XtreamCategory("hidden", "Hidden"),
                XtreamCategory("empty", "Empty"), XtreamCategory(first, "Local"), XtreamCategory("other", "Other"),
            ))
            testStore.setHiddenCategories(id, setOf("hidden"))
            cache.saveItems(id, "live", null, listOf(
                searchItem("11", first).copy(categoryId = first),
                searchItem("12", "Other").copy(categoryId = "other"),
            ))
            testStore.markCatalogRefreshed(id, "live", null)
            testStore.markCatalogRefreshed(id, "live", first)
        }
        fun enter(expected: Set<String>, selected: Int) {
            activity.findViewById<View>(R.id.nav_live).performClick()
            waitForTitles(grid, expected)
            shadowOf(Looper.getMainLooper()).idleFor(200, TimeUnit.MILLISECONDS)
            assertEquals(expected, (grid.adapter as CatalogAdapter).currentItems.map { it.title }.toSet())
            assertTrue(requireNotNull(list.findViewHolderForAdapterPosition(selected)).itemView.isSelected)
            val nav = activity.findViewById<View>(R.id.nav_live)
            assertTrue(nav.requestFocus())
            assertTrue(nav.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT)))
            assertEquals(selected, list.getChildAdapterPosition(requireNotNull(list.focusedChild)))
        }
        seed(playlist.id, "local-a")
        enter(setOf("local-a"), 2)
        requireNotNull(list.findViewHolderForAdapterPosition(0)).itemView.performClick()
        waitForTitles(grid, setOf("local-a", "Other"))
        activity.findViewById<View>(R.id.nav_home).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        enter(setOf("local-a", "Other"), 0)
        activity.findViewById<View>(R.id.nav_home).performClick()
        val second = testStore.save("Second", playlist.credentials, null, "ACTIVE", 0, 1)
        seed(second.id, "local-b")
        enter(setOf("local-b"), 2)
    }

    @Test
    fun tvMovieCloseAndBackRestoreScrolledCardRepeatedly() = runBlocking {
        val playlist = requireNotNull(testStore.selected())
        val cache = CatalogCache(CrownDatabase.get(RuntimeEnvironment.getApplication()).catalogDao())
        cache.deletePlaylist(playlist.id)
        val items = (1..40).map { searchItem("$it", "Movie $it") }
        cache.saveCategories(playlist.id, "movie", listOf(XtreamCategory("test", "Action")))
        cache.saveItems(playlist.id, "movie", null, items)
        testStore.markCatalogRefreshed(playlist.id, "movie", null)
        testStore.markCatalogRefreshed(playlist.id, "movie", "test")
        activity.findViewById<View>(R.id.nav_movies).performClick()
        val grid = activity.findViewById<RecyclerView>(R.id.content_grid)
        waitForTitles(grid, items.map { it.name }.toSet())
        val list = activity.findViewById<RecyclerView>(R.id.category_list)
        shadowOf(Looper.getMainLooper()).idleFor(150, TimeUnit.MILLISECONDS)
        val action = (list.adapter as CategoryAdapter).positionOf("test")
        requireNotNull(list.findViewHolderForAdapterPosition(action)).itemView.performClick()
        waitForTitles(grid, items.map { it.name }.toSet())
        shadowOf(Looper.getMainLooper()).idleFor(200, TimeUnit.MILLISECONDS)
        val manager = grid.layoutManager as GridLayoutManager
        manager.scrollToPositionWithOffset(24, dp(16))
        shadowOf(Looper.getMainLooper()).idle()
        val card = (grid.adapter as CatalogAdapter).currentItems[25]
        val movie = items.first { it.id == card.id }
        assertTrue(requireNotNull(manager.findViewByPosition(25)).requestFocus())
        shadowOf(Looper.getMainLooper()).idle()
        val top = requireNotNull(grid.focusedChild).top
        val loading = MainActivity::class.java.declaredMethods.single { it.name == "showState" }.apply { isAccessible = true }
        val show = MainActivity::class.java.declaredMethods.single { it.name == "showMovieDetails" }.apply { isAccessible = true }
        repeat(4) { attempt ->
            loading.invoke(activity, "Loading movie", card.title, true, false, "", false)
            show.invoke(activity, playlist, card, movie)
            shadowOf(Looper.getMainLooper()).idle()
            val dialog = ShadowAlertDialog.getLatestAlertDialog()
            if (attempt % 2 == 0) {
                dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
            } else {
                dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK))
                dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK))
            }
            shadowOf(Looper.getMainLooper()).idleFor(100, TimeUnit.MILLISECONDS)
            assertFalse(dialog.isShowing)
            assertEquals(25, grid.getChildAdapterPosition(requireNotNull(grid.focusedChild)))
            assertEquals(top, requireNotNull(grid.focusedChild).top)
            assertTrue(requireNotNull(list.findViewHolderForAdapterPosition(action)).itemView.isSelected)
        }
    }

    @Test
    fun categorySearchFiltersOnlyCategoriesAndLeavesLiveChannelSearchUntouched() = runBlocking {
        val playlist = requireNotNull(testStore.selected())
        val cache = CatalogCache(CrownDatabase.get(RuntimeEnvironment.getApplication()).catalogDao())
        cache.deletePlaylist(playlist.id)
        cache.saveCategories(
            playlist.id,
            "live",
            listOf(XtreamCategory("sports", "UK Sports"), XtreamCategory("news", "UK News")),
        )
        testStore.markCatalogRefreshed(playlist.id, "live", null)
        activity.findViewById<View>(R.id.nav_live).performClick()
        shadowOf(Looper.getMainLooper()).idle()

        val input = activity.findViewById<EditText>(R.id.category_search_box)
        input.requestFocus()
        assertTrue(input.hasFocus())
        val inputConnection = requireNotNull(input.onCreateInputConnection(EditorInfo()))
        assertTrue(inputConnection.commitText("sport", 1))
        val adapter = activity.findViewById<RecyclerView>(R.id.category_list).adapter as CategoryAdapter
        fun awaitCategories(condition: () -> Boolean) {
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
            while (!condition() && System.nanoTime() < deadline) {
                Thread.sleep(10)
                shadowOf(Looper.getMainLooper()).idle()
            }
            assertTrue(condition())
        }
        awaitCategories { adapter.positionOf("sports") >= 0 && adapter.positionOf("news") == -1 }
        assertTrue(adapter.positionOf("sports") >= 0)
        assertEquals(-1, adapter.positionOf("news"))
        assertEquals("", activity.findViewById<EditText>(R.id.search_box).text.toString())
        input.onEditorAction(EditorInfo.IME_ACTION_SEARCH)
        awaitCategories { adapter.positionOf("sports") >= 0 && adapter.positionOf("news") == -1 }
        assertEquals("sport", input.text.toString())

        input.text.clear()
        awaitCategories { adapter.positionOf("sports") in 0 until adapter.positionOf("news") }
        assertTrue(adapter.positionOf("sports") in 0 until adapter.positionOf("news"))
    }

    @Test
    fun categorySearchPersistsForItsSelectedContextThenResetsOnCategorySwitch() = runBlocking {
        val playlist = requireNotNull(testStore.selected())
        val cache = CatalogCache(CrownDatabase.get(RuntimeEnvironment.getApplication()).catalogDao())
        cache.deletePlaylist(playlist.id)
        cache.saveCategories(
            playlist.id,
            "live",
            listOf(XtreamCategory("sports", "UK Sports"), XtreamCategory("news", "UK News")),
        )
        testStore.markCatalogRefreshed(playlist.id, "live", null)
        activity.findViewById<View>(R.id.nav_live).performClick()
        shadowOf(Looper.getMainLooper()).idle()

        val input = activity.findViewById<EditText>(R.id.category_search_box)
        input.setText("uk")
        input.onEditorAction(EditorInfo.IME_ACTION_SEARCH)
        shadowOf(Looper.getMainLooper()).idle()
        val adapter = activity.findViewById<RecyclerView>(R.id.category_list).adapter as CategoryAdapter
        fun awaitCategories(condition: () -> Boolean) {
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
            while (!condition() && System.nanoTime() < deadline) {
                Thread.sleep(10)
                shadowOf(Looper.getMainLooper()).idle()
            }
            assertTrue(condition())
        }
        awaitCategories { adapter.positionOf("sports") >= 0 && adapter.positionOf("news") > adapter.positionOf("sports") }
        assertTrue(adapter.positionOf("sports") >= 0)
        assertTrue(adapter.positionOf("news") > adapter.positionOf("sports"))

        val selectCategory = MainActivity::class.java.getDeclaredMethod("selectCategory", XtreamCategory::class.java).apply {
            isAccessible = true
        }
        selectCategory.invoke(activity, XtreamCategory("sports", "UK Sports"))
        shadowOf(Looper.getMainLooper()).idle()
        MainActivity::class.java.getDeclaredMethod("closeLiveChannelBrowser").apply {
            isAccessible = true
            invoke(activity)
        }
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals("uk", input.text.toString())

        selectCategory.invoke(activity, XtreamCategory("news", "UK News"))
        shadowOf(Looper.getMainLooper()).idle()
        awaitCategories {
            input.text.isEmpty() &&
                adapter.positionOf("sports") >= 0 && adapter.positionOf("news") > adapter.positionOf("sports")
        }
        assertEquals("", input.text.toString())
        assertTrue(adapter.positionOf("sports") >= 0)
        assertTrue(adapter.positionOf("news") > adapter.positionOf("sports"))
    }

    @Test
    fun customGroupsLeadProviderCategoriesAndCreateDialogOwnsTvInputFocus() = runBlocking {
        val playlist = requireNotNull(testStore.selected())
        val cache = CatalogCache(CrownDatabase.get(RuntimeEnvironment.getApplication()).catalogDao())
        cache.deletePlaylist(playlist.id)
        cache.saveCategories(playlist.id, "live", listOf(XtreamCategory("sports", "Sports")))
        testStore.markCatalogRefreshed(playlist.id, "live", null)
        activity.findViewById<View>(R.id.nav_live).performClick()
        shadowOf(Looper.getMainLooper()).idle()

        val card = CatalogCard("401", "live", "Sky Sports Main Event", null, "")
        MainActivity::class.java.getDeclaredMethod("promptCreateChannelGroup", CatalogCard::class.java).apply {
            isAccessible = true
            invoke(activity, card)
        }
        val dialog = ShadowAlertDialog.getLatestAlertDialog() as AlertDialog
        val input = requireNotNull(dialog.window?.decorView?.let(::findEditText))
        shadowOf(Looper.getMainLooper()).idleFor(150, TimeUnit.MILLISECONDS)
        assertTrue(input.hasFocus())
        assertSame(input, dialog.currentFocus)
        assertEquals(dialog.getButton(AlertDialog.BUTTON_POSITIVE).id, input.nextFocusDownId)
        assertEquals(input.id, dialog.getButton(AlertDialog.BUTTON_POSITIVE).nextFocusUpId)
        val inputConnection = requireNotNull(input.onCreateInputConnection(EditorInfo()))
        assertTrue(inputConnection.commitText("My Sports", 1))
        input.onEditorAction(EditorInfo.IME_ACTION_DONE)
        shadowOf(Looper.getMainLooper()).idle()

        val adapter = activity.findViewById<RecyclerView>(R.id.category_list).adapter as CategoryAdapter
        val group = testStore.customChannelGroups(playlist.id).single()
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
        while (
            (adapter.positionOf("$CUSTOM_GROUP_CATEGORY_PREFIX${group.id}") != 0 || adapter.positionOf("sports") <= 0) &&
            System.nanoTime() < deadline
        ) {
            Thread.sleep(10)
            shadowOf(Looper.getMainLooper()).idle()
        }
        assertEquals(0, adapter.positionOf("$CUSTOM_GROUP_CATEGORY_PREFIX${group.id}"))
        assertTrue(adapter.positionOf("sports") > 0)
    }

    @Test
    @Config(qualifiers = "w860dp-h484dp-television-xhdpi")
    fun constrainedLiveChannelActionsStackWithoutChangingGeometryWhenLabelsChange() {
        val play = activity.findViewById<Button>(R.id.live_channel_play)
        val favourite = activity.findViewById<Button>(R.id.live_channel_favourite)
        val group = activity.findViewById<Button>(R.id.live_channel_group)
        assertEquals(LinearLayout.VERTICAL, activity.findViewById<LinearLayout>(R.id.live_channel_actions).orientation)
        val params = listOf(play, favourite, group).map { it.layoutParams as LinearLayout.LayoutParams }
        assertTrue(params.all { it.width == ViewGroup.LayoutParams.MATCH_PARENT && it.weight == 0f })
        assertTrue(params.all { it.height == dp(46) })
        val geometry = params.map { Triple(it.width, it.height, it.weight) }
        favourite.text = activity.getString(R.string.remove_favourite)
        assertEquals(geometry, listOf(play, favourite, group).map {
            val value = it.layoutParams as LinearLayout.LayoutParams
            Triple(value.width, value.height, value.weight)
        })
    }

    @Test
    fun homeTilesUseSectionAccentsAndCrownPinkFocusWithoutChangingGeometry() {
        val grid = activity.findViewById<RecyclerView>(R.id.content_grid)
        shadowOf(Looper.getMainLooper()).idle()
        val live = requireNotNull(grid.findViewHolderForAdapterPosition(0)?.itemView) as MaterialCardView
        val movies = requireNotNull(grid.findViewHolderForAdapterPosition(1)?.itemView) as MaterialCardView
        val liveBadge = live.findViewById<TextView>(R.id.badge)
        val moviesBadge = movies.findViewById<TextView>(R.id.badge)

        assertEquals(ContextCompat.getColor(activity, R.color.crown_accent_live), liveBadge.backgroundTintList?.defaultColor)
        assertEquals(ContextCompat.getColor(activity, R.color.crown_accent_movies), moviesBadge.backgroundTintList?.defaultColor)
        live.requestFocus()
        assertEquals(ContextCompat.getColor(activity, R.color.crown_primary_bright), live.strokeColor)
        assertEquals((3 * activity.resources.displayMetrics.density).toInt(), live.strokeWidth)
        assertEquals(ImageView.ScaleType.FIT_CENTER, live.findViewById<ImageView>(R.id.artwork).scaleType)
        assertEquals(ImageView.ScaleType.FIT_CENTER, movies.findViewById<ImageView>(R.id.artwork).scaleType)
    }

    @Test
    fun newHomeTilesOpenDedicatedTwoColumnSelectionHubsBeforeContent() {
        val grid = activity.findViewById<RecyclerView>(R.id.content_grid)
        val adapter = grid.adapter as CatalogAdapter
        val openCard = MainActivity::class.java.getDeclaredMethod("openCard", CatalogCard::class.java).apply { isAccessible = true }

        listOf(
            "epg" to "EPG / TV Guide",
            "favorites" to "Favourites",
            "catch_up" to "Catch Up",
        ).forEach { (id, title) ->
            openCard.invoke(activity, requireNotNull(adapter.currentItems.firstOrNull { it.id == id }))
            assertEquals(title, activity.findViewById<TextView>(R.id.screen_title).text.toString())
            assertEquals(View.GONE, activity.findViewById<View>(R.id.category_bar).visibility)
            assertEquals(2, (grid.layoutManager as GridLayoutManager).spanCount)
            assertEquals(R.id.nav_home, activity.findViewById<View>(R.id.content_grid).nextFocusLeftId)
            activity.findViewById<View>(R.id.nav_home).performClick()
            shadowOf(Looper.getMainLooper()).idle()
            assertEquals(3, (grid.layoutManager as GridLayoutManager).spanCount)
            assertEquals(9, (grid.adapter as CatalogAdapter).currentItems.size)
        }
    }

    @Test
    fun favouriteAddedAfterHubWasOpenedAppearsWithoutRestart() = runBlocking {
        val playlist = requireNotNull(testStore.selected())
        val cache = CatalogCache(CrownDatabase.get(RuntimeEnvironment.getApplication()).catalogDao())
        cache.deletePlaylist(playlist.id)
        cache.saveCategories(playlist.id, "live", listOf(uk.crownmedia.data.xtream.XtreamCategory("news", "News")))
        cache.saveItems(
            playlist.id,
            "live",
            null,
            listOf(searchItem("new-favourite", "New favourite").copy(categoryId = "news", extension = "ts")),
        )
        testStore.markCatalogRefreshed(playlist.id, "live", null)
        val grid = activity.findViewById<RecyclerView>(R.id.content_grid)
        val openCard = MainActivity::class.java.getDeclaredMethod("openCard", CatalogCard::class.java).apply { isAccessible = true }

        openCard.invoke(activity, requireNotNull((grid.adapter as CatalogAdapter).currentItems.firstOrNull { it.id == "favorites" }))
        waitForTitles(grid, setOf("Live Favourites", "Movie Favourites", "Series Favourites"))
        activity.onBackPressedDispatcher.onBackPressed()
        shadowOf(Looper.getMainLooper()).idle()

        val liveCard = searchItem("new-favourite", "New favourite").copy(categoryId = "news", extension = "ts")
            .let { item ->
                CatalogCard(item.id, "live", item.name, item.imageUrl, "LIVE", categoryId = item.categoryId, extension = item.extension)
            }
        MainActivity::class.java.getDeclaredMethod("cardOptions", CatalogCard::class.java).apply {
            isAccessible = true
            invoke(activity, liveCard)
        }
        val options = ShadowAlertDialog.getLatestAlertDialog() as AlertDialog
        requireNotNull(options.listView.onItemClickListener)
            .onItemClick(options.listView, null, 2, 2L)
        assertTrue("live:new-favourite" in testStore.favorites(playlist.id))

        openCard.invoke(activity, requireNotNull((grid.adapter as CatalogAdapter).currentItems.firstOrNull { it.id == "favorites" }))
        waitForTitles(grid, setOf("Live Favourites", "Movie Favourites", "Series Favourites"))
        val liveType = requireNotNull((grid.adapter as CatalogAdapter).currentItems.firstOrNull { it.categoryId == "favorite:live" })
        assertTrue(liveType.meta.startsWith("1 "))
        openCard.invoke(activity, liveType)
        waitForTitles(grid, setOf("New favourite"))
        assertEquals(listOf("new-favourite"), (grid.adapter as CatalogAdapter).currentItems.map { it.id })
    }

    @Test
    fun favouritesTileShowsThreeTypesThenOnlyTheSelectedType() = runBlocking {
        val playlist = requireNotNull(testStore.selected())
        val cache = CatalogCache(CrownDatabase.get(RuntimeEnvironment.getApplication()).catalogDao())
        cache.deletePlaylist(playlist.id)
        listOf("live", "movie", "series").forEach { kind ->
            cache.saveCategories(playlist.id, kind, listOf(uk.crownmedia.data.xtream.XtreamCategory("test", "Test category")))
            cache.saveItems(playlist.id, kind, null, listOf(searchItem("$kind-favourite", "$kind favourite").copy(extension = if (kind == "live") "ts" else "mp4")))
            testStore.markCatalogRefreshed(playlist.id, kind, null)
            testStore.toggleFavorite(playlist.id, "$kind:$kind-favourite")
        }
        MainActivity::class.java.getDeclaredMethod("showHome").apply { isAccessible = true; invoke(activity) }
        val grid = activity.findViewById<RecyclerView>(R.id.content_grid)
        val homeAdapter = grid.adapter as CatalogAdapter
        MainActivity::class.java.getDeclaredMethod("openCard", CatalogCard::class.java).apply {
            isAccessible = true
            invoke(activity, requireNotNull(homeAdapter.currentItems.firstOrNull { it.id == "favorites" }))
        }

        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
        while ((grid.adapter as CatalogAdapter).currentItems.size != 3 && System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idleFor(50, TimeUnit.MILLISECONDS)
        }

        assertEquals("Favourites", activity.findViewById<TextView>(R.id.screen_title).text.toString())
        assertEquals(
            listOf("Live Favourites", "Movie Favourites", "Series Favourites"),
            (grid.adapter as CatalogAdapter).currentItems.map { it.title },
        )
        assertEquals(View.GONE, activity.findViewById<View>(R.id.category_bar).visibility)

        val liveType = requireNotNull((grid.adapter as CatalogAdapter).currentItems.firstOrNull { it.categoryId == "favorite:live" })
        MainActivity::class.java.getDeclaredMethod("openCard", CatalogCard::class.java).apply {
            isAccessible = true
            invoke(activity, liveType)
        }
        val contentDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
        while ((grid.adapter as CatalogAdapter).currentItems.singleOrNull()?.kind != "live" && System.nanoTime() < contentDeadline) {
            shadowOf(Looper.getMainLooper()).idleFor(50, TimeUnit.MILLISECONDS)
        }

        assertEquals(listOf("live"), (grid.adapter as CatalogAdapter).currentItems.map { it.kind })
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.category_bar).visibility)
        assertEquals(2, requireNotNull(activity.findViewById<RecyclerView>(R.id.category_list).adapter).itemCount)

        activity.onBackPressedDispatcher.onBackPressed()
        val backDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
        while ((grid.adapter as CatalogAdapter).currentItems.size != 3 && System.nanoTime() < backDeadline) {
            shadowOf(Looper.getMainLooper()).idleFor(50, TimeUnit.MILLISECONDS)
        }
        assertEquals("Favourites", activity.findViewById<TextView>(R.id.screen_title).text.toString())
        assertEquals(View.GONE, activity.findViewById<View>(R.id.category_bar).visibility)
        assertEquals(
            listOf("Live Favourites", "Movie Favourites", "Series Favourites"),
            (grid.adapter as CatalogAdapter).currentItems.map { it.title },
        )
    }

    @Test
    fun epgAndCatchUpRequireCategorySelectionAndCatchUpOmitsUnavailableCategories() = runBlocking {
        val playlist = requireNotNull(testStore.selected())
        val cache = CatalogCache(CrownDatabase.get(RuntimeEnvironment.getApplication()).catalogDao())
        cache.deletePlaylist(playlist.id)
        cache.saveCategories(
            playlist.id,
            "live",
            listOf(
                uk.crownmedia.data.xtream.XtreamCategory("news", "News"),
                uk.crownmedia.data.xtream.XtreamCategory("empty", "No Catch Up"),
            ),
        )
        cache.saveItems(
            playlist.id,
            "live",
            null,
            listOf(
                searchItem("archive", "Archive channel").copy(categoryId = "news", extension = "ts", catchUp = true, catchUpDays = 7),
                searchItem("plain", "Plain channel").copy(categoryId = "empty", extension = "ts"),
            ),
        )
        testStore.markCatalogRefreshed(playlist.id, "live", null)
        val grid = activity.findViewById<RecyclerView>(R.id.content_grid)
        val openCard = MainActivity::class.java.getDeclaredMethod("openCard", CatalogCard::class.java).apply { isAccessible = true }

        MainActivity::class.java.getDeclaredMethod("showHome").apply { isAccessible = true; invoke(activity) }
        openCard.invoke(activity, requireNotNull((grid.adapter as CatalogAdapter).currentItems.firstOrNull { it.id == "epg" }))
        waitForTitles(grid, setOf("All Live TV", "News", "No Catch Up"))
        assertTrue((grid.adapter as CatalogAdapter).currentItems.all { it.kind == "feature_category" })
        assertEquals(View.GONE, activity.findViewById<View>(R.id.category_bar).visibility)

        activity.onBackPressedDispatcher.onBackPressed()
        val homeDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
        while ((grid.adapter as CatalogAdapter).currentItems.none { it.id == "catch_up" } && System.nanoTime() < homeDeadline) {
            shadowOf(Looper.getMainLooper()).idleFor(50, TimeUnit.MILLISECONDS)
        }
        openCard.invoke(activity, requireNotNull((grid.adapter as CatalogAdapter).currentItems.firstOrNull { it.id == "catch_up" }))
        waitForTitles(grid, setOf("All Catch Up", "News"))
        assertEquals(setOf("All Catch Up", "News"), (grid.adapter as CatalogAdapter).currentItems.map { it.title }.toSet())
        assertFalse((grid.adapter as CatalogAdapter).currentItems.any { it.title == "No Catch Up" })

        openCard.invoke(activity, requireNotNull((grid.adapter as CatalogAdapter).currentItems.firstOrNull { it.title == "News" }))
        val contentDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
        while ((grid.adapter as CatalogAdapter).currentItems.singleOrNull()?.id != "archive" && System.nanoTime() < contentDeadline) {
            shadowOf(Looper.getMainLooper()).idleFor(50, TimeUnit.MILLISECONDS)
        }
        assertEquals(listOf("archive"), (grid.adapter as CatalogAdapter).currentItems.map { it.id })
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.category_bar).visibility)
    }

    @Test
    fun tvHomePublishesVerifiedSectionCountsBeforeRoomReconciliation() {
        val playlistId = requireNotNull(testStore.selected()).id
        listOf("live", "movie", "series").forEach {
            testStore.markCatalogRefreshed(playlistId, it, null, at = 100L)
        }
        testStore.saveCatalogContentCountSnapshot(playlistId, "live", includeAdult = true, count = 550)
        testStore.saveCatalogContentCountSnapshot(playlistId, "movie", includeAdult = true, count = 320)
        testStore.saveCatalogContentCountSnapshot(playlistId, "series", includeAdult = true, count = 140)

        MainActivity::class.java.getDeclaredMethod("showHome").apply {
            isAccessible = true
            invoke(activity)
        }

        assertEquals("Live (550)", activity.findViewById<View>(R.id.nav_live).contentDescription.toString())
        assertEquals("Movies (320)", activity.findViewById<View>(R.id.nav_movies).contentDescription.toString())
        assertEquals("Series (140)", activity.findViewById<View>(R.id.nav_series).contentDescription.toString())
        val warmJobs = MainActivity::class.java.getDeclaredField("catalogWarmJobs").apply {
            isAccessible = true
        }.get(activity) as Map<*, *>
        assertTrue("Home count badges must not start provider catalog downloads", warmJobs.isEmpty())
    }

    @Test
    fun homeGridDpadUsesRowsAndOnlyEntersSidebarAtFirstColumn() {
        val grid = activity.findViewById<RecyclerView>(R.id.content_grid)
        val rail = activity.findViewById<View>(R.id.side_nav)
        shadowOf(Looper.getMainLooper()).idle()

        fun focusedPosition(): Int = grid.getChildAdapterPosition(requireNotNull(grid.focusedChild))
        fun press(keyCode: Int) {
            requireNotNull(grid.focusedChild).dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode))
            shadowOf(Looper.getMainLooper()).idle()
        }

        assertEquals(0, focusedPosition())
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals(1, focusedPosition())
        press(KeyEvent.KEYCODE_DPAD_DOWN)
        assertEquals(4, focusedPosition())
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals(5, focusedPosition())
        press(KeyEvent.KEYCODE_DPAD_RIGHT)
        assertEquals(5, focusedPosition())
        press(KeyEvent.KEYCODE_DPAD_UP)
        assertEquals(2, focusedPosition())

        requireNotNull(grid.findViewHolderForAdapterPosition(0)).itemView.requestFocus()
        press(KeyEvent.KEYCODE_DPAD_LEFT)
        shadowOf(Looper.getMainLooper()).idleFor(250, TimeUnit.MILLISECONDS)
        assertTrue(activity.findViewById<View>(R.id.nav_home).hasFocus())
        assertEquals(dp(216), rail.layoutParams.width)
    }

    @Test
    fun heldTvOkOpensCardOptionsOnceWithoutDispatchingPlaybackClick() {
        val grid = activity.findViewById<RecyclerView>(R.id.content_grid)
        var opened: CatalogCard? = null
        var clicked: CatalogCard? = null
        val adapter = CatalogAdapter(
            onClick = { clicked = it },
            onLongClick = { opened = it },
        )
        val card = CatalogCard("channel", "live", "Channel", null, "LIVE")
        grid.adapter = adapter
        adapter.submit(listOf(card))
        shadowOf(Looper.getMainLooper()).idle()
        val item = requireNotNull(grid.findViewHolderForAdapterPosition(0)?.itemView)
        item.requestFocus()

        item.dispatchKeyEvent(KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, 0))
        item.dispatchKeyEvent(KeyEvent(0L, 600L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, 1))
        item.dispatchKeyEvent(KeyEvent(0L, 700L, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER, 2))

        assertEquals(card, opened)
        assertNull(clicked)
        item.dispatchKeyEvent(KeyEvent(0L, 800L, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER, 0))
        assertNull(clicked)
    }

    @Test
    fun heldDpadRepeatsNeverQueueStaleGridFocusMoves() {
        val grid = activity.findViewById<RecyclerView>(R.id.content_grid)
        shadowOf(Looper.getMainLooper()).idle()

        listOf(
            KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_UP,
            KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_LEFT,
        ).forEach { keyCode ->
            repeat(250) { repeatCount ->
                val focused = grid.focusedChild ?: grid.findViewHolderForAdapterPosition(0)?.itemView
                requireNotNull(focused).dispatchKeyEvent(
                    KeyEvent(0L, 0L, KeyEvent.ACTION_DOWN, keyCode, repeatCount),
                )
            }
            shadowOf(Looper.getMainLooper()).idleFor(250, TimeUnit.MILLISECONDS)
            val focusedChild = grid.focusedChild
            if (focusedChild != null) {
                assertTrue(grid.getChildAdapterPosition(focusedChild) in 0 until requireNotNull(grid.adapter).itemCount)
            } else {
                val sideNav = activity.findViewById<View>(R.id.side_nav)
                assertTrue(
                    "Fast key $keyCode left focus outside the content/sidebar regions: ${activity.currentFocus?.id}",
                    grid.hasFocus() || sideNav.hasFocus(),
                )
            }
        }

        assertFalse(activity.isFinishing)
    }

    @Test
    fun homeTileNavigatesDirectlyToDestinationWithoutRailOrHomeFlash() {
        val grid = activity.findViewById<RecyclerView>(R.id.content_grid)
        val rail = activity.findViewById<View>(R.id.side_nav)
        shadowOf(Looper.getMainLooper()).idle()
        val liveTile = requireNotNull(grid.focusedChild)

        liveTile.performClick()
        shadowOf(Looper.getMainLooper()).idle()
        shadowOf(Looper.getMainLooper()).idleFor(500, TimeUnit.MILLISECONDS)

        assertEquals("Live TV", activity.findViewById<TextView>(R.id.screen_title).text.toString())
        assertTrue(activity.findViewById<View>(R.id.nav_live).isSelected)
        assertEquals(dp(72), rail.layoutParams.width)
        assertFalse(activity.findViewById<View>(R.id.nav_live).hasFocus())
        assertTrue((grid.adapter as CatalogAdapter).currentItems.none { it.kind == "home" })
    }

    @Test
    fun firstDestinationLoadingNeverRevealsThePreviousHomeGrid() {
        val grid = activity.findViewById<RecyclerView>(R.id.content_grid)
        val state = activity.findViewById<View>(R.id.state_panel)
        shadowOf(Looper.getMainLooper()).idle()
        val liveTile = requireNotNull(grid.focusedChild)

        liveTile.performClick()

        assertEquals("Live TV", activity.findViewById<TextView>(R.id.screen_title).text.toString())
        assertEquals(View.VISIBLE, state.visibility)
        // Keep the grid measured but non-drawing until RecyclerView completes the destination
        // layout frame; outgoing Home holders must never be visible behind the loader.
        assertEquals(View.INVISIBLE, grid.visibility)
        assertEquals(null, grid.itemAnimator)
        assertTrue(activity.findViewById<View>(R.id.category_bar).isShown)
        assertTrue(
            activity.findViewById<View>(R.id.category_list).hasFocus() ||
                activity.findViewById<View>(R.id.search_box).hasFocus(),
        )
        assertEquals(View.GONE, activity.findViewById<View>(R.id.category_menu_button).visibility)
        assertTrue(listOf(R.id.nav_home, R.id.nav_live, R.id.nav_movies, R.id.nav_series, R.id.nav_search).none {
            activity.findViewById<View>(it).hasFocus()
        })
    }

    @Test
    fun destinationLoadingKeepsRailCollapsedAndFocusOutsideSidebar() {
        val rail = activity.findViewById<View>(R.id.side_nav)

        activity.findViewById<View>(R.id.nav_movies).performClick()
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(dp(72), rail.layoutParams.width)
        assertTrue(activity.findViewById<View>(R.id.category_bar).isShown)
        assertTrue(
            activity.findViewById<View>(R.id.search_box).hasFocus() ||
                activity.findViewById<View>(R.id.category_list).hasFocus() ||
                activity.findViewById<View>(R.id.content_grid).hasFocus() ||
                activity.findViewById<View>(R.id.state_action).hasFocus(),
        )
        assertTrue(listOf(R.id.nav_home, R.id.nav_live, R.id.nav_movies, R.id.nav_series, R.id.nav_search).none {
            activity.findViewById<View>(it).hasFocus()
        })
    }

    @Test
    fun catalogShellUsesExplicitCrossRegionFocusAndReadableTvSizing() {
        activity.findViewById<View>(R.id.nav_live).performClick()
        val grid = activity.findViewById<RecyclerView>(R.id.content_grid)
        val categories = activity.findViewById<RecyclerView>(R.id.category_list)
        val menu = activity.findViewById<View>(R.id.category_menu_button)
        val navHome = activity.findViewById<Button>(R.id.nav_home)

        assertEquals(5, (grid.layoutManager as GridLayoutManager).spanCount)
        assertEquals(R.id.category_list, grid.nextFocusLeftId)
        assertEquals(R.id.nav_live, categories.nextFocusLeftId)
        assertEquals(R.id.content_grid, categories.nextFocusRightId)
        assertEquals(R.id.nav_live, menu.nextFocusLeftId)
        assertEquals(R.id.content_grid, menu.nextFocusRightId)
        assertEquals(R.id.category_list, menu.nextFocusDownId)
        assertEquals(R.id.category_list, navHome.nextFocusRightId)
        val search = activity.findViewById<EditText>(R.id.search_box)
        val categorySearch = activity.findViewById<EditText>(R.id.category_search_box)
        assertEquals("Search live channels", search.hint.toString())
        assertEquals(R.id.category_search_box, search.nextFocusDownId)
        assertEquals(R.id.category_first, categorySearch.nextFocusDownId)
        assertEquals(R.id.search_box, categorySearch.nextFocusUpId)
        assertEquals(RecyclerView.VERTICAL, (categories.layoutManager as LinearLayoutManager).orientation)
        assertEquals(dp(192), activity.findViewById<View>(R.id.category_bar).layoutParams.width)
        assertEquals(0, activity.findViewById<View>(R.id.category_bar).layoutParams.height)
        assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, categories.layoutParams.width)
        assertEquals(0, categories.layoutParams.height)
        assertFalse(activity.findViewById<TextView>(R.id.nav_live).text.contains('\n'))
        val scaledDensity = activity.resources.displayMetrics.density * activity.resources.configuration.fontScale
        assertEquals((12f * scaledDensity).roundToInt(), navHome.textSize.roundToInt())
    }

    @Test
    fun tvBrandAndCategoryGeometryFitTheirContainers() {
        val logo = activity.findViewById<ImageView>(R.id.brand_logo)
        val category = activity.layoutInflater.inflate(R.layout.item_category, FrameLayout(activity), false)

        assertEquals(dp(46), logo.layoutParams.width)
        assertEquals(dp(42), logo.layoutParams.height)
        assertEquals(dp(4), logo.paddingTop)
        assertEquals(ImageView.ScaleType.FIT_CENTER, logo.scaleType)
        assertEquals(dp(46), category.layoutParams.height)
        assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, category.layoutParams.width)
        assertEquals(0, category.minimumWidth)
        assertEquals(dp(10), category.paddingStart)
        assertEquals(dp(9), category.paddingEnd)
        assertEquals(dp(44), activity.findViewById<View>(R.id.category_menu_button).layoutParams.width)
        assertEquals(dp(44), activity.findViewById<View>(R.id.category_menu_button).layoutParams.height)
        assertEquals(0, activity.findViewById<View>(R.id.category_list).layoutParams.height)
    }


    @Test
    fun tvCategorySearchStaysFixedWhileTheCategoryListScrolls() {
        activity.findViewById<View>(R.id.nav_live).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val categories = activity.findViewById<RecyclerView>(R.id.category_list)
        val categorySearch = activity.findViewById<EditText>(R.id.category_search_box)
        val values = (0 until 30).map { XtreamCategory("category-$it", "Category $it") }
        (categories.adapter as CategoryAdapter).submit(values)
        categories.measure(
            View.MeasureSpec.makeMeasureSpec(dp(192), View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(dp(420), View.MeasureSpec.EXACTLY),
        )
        categories.layout(0, 0, dp(192), dp(420))
        shadowOf(Looper.getMainLooper()).idle()

        assertTrue(categorySearch.isShown)
        assertSame(activity.findViewById<ViewGroup>(R.id.category_bar), categorySearch.parent)
        assertTrue(categorySearch.parent !== categories)
        assertEquals(dp(44), categorySearch.layoutParams.height)
        categories.scrollToPosition(29)
        shadowOf(Looper.getMainLooper()).idle()
        assertTrue(categorySearch.isShown)
        assertEquals("", categorySearch.text.toString())
    }

    @Test
    fun tvSearchCategoriesAndStateUseNonOverlappingVerticalAnchors() {
        val categories = activity.findViewById<View>(R.id.category_bar)
        val state = activity.findViewById<View>(R.id.state_panel)
        val message = activity.findViewById<View>(R.id.state_message)
        val stateParams = state.layoutParams as ConstraintLayout.LayoutParams

        assertEquals(0, (categories.layoutParams as ViewGroup.MarginLayoutParams).topMargin)
        assertEquals(R.id.top_bar, stateParams.topToBottom)
        assertEquals(R.id.category_bar, stateParams.startToEnd)
        assertEquals(0, stateParams.width)
        assertEquals(dp(480), stateParams.matchConstraintMaxWidth)
        assertEquals(dp(32), stateParams.marginStart)
        assertEquals(dp(32), stateParams.marginEnd)
        assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, message.layoutParams.width)
    }

    @Test
    fun pagedHeadersRemainFixedAndVisibleForEveryDestinationLoadingState() {
        val topBar = activity.findViewById<View>(R.id.top_bar)
        val categories = activity.findViewById<View>(R.id.category_bar)
        val grid = activity.findViewById<RecyclerView>(R.id.content_grid)
        val categoryParams = categories.layoutParams as ConstraintLayout.LayoutParams
        val gridParams = grid.layoutParams as ConstraintLayout.LayoutParams

        assertEquals(ConstraintLayout.LayoutParams.PARENT_ID, (topBar.layoutParams as ConstraintLayout.LayoutParams).topToTop)
        assertEquals(R.id.top_bar, categoryParams.topToBottom)
        assertEquals(R.id.category_bar, gridParams.startToEnd)
        assertEquals(R.id.top_bar, gridParams.topToBottom)
        assertEquals(16 * activity.resources.displayMetrics.density, topBar.elevation, 0.1f)
        assertEquals(12 * activity.resources.displayMetrics.density, categories.elevation, 0.1f)
        assertNotNull(topBar.background)
        assertNotNull(categories.background)

        listOf(R.id.nav_live, R.id.nav_movies, R.id.nav_series).forEach { destination ->
            activity.findViewById<View>(destination).performClick()
            assertEquals(View.VISIBLE, categories.visibility)
            assertEquals(View.VISIBLE, topBar.visibility)
            assertEquals(View.INVISIBLE, grid.visibility)
        }
    }

    @Test
    fun tvNavigationPushesContentOnFocusAndCollapsesAfterFocusLeaves() {
        val rail = activity.findViewById<View>(R.id.side_nav)
        val panel = activity.findViewById<View>(R.id.tv_nav_panel)
        val home = activity.findViewById<MaterialButton>(R.id.nav_home)
        val content = activity.findViewById<View>(R.id.content_grid)
        val topBar = activity.findViewById<View>(R.id.top_bar)
        val categories = activity.findViewById<View>(R.id.category_bar)

        assertEquals(dp(72), rail.layoutParams.width)
        assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, panel.layoutParams.width)
        assertEquals(R.id.side_nav, (topBar.layoutParams as ConstraintLayout.LayoutParams).startToEnd)
        assertEquals(R.id.side_nav, (categories.layoutParams as ConstraintLayout.LayoutParams).startToEnd)
        assertEquals(R.id.category_bar, (content.layoutParams as ConstraintLayout.LayoutParams).startToEnd)
        content.requestFocus()
        shadowOf(Looper.getMainLooper()).idleFor(250, TimeUnit.MILLISECONDS)
        assertEquals(dp(72), rail.layoutParams.width)
        assertEquals("", home.text.toString())
        assertEquals(Gravity.CENTER, home.gravity)
        assertEquals(0, home.iconPadding)
        assertEquals(0, home.paddingLeft)
        assertEquals(0, home.paddingRight)

        home.requestFocus()
        shadowOf(Looper.getMainLooper()).idleFor(250, TimeUnit.MILLISECONDS)

        assertEquals(dp(216), rail.layoutParams.width)
        assertEquals("Home", home.text.toString())
        assertEquals(Gravity.START or Gravity.CENTER_VERTICAL, home.gravity)
        assertEquals(dp(12), home.iconPadding)

        content.requestFocus()
        shadowOf(Looper.getMainLooper()).idleFor(250, TimeUnit.MILLISECONDS)

        assertEquals(dp(72), rail.layoutParams.width)
        assertEquals("", home.text.toString())
    }

    @Test
    fun tvNavigationAndInlinePreviewRespectOverscanAndExistingFocusGeometry() {
        val rail = activity.findViewById<View>(R.id.side_nav)
        val grid = activity.findViewById<RecyclerView>(R.id.content_grid)
        val liveCard = LayoutInflater.from(activity).inflate(R.layout.item_content, grid, false)
        val preview = liveCard.findViewById<View>(R.id.inline_preview)

        assertEquals(dp(16), (rail.layoutParams as ViewGroup.MarginLayoutParams).marginStart)
        assertEquals(View.GONE, preview.visibility)
        assertFalse(preview.isFocusable)
        assertFalse(preview.isClickable)
    }

    @Test
    fun tvBackFromContentSectionReturnsHomeWithoutFinishing() {
        activity.findViewById<View>(R.id.nav_live).performClick()

        activity.onBackPressedDispatcher.onBackPressed()
        shadowOf(Looper.getMainLooper()).idle()

        assertTrue(activity.findViewById<View>(R.id.nav_home).isSelected)
        assertEquals("Welcome to Crown Media", activity.findViewById<TextView>(R.id.screen_title).text.toString())
        assertFalse(activity.isFinishing)
        assertTrue(activity.findViewById<View>(R.id.content_grid).hasFocus())
    }

    @Test
    fun nestedSeriesShowsBackControlAndRemoteBackRestoresDetailsHierarchy() {
        activity.findViewById<View>(R.id.nav_series).performClick()
        val card = CatalogCard("series-1", "series", "Test Series", null, "Series")
        val details = XtreamSeriesDetails(
            name = "Test Series",
            plot = "Plot",
            cover = null,
            backdrop = null,
            cast = null,
            genre = "Drama",
            rating = null,
            trailer = null,
            episodes = mapOf(
                1 to listOf(XtreamEpisode("episode-1", 1, 1, "Pilot", "mp4", null, null, "45m")),
            ),
        )
        val stateClass = Class.forName("uk.crownmedia.app.MainActivity\$SeriesDetailState")
        val constructor = stateClass.declaredConstructors.single().apply { isAccessible = true }
        val nested = constructor.newInstance(card, details, 1)
        MainActivity::class.java.getDeclaredField("nestedSeries").apply {
            isAccessible = true
            set(activity, nested)
        }
        MainActivity::class.java.getDeclaredMethod("renderSeriesDetails").apply {
            isAccessible = true
            invoke(activity)
        }
        shadowOf(Looper.getMainLooper()).idle()

        val back = activity.findViewById<View>(R.id.category_menu_button)
        assertEquals(View.VISIBLE, back.visibility)
        assertEquals("Back to Series details", back.contentDescription.toString())

        activity.onBackPressedDispatcher.onBackPressed()
        shadowOf(Looper.getMainLooper()).idle()

        val dialog = ShadowAlertDialog.getLatestAlertDialog() as AlertDialog
        assertEquals("Test Series", shadowOf(dialog).title.toString())
        assertEquals("Browse episodes", dialog.getButton(AlertDialog.BUTTON_POSITIVE).text.toString())
        assertEquals("Back", dialog.getButton(AlertDialog.BUTTON_NEGATIVE).text.toString())
        assertFalse(activity.isFinishing)
    }

    @Test
    fun nestedSeriesRailSupportsCompleteRemoteFocusAndSelectionFlow() {
        activity.findViewById<View>(R.id.nav_series).performClick()
        val card = CatalogCard("series-rail", "series", "Remote Series", null, "Series")
        val details = XtreamSeriesDetails(
            name = "Remote Series",
            plot = "Plot",
            cover = null,
            backdrop = null,
            cast = null,
            genre = "Drama",
            rating = null,
            trailer = null,
            episodes = (1..3).associateWith { season ->
                listOf(XtreamEpisode("episode-$season", season, 1, "Season $season pilot", "mp4", null, null, "45m"))
            },
        )
        val stateClass = Class.forName("uk.crownmedia.app.MainActivity\$SeriesDetailState")
        val constructor = stateClass.declaredConstructors.single().apply { isAccessible = true }
        val nested = constructor.newInstance(card, details, 1)
        MainActivity::class.java.getDeclaredField("nestedSeries").apply {
            isAccessible = true
            set(activity, nested)
        }
        MainActivity::class.java.getDeclaredMethod("renderSeriesDetails").apply {
            isAccessible = true
            invoke(activity)
        }

        val categories = activity.findViewById<RecyclerView>(R.id.category_list)
        val content = activity.findViewById<RecyclerView>(R.id.content_grid)
        val back = activity.findViewById<View>(R.id.category_menu_button)

        fun awaitUi(condition: () -> Boolean) {
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
            while (!condition() && System.nanoTime() < deadline) {
                Thread.sleep(10)
                shadowOf(Looper.getMainLooper()).idle()
            }
            assertTrue(condition())
        }

        awaitUi {
            categories.adapter?.itemCount == 3 &&
                content.adapter?.itemCount == 1 &&
                categories.findViewHolderForAdapterPosition(0) != null &&
                content.findViewHolderForAdapterPosition(0) != null
        }

        MainActivity::class.java.getDeclaredMethod("loadNextPage").apply {
            isAccessible = true
            invoke(activity)
        }
        assertEquals(View.GONE, activity.findViewById<View>(R.id.page_progress).visibility)
        assertTrue((content.adapter as CatalogAdapter).currentItems.all { it.kind == "episode" })

        fun press(view: View, keyCode: Int) {
            assertTrue("D-pad key $keyCode was not consumed by ${view.id}", view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, keyCode)))
            view.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, keyCode))
            shadowOf(Looper.getMainLooper()).idleFor(100, TimeUnit.MILLISECONDS)
        }

        fun focusedSeasonPosition(): Int = categories.focusedChild
            ?.let(categories::getChildAdapterPosition)
            ?: RecyclerView.NO_POSITION

        val firstEpisode = requireNotNull(content.findViewHolderForAdapterPosition(0)).itemView
        firstEpisode.requestFocus()
        press(firstEpisode, KeyEvent.KEYCODE_DPAD_LEFT)
        awaitUi { categories.hasFocus() && focusedSeasonPosition() == 0 }
        assertEquals(0, focusedSeasonPosition())
        assertTrue(requireNotNull(categories.focusedChild).drawableState.contains(android.R.attr.state_focused))

        press(requireNotNull(categories.focusedChild), KeyEvent.KEYCODE_DPAD_UP)
        awaitUi { back.hasFocus() }
        press(back, KeyEvent.KEYCODE_DPAD_DOWN)
        awaitUi { focusedSeasonPosition() == 0 }
        assertEquals(0, focusedSeasonPosition())
        press(requireNotNull(categories.focusedChild), KeyEvent.KEYCODE_DPAD_DOWN)
        awaitUi { focusedSeasonPosition() == 1 }
        assertEquals(1, focusedSeasonPosition())

        press(requireNotNull(categories.focusedChild), KeyEvent.KEYCODE_DPAD_CENTER)
        assertEquals(2, stateClass.getDeclaredField("season").apply { isAccessible = true }.getInt(nested))
        awaitUi { (content.adapter as CatalogAdapter).currentItems.firstOrNull()?.id == "episode-2" }
        assertTrue("Focus remained on ${activity.currentFocus?.id}", content.hasFocus())

        press(requireNotNull(content.focusedChild), KeyEvent.KEYCODE_DPAD_LEFT)
        awaitUi { focusedSeasonPosition() == 1 }
        assertEquals(1, focusedSeasonPosition())
        press(requireNotNull(categories.focusedChild), KeyEvent.KEYCODE_DPAD_UP)
        awaitUi { focusedSeasonPosition() == 0 }
        press(requireNotNull(categories.focusedChild), KeyEvent.KEYCODE_DPAD_UP)
        awaitUi { back.hasFocus() }

        press(back, KeyEvent.KEYCODE_DPAD_CENTER)
        val dialog = ShadowAlertDialog.getLatestAlertDialog() as AlertDialog
        assertEquals("Remote Series", shadowOf(dialog).title.toString())
        assertFalse(activity.isFinishing)
    }

    @Test
    fun removePlaylistRespondsImmediatelyAndReturnsToLogin() {
        activity.findViewById<View>(R.id.nav_account).performClick()
        val account = ShadowAlertDialog.getLatestAlertDialog() as AlertDialog
        assertEquals("Remove playlist", account.getButton(AlertDialog.BUTTON_NEUTRAL).text.toString())
        val playlist = requireNotNull(testStore.selected())
        MainActivity::class.java.getDeclaredMethod("confirmRemove", SavedPlaylist::class.java).apply {
            isAccessible = true
            invoke(activity, playlist)
        }

        val confirmation = ShadowAlertDialog.getLatestAlertDialog() as AlertDialog
        assertEquals("Remove TV test?", shadowOf(confirmation).title.toString())
        assertEquals("Remove", confirmation.getButton(AlertDialog.BUTTON_POSITIVE).text.toString())
        MainActivity::class.java.getDeclaredMethod("removePlaylist", SavedPlaylist::class.java).apply {
            isAccessible = true
            invoke(activity, playlist)
        }

        assertNull(testStore.selected())
        assertTrue(activity.findViewById<View>(R.id.login_panel).isShown)
        assertEquals(View.GONE, activity.findViewById<View>(R.id.side_nav).visibility)
        val service = activity.findViewById<MaterialAutoCompleteTextView>(R.id.service_dropdown)
        assertEquals(CrownService.displayNames.size, service.adapter.count)
        assertEquals(CrownService.default.displayName, service.text.toString())
        assertFalse(activity.isFinishing)
    }

    @Test
    fun tvScopedAndMasterSearchResultsSurvivePlaybackReturn() {
        val playlist = requireNotNull(testStore.selected())
        val cache = CatalogCache(CrownDatabase.get(RuntimeEnvironment.getApplication()).catalogDao())
        runBlocking {
            listOf("live", "movie", "series").forEach { kind ->
                cache.saveItems(
                    playlist.id,
                    kind,
                    null,
                    listOf(
                        searchItem("$kind-match", "Needle $kind"),
                        searchItem("$kind-other", "Unrelated $kind"),
                    ),
                )
                testStore.markCatalogRefreshed(playlist.id, kind, null)
            }
        }

        val grid = activity.findViewById<RecyclerView>(R.id.content_grid)
        val search = activity.findViewById<EditText>(R.id.search_box)
        val adapter = grid.adapter as CatalogAdapter

        fun awaitUi(condition: () -> Boolean) {
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
            while (!condition() && System.nanoTime() < deadline) {
                Thread.sleep(10)
                shadowOf(Looper.getMainLooper()).idleFor(50, TimeUnit.MILLISECONDS)
            }
            assertTrue(condition())
        }

        listOf(
            R.id.nav_live to "live",
            R.id.nav_movies to "movie",
            R.id.nav_series to "series",
        ).forEach { (navigationId, kind) ->
            activity.findViewById<View>(navigationId).performClick()
            awaitUi { adapter.currentItems.size == 2 && adapter.currentItems.all { it.kind == kind } }
            val baseCards = adapter.currentItems.toList()
            search.setText("needle")
            awaitUi { adapter.currentItems.map(CatalogCard::id) == listOf("$kind-match") }

            adapter.submit(baseCards)
            awaitUi { adapter.currentItems.size == 2 }
            MainActivity::class.java.getDeclaredMethod("restoreSearchPresentationAfterPlayback").apply {
                isAccessible = true
                invoke(activity)
            }

            awaitUi { adapter.currentItems.map(CatalogCard::id) == listOf("$kind-match") }
            assertEquals("needle", search.text.toString())
        }

        activity.findViewById<View>(R.id.nav_search).performClick()
        search.setText("needle")
        awaitUi { adapter.currentItems.size == 3 && adapter.currentItems.all { it.title.startsWith("Needle") } }
        adapter.submit(listOf(CatalogCard("reset", "home", "Reset", null, "")))
        awaitUi { adapter.currentItems.singleOrNull()?.id == "reset" }
        MainActivity::class.java.getDeclaredMethod("restoreSearchPresentationAfterPlayback").apply {
            isAccessible = true
            invoke(activity)
        }
        awaitUi { adapter.currentItems.size == 3 && adapter.currentItems.all { it.title.startsWith("Needle") } }
        assertEquals("needle", search.text.toString())
    }

    @Test
    fun leavingASectionClearsScopedCategoryAndMasterSearchBeforeReentry() {
        val search = activity.findViewById<EditText>(R.id.search_box)
        val categorySearch = activity.findViewById<EditText>(R.id.category_search_box)

        activity.findViewById<View>(R.id.nav_live).performClick()
        search.setText("sports")
        categorySearch.setText("uk")
        activity.findViewById<View>(R.id.nav_home).performClick()
        assertEquals("", search.text.toString())
        assertEquals("", categorySearch.text.toString())

        activity.findViewById<View>(R.id.nav_live).performClick()
        assertEquals("", search.text.toString())
        assertEquals("", categorySearch.text.toString())

        activity.findViewById<View>(R.id.nav_search).performClick()
        search.setText("global")
        activity.findViewById<View>(R.id.nav_home).performClick()
        activity.findViewById<View>(R.id.nav_search).performClick()
        assertEquals("", search.text.toString())
    }

    @Test
    fun tvBackCollapsesExpandedSidebarBeforeLeavingHome() {
        val rail = activity.findViewById<View>(R.id.side_nav)
        activity.findViewById<View>(R.id.nav_home).requestFocus()
        shadowOf(Looper.getMainLooper()).idleFor(250, TimeUnit.MILLISECONDS)
        assertEquals(dp(216), rail.layoutParams.width)

        activity.onBackPressedDispatcher.onBackPressed()
        shadowOf(Looper.getMainLooper()).idleFor(250, TimeUnit.MILLISECONDS)

        assertEquals(dp(72), rail.layoutParams.width)
        assertTrue(activity.findViewById<View>(R.id.content_grid).hasFocus())
        assertFalse(activity.isFinishing)
    }

    @Test
    fun tvBackAtHomeShowsExitConfirmation() {
        activity.onBackPressedDispatcher.onBackPressed()
        shadowOf(Looper.getMainLooper()).idle()

        val dialog = ShadowAlertDialog.getLatestAlertDialog() as AlertDialog
        assertEquals("Exit Crown Media?", shadowOf(dialog).title.toString())
        assertEquals("Are you sure you want to exit the app?", shadowOf(dialog).message.toString())
        assertEquals("Exit", dialog.getButton(AlertDialog.BUTTON_POSITIVE).text.toString())
        assertEquals("Cancel", dialog.getButton(AlertDialog.BUTTON_NEGATIVE).text.toString())
        assertFalse(activity.isFinishing)
    }

    @Test
    fun loginPrimaryDpadPathIncludesEveryRequiredCredentialField() {
        activity.finish()
        val loginStore = AppStore(FakeSecureStore()).apply {
            saveLoginDetails(
                CrownService.PREMIUM,
                SavedLoginDetails("Remembered", CrownService.PREMIUM, "saved-user", "saved-password"),
            )
        }
        MainActivity.storeFactory = { loginStore }
        setTelevisionMode()
        activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()

        val service = activity.findViewById<MaterialAutoCompleteTextView>(R.id.service_dropdown)
        val username = activity.findViewById<View>(R.id.username)
        val password = activity.findViewById<View>(R.id.password)
        val save = activity.findViewById<MaterialSwitch>(R.id.save_login)
        val connect = activity.findViewById<View>(R.id.connect_button)
        val qr = activity.findViewById<View>(R.id.qr_button)

        assertEquals(R.id.username, service.nextFocusDownId)
        assertEquals(R.id.password, username.nextFocusDownId)
        assertEquals(R.id.save_login, password.nextFocusDownId)
        assertEquals(R.id.connect_button, save.nextFocusDownId)
        assertEquals(R.id.save_login, connect.nextFocusUpId)
        assertTrue(save.isFocusable)
        assertTrue(save.background.isStateful)
        assertTrue(save.isChecked)
        assertEquals("saved-user", (username as EditText).text.toString())
        assertEquals("saved-password", (password as EditText).text.toString())

        password.requestFocus()
        assertTrue(password.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        assertTrue(save.hasFocus())
        assertTrue(save.drawableState.contains(android.R.attr.state_focused))
        assertTrue(save.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)))
        assertTrue(save.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER)))
        assertFalse(save.isChecked)
        assertFalse(loginStore.saveLoginEnabled(CrownService.PREMIUM))
        assertNull(loginStore.savedLoginDetails(CrownService.PREMIUM))
        assertFalse(qr.isEnabled)
        assertEquals(View.GONE, qr.visibility)
        assertEquals(View.NO_ID, connect.nextFocusDownId)
    }

    @Test
    fun serviceDropdownCanBeOpenedNavigatedAndSelectedUsingOnlyDpad() {
        activity.finish()
        MainActivity.storeFactory = { AppStore(FakeSecureStore()) }
        setTelevisionMode()
        activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()

        val service = activity.findViewById<MaterialAutoCompleteTextView>(R.id.service_dropdown)
        val username = activity.findViewById<View>(R.id.username)
        service.requestFocus()

        assertTrue(service.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER)))
        assertTrue(service.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER)))
        assertTrue(service.isPopupShowing)
        assertEquals(0, service.listSelection)

        assertTrue(service.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        assertTrue(service.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_DOWN)))
        assertEquals(1, service.listSelection)
        assertTrue(service.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        assertTrue(service.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_DOWN)))
        assertEquals(2, service.listSelection)
        assertTrue(service.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_UP)))
        assertTrue(service.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_UP)))
        assertEquals(1, service.listSelection)
        assertTrue(service.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN)))
        assertTrue(service.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_DOWN)))
        assertEquals(2, service.listSelection)
        assertTrue(service.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)))
        assertTrue(service.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER)))
        shadowOf(Looper.getMainLooper()).idle()

        assertEquals(CrownService.EIGHT_K.displayName, service.text.toString())
        assertFalse(service.isPopupShowing)
        assertTrue(username.hasFocus())
    }

    @Test
    fun serviceDropdownBackClosesOptionsWithoutChangingSelectionOrLeavingLogin() {
        activity.finish()
        MainActivity.storeFactory = { AppStore(FakeSecureStore()) }
        setTelevisionMode()
        activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()

        val service = activity.findViewById<MaterialAutoCompleteTextView>(R.id.service_dropdown)
        service.requestFocus()
        service.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER))
        service.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER))
        service.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_DOWN))
        service.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_DOWN))

        assertTrue(service.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK)))
        assertTrue(service.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK)))

        assertFalse(service.isPopupShowing)
        assertEquals(CrownService.default.displayName, service.text.toString())
        assertTrue(service.hasFocus())
        assertTrue(activity.findViewById<View>(R.id.login_panel).isShown)
        assertFalse(activity.isFinishing)
    }

    @Test
    fun tvLoginLogoUsesContainedCenteredArtworkWithSafePadding() {
        activity.finish()
        MainActivity.storeFactory = { AppStore(FakeSecureStore()) }
        setTelevisionMode()
        activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()

        val logo = activity.findViewById<ImageView>(R.id.login_logo)
        val login = activity.findViewById<View>(R.id.login_panel)
        val loginContent = (login as ViewGroup).getChildAt(0) as LinearLayout
        val loginParams = login.layoutParams as ConstraintLayout.LayoutParams

        assertEquals(ImageView.ScaleType.FIT_CENTER, logo.scaleType)
        assertEquals(dp(8), logo.paddingLeft)
        assertEquals(dp(8), logo.paddingTop)
        assertEquals(dp(8), logo.paddingRight)
        assertEquals(dp(8), logo.paddingBottom)
        assertEquals(0, loginParams.width)
        assertEquals(dp(720), loginParams.matchConstraintMaxWidth)
        assertEquals(ConstraintLayout.LayoutParams.PARENT_ID, loginParams.startToStart)
        assertEquals(ConstraintLayout.LayoutParams.PARENT_ID, loginParams.endToEnd)
        assertEquals(ConstraintLayout.LayoutParams.PARENT_ID, loginParams.topToTop)
        assertEquals(ConstraintLayout.LayoutParams.PARENT_ID, loginParams.bottomToBottom)
        assertEquals(Gravity.CENTER, loginContent.gravity)
    }

    @Test
    fun firstTvLaunchRequestsConsentForDetectedLayout() {
        activity.finish()
        LayoutSelection(RuntimeEnvironment.getApplication()).clear()
        MainActivity.storeFactory = { AppStore(FakeSecureStore()) }
        setTelevisionMode()

        activity = Robolectric.buildActivity(MainActivity::class.java).setup().get()
        shadowOf(Looper.getMainLooper()).idle()

        val dialog = ShadowAlertDialog.getLatestAlertDialog()
        assertNotNull(dialog)
        assertTrue(dialog.findViewById<TextView>(android.R.id.message).text.toString().contains("Settings"))
        assertEquals("Use TV layout", dialog.getButton(AlertDialog.BUTTON_POSITIVE).text.toString())
        assertEquals("Use mobile layout", dialog.getButton(AlertDialog.BUTTON_NEGATIVE).text.toString())
    }

    @Test
    @Config(qualifiers = "w640dp-h360dp-land-television-xhdpi")
    fun shortTvKeepsExitAndAccountControlsReachable() {
        shadowOf(Looper.getMainLooper()).idle()
        val rail = activity.findViewById<View>(R.id.tv_nav_panel)
        val exit = activity.findViewById<View>(R.id.nav_exit)
        assertTrue(rail.height > 0)
        assertTrue(exit.bottom <= rail.height - rail.paddingBottom)
        assertTrue(exit.requestFocus())
        activity.findViewById<View>(R.id.nav_account).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        val account = ShadowAlertDialog.getLatestAlertDialog()
        assertTrue(account.isShowing)
        assertEquals(activity.resources.displayMetrics.densityDpi, account.context.resources.displayMetrics.densityDpi)
        assertTrue(account.getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus())
        account.getButton(AlertDialog.BUTTON_NEGATIVE).performClick()
        shadowOf(Looper.getMainLooper()).idle()
        assertFalse(account.isShowing)
    }

    @Test
    fun tvScalesPreservePhysicalViewportAndAccessibilityFontSize() {
        for ((width, height, dpi) in listOf(Triple(1280, 720, 213), Triple(1920, 1080, 320), Triple(3840, 2160, 640))) {
            for (scale in TvUiScale.options) {
                val config = Configuration(activity.resources.configuration).apply {
                    densityDpi = dpi
                    screenWidthDp = (width * 160f / dpi).roundToInt()
                    screenHeightDp = (height * 160f / dpi).roundToInt()
                    smallestScreenWidthDp = screenHeightDp
                    fontScale = 1.15f
                }
                TvUiScale.applyTo(config, scale)
                assertEquals((dpi * scale).roundToInt(), config.densityDpi)
                assertEquals(1.15f, config.fontScale, 0f)
                assertEquals(width.toFloat(), config.screenWidthDp * config.densityDpi / 160f, 2f)
                assertEquals(height.toFloat(), config.screenHeightDp * config.densityDpi / 160f, 2f)
                assertEquals(config.screenHeightDp, config.smallestScreenWidthDp)
            }
        }
    }

    @Test
    fun appearanceSelectsPersistentScaleForShellAndPlayer() {
        val app = RuntimeEnvironment.getApplication()
        val original = app.resources.configuration
        assertEquals((original.densityDpi * TV_UI_SCALE).roundToInt(), activity.resources.displayMetrics.densityDpi)
        assertEquals(original.fontScale, activity.resources.configuration.fontScale, 0f)
        assertEquals(original.screenWidthDp / TV_UI_SCALE, activity.resources.configuration.screenWidthDp.toFloat(), 1f)
        fun select(index: Int) {
            val list = ShadowAlertDialog.getLatestAlertDialog().listView
            requireNotNull(list.onItemClickListener).onItemClick(list, null, index, index.toLong())
        }
        activity.findViewById<View>(R.id.nav_settings).performClick()
        select(7)
        select(0)
        val choices = ShadowAlertDialog.getLatestAlertDialog().listView
        assertEquals(5, choices.count)
        assertEquals(2, choices.checkedItemPosition)
        assertTrue(choices.adapter.getItem(1).toString().contains("85%"))
        select(1)
        assertEquals(0.85f, TvUiScale.read(app), 0f)
        val relaunched = Robolectric.buildActivity(MainActivity::class.java).setup()
        val expected = (original.densityDpi * 0.85f).roundToInt()
        assertEquals(expected, relaunched.get().resources.displayMetrics.densityDpi)
        val player = Robolectric.buildActivity(uk.crownmedia.player.PlayerActivity::class.java).create()
        assertEquals(expected, player.get().resources.displayMetrics.densityDpi)
        val title = player.get().findViewById<TextView>(uk.crownmedia.player.R.id.player_title)
        assertEquals(20f * expected / 160, title.textSize, 0.5f)
        val surface = player.get().findViewById<View>(uk.crownmedia.player.R.id.player_view)
        assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, surface.layoutParams.width)
        assertEquals(ViewGroup.LayoutParams.MATCH_PARENT, surface.layoutParams.height)
        player.destroy()
        relaunched.pause().stop().destroy()
    }

    @Test
    fun settingsExposesRecoverableAutoMobileAndTvLayoutChoices() {
        activity.findViewById<View>(R.id.nav_settings).performClick()

        val settingsDialog = ShadowAlertDialog.getLatestAlertDialog()
        assertEquals("App layout • TV", settingsDialog.listView.adapter.getItem(6).toString())
        requireNotNull(settingsDialog.listView.onItemClickListener)
            .onItemClick(settingsDialog.listView, null, 6, 6L)

        val layoutDialog = ShadowAlertDialog.getLatestAlertDialog()
        assertEquals("Auto-detect", layoutDialog.listView.adapter.getItem(0).toString())
        assertEquals("Mobile", layoutDialog.listView.adapter.getItem(1).toString())
        assertEquals("TV", layoutDialog.listView.adapter.getItem(2).toString())
    }

    @Test
    fun tvDialogButtonsUseWhiteTextAndPinkFocusedBackground() {
        activity.findViewById<View>(R.id.nav_exit).performClick()
        val dialog = ShadowAlertDialog.getLatestAlertDialog()
        val positive = dialog.getButton(AlertDialog.BUTTON_POSITIVE) as MaterialButton
        val negative = dialog.getButton(AlertDialog.BUTTON_NEGATIVE) as MaterialButton
        val white = ContextCompat.getColor(activity, R.color.white)
        val pink = ContextCompat.getColor(activity, R.color.crown_primary_bright)

        positive.requestFocus()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(white, positive.currentTextColor)
        assertEquals(pink, positive.backgroundTintList?.getColorForState(intArrayOf(android.R.attr.state_focused), 0))

        negative.requestFocus()
        shadowOf(Looper.getMainLooper()).idle()
        assertEquals(white, negative.currentTextColor)
        assertEquals(pink, negative.backgroundTintList?.getColorForState(intArrayOf(android.R.attr.state_focused), 0))
        assertFalse(positive.hasFocus())
    }

    private fun waitForTitles(grid: RecyclerView, expected: Set<String>) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
        while ((grid.adapter as CatalogAdapter).currentItems.map { it.title }.toSet() != expected && System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idleFor(50, TimeUnit.MILLISECONDS)
        }
    }

    private fun findEditText(view: View): EditText? {
        if (view is EditText) return view
        if (view !is ViewGroup) return null
        repeat(view.childCount) { index -> findEditText(view.getChildAt(index))?.let { return it } }
        return null
    }

    private fun dp(value: Int) = (value * activity.resources.displayMetrics.density).roundToInt()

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

    private fun setTelevisionMode() {
        val manager = RuntimeEnvironment.getApplication().getSystemService(Context.UI_MODE_SERVICE) as UiModeManager
        shadowOf(manager).setCurrentModeType(Configuration.UI_MODE_TYPE_TELEVISION)
    }

    private class FakeSecureStore : CrownSecureStore {
        private val strings = mutableMapOf<String, String?>()
        private val sets = mutableMapOf<String, Set<String>>()
        override fun getString(key: String, fallback: String?): String? = strings[key] ?: fallback
        override fun putString(key: String, value: String?) { strings[key] = value }
        override fun getStringSet(key: String): Set<String> = sets[key].orEmpty()
        override fun putStringSet(key: String, value: Set<String>) { sets[key] = value }
    }
}
