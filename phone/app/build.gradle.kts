import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}

val localProperties = Properties().apply {
    val file = rootProject.file("local.properties")
    if (file.exists()) {
        file.inputStream().use(::load)
    }
}

fun leakWatchProperty(name: String, default: String = ""): String =
    providers.gradleProperty(name).orElse(localProperties.getProperty(name, default)).get()

android {
    namespace = "com.halaprix.leakwatch"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.halaprix.leakwatch"
        minSdk = 26
        targetSdk = 34
        versionCode = 4
        versionName = "0.4.0-alpha.1"

        buildConfigField(
            "String",
            "LEAKWATCH_WATCH_PACKAGE_NAME",
            "\"${leakWatchProperty("leakwatch.watchPackageName", "com.halaprix.leakwatch")}\""
        )
        buildConfigField(
            "String",
            "LEAKWATCH_WATCH_PEER_FINGERPRINT",
            "\"${leakWatchProperty("leakwatch.peerFingerprint")}\""
        )

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_1_8
        targetCompatibility = JavaVersion.VERSION_1_8
    }
    kotlinOptions {
        jvmTarget = "1.8"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.11.0")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation(platform("androidx.compose:compose-bom:2026.06.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")
    
    // Room database
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")
    
    // WorkManager
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    
    // Charts: previously Vico, now Compose Canvas (see BatteryDrainChart.kt).
    // Vico will be reintroduced on a pinned major once we pick a version
    // and the chart code matches. Tracked separately.
    // implementation("com.patrykandpatrick.vico:compose:1.13.1")
    // implementation("com.patrykandpatrick.vico:compose-m3:1.13.1")
    
    // Lifecycle ViewModel Compose
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.0")
    
    // HMS Wear Engine (real P2P communication)
    implementation("com.huawei.hms:wearengine:5.0.1.300")
    
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.6.1")
    androidTestImplementation(platform("androidx.compose:compose-bom:2026.06.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
