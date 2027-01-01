plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

version = 5

cloudstream {
    description = "شوف لايف (ShoofLive) — مسلسلات وأفلام وحلقات مترجمة مع كل السيرفرات وروابط التحميل."
    authors = listOf("shooflive-community")
    language = "ar"

    status = 1

    tvTypes = listOf(
        "TvSeries",
        "Movie"
    )

    iconUrl = "https://shooflive.cloud/templates/shooflive/img/favicon-32x32.png?v=4"
}

repositories {
    mavenCentral()
    maven { url = uri("https://jitpack.io") }
}

android {
    namespace = "com.shooflive"
    compileSdk = 35
    defaultConfig {
        minSdk = 21
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    kotlin {
        compilerOptions {
            jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_11)
            freeCompilerArgs.addAll(
                "-XXLanguage:+BreakContinueInInlineLambdas",
                "-Xskip-metadata-version-check"
            )
        }
    }
}

dependencies {
    val cloudstream by configurations
    implementation("com.google.android.material:material:1.13.0")
    implementation("androidx.browser:browser:1.9.0")
    implementation("androidx.room:room-ktx:2.8.0")
    testImplementation(kotlin("test"))
    cloudstream("com.lagradost:cloudstream3:pre-release")
}
