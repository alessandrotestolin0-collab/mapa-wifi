plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }
android {
    namespace = "br.mapawifi"
    compileSdk = 35
    defaultConfig { applicationId = "br.mapawifi"; minSdk = 26; targetSdk = 34; versionCode = 80; versionName = "80.0" }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    // ARCore opcional: aparelhos não compatíveis continuam abrindo o app.

    dependencies { implementation("androidx.core:core:1.13.1"); implementation("com.google.ar:core:1.58.0") }
}
