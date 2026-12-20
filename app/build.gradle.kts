import java.util.Properties

plugins {
    id("com.android.application")
}

val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) {
        f.inputStream().use { load(it) }
    }
}

val releaseStoreFilePath = localProps.getProperty("release.storeFile")
    ?: System.getenv("BRIDGER_STORE_FILE")
val releaseStorePassword = localProps.getProperty("release.storePassword")
    ?: System.getenv("BRIDGER_STORE_PASSWORD")
val releaseKeyAlias = localProps.getProperty("release.keyAlias")
    ?: System.getenv("BRIDGER_KEY_ALIAS")
val releaseKeyPassword = localProps.getProperty("release.keyPassword")
    ?: System.getenv("BRIDGER_KEY_PASSWORD")
val hasReleaseSigning = !releaseStoreFilePath.isNullOrBlank() &&
    !releaseStorePassword.isNullOrBlank() &&
    !releaseKeyAlias.isNullOrBlank() &&
    !releaseKeyPassword.isNullOrBlank() &&
    file(releaseStoreFilePath).exists()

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

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = file(releaseStoreFilePath!!)
                storePassword = releaseStorePassword
                keyAlias = releaseKeyAlias
                keyPassword = releaseKeyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (hasReleaseSigning) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
