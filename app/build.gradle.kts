plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "br.mapawifi"
    compileSdk = 35
    defaultConfig { applicationId = "br.mapawifi"; minSdk = 26; targetSdk = 34; versionCode = 18; versionName = "18.0" }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    dependencies { implementation("com.google.android.gms:play-services-location:21.3.0") }
}
