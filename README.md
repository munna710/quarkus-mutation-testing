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
java spike/AnnotationMutationRunner.java integration-tests
```

The runner expects a module whose tests pass and that has been compiled into `target/classes`. It needs JDK 25.

## Results so far

Run on a copy of two apps from `quarkusio/quarkus-quickstarts` (Quarkus 4.0.2). Nothing was reported upstream.

| App | Mutants | Killed | Survived | Time |
|---|---|---|---|---|
| `security-jwt-quickstart` | 3 | 2 | 1 | 25 s |
| `validation-quickstart` | 2 | 2 | 0 | 18 s |

In `security-jwt-quickstart`, removing `@RolesAllowed({"User", "Admin"})` from `/secured/roles-allowed` breaks no
test. The tests call it with valid tokens (200) or invalid tokens (401, produced by authentication, not by the
annotation). No test calls it without a token or with another role.

## Limitations

- Only method and parameter annotations are scanned, not constraints on fields.
- Every mutant runs the whole test suite, and the time includes the Maven start. There is no test selection.
- Equivalent mutants are not handled.
- Tested on a handful of targets, not on large projects.
- The spike uses the JDK ClassFile API. Quarkus code should use `io.smallrye.classfile` instead.

## License

Apache License 2.0.
