plugins {
    id("com.android.application")
}

android {
    namespace = "com.bridge.personal.wear.wff"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.bridge.personal.wear.wff"
        minSdk = 34
        targetSdk = 34
        versionCode = 1
        versionName = "1.0"
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
            isShrinkResources = false
        }
        release {
            isMinifyEnabled = false
            isShrinkResources = false
        }
    }
}
