"""Analysis tests for android_lint action and provider wiring."""

load("@bazel_skylib//lib:unittest.bzl", "analysistest", "asserts")
load("//rules:providers.bzl", "AndroidLintResultsInfo")

def _argument_value(argv, flag):
    for index in range(len(argv)):
        if argv[index] == flag:
            if index + 1 < len(argv):
                return argv[index + 1]
            return None
    return None

def _android_lint_action_impl(ctx):
    env = analysistest.begin(ctx)
    target = analysistest.target_under_test(env)
    asserts.true(env, AndroidLintResultsInfo in target)
    asserts.equals(env, "analysis_fixture_lint.xml", target[AndroidLintResultsInfo].output.basename)

    actions = [
        action
        for action in analysistest.target_actions(env)
        if action.mnemonic == "AndroidLint"
    ]
    asserts.equals(env, 1, len(actions))
    if actions:
        action = actions[0]
        argv = action.argv
        source = _argument_value(argv, "--src")
        custom_rule = _argument_value(argv, "--custom-rule")
        output = _argument_value(argv, "--output")

        asserts.true(env, source != None and source.endswith("/Fixture.java"))
        asserts.true(
            env,
            custom_rule != None and "compose-lint-checks" in custom_rule and custom_rule.endswith(".jar"),
        )
        asserts.equals(env, "DefaultLocale", _argument_value(argv, "--disable-check"))
        asserts.true(env, "--warnings-as-errors" in argv)

        # A global --experimental_output_paths=strip maps the output path; see the path mapping test.
        output_file = target[AndroidLintResultsInfo].output
        asserts.true(
            env,
            output in [output_file.path, "bazel-out/cfg/bin/" + output_file.short_path],
            "unexpected --output {}".format(output),
        )
        asserts.false(env, "--baseline-file" in argv)
        asserts.false(env, "--regenerate-baseline-files" in argv)

        inputs = [file.basename for file in action.inputs.to_list()]
        outputs = [file.basename for file in action.outputs.to_list()]
        asserts.true(env, "Fixture.java" in inputs)
        asserts.true(
            env,
            any(["compose-lint-checks" in input and input.endswith(".jar") for input in inputs]),
        )
        asserts.true(env, "analysis_fixture_lint.xml" in outputs)

        asserts.equals(env, "1", action.execution_info.get("supports-workers"))
        asserts.equals(env, "1", action.execution_info.get("supports-multiplex-workers"))
        asserts.equals(env, "1", action.execution_info.get("supports-multiplex-sandboxing"))
        asserts.equals(env, "1", action.execution_info.get("supports-path-mapping"))

    return analysistest.end(env)

_android_lint_action_test = analysistest.make(_android_lint_action_impl)

def _android_lint_path_mapping_impl(ctx):
    env = analysistest.begin(ctx)
    actions = [
        action
        for action in analysistest.target_actions(env)
        if action.mnemonic == "AndroidLint"
    ]
    asserts.equals(env, 1, len(actions))
    if actions:
        argv = actions[0].argv

        # An AAR and its extracted directory travel as one "aar:dir" argument, and all generated
        # inputs/outputs must resolve under bazel-out/cfg/ so the fixture never becomes vacuous.
        aar = _argument_value(argv, "--classpath-aar")
        aar_parts = aar.split(":") if aar != None else []
        asserts.equals(env, 2, len(aar_parts))
        for part in aar_parts:
            asserts.true(
                env,
                part.startswith("bazel-out/cfg/"),
                "unmapped --classpath-aar part: {}".format(part),
            )

        classpath_jar = _argument_value(argv, "--classpath-jar")
        asserts.true(
            env,
            classpath_jar != None and classpath_jar.startswith("bazel-out/cfg/"),
            "unmapped --classpath-jar: {}".format(classpath_jar),
        )

        output = _argument_value(argv, "--output")
        asserts.true(
            env,
            output != None and output.startswith("bazel-out/cfg/"),
            "unmapped --output: {}".format(output),
        )

        # Path mapping must rewrite every bazel-out/ occurrence on the command line, including
        # inside joined or flag-prefixed arguments (e.g. --flag=bazel-out/...).
        # Bazel 9 also maps the AndroidLint mnemonic on its own, so this checks the command line
        # rather than the declaration, which _android_lint_action_test covers.
        for arg in argv:
            for suffix in arg.split("bazel-out/")[1:]:
                asserts.true(
                    env,
                    suffix.startswith("cfg/"),
                    "unmapped bazel-out path in {}".format(arg),
                )

    return analysistest.end(env)

_android_lint_path_mapping_test = analysistest.make(
    _android_lint_path_mapping_impl,
    config_settings = {
        "//command_line_option:experimental_output_paths": "strip",
    },
)

def android_lint_analysis_test_suite(name):
    """Defines the android_lint analysis test suite.

    Args:
      name: Name of the generated test suite.
    """
    action_test = name + "_action_test"
    _android_lint_action_test(
        name = action_test,
        target_under_test = ":analysis_fixture_lint",
    )
    path_mapping_test = name + "_path_mapping_test"
    _android_lint_path_mapping_test(
        name = path_mapping_test,
        target_under_test = ":path_mapping_fixture_lint",
    )
    native.test_suite(
        name = name,
        tests = [
            ":" + action_test,
            ":" + path_mapping_test,
        ],
    )
