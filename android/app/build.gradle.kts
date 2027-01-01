plugins { id("com.android.application"); id("org.jetbrains.kotlin.plugin.compose") }

android {
    namespace = "com.filmkam"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    ndkVersion = "28.2.13676358"
    defaultConfig {
        applicationId = "com.kamcig.film"      // never change it: under another id Android installs a second, empty app and the originals stay in the old one
        minSdk = 29                       // Android 10: the first with the gallery as this app uses it
        targetSdk = 37
        versionCode = 13
        versionName = "0.11.1"
        ndk { abiFilters += "arm64-v8a" }
        externalNativeBuild { cmake { arguments += "-DANDROID_STL=none" } }
    }
    externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt"); version = "3.31.6" } }
    sourceSets["main"].assets.directories.add("../../engine/assets")          // shaders, films and colour profile straight from the engine
    androidResources { ignoreAssetsPatterns += "pipelines.cache" }
    buildTypes {
        release { isMinifyEnabled = true; isShrinkResources = true; proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro"); signingConfig = signingConfigs["debug"] }      // private app: the debug key is enough
    }
    buildFeatures { compose = true }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    testOptions { unitTests { isIncludeAndroidResources = true; all { t -> t.maxHeapSize = "1500m"; t.systemProperty("shots", rootDir.resolve("build/shots").path); t.jvmArgs("--add-opens=java.base/java.lang=ALL-UNNAMED") } } }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2026.12.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.activity:activity-compose:1.13.1")
    implementation("androidx.core:core-ktx:1.20.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation(platform("androidx.compose:compose-bom:2026.12.00"))
    testImplementation("androidx.compose.ui:ui-test-junit4")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation("org.json:json:20260719")
}

// the screens are drawn by Robolectric, which needs a newer Java for Android 16 and 17
tasks.withType<Test>().configureEach { javaLauncher = javaToolchains.launcherFor { languageVersion = JavaLanguageVersion.of(22) } }
