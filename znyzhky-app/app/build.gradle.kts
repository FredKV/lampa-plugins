plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "ua.znyzhky.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "ua.znyzhky.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 22
        versionName = "1.11.2"
    }

    signingConfigs {
        // Постійний ключ у репозиторії, щоб нові версії ставились поверх старих.
        create("release") {
            storeFile = file("znyzhky.keystore")
            storePassword = "znyzhky-2026"
            keyAlias = "znyzhky"
            keyPassword = "znyzhky-2026"
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }

    // Знімки екранів для перегляду дизайну: ./gradlew testDebugUnitTest -Pshots
    if (project.hasProperty("shots")) {
        sourceSets["test"].java.srcDir("src/shots/java")
        testOptions.unitTests.isIncludeAndroidResources = true
        testOptions.unitTests.all {
            it.systemProperty("shots.out", System.getenv("SHOTS_OUT") ?: "/tmp")
            it.systemProperty("shots.deals", System.getenv("SHOTS_DEALS") ?: "/tmp/deals.json")
            it.systemProperty("robolectric.pixelCopyRenderMode", "hardware")
            it.systemProperty("roborazzi.test.record", "true")
            it.systemProperty("robolectric.dependency.repo.url", "https://maven-central.storage-download.googleapis.com/maven2/")
        }
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.swiperefreshlayout:swiperefreshlayout:1.1.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    if (project.hasProperty("shots")) {
        testImplementation("org.robolectric:robolectric:4.14.1")
        testImplementation("io.github.takahirom.roborazzi:roborazzi:1.32.2")
        testImplementation("androidx.test:core-ktx:1.6.1")
        testImplementation("androidx.test.ext:junit:1.2.1")
        testImplementation("androidx.work:work-testing:2.9.1")
    }
}
