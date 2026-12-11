plugins {
    id("com.android.application") version "9.5.3" apply false
    // AGP 9 compiles Kotlin itself (built-in Kotlin); this only pins the Kotlin version.
    id("org.jetbrains.kotlin.android") version "2.5.0" apply false
    id("com.google.gms.google-services") version "4.6.0" apply false
}
