plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
}

android {
    namespace = "com.xnksnmpy.webbox"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.xnksnmpy.webbox"
        minSdk = 26
        targetSdk = 35
        // 版本号：每次改动递增，同步在根目录 CHANGELOG.md 记一笔（设置页会显示当前版本）
        versionCode = 10
        versionName = "0.7.1"
    }

    buildTypes {
        release {
            isMinifyEnabled = false
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    kotlinOptions {
        jvmTarget = "11"
    }
    buildFeatures {
        viewBinding = true
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.activity)
    implementation(libs.androidx.recyclerview)
    implementation(libs.androidx.webkit)
    implementation(libs.material)
    implementation(libs.zxing.android.embedded)
}
