import java.util.Properties

plugins {
    id("com.android.application")
}

/*
 * Release signing: CI passes the keystore through SIGNING_* environment variables (GitHub secrets,
 * see .github/workflows/release.yml); a local build reads keystore.properties (git-ignored).
 * Without either, the release APK is left unsigned.
 */
val keystoreProps = Properties().apply {
    rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}
fun signing(name: String): String? = System.getenv("SIGNING_$name") ?: keystoreProps.getProperty(name.lowercase())

android {
    namespace = "com.brownllama.continuum"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.brownllama.continuum"
        minSdk = 26
        targetSdk = 37
        // CI sets these from the release tag (v1.2.0 → 1.2.0) and the run number.
        versionCode = providers.gradleProperty("versionCode").orNull?.toInt() ?: 1
        versionName = providers.gradleProperty("versionName").orNull ?: "1.0"
    }

    signingConfigs {
        create("release") {
            signing("STORE_FILE")?.let { storeFile = rootProject.file(it) }
            storePassword = signing("STORE_PASSWORD")
            keyAlias = signing("KEY_ALIAS")
            keyPassword = signing("KEY_PASSWORD")
        }
    }

    buildTypes {
        release {
            // R8 drops what the app doesn't use of its libraries (most of the APK's code) and
            // unused resources. The app's own classes are left as written: see proguard-rules.pro.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (signing("STORE_FILE") != null) signingConfig = signingConfigs.getByName("release")
        }
    }

    lint {
        // AppCompat and Preference bring in lifecycle-runtime-ktx, whose bundled lint checks are older than
        // this lint: it says so on every run. Nothing this project can act on (short of pinning a library it
        // doesn't use itself), so that notice stays off; every other check runs.
        disable += "ObsoleteLintCustomCheck"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            // Robolectric's Android 16 reaches into a JDK-internal package, which Java 17 and later
            // keep closed unless it is exported to the tests.
            all {
                it.jvmArgs("--add-exports=java.base/jdk.internal.access=ALL-UNNAMED")
                // Robolectric keeps an Android framework per test class: Gradle's default 512 MB
                // runs out near the end of the suite.
                it.maxHeapSize = "1g"
            }
        }
    }
}

dependencies {
    implementation("androidx.appcompat:appcompat:1.8.0")
    implementation("androidx.preference:preference-ktx:1.2.1")
    implementation("com.google.android.material:material:1.14.0")
    // ExploreByTouchHelper, which describes the custom-drawn keyboard to screen readers. (The
    // libraries above already bring this version in; it is named because the app uses it itself.)
    implementation("androidx.customview:customview:1.2.0")
    // The look of password-manager suggestions in the bar (ImeInlineFill.kt): the password app draws them, in this style.
    implementation("androidx.autofill:autofill:1.3.0")
    // Installs the startup profile (src/main/baseline-prof.txt) on sideloaded installs too.
    implementation("androidx.profileinstaller:profileinstaller:1.4.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.18.1")
    testImplementation("androidx.test:core:1.7.0")
}
