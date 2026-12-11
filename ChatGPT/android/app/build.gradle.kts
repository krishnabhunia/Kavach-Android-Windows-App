plugins { id("com.android.application") }

val releaseStore = rootProject.file("release.jks")
android {
    namespace = "com.kavach.app"
    compileSdk = 37
    defaultConfig {
        applicationId = "com.krishnabhunia.kavach"
        minSdk = 30
        targetSdk = 37
        versionCode = (System.getenv("KAVACH_VERSION_CODE") ?: "1").toInt()
        versionName = System.getenv("KAVACH_VERSION") ?: "1.0.0-beta.0"
    }
    buildFeatures { buildConfig = true; resValues = true }
    flavorDimensions += "role"
    productFlavors {
        create("sender") {
            dimension = "role"
            applicationIdSuffix = ".sender"
            buildConfigField("boolean", "IS_SENDER", "true")
            resValue("string", "app_name", "Kavach Sender")
        }
        create("receiver") {
            dimension = "role"
            applicationIdSuffix = ".receiver"
            buildConfigField("boolean", "IS_SENDER", "false")
            resValue("string", "app_name", "Kavach Receiver")
        }
    }
    signingConfigs {
        if (releaseStore.exists()) {
            create("production") {
                storeFile = releaseStore
                storePassword = System.getenv("KAVACH_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("KAVACH_KEY_ALIAS")
                keyPassword = System.getenv("KAVACH_KEY_PASSWORD")
            }
        }
    }
    buildTypes {
        debug { applicationIdSuffix = ".preview" }
        release {
            isMinifyEnabled = false
            if (releaseStore.exists()) signingConfig = signingConfigs.getByName("production")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    lint {
        abortOnError = true
        warningsAsErrors = true
    }
}
dependencies { testImplementation("junit:junit:4.13.2") }
