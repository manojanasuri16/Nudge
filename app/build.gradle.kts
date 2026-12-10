plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}
android {
    namespace = "com.nudge.app"
    compileSdk = 36
    defaultConfig {
        applicationId = "com.nudge.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 10
        versionName = "1.5.0"
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
    // Key and passwords live outside the repo, in ~/.gradle/gradle.properties.
    val store = providers.gradleProperty("NUDGE_STORE_FILE").orNull
    if (store != null) {
        signingConfigs.create("release") {
            storeFile = file(store)
            storePassword = providers.gradleProperty("NUDGE_STORE_PASSWORD").get()
            keyAlias = providers.gradleProperty("NUDGE_KEY_ALIAS").get()
            keyPassword = providers.gradleProperty("NUDGE_KEY_PASSWORD").get()
        }
    }
    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("release")
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
        }
    }
}
dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.biometric:biometric:1.1.0")
    implementation("androidx.fragment:fragment-ktx:1.8.5")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
