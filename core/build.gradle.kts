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

// Real baby data, ignored by git. Tests that need it skip when the folder is missing.
val privateFixtures = rootDir.resolve("private-fixtures")
tasks.test {
    systemProperty("privateFixtures", privateFixtures.path)
    if (privateFixtures.isDirectory) inputs.dir(privateFixtures)
}
