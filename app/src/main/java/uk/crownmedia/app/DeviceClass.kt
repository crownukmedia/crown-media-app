package uk.crownmedia.app

import android.content.Context
import android.content.res.Configuration

enum class DeviceClass { PHONE, TABLET, TELEVISION }

fun Context.deviceClass(): DeviceClass {
    // Called from attachBaseContext before the Activity has a base context.
    // On Android 17, UiModeManager can consult that unattached Activity's display
    // and throw. Configuration is available on the supplied base context already.
    val configuration = resources.configuration
    if ((configuration.uiMode and Configuration.UI_MODE_TYPE_MASK) == Configuration.UI_MODE_TYPE_TELEVISION) {
        return DeviceClass.TELEVISION
    }
    return if (configuration.smallestScreenWidthDp >= 600) {
        DeviceClass.TABLET
    } else {
        DeviceClass.PHONE
    }
}
