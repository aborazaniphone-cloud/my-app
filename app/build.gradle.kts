import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

fun prop(name: String, default: String = ""): String =
    (System.getenv(name) ?: project.findProperty(name)?.toString() ?: default)

android {
    namespace = "com.sawti.studio"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.sawti.studio"
        minSdk = 26
        targetSdk = 35
        // CI build number drives the version so every build is a valid in-app update.
        val run = (System.getenv("GITHUB_RUN_NUMBER") ?: "5").toInt()
        versionCode = run
        versionName = "1.4.$run"
        buildConfigField("String", "DEFAULT_API_KEY", "\"${prop("ELEVEN_API_KEY")}\"")
    }

    signingConfigs {
        create("release") {
            storeFile = file("sawti-release.jks")
            storePassword = prop("SAWTI_STORE_PASSWORD")
            keyAlias = prop("SAWTI_KEY_ALIAS", "sawti")
            keyPassword = prop("SAWTI_KEY_PASSWORD")
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
        debug {
            signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    lint {
        checkReleaseBuilds = false
        abortOnError = false
    }

    packaging {
        resources.excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
}

kotlin {
    compilerOptions { jvmTarget.set(JvmTarget.JVM_17) }
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2024.12.01")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-extended")

    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("androidx.security:security-crypto:1.1.0-alpha06")
    implementation("androidx.documentfile:documentfile:1.0.1")
}
