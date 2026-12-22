plugins {
    id("com.android.application")
}

android {
    namespace = "com.example.unlockcounter"
    compileSdk = 37

    defaultConfig {
        applicationId = "com.example.unlockcounter"
        minSdk = 28 // KEYGUARD_HIDDEN usage events need Android 9+
        targetSdk = 37
        versionCode = 1
        versionName = "1.0"
    }
}
