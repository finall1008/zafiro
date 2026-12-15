import org.jetbrains.kotlin.gradle.tasks.KotlinCompile

plugins {
    id("com.android.library") version "9.1.1"
    id("org.jetbrains.kotlin.plugin.compose") version "2.2.0"
}

android {
    namespace = "com.aritxonly.teak.common"
    compileSdk = 37

    defaultConfig {
        minSdk = 26
        consumerProguardFiles("consumer-rules.pro")
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
    }
}

tasks.withType<KotlinCompile>().configureEach {
    compilerOptions {
        // WHY: Miuix 0.9.5-rc01 is compiled with Kotlin 2.4.x while Zafiro pins Kotlin 2.2.0 for KSP/LaTeX compatibility.
        freeCompilerArgs.add("-Xskip-metadata-version-check")
    }
}

val miuixVersion = "0.9.5-rc01"
val composeVersion = "1.13.0-rc01"

dependencies {
    api("org.jetbrains.compose.runtime:runtime:$composeVersion")
    api("org.jetbrains.compose.foundation:foundation:$composeVersion")
    api("org.jetbrains.compose.ui:ui:$composeVersion")
    api("org.jetbrains.compose.animation:animation:$composeVersion")
    api("androidx.compose.material3:material3:1.5.0-alpha22")
    api("top.yukonga.miuix.kmp:miuix-ui:$miuixVersion")
    api("top.yukonga.miuix.kmp:miuix-preference:$miuixVersion")
    api("top.yukonga.miuix.kmp:miuix-glass:$miuixVersion")
    api("top.yukonga.miuix.kmp:miuix-nav:$miuixVersion")
    api("top.yukonga.miuix.kmp:miuix-blur:$miuixVersion")
    api("top.yukonga.miuix.kmp:miuix-icons:$miuixVersion")
    api("io.github.kyant0:shapes:1.2.0")
    api("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    api("androidx.activity:activity-compose:1.13.0")
}
