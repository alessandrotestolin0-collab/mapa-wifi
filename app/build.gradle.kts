plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "br.mapawifi"
    compileSdk = 35
    defaultConfig { applicationId = "br.mapawifi"; minSdk = 26; targetSdk = 34; versionCode = 15; versionName = "15.0" }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
}
