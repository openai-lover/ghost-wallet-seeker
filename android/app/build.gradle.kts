plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.compose.compiler)
}
System.getenv("GHOST_ANDROID_BUILD")?.let { layout.buildDirectory.set(file(it)) }
android {
    namespace = "dev.ghostwallet"
    compileSdk = 36
    defaultConfig {
        val host = providers.gradleProperty("ghostLinkHost").orElse("ghost-wallet.invalid").get()
        require(host.matches(Regex("[a-z0-9]+(?:[.-][a-z0-9]+)+")))
        manifestPlaceholders["ghostLinkHost"] = host
        buildConfigField("String","LINK_HOST","\"$host\"")
        val service = providers.gradleProperty("ghostServiceUrl").orNull?.trimEnd('/') ?: ""
        require(service.isEmpty() || service.matches(Regex("https://[a-z0-9]+(?:[.-][a-z0-9]+)+")))
        buildConfigField("String","JUDGE_SERVICE","\"$service\"")
        applicationId = "dev.ghostwallet"
        minSdk = 28
        targetSdk = 35
        versionCode = 2
        versionName = "0.2.0"
    }
    val store = System.getenv("GHOST_SIGNING_STORE")
    if (store != null) {
        signingConfigs.create("judge") {
            storeFile = file(store)
            storePassword = System.getenv("GHOST_SIGNING_PASSWORD")
            keyAlias = "ghost"
            keyPassword = System.getenv("GHOST_SIGNING_PASSWORD")
        }
    }
    buildTypes {
        release {
            if (store != null) signingConfig = signingConfigs.getByName("judge")
            isMinifyEnabled = false
        }
    }
    sourceSets["main"].java.srcDir(rootProject.file("model/src/main/java"))
    sourceSets["main"].jniLibs.srcDir(rootProject.file("model/src/main/jniLibs"))
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true; buildConfig = true }
    packaging { resources.excludes += setOf("META-INF/LICENSE*", "META-INF/NOTICE*") }
}
dependencyLocking { lockAllConfigurations() }
dependencies {
    implementation(platform("androidx.compose:compose-bom:2025.09.01"))
    implementation("androidx.activity:activity-compose:1.11.0")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.9.4")
    implementation("androidx.core:core-ktx:1.17.0")
    implementation("androidx.tracing:tracing:1.2.0")
    constraints { implementation("com.google.code.findbugs:jsr305:3.0.2") }
    implementation("com.solanamobile:mobile-wallet-adapter-clientlib-ktx:2.0.3")
    implementation("com.google.crypto.tink:tink-android:1.24.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
