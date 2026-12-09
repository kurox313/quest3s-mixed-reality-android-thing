plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
}

android {
    namespace = "io.github.kurox313.roomtop"
    compileSdk = 34

    defaultConfig {
        applicationId = "io.github.kurox313.roomtop"
        minSdk = 29
        targetSdk = 34
        versionCode = 1
        versionName = "0.1.0"
    }

    signingConfigs {
        // Release signing comes from environment variables so no key is ever committed.
        create("release") {
            val storePath = System.getenv("ROOMTOP_KEYSTORE")
            if (storePath != null) {
                storeFile = file(storePath)
                storePassword = System.getenv("ROOMTOP_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("ROOMTOP_KEY_ALIAS")
                keyPassword = System.getenv("ROOMTOP_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            if (System.getenv("ROOMTOP_KEYSTORE") != null) {
                signingConfig = signingConfigs.getByName("release")
            }
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    packaging {
        resources.excludes += setOf("META-INF/LICENSE*", "META-INF/NOTICE*", "META-INF/*.kotlin_module")
    }
}

dependencies {
    implementation(libs.spatial.sdk)
    implementation(libs.spatial.toolkit)
    implementation(libs.spatial.vr)
    implementation(libs.spatial.isdk)
    implementation(libs.spatial.mruk)
    implementation(libs.spatial.compose)

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.webkit)
    implementation(libs.androidx.lifecycle.runtime)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.kotlinx.serialization.json)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.foundation)
    implementation(libs.compose.material3)
    implementation(libs.compose.material.icons)

    if (rootProject.findProject(":pluginhost") != null) {
        implementation(project(":pluginhost"))
    }

    testImplementation(libs.junit)
}
