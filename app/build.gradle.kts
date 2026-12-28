plugins {
    id("com.android.application")
}

android {
    namespace = "com.example.oneuiiconshape"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.example.oneuiiconshape"
        minSdk = 35
        targetSdk = 35
        versionCode = 61
        versionName = "7.5"
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    // libxposed API 101 is on Maven Central (not api.xposed.info).
    compileOnly("io.github.libxposed:api:101.0.0")
    implementation("io.github.libxposed:service:101.0.0")
}
