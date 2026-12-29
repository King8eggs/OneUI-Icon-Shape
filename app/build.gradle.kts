plugins {
    id("com.android.application")
}

android {
    namespace = "io.github.king8eggs.oneuiiconshape"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.github.king8eggs.oneuiiconshape"
        minSdk = 35
        targetSdk = 35
        versionCode = 108
        versionName = "7.52"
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
