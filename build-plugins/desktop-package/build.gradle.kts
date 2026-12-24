plugins {
    alias(libs.plugins.kotlinJvm)
}

kotlin.sourceSets.main { kotlin.srcDir("src") }

dependencies {
    implementation(libs.proguard.base)
}
