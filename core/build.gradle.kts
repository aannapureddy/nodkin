// Pure Kotlin on purpose: no Android, no database. Everything here is testable without a phone.
plugins {
    alias(libs.plugins.kotlin.jvm)
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    testImplementation(libs.junit)
}
