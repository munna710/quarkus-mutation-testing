# Quarkus Mutation Testing

Mutation testing for the annotations that Quarkus resolves at build time. The extension takes away one security,
transaction or validation annotation at a time (`@RolesAllowed`, `@Transactional`, `@NotBlank` and the like) and
checks that a test of the application notices.

The extension is experimental and not released yet.

## Why

A test that calls a secured resource as an administrator and expects `200` passes with `@RolesAllowed("admin")` and
still passes when the annotation is deleted. PIT does not cover this, because it mutates the bodies of methods and
not the annotations that Quarkus reads while it builds the application.

## Usage

Add the extension to the application with the `test` scope and run the tests with one property:

```
mvn test -Dquarkus.mutation-testing.enabled=true
```

Every `@QuarkusTest` class is repeated for the mutants that its tests reach, in the same application, and the run
ends with a summary:

```
Mutation testing: 8 mutants, 3 killed, 1 survived, 1 undecided, 1 without coverage, 2 not switched
No test notices when VerdictsResource#unchecked is no longer @RolesAllowed. Reached by: VerdictsTest
No test reaches VerdictsResource#untested, which is @Transactional.
```

The [guide](docs/modules/ROOT/pages/index.adoc) explains the results, the configuration, what is not mutated and
what a run costs.

## The prototype

[spike/](spike/README.md) has the script the idea was first tried with, and
[the measurements](spike/hot-jvm-measurements.md) made with it.

## Contributing

See [CONTRIBUTING.md](CONTRIBUTING.md) for how to build, test, and contribute to the extension.

## License

Apache License 2.0.
