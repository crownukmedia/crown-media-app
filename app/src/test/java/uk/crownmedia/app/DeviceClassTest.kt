package uk.crownmedia.app

import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28])
class DeviceClassTest {
    private lateinit var selection: LayoutSelection

    @Before
    fun setUp() {
        selection = LayoutSelection(RuntimeEnvironment.getApplication())
        selection.clear()
    }

    @After
    fun tearDown() = selection.clear()

    @Test
    fun startupLayoutKeepsMobileAndTelevisionResourcesSeparate() {
        assertEquals(R.layout.activity_main, DeviceClass.PHONE.defaultLayout().startupLayoutResource())
        assertEquals(R.layout.activity_main, DeviceClass.TABLET.defaultLayout().startupLayoutResource())
        assertEquals(R.layout.activity_main_television, DeviceClass.TELEVISION.defaultLayout().startupLayoutResource())
    }

    @Test
    fun deviceDetectionDuringAttachmentDoesNotQuerySystemServices() {
        assertEquals(DeviceClass.PHONE, detectionContext(Configuration.UI_MODE_TYPE_NORMAL, 411).deviceClass())
        assertEquals(DeviceClass.TABLET, detectionContext(Configuration.UI_MODE_TYPE_NORMAL, 600).deviceClass())
        assertEquals(DeviceClass.TELEVISION, detectionContext(Configuration.UI_MODE_TYPE_TELEVISION, 960).deviceClass())
    }

    @Test
    fun nightModeDoesNotChangeDeviceClassification() {
        assertEquals(
            DeviceClass.TELEVISION,
            detectionContext(Configuration.UI_MODE_TYPE_TELEVISION or Configuration.UI_MODE_NIGHT_YES, 960).deviceClass(),
        )
        assertEquals(
            DeviceClass.PHONE,
            detectionContext(Configuration.UI_MODE_TYPE_NORMAL or Configuration.UI_MODE_NIGHT_YES, 599).deviceClass(),
        )
    }

    private fun detectionContext(mode: Int, width: Int): Context {
        val application = RuntimeEnvironment.getApplication()
        val configuration = Configuration(application.resources.configuration).apply {
            uiMode = mode
            smallestScreenWidthDp = width
        }
        return object : ContextWrapper(application.createConfigurationContext(configuration)) {
            override fun getSystemService(name: String): Any? =
                error("Device detection must work before display-dependent services are available")
        }
    }

    @Test
    fun explicitUserChoiceOverridesDetectionAndPersists() {
        assertFalse(selection.hasUserChoice)
        assertEquals(AppLayoutPreference.AUTO, selection.preference)
        assertEquals(AppLayout.TELEVISION, selection.resolve(DeviceClass.TELEVISION))

        selection.select(AppLayout.MOBILE)

        assertTrue(selection.hasUserChoice)
        assertEquals(AppLayoutPreference.MOBILE, selection.preference)
        assertEquals(AppLayout.MOBILE, LayoutSelection(RuntimeEnvironment.getApplication()).resolve(DeviceClass.TELEVISION))
    }

    @Test
    fun explicitAutoChoicePersistsWithoutRepeatedFirstLaunchPrompt() {
        selection.select(AppLayoutPreference.AUTO)

        assertTrue(selection.hasUserChoice)
        assertEquals(AppLayoutPreference.AUTO, selection.preference)
        assertEquals(AppLayout.MOBILE, selection.resolve(DeviceClass.PHONE))
        assertEquals(AppLayout.TELEVISION, selection.resolve(DeviceClass.TELEVISION))
    }
}
