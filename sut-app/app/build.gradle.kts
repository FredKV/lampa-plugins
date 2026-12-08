plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}

android {
    namespace = "ua.sut.app"
    compileSdk = 35

    defaultConfig {
        applicationId = "ua.sut.app"
        minSdk = 26
        targetSdk = 35
        versionCode = 11
        versionName = "2.4"
    }

    signingConfigs {
        // Постійний ключ у репозиторії, щоб нові версії ставились поверх старих.
        create("release") {
            storeFile = file("sut.keystore")
            storePassword = "sut-app-2026"
            keyAlias = "sut"
            keyPassword = "sut-app-2026"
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

    packaging {
        resources.excludes += setOf("META-INF/*.kotlin_module", "META-INF/versions/**", "META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/DEPENDENCIES")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
}

dependencies {
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.lifecycle:lifecycle-runtime-ktx:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.8.1")
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation("androidx.viewpager2:viewpager2:1.1.0")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    // Claude API (офіційний SDK)
    implementation("com.anthropic:anthropic-java:3.16.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}
