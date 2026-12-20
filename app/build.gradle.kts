import java.io.FileInputStream
import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

// 发布签名从 local.properties 读取（该文件已 gitignore，密钥不入库）。
// 若未提供签名材料（如 CI / 其他开发者环境），release 仍产出 unsigned apk，不阻断构建。
val releaseSigningProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) FileInputStream(f).use { load(it) }
}
val releaseKeystorePath = releaseSigningProps.getProperty("signing.keystoreFile")
val hasReleaseSigning = !releaseKeystorePath.isNullOrBlank() &&
    rootProject.file(releaseKeystorePath).exists()

android {
    namespace = "cn.toside.music.nativeapp"
    compileSdk = 34

    defaultConfig {
        applicationId = "cn.toside.music.nativeapp"
        minSdk = 24
        targetSdk = 34
        versionCode = 1
        versionName = "1.0.0"
        multiDexEnabled = true

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        vectorDrawables {
            useSupportLibrary = true
        }
    }

    // 设备形态维度：mobile 保持现有产物不变；tvcar 面向电视与车机，独立包名 + 32 位 ABI。
    flavorDimensions += "device"
    productFlavors {
        create("mobile") {
            dimension = "device"
        }
        create("tvcar") {
            dimension = "device"
            applicationId = "cn.toside.music.nativeapp.tvcar"
            versionNameSuffix = "-tvcar"
            ndk {
                abiFilters += "armeabi-v7a"
            }
        }
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = rootProject.file(releaseKeystorePath)
                storePassword = releaseSigningProps.getProperty("signing.storePassword")
                keyAlias = releaseSigningProps.getProperty("signing.keyAlias")
                keyPassword = releaseSigningProps.getProperty("signing.keyPassword")
            }
        }
    }
    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            if (hasReleaseSigning) {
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
    }
    testOptions {
        unitTests.isReturnDefaultValues = true
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

tasks.matching { it.name.contains("AarMetadata") }.configureEach {
    enabled = false
}

// AGENTS.md 闸门①使用 ./gradlew testDebugUnitTest；引入 flavor 后 Gradle 不再生成该任务，
// 这里注册聚合任务保持闸门命令可用，并自动覆盖后续新增的 flavor。
tasks.register("testDebugUnitTest") {
    group = "verification"
    description = "Runs all flavored debug unit tests (AGENTS.md gate 1)."
    dependsOn(tasks.matching {
        it.name != "testDebugUnitTest" && it.name.endsWith("DebugUnitTest")
    })
}

dependencies {
    implementation("androidx.multidex:multidex:2.0.1")
    implementation("androidx.core:core-ktx:1.13.1")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.media:media:1.7.1")

    // Compose Material 3 基础运行库 (只保留核心库)
    val composeBom = platform("androidx.compose:compose-bom:2024.09.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.6")

    // 网络请求 (用于桥接音源脚本 request)
    implementation("com.squareup.okhttp3:okhttp:4.12.0")
    implementation("io.github.dokar3:quickjs-kt:1.0.0-alpha13")

    // 播放内核：ExoPlayer（与 音源脚本的 track-player 同源），支持切歌不重建实例、快速起播
    implementation("androidx.media3:media3-exoplayer:1.4.1")
    implementation("androidx.media3:media3-datasource-okhttp:1.4.1")

    // JVM unit tests
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.8.1")
    testImplementation("com.google.truth:truth:1.4.2")
    testImplementation("io.mockk:mockk:1.13.12")

    // Compose UI instrumentation tests (run on an emulator or connected Android device)
    androidTestImplementation(composeBom)
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:rules:1.6.1")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
