plugins {
    id("com.android.application")
}

android {
    namespace = "com.local.bridgerhub"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.local.bridgerhub"
        minSdk = 34
        targetSdk = 37
        versionCode = 1
        versionName = "1.0.0"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
