import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

plugins {
    id("com.android.application")
    id("com.google.gms.google-services")
}

// One version for every Kavach app (Kid, Family, Desktop): Claude/VERSION.
// Format x.y or x.y.z; versionCode = x*1,000,000 + y*1,000 + z.
val kavachVersion: String = rootDir.resolve("../../VERSION").readText().trim()
val kavachVersionCode: Int = kavachVersion.split(".").let { p ->
    require(p.size in 2..3 && p.all { it.toIntOrNull() != null }) { "Claude/VERSION must be x.y or x.y.z, got '$kavachVersion'" }
    p[0].toInt() * 1_000_000 + p[1].toInt() * 1_000 + (p.getOrNull(2)?.toInt() ?: 0)
}

// Set by the release workflow (its version job's "name"); anything else, or nothing, means the plain version.
val kavachBuildLabel: String = (System.getenv("KAVACH_BUILD_LABEL") ?: "").trim()
    .takeIf { it.startsWith(kavachVersion) && Regex("^[0-9A-Za-z.\\-]{1,40}$").matches(it) } ?: kavachVersion

val kavachReleaseDate: String = LocalDate.now(ZoneId.of("Asia/Kolkata"))
    .format(DateTimeFormatter.ofPattern("dd-MMM-yyyy", Locale.ENGLISH))

android {
    namespace = "com.krishna.kavach.family"
    compileSdk = 34

    defaultConfig {
        applicationId = "com.krishna.kavach.family"
        minSdk = 26
        targetSdk = 34
        versionCode = kavachVersionCode
        versionName = kavachVersion
        // About Us footer: "Released on dd-MMM-yyyy" (the day the release was built).
        buildConfigField("String", "RELEASE_DATE", "\"$kavachReleaseDate\"")
        // The exact build: "1.24.0" for a full release, "1.24.0-beta.412" for a pull-request build.
        buildConfigField("String", "BUILD_LABEL", "\"$kavachBuildLabel\"")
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

    // Shared code compiled into both Kavach Android apps (see android/common/update/README.md).
    sourceSets {
        getByName("main") {
            kotlin.srcDir("../../common/update/src/main/java")
            kotlin.srcDir("../../common/ui/src/main/java")
            res.srcDir("../../common/update/src/main/res")
        }
        getByName("test") {
            kotlin.srcDir("../../common/update/src/test/java")
            kotlin.srcDir("../../common/ui/src/test/java")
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


    buildFeatures {
        viewBinding = true
        buildConfig = true
    }
}

dependencies {
    implementation(platform("com.google.firebase:firebase-bom:33.1.2"))
    implementation("com.google.firebase:firebase-auth")
    implementation("com.google.firebase:firebase-firestore")

    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.appcompat:appcompat:1.7.0")
    implementation("com.google.android.material:material:1.12.0")
    implementation("androidx.constraintlayout:constraintlayout:2.1.4")
    implementation("androidx.recyclerview:recyclerview:1.3.2")
    implementation("androidx.work:work-runtime-ktx:2.9.1")
    implementation("org.osmdroid:osmdroid-android:6.1.20")   // OpenStreetMap map in the Location tab

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")   // real JSON parser for update-feed tests
}
