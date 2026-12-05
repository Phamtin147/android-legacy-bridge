plugins {
    alias(libs.plugins.kotlin.jvm)
}

java {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    api(libs.kotlinx.coroutines.core)
    implementation(libs.reandroid.arsclib)
    implementation(libs.android.apksig)
    implementation(libs.smali.dexlib2)

    testImplementation(libs.junit)
}
