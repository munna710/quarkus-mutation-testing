# Quarkus Mutation Testing

Proof of concept for mutation testing of Quarkus annotations. Not released, not a Quarkiverse project yet.

## The problem

PIT mutates method bodies and works inside a `@QuarkusTest` (checked with PIT 1.31.0 and Quarkus 4.0.2). It does not
help with annotations that Quarkus resolves at build time, such as `@RolesAllowed`, `@Transactional` or `@Valid`.
Quarkus reads them during augmentation, so a test suite can pass even if nothing verifies that the annotation is
effective.

## What is here

`spike/AnnotationMutationRunner.java` removes one annotation at a time from the compiled classes of a module
(method and parameter annotations), runs the tests against the mutated classes and restores the original class file.
A mutant that no test notices is reported as survived.

Mutating the bytecode before augmentation is what makes the change visible to Quarkus. Removing the annotation with
an `AnnotationsTransformerBuildItem` (the `quarkus.mutation-testing.annotation-mutant` build step in this repository)
only works for what ArC reads from its own annotation store:

| Annotation | Build step | Bytecode mutation |
|---|---|---|
| `@Transactional` | mutant killed | mutant killed |
| `@RolesAllowed` | survives, no effect | mutant killed |
| `@NotBlank` on a parameter | survives, no effect | mutant killed |

## Usage

```
mvn install -DskipTests
cd integration-tests && mvn test && cd ..
java spike/AnnotationMutationRunner.java integration-tests --mode=dev
```

The runner expects a module whose tests pass and that has been compiled into `target/classes`. It needs JDK 25.

`--mode=dev` starts `mvn quarkus:dev` once and runs every mutant inside that JVM, through the Dev MCP endpoint.
`--mode=maven` (the default) starts `mvn surefire:test` for every mutant. A mutant is reported as `KILLED`, `SURVIVED`
or `ERROR`. `ERROR` means the tests could not run, for example because the application did not start, and is tried
once more before it is reported.

## Results so far

Run on a copy of two apps from `quarkusio/quarkus-quickstarts` (Quarkus 4.0.2). Nothing was reported upstream.

| App | Mutants | Killed | Survived | Time |
|---|---|---|---|---|
| `security-jwt-quickstart` | 3 | 2 | 1 | 25 s |
| `validation-quickstart` | 2 | 2 | 0 | 18 s |

In `security-jwt-quickstart`, removing `@RolesAllowed({"User", "Admin"})` from `/secured/roles-allowed` breaks no
test. The tests call it with valid tokens (200) or invalid tokens (401, produced by authentication, not by the
annotation). No test calls it without a token or with another role.

## Time per mutant

Starting Maven for every mutant costs about as much as a normal run of the tests, 8 to 17 seconds per mutant on the
applications measured. Inside one dev mode JVM a mutant costs 5% to 10% of a normal run, which is 0.5 to 1.5 seconds
when only the test class of the mutated resource runs. Applying one mutant per class at the same time brought 500
mutants down to 18 seconds on a generated application.

Dev mode augments and starts the test application again for every test run, also when no class changed, so that cost
is not tied to the mutant. `--mode=switch` starts the application once with `mvn surefire:test` and switches each
mutant on at run time through the extension of this repository. It handles the security annotations (`@RolesAllowed`,
`@DenyAll`, `@Authenticated`, `@PermissionsAllowed`) and `@Transactional` on a method, and constraints and `@Valid`
on a method or a parameter. A mutant then costs 25 to 50 milliseconds. 200 `@RolesAllowed` mutants added 10% to 35%
to a normal test run of an application with 900 tests. With the three kinds together, the 200 mutants of an
application with 360 tests took 13 seconds against 8 for the normal test run (one run), with the same result for
every mutant as the mutation of the bytecode.

On a real application with a database and 13072 tests, the 36 `@Transactional` mutants took 263 seconds in switch
mode, against 750 to 930 for one run of the tests, and got the same results as the mutation of the bytecode, which
took 1183 seconds with the same choice of tests. `spike/hot-jvm-measurements.md` has the details.

The switch mode chooses the tests from coverage, not from names. While the tests run without mutants, the extension
records which test classes reach each annotated method, and a mutant only runs with those. A mutant that no test
reaches is reported as `NO_COVERAGE` without running anything. A test that fails when it runs a second time in the
same application is not counted, and the mutants that only such a test could decide are run once more in an
application of their own.

What the switch cannot reproduce is left to the other modes: an overloaded method, a method of a class that carries
the same kind of annotation itself, a constraint declared in an interface or an abstract class, `@Transactional` with
`MANDATORY` or `NEVER`, and a transactional method that returns its result later, such as a `Uni`.

The applications were generated for the measurement, see
[spike/hot-jvm-measurements.md](spike/hot-jvm-measurements.md) for the method, the numbers, the comparison with PIT
and what they do not show.

## Limitations

- Only method and parameter annotations are scanned, not constraints on fields.
- Only `--mode=switch` selects the tests from recorded coverage. In the other modes every mutant runs the whole test
  suite, unless `--select=sibling` is used, which relies on a naming convention.
- Annotations on a class are not mutated, only those on methods and parameters.
- `--mode=dev` depends on the Dev MCP tools of dev mode and was only tried with Quarkus 4.0.2.
- Equivalent mutants are not handled.
- Tested on two quickstarts and on generated applications, not on large real projects.
- The spike uses the JDK ClassFile API. Quarkus code should use `io.smallrye.classfile` instead.

## License

Apache License 2.0.
