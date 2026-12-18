plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
    id("app.cash.paparazzi") // screenshot tests: ./gradlew recordPaparazziDebug
}

android {
    namespace = "com.eslpager"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.eslpager"
        minSdk = 26
        targetSdk = 35
        versionCode = 4
        versionName = "2.2"
        buildConfigField("String", "FIRMWARE_VERSION", "\"${firmwareVersion()}\"")
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"))
            // Signed with the debug key so the APK installs directly.
            // Use your own keystore before publishing anywhere.
            signingConfig = signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions {
        jvmTarget = "17"
    }
    testOptions {
        unitTests.all { it.systemProperty("user.timezone", "Europe/Berlin") }
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    sourceSets["main"].assets.srcDir(layout.buildDirectory.dir("generated/firmware"))
}

// The pager firmware ships inside the app for updates over Bluetooth.
fun firmwareDir(): File = rootProject.file("../Firmware")

fun firmwareVersion(): String {
    val h = File(firmwareDir(), "src/pager.h").takeIf { it.exists() }?.readText() ?: return "0.0"
    fun def(n: String) = Regex("#define $n (\\d+)").find(h)?.groupValues?.get(1) ?: "0"
    return "${def("PAGER_FW_MAJOR")}.${def("PAGER_FW_MINOR")}"
}

val copyFirmware by tasks.registering(Copy::class) {
    from(File(firmwareDir(), "ATC_Paper.bin"))
    into(layout.buildDirectory.dir("generated/firmware"))
}
tasks.named("preBuild") { dependsOn(copyFirmware) }

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.foundation:foundation")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")
    testImplementation("junit:junit:4.13.2")
}
