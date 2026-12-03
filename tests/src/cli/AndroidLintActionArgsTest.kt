package com.rules.android.lint.cli

import org.assertj.core.api.Assertions.assertThat
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.JUnit4
import java.nio.file.Paths

@RunWith(JUnit4::class)
class AndroidLintActionArgsTest {
  @Test
  fun `does parse all arguments`() {
    val executionRoot = Paths.get("/sandbox")
    val parseArgs =
      AndroidLintActionArgs.parseArgs(
        args =
          listOf(
            "--label",
            "test",
            "--android-lint-cli-tool",
            "path/to/cli.jar",
            "--android-home",
            "external/androidsdk",
            "--src",
            "path/to/Foo.kt",
            "--output",
            "output.jar",
            "--resource",
            "path/to/resource/strings.xml",
            "--android-manifest",
            "AndroidManifest.xml",
            "--jdk-home",
            "external/jdk",
            "--baseline-file",
            "lib_lint_baseline.xml",
            "--config-file",
            "lint_config.xml",
            "--custom-rule",
            "custom_rule.jar",
            "--classpath-jar",
            "classpath.jar",
            "--classpath-aar",
            "classpath.aar:aar_directory",
            "--autofix",
            "--regenerate-baseline-files",
            "--warnings-as-errors",
            "--enable-check",
            "custom-check",
            "--disable-check",
            "custom-disabled-check",
            "--compile-sdk-version",
            "1.6",
            "--java-language-level",
            "1.7",
            "--kotlin-language-level",
            "1.8",
            "--enable-check-dependencies",
          ),
        executionRoot = executionRoot,
      )

    assertThat(parseArgs.label).isEqualTo("test")
    assertThat(parseArgs.androidHome).isEqualTo(executionRoot.resolve("external/androidsdk"))
    assertThat(parseArgs.srcs).containsExactly(executionRoot.resolve("path/to/Foo.kt"))
    assertThat(parseArgs.output).isEqualTo(executionRoot.resolve("output.jar"))
    assertThat(parseArgs.androidManifest).isEqualTo(executionRoot.resolve("AndroidManifest.xml"))
    assertThat(parseArgs.jdkHome).isEqualTo(executionRoot.resolve("external/jdk"))
    assertThat(
      parseArgs.resources,
    ).containsExactly(executionRoot.resolve("path/to/resource/strings.xml"))
    assertThat(parseArgs.baselineFile).isEqualTo(executionRoot.resolve("lib_lint_baseline.xml"))
    assertThat(parseArgs.config).isEqualTo(executionRoot.resolve("lint_config.xml"))
    assertThat(parseArgs.customChecks).containsExactly(executionRoot.resolve("custom_rule.jar"))
    assertThat(parseArgs.classpath)
      .containsExactly(executionRoot.resolve("classpath.jar"))
    assertThat(parseArgs.classpathAarPairs)
      .containsExactly(
        executionRoot.resolve("classpath.aar") to executionRoot.resolve("aar_directory"),
      )
    assertThat(parseArgs.autofix).isTrue
    assertThat(parseArgs.regenerateBaselineFile).isTrue
    assertThat(parseArgs.warningsAsErrors).isTrue
    assertThat(parseArgs.enableChecks).containsExactly("custom-check")
    assertThat(parseArgs.disableChecks).containsExactly("custom-disabled-check")
    assertThat(parseArgs.compileSdkVersion).isEqualTo("1.6")
    assertThat(parseArgs.javaLanguageLevel).isEqualTo("1.7")
    assertThat(parseArgs.kotlinLanguageLevel).isEqualTo("1.8")
    assertThat(parseArgs.enableCheckDependencies).isTrue()
  }

  @Test
  fun `empty android home means the toolchain has none`() {
    val parseArgs =
      AndroidLintActionArgs.parseArgs(
        args =
          listOf(
            "--android-lint-cli-tool",
            "cli.jar",
            "--label",
            "test",
            "--output",
            "output.xml",
            "--compile-sdk-version",
            "34",
            "--java-language-level",
            "17",
            "--kotlin-language-level",
            "1.9",
            "--android-home",
            "",
          ),
        executionRoot = Paths.get("/sandbox"),
      )

    assertThat(parseArgs.androidHome).isNull()
  }
}
