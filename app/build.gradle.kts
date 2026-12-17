plugins {
    id("com.android.application")
}

android {
    namespace = "com.qianli.wallpaper"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.qianli.wallpaper"
        minSdk = 31
        targetSdk = 36
        versionCode = 6
        versionName = "1.3.0-preview"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
        debug {
            isMinifyEnabled = false
        }
        // A separately signed, non-debuggable preview can coexist with the original.
        create("proof") {
            initWith(getByName("release"))
            applicationIdSuffix = ".proof"
            matchingFallbacks += listOf("release")
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    // Keep privileged, optional bedtime integration out of the colour proof entirely.
    sourceSets {
        listOf("debug", "release").forEach { variant ->
            getByName(variant) {
                kotlin.directories.add("src/full/java")
                res.directories.add("src/full/res")
                manifest.srcFile("src/full/AndroidManifest.xml")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.all {
            it.jvmArgs("--add-opens=java.base/jdk.internal.access=ALL-UNNAMED")
        }
    }

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.robolectric:robolectric:4.17")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
}
