package com.rules.android.lint.cli

import com.xenomachina.argparser.ArgParser
import com.xenomachina.argparser.default
import java.nio.charset.Charset
import java.nio.file.Path
import kotlin.io.path.readLines

internal class AndroidLintActionArgs private constructor(
  parser: ArgParser,
  /** The absolute directory that every path argument resolves against. */
  val executionRoot: Path,
) {
  private fun resolve(path: String): Path = executionRoot.resolve(path).normalize()

  private val argsParserPathTransformer: String.() -> Path = {
    resolve(this)
  }
  private val argsParserAarPairPathTransformer: String.() -> Pair<Path, Path> = {
    val (aar, aarDir) = this.split(":")
    Pair(resolve(aar), resolve(aarDir))
  }

  val androidLintCliTool: Path by parser.storing(
    names = arrayOf("--android-lint-cli-tool"),
    help = "",
    transform = argsParserPathTransformer,
  )

  val label: String by parser.storing(
    names = arrayOf("--label"),
    help = "",
  )

  val androidHome: Path? by parser
    .storing(
      names = arrayOf("--android-home"),
      help = "The relative location of Android home",
      // An empty location means the toolchain has no Android home.
      transform = { ifEmpty { null }?.let { resolve(it) } },
    ).default { null }

  val jdkHome: Path? by parser
    .storing(
      names = arrayOf("--jdk-home"),
      help = "The relative location of JDK home",
      transform = argsParserPathTransformer,
    ).default { null }

  val srcs: List<Path> by parser.adding(
    names = arrayOf("--src"),
    help = "",
    transform = argsParserPathTransformer,
  )

  val output: Path by parser.storing(
    names = arrayOf("--output"),
    help = "",
    transform = argsParserPathTransformer,
  )

  val resources: List<Path> by parser
    .adding(
      names = arrayOf("--resource"),
      help = "",
      transform = argsParserPathTransformer,
    ).default { emptyList() }

  val androidManifest: Path? by parser
    .storing(
      names = arrayOf("--android-manifest"),
      help = "",
      transform = argsParserPathTransformer,
    ).default { null }

  val baselineFile: Path? by parser
    .storing(
      names = arrayOf("--baseline-file"),
      help = "",
      transform = argsParserPathTransformer,
    ).default { null }

  val config: Path? by parser
    .storing(
      names = arrayOf("--config-file"),
      help = "",
      transform = argsParserPathTransformer,
    ).default { null }

  val customChecks: List<Path> by parser
    .adding(
      names = arrayOf("--custom-rule"),
      help = "",
      transform = argsParserPathTransformer,
    ).default { emptyList() }

  val classpath: List<Path> by parser
    .adding(
      names = arrayOf("--classpath-jar"),
      help = "",
      transform = argsParserPathTransformer,
    ).default { emptyList() }

  val classpathAarPairs: List<Pair<Path, Path>> by parser
    .adding(
      names = arrayOf("--classpath-aar"),
      help = "",
      transform = argsParserAarPairPathTransformer,
    ).default { emptyList() }

  val autofix: Boolean by parser
    .flagging(
      names = arrayOf("--autofix"),
      help = "TODO Not supported yet",
    ).default { false }

  val regenerateBaselineFile: Boolean by parser
    .flagging(
      names = arrayOf("--regenerate-baseline-files"),
      help = "",
    ).default { false }

  val warningsAsErrors: Boolean by parser
    .flagging(
      names = arrayOf("--warnings-as-errors"),
      help = "",
    ).default { false }

  val enableChecks: List<String> by parser
    .adding(
      names = arrayOf("--enable-check"),
      help = "",
    ).default { emptyList() }

  val disableChecks: List<String> by parser
    .adding(
      names = arrayOf("--disable-check"),
      help = "",
    ).default { emptyList() }

  val compileSdkVersion: String by parser.storing(
    names = arrayOf("--compile-sdk-version"),
    help = "",
  )

  val javaLanguageLevel: String by parser.storing(
    names = arrayOf("--java-language-level"),
    help = "",
  )

  val kotlinLanguageLevel: String by parser.storing(
    names = arrayOf("--kotlin-language-level"),
    help = "",
  )

  val enableCheckDependencies: Boolean by parser
    .flagging(
      names = arrayOf("--enable-check-dependencies"),
      help = "",
    ).default { false }

  companion object {
    /**
     * Parses [args], reading them from the `@flagfile` when that is the only argument.
     *
     * The flagfile and every path argument resolve against [executionRoot] rather than the
     * process's working directory, which differs from it for multiplex sandboxed requests.
     */
    internal fun parseArgs(
      args: List<String>,
      executionRoot: Path,
    ): AndroidLintActionArgs {
      require(executionRoot.isAbsolute) { "The execution root must be absolute: $executionRoot" }
      // TODO Need to handle the --flagfile argument here
      val unwrappedArgs: Array<String> =
        if (args.size == 1 && args[0].startsWith("@")) {
          executionRoot
            .resolve(args[0].removePrefix("@"))
            .normalize()
            .readLines(Charset.defaultCharset())
            .toTypedArray()
        } else {
          args.toTypedArray()
        }

      return AndroidLintActionArgs(ArgParser(unwrappedArgs), executionRoot.normalize())
    }
  }
}
