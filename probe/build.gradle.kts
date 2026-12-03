plugins { id("com.android.application") }
android {
    namespace = "space.nullvpn.probe"
    compileSdk = 35
    defaultConfig { applicationId = "space.nullvpn.probe"; minSdk = 29; targetSdk = 35; versionCode = 2; versionName = "0.2.0-alpha" }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
}
