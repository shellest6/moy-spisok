plugins { id("com.android.application") }

android {
    namespace = "ru.moyspisok.app"
    compileSdk = 36
    defaultConfig {
        applicationId = "ru.moyspisok.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 14
        versionName = "2.0.2"
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}


dependencies {
    implementation("com.google.android.gms:play-services-code-scanner:16.1.0")
}