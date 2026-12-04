plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "br.com.vegas.independente"
    compileSdk = 35
    buildToolsVersion = "34.0.0"

    defaultConfig {
        applicationId = "br.com.vegas.independente"
        minSdk = 24
        targetSdk = 35
        versionCode = 1
        versionName = "0.1.0-experimental-tor"
    }
    buildTypes {
        getByName("debug") {
            applicationIdSuffix = ".experimental.debug"
            versionNameSuffix = "-debug"
        }
        getByName("release") {
            // Keep every generated variant unmistakably experimental; do not treat it as publishable.
            applicationIdSuffix = ".experimental"
            versionNameSuffix = "-experimental-only"
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { buildConfig = true }
    packaging { jniLibs { useLegacyPackaging = true } }
}

dependencies {
    implementation(project(":openvpn-engine"))
    // Tor Project's published Onionmasq Android engine; snapshot metadata currently resolves to
    // 1.10.0Beta-20261202.162905-13. Never download/bundle a local copy in this worktree.
    implementation("org.torproject.snapshots:onionmasq:1.10.0Beta-SNAPSHOT")
    implementation("androidx.lifecycle:lifecycle-livedata:2.8.7")
    testImplementation("junit:junit:4.13.2")
}
