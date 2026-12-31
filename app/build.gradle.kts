import com.google.gms.googleservices.GoogleServicesPlugin

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

if (file("google-services.json").exists() || file("src/release/google-services.json").exists()) {
    apply(plugin = "com.google.gms.google-services")
    // A production-only Firebase registration must not be used by the .debug package.
    if (!file("google-services.json").exists()) {
        extensions.configure<GoogleServicesPlugin.GoogleServicesPluginConfig> {
            missingGoogleServicesStrategy = GoogleServicesPlugin.MissingGoogleServicesStrategy.IGNORE
        }
    }
}

val crownActivationBaseUrl = providers.gradleProperty("crownActivationBaseUrl").orElse("").get()
val crownPremiumUrl = providers.gradleProperty("crownPremiumUrl").orElse("http://tellyhub.xyz:8880").get()
val crownProUrl = providers.gradleProperty("crownProUrl").orElse("http://oposmart.watch:80").get()
val crown8kUrl = providers.gradleProperty("crown8kUrl").orElse("http://pro.ultrastreamtvpro.uk").get()
fun quotedBuildConfig(value: String) = "\"${value.replace("\\", "\\\\").replace("\"", "\\\"")}\""

android {
    namespace = "uk.crownmedia.app"
    compileSdk = 34

    defaultConfig {
        applicationId = "uk.crownmedia.app"
        minSdk = 21
        targetSdk = 34
        versionCode = 11
        versionName = "0.9.2"
        vectorDrawables.useSupportLibrary = true
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        buildConfigField("String", "ACTIVATION_BASE_URL", quotedBuildConfig(crownActivationBaseUrl))
        buildConfigField("String", "CROWN_PREMIUM_URL", quotedBuildConfig(crownPremiumUrl))
        buildConfigField("String", "CROWN_PRO_URL", quotedBuildConfig(crownProUrl))
        buildConfigField("String", "CROWN_8K_URL", quotedBuildConfig(crown8kUrl))
    }

    buildTypes {
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = "-debug"
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { viewBinding = true; buildConfig = true }
    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all { it.maxHeapSize = "1024m" }
    }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
}

dependencies {
    implementation(project(":core:model"))
    implementation(project(":core:network"))
    implementation(project(":core:database"))
    implementation(project(":core:design"))
    implementation(project(":domain"))
    implementation(project(":data:xtream"))
    implementation(project(":data:activation"))
    implementation(project(":player"))
    implementation(files("../player/libs/media3-decoder-ffmpeg-1.4.1.aar"))
    implementation(project(":features:activation"))
    implementation(project(":features:home"))
    implementation(project(":features:live"))
    implementation(project(":features:movies"))
    implementation(project(":features:series"))
    implementation(project(":features:search"))
    implementation(project(":features:account"))
    implementation(project(":features:settings"))
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.material)
    implementation(libs.androidx.activity)
    implementation(libs.androidx.lifecycle.runtime)
    implementation(libs.androidx.recyclerview)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.security.crypto)
    implementation(libs.coil.core)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.zxing.core)
    implementation(libs.androidx.navigation.fragment)
    implementation(libs.androidx.navigation.ui)
    implementation(libs.androidx.work.runtime)
    implementation(platform(libs.firebase.bom))
    implementation(libs.firebase.analytics)
    coreLibraryDesugaring(libs.desugar.jdk.libs)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.media3.exoplayer)
    testImplementation(libs.media3.datasource.okhttp)
    testImplementation(libs.okhttp.core)
    androidTestImplementation(libs.androidx.junit)
    androidTestImplementation(libs.androidx.espresso)
}
