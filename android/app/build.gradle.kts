import org.gradle.api.GradleException

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.compose.compiler)
  alias(libs.plugins.kotlin.serialization)
}

fun signingProp(name: String): String? =
  (project.findProperty(name) as String?)?.takeIf { it.isNotBlank() }
    ?: System.getenv(name)?.takeIf { it.isNotBlank() }

val releaseKeystorePath = signingProp("SCREENLINK_KEYSTORE_PATH")
val releaseKeystorePassword = signingProp("SCREENLINK_KEYSTORE_PASSWORD")
val releaseKeyAlias = signingProp("SCREENLINK_KEY_ALIAS")
val releaseKeyPassword = signingProp("SCREENLINK_KEY_PASSWORD")
val allowDebugReleaseSigning = signingProp("allowDebugReleaseSigning")?.equals("true", ignoreCase = true) == true
val releaseKeystoreFile = releaseKeystorePath?.let { file(it) }?.takeIf { it.isFile }
val hasReleaseSigning = releaseKeystoreFile != null
  && !releaseKeystorePassword.isNullOrBlank()
  && !releaseKeyAlias.isNullOrBlank()
  && !releaseKeyPassword.isNullOrBlank()

android {
  sourceSets.getByName("main").assets.srcDir("../../public/chat")
  namespace = "app.screenlink.android"
  compileSdk = 36

  defaultConfig {
    applicationId = "app.screenlink.android"
    minSdk = 26
    targetSdk = 35
    versionCode = 27
    versionName = "1.0.27"

    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }

  signingConfigs {
    if (hasReleaseSigning) {
      create("release") {
        storeFile = releaseKeystoreFile
        storePassword = releaseKeystorePassword
        keyAlias = releaseKeyAlias
        keyPassword = releaseKeyPassword
        enableV1Signing = true
        enableV2Signing = true
        enableV3Signing = true
      }
    }
  }

  buildTypes {
    release {
      isMinifyEnabled = true
      isShrinkResources = false
      signingConfig = when {
        hasReleaseSigning -> signingConfigs.getByName("release")
        allowDebugReleaseSigning -> signingConfigs.getByName("debug")
        else -> null
      }
      proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
    }
  }

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }

  buildFeatures {
    compose = true
    aidl = false
    buildConfig = true
    shaders = false
  }

  packaging {
    resources {
      excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
    jniLibs {
      // The updater downloads one universal APK. Compress all ABIs in transit and
      // let the Android package installer extract the matching native libraries.
      useLegacyPackaging = true
    }
  }
}

kotlin {
  jvmToolchain(17)
}

gradle.taskGraph.whenReady {
  val buildingRelease = allTasks.any { task ->
    task.project == project && (
      task.name.equals("assembleRelease", ignoreCase = true)
        || task.name.equals("bundleRelease", ignoreCase = true)
        || task.name.equals("packageRelease", ignoreCase = true)
      )
  }
  if (buildingRelease && !hasReleaseSigning && !allowDebugReleaseSigning) {
    throw GradleException(
      "Assinatura de release obrigatória ausente. Configure SCREENLINK_KEYSTORE_PATH, " +
        "SCREENLINK_KEYSTORE_PASSWORD, SCREENLINK_KEY_ALIAS e SCREENLINK_KEY_PASSWORD " +
        "(ou passe -PallowDebugReleaseSigning=true apenas para testes locais)."
    )
  }
}

dependencies {
  val composeBom = platform(libs.androidx.compose.bom)
  implementation(composeBom)
  androidTestImplementation(composeBom)

  // Core Android
  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.activity.compose)

  // Lifecycle & ViewModel
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.viewmodel.compose)

  // Compose Material 3
  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.compose.material3)
  implementation(libs.androidx.compose.material.icons.extended)

  // Coroutines, Serialization, WebSocket, Native WebRTC
  implementation(libs.kotlinx.coroutines.android)
  implementation(libs.kotlinx.serialization.json)
  implementation(libs.okhttp)
  implementation(libs.stream.webrtc.android)
  implementation("androidx.exifinterface:exifinterface:1.3.6")
  implementation("androidx.media3:media3-transformer:1.11.1")
  implementation("androidx.media3:media3-effect:1.11.1")
  implementation("androidx.media3:media3-exoplayer:1.11.1")
  implementation("androidx.media3:media3-ui:1.11.1")

  // Tooling
  debugImplementation(libs.androidx.compose.ui.tooling)
  debugImplementation(libs.androidx.compose.ui.test.manifest)

  // Unit tests
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)

  // Instrumented tests
  androidTestImplementation(libs.androidx.compose.ui.test.junit4)
  androidTestImplementation(libs.androidx.test.core)
  androidTestImplementation(libs.androidx.test.ext.junit)
  androidTestImplementation(libs.androidx.test.runner)
  androidTestImplementation(libs.androidx.test.espresso.core)
}
