plugins {
    id("com.android.library")
    id("org.jetbrains.kotlin.android")
}

version = 1

cloudstream {
    description = "إضافة قصة عشق (3isk) لمشاهدة المسلسلات التركية والعربية من موقع u.3seq.cam مع دعم السيرفرات المتعددة."
    authors = listOf("shooflive-community")
    language = "ar"

    status = 1

    tvTypes = listOf(
        "TvSeries",
        "Movie"
    )

    iconUrl = "https://u.3seq.cam/wp-content/uploads/2025/04/logo.png"
}

repositories {
    mavenCentral()
    maven { url = uri("https://jitpack.io") }
}

android {
    namespace = "com.esheeq"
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
