import groovy.json.JsonOutput

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// The newest entry in CHANGES.md is the version being built, and says what is new in it.
val (major, minor, entry) = Regex("""\n## (\d+)\.(\d+)\n+(.*?)(?=\n## |\Z)""", RegexOption.DOT_MATCHES_ALL)
    .find(rootProject.file("CHANGES.md").readText())!!.destructured
val code = major.toInt() * 1000 + minor.toInt()
val notes = entry.trim().replace(Regex("\\s+"), " ")

// The key that releases are signed with. Only whoever publishes them has it. See the README.
val key = providers.gradleProperty("key").orNull

// Where the app looks for newer versions of itself. Only tests point it somewhere else.
val updates = providers.gradleProperty("updates").getOrElse(
    "https://raw.githubusercontent.com/anoop-singh02/hardened-Cloud-Resume-Challenge/main/alarm-switch/published/",
)

android {
    namespace = "app.alarmswitch"
    compileSdk {
        version = release(37) { minorApiLevel = 2 }
    }

    defaultConfig {
        applicationId = "app.alarmswitch"
        minSdk = 34
        // One behind the newest on purpose. From 37, Android puts extra conditions on playing
        // sound from the background, and an alarm has nothing to gain from opting in to them.
        targetSdk = 36
        versionCode = code
        versionName = "$major.$minor"
        buildConfigField("String", "NOTES", JsonOutput.toJson(notes))
        buildConfigField("String", "UPDATES", JsonOutput.toJson(updates))
        manifestPlaceholders["plainHttp"] = updates.startsWith("http://")
    }

    signingConfigs {
        if (key != null) {
            create("release") {
                storeFile = file(key)
                storeType = "PKCS12"
                // What protects the key is that its file is secret. The format insists on a password.
                storePassword = "alarm-switch"
                keyAlias = "alarm-switch"
                keyPassword = "alarm-switch"
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "release.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    lint {
        // The library that writes the widgets' films is not finished. Its version is fixed, and tests play what it writes.
        disable += "RestrictedApi"
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.maxHeapSize = "3g"
            // Android itself runs inside these tests, on the computer. See app/build/pictures for what it drew.
            it.systemProperty("robolectric.graphicsMode", "NATIVE")
            it.systemProperty("robolectric.pixelCopyRenderMode", "hardware")
            it.systemProperty("roborazzi.test.record", "true")
        }
    }
}

dependencies {
    implementation(project(":core"))
    implementation(platform(libs.compose.bom))
    implementation(libs.compose.material3)
    implementation(libs.activity.compose)
    implementation(libs.lifecycle.runtime.compose)
    implementation(libs.coroutines.android)
    implementation(libs.remote.compose)

    testImplementation(libs.kotlin.test.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(platform(libs.compose.bom))
    testImplementation(libs.compose.ui.test)
    debugImplementation(libs.compose.ui.test.manifest)
}

// The two files a version consists of. Phones read the small one to find out whether to fetch the other.
tasks.register<Copy>("publication") {
    dependsOn("assembleRelease")
    from(layout.buildDirectory.file("outputs/apk/release/app-release.apk")) { rename { "alarm-switch.apk" } }
    from(resources.text.fromString(JsonOutput.toJson(mapOf("code" to code, "name" to "$major.$minor", "notes" to notes)))) {
        rename { "latest.json" }
    }
    into(layout.buildDirectory.dir("publication"))
}
