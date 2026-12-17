# Contributing to Quarkus Mutation Testing

Contributions are welcome, from bug reports and documentation improvements to new features and tests.

This extension is part of the Quarkiverse and follows the conventions of Quarkus itself. Before opening an issue or pull request, please read:

- [Quarkus Contributing Guide](https://github.com/quarkusio/quarkus/blob/main/CONTRIBUTING.md)
- [Quarkus Code of Conduct](https://github.com/quarkusio/quarkus/blob/main/CODE_OF_CONDUCT.md)
- [Quarkus AI Usage Policy](https://github.com/quarkusio/quarkus/blob/main/AI_POLICY.md)
- [Quarkiverse Wiki](https://github.com/quarkiverse/quarkiverse/wiki)

## Finding something to work on

Check the [open issues](https://github.com/quarkiverse/quarkus-mutation-testing/issues). If you are new to the project, look at issues labeled [`good first issue`](https://github.com/quarkiverse/quarkus-mutation-testing/labels/good%20first%20issue). For questions or larger design ideas, feel free to open an issue or reach out on [Quarkus Zulip](https://quarkusio.zulipchat.com/).

## Repository layout

- `runtime/` — Runtime components, JUnit `MutantInvocations` extension, active mutant switches, coverage, and reporting.
- `deployment/` — Build steps (`@BuildStep`), mutant discovery, bytecode transformation, Dev UI page/actions, and extension tests.
- `integration-tests/` — Sample application and Maven test executions exercising real verdicts, reports, and thresholds.
- `docs/` — User guide (`docs/modules/ROOT/pages/index.adoc`) and generated configuration reference.

## Building and testing

### Prerequisites

- **Java 21** or later
- **Maven**

### Running the full build

```bash
mvn clean install
```

Notes:

- Source formatting and import sorting run automatically during the build via `quarkiverse-parent`.
- If port `8081` is already in use on your machine, pass `-Dquarkus.http.test-port=0`.
- `integration-tests` runs multiple Surefire executions, including an execution that verifies threshold failures (`Tests run: 11, Failures: 1` in the console output); this failure is expected and the overall Maven build exits with `BUILD SUCCESS`.

## Submitting pull requests

1. Fork the repository and create a branch from `main`.
2. Write focused tests covering your change (existing tests live in `deployment/src/test` and `integration-tests/src/test`).
3. Make sure the full `mvn clean install` build passes.
4. Use [Conventional Commits](https://www.conventionalcommits.org/) and sign off your commits with the Developer Certificate of Origin (`git commit -s`).
5. Reference the related issue in the commit or PR description (for example `Closes #123` or `Part of #123`).
