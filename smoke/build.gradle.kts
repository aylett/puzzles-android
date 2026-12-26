plugins {
  alias(libs.plugins.android.test)
}

// Tests the app as it ships, after R8, by driving it from another process as a player would.
// Instrumented tests inside :app cannot: they run in the app's process and share its libraries, so
// R8 would have to be told to keep whatever they use, and it would no longer be the same app.
android {
  namespace = "uk.aylett.puzzles.smoke"
  compileSdk {
    version = release(37) { minorApiLevel = 1 }
  }

  defaultConfig {
    minSdk = 26
    targetSdk = 37
    testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
  }

  buildTypes {
    create("release") {
      signingConfig = signingConfigs.getByName("debug")
    }
  }

  targetProjectPath = ":app"
  experimentalProperties["android.experimental.self-instrumenting"] = true

  compileOptions {
    sourceCompatibility = JavaVersion.VERSION_17
    targetCompatibility = JavaVersion.VERSION_17
  }
}

// Everything here is test code, though Android's test plugin keeps it in src/main.
sonar {
  properties {
    // Excluding rather than emptying sonar.sources, as the scanner adds Android's manifest and
    // source directories to that itself, and then refuses to index a file twice.
    property("sonar.exclusions", "**/*")
    property("sonar.tests", "src/main")
  }
}

androidComponents {
  beforeVariants { it.enable = it.buildType == "release" }
}

dependencies {
  implementation(libs.androidx.test.junit)
  implementation(libs.androidx.test.runner)
  implementation(libs.androidx.test.uiautomator)
}

kotlin {
  compilerOptions {
    allWarningsAsErrors = true
  }
}
