import java.util.Properties

plugins {
  alias(libs.plugins.android.application)
  alias(libs.plugins.compose.compiler)
  alias(libs.plugins.kotlin.serialization)
}

val keystoreProps = Properties().apply {
  val propsFile = rootProject.file("keystore.properties")
  if (propsFile.isFile) {
    propsFile.inputStream().use { load(it) }
  }
}

fun signingProp(propKey: String, envKey: String): String? =
  (keystoreProps.getProperty(propKey) ?: System.getenv(envKey))?.trim()?.takeIf { it.isNotEmpty() }

android {
  namespace = "com.soundflow.remote"
  compileSdk = 36
  defaultConfig {
    applicationId = "com.soundflow.remote"
    minSdk = 24
    targetSdk = 35
    versionCode = 17
    versionName = "0.9.2"
  }

  base {
    archivesName.set("SoundFlow-${android.defaultConfig.versionName}")
  }

  signingConfigs {
    create("release") {
      val storePath = signingProp("storeFile", "SOUNDFLOW_KEYSTORE_FILE")
      val storePass = signingProp("storePassword", "SOUNDFLOW_KEYSTORE_PASSWORD")
      val alias = signingProp("keyAlias", "SOUNDFLOW_KEY_ALIAS")
      val keyPass = signingProp("keyPassword", "SOUNDFLOW_KEY_PASSWORD")
      if (storePath != null && storePass != null && alias != null && keyPass != null) {
        storeFile = file(storePath)
        storePassword = storePass
        keyAlias = alias
        keyPassword = keyPass
      }
      enableV1Signing = true
      enableV2Signing = true
      enableV3Signing = true
    }
  }

  buildTypes {
    release {
      isMinifyEnabled = false
      signingConfig = signingConfigs.getByName("release")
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
    buildConfig = false
    shaders = false
  }

  packaging {
    resources {
      excludes += "/META-INF/{AL2.0,LGPL2.1}"
    }
  }
}

kotlin {
  jvmToolchain(17)
}

dependencies {
  val composeBom = platform(libs.androidx.compose.bom)
  implementation(composeBom)
  androidTestImplementation(composeBom)

  implementation(libs.androidx.core.ktx)
  implementation(libs.androidx.lifecycle.runtime.ktx)
  implementation(libs.androidx.activity.compose)
  implementation(libs.androidx.lifecycle.runtime.compose)
  implementation(libs.androidx.lifecycle.viewmodel.compose)

  implementation(libs.androidx.compose.ui)
  implementation(libs.androidx.compose.ui.tooling.preview)
  implementation(libs.androidx.compose.material3)
  implementation("androidx.compose.material:material-icons-extended")

  implementation("com.squareup.okhttp3:okhttp:4.12.0")
  implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
  implementation("com.journeyapps:zxing-android-embedded:4.3.0")

  debugImplementation(libs.androidx.compose.ui.tooling)
  testImplementation(libs.junit)
  testImplementation(libs.kotlinx.coroutines.test)
}
