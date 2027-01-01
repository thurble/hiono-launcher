plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
}
val hionoStorePassword = providers.environmentVariable("HIONO_STORE_PASSWORD").orNull
val hionoKeyAlias = providers.environmentVariable("HIONO_KEY_ALIAS").orNull
val hionoKeyPassword = providers.environmentVariable("HIONO_KEY_PASSWORD").orNull
// Signing values are supplied by GitHub Actions secrets or the local build environment.
val hasHionoSigning = listOf(hionoStorePassword, hionoKeyAlias, hionoKeyPassword).all { !it.isNullOrBlank() }

android {
    namespace = "com.hiono.launcher"
    compileSdk = 34
    defaultConfig {
        applicationId = "com.hiono.launcher"
        // Android 7.0 (API 24) is the minimum supported version.
        minSdk = 24
        targetSdk = 34
        versionCode = 23
        versionName = "3.2"
    }
    signingConfigs {
        create("hiono") {
            storeFile = file("hiono.p12")
            storePassword = hionoStorePassword
            keyAlias = hionoKeyAlias
            keyPassword = hionoKeyPassword
            storeType = "pkcs12"
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (hasHionoSigning) signingConfig = signingConfigs.getByName("hiono")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
        isCoreLibraryDesugaringEnabled = true
    }
    kotlinOptions { jvmTarget = "17" }
    buildFeatures { compose = true }
    composeOptions { kotlinCompilerExtensionVersion = "1.5.14" }
    packaging { resources.excludes += "/META-INF/{AL2.0,LGPL2.1}" }
    lint {
        // build CI tidak boleh gagal hanya karena peringatan lint
        abortOnError = false
        checkReleaseBuilds = false
    }
}
dependencies {
    coreLibraryDesugaring("com.android.tools:desugar_jdk_libs:2.1.2")
    implementation(platform("androidx.compose:compose-bom:2024.06.00"))
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
}
