plugins { id("com.android.application") }
android {
    namespace = "com.classicfoo.voicerecorder"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.classicfoo.voicerecorder"
        minSdk = 29
        targetSdk = 35
        versionCode = 6
        versionName = "0.1.5"
    }
    signingConfigs {
        getByName("debug") {
            storeFile = file("${System.getProperty("user.home")}/.android/debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}
