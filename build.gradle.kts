plugins {
  alias(libs.plugins.android.application) apply false
  alias(libs.plugins.android.library) apply false
  alias(libs.plugins.android.test) apply false
  alias(libs.plugins.kotlin.android) apply false
  alias(libs.plugins.kotlin.compose) apply false
  alias(libs.plugins.kotlin.serialization) apply false
  alias(libs.plugins.aboutlibraries) apply false
  alias(libs.plugins.sonarqube)
  alias(libs.plugins.spotless)
  id("eu.aylett.conventions.ide-support") version "0.7.1"
}

// Only CI runs `sonar`. It reads the coverage reports that Android's Gradle plugin writes under each
// module when built with -Pcoverage, so those tasks must have run first; see build.yml.
sonar {
  properties {
    property("sonar.organization", "aylett")
    property("sonar.projectKey", "aylett_puzzles-android")
    property(
      "sonar.coverage.jacoco.xmlReportPaths",
      listOf("app", "engine").flatMap { module ->
        listOf("test/debug", "androidTest/debug/connected").map { kind ->
          rootProject.file("$module/build/reports/coverage/$kind/report.xml").path
        }
      },
    )
    // build-logic is an included build, which the scanner does not see by itself. It is checked for
    // issues but has no tests to measure.
    property("sonar.sources", "build-logic/src/main")
    property("sonar.coverage.exclusions", "build-logic/**")
  }
}

spotless {
  kotlin {
    target("**/src/**/*.kt")
    ktlint()
      // Compose names composable functions in PascalCase, which the standard naming rule would
      // otherwise flag on every screen and dialog. Set here rather than in .editorconfig because
      // Spotless does not pick the project's .editorconfig up for this step.
      .editorConfigOverride(
        mapOf("ktlint_function_naming_ignore_when_annotated_with" to "Composable"),
      )
    licenseHeaderFile(rootProject.file("config/license-header.txt"))
  }
  kotlinGradle {
    target("**/*.gradle.kts")
    ktlint()
  }
}
