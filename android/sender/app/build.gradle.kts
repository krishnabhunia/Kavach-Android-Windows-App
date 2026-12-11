plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("com.google.gms.google-services")
}

android {
    namespace = "com.krishna.kavach.kid"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.krishna.kavach.kid"
        minSdk = 26
        targetSdk = 34
        versionCode = 1001000
        versionName = "1.1.0"
    }

    // Release signing comes from the CI secrets (KAVACH_KEYSTORE_* environment
    // variables set by the release workflow). Without them, e.g. a local
    // Android Studio build, a release build falls back to the debug key so it
    // still builds; the workflow reports which key signed each APK.
    val releaseKeystore = System.getenv("KAVACH_KEYSTORE_PATH")
    signingConfigs {
        if (releaseKeystore != null) {
            create("release") {
                storeFile = file(releaseKeystore)
                storePassword = System.getenv("KAVACH_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KAVACH_KEY_ALIAS")
                keyPassword = System.getenv("KAVACH_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.getByName(if (releaseKeystore != null) "release" else "debug")
            isMinifyEnabled = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        viewBinding = true
    }
}

dependencies {
    implementation(platform("com.google.firebase:firebase-bom:33.1.2"))
    implementation("com.google.firebase:firebase-auth")
    implementation("com.google.firebase:firebase-firestore")
    implementation("com.google.firebase:firebase-messaging")

    implementation("com.google.android.gms:play-services-location:21.3.0")

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.constraintlayout:constraintlayout:2.1.4")

    testImplementation("junit:junit:4.13.2")
}
