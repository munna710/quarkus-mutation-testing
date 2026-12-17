# Running mutants inside one dev mode JVM

Measured on 2026-12-16 with `spike/AnnotationMutationRunner.java` and `spike/ScaleAppGenerator.java`.

## Question

The first version of the runner started `mvn surefire:test` for every mutant, which costs about 10 seconds per
mutant even on a module with eight tests. Does that cost go away if the mutants run inside one long lived JVM?

## What was tried

`--mode=dev` starts `mvn quarkus:dev` once. For every mutant the runner writes the mutated class file into
`target/classes` and calls a test tool of the Dev MCP endpoint (`/q/dev-mcp`). Dev mode notices the changed class
file, augments the test application again inside the same JVM and runs the tests. The runner then restores the class
file. Nothing in Quarkus was changed.

`--mode=maven` is the previous behaviour, kept for comparison.

Dev mode is started with `quarkus.live-reload.enabled=false`. Without it, the HTTP call to the Dev MCP endpoint also
restarted the dev application itself, which is not needed to run the tests.

## Test applications

`ScaleAppGenerator` writes a Quarkus application with one resource, one service and one test class per domain. Every
resource has five annotation targets (`@RolesAllowed` twice, `@Transactional`, `@NotBlank` twice) and every test class
has nine tests. Two of the five annotations are only tested on the happy path, so the expected result is three mutants
killed and two survived per domain. That gives a known answer to check the runner against.

## Results

Median time per mutant. "All tests" runs the whole suite for every mutant. "One test class" runs only the test class
of the mutated resource.

| Application | Tests | Mutants | `maven`, all tests | `dev`, all tests | `dev`, one test class |
|---|---|---|---|---|---|
| `integration-tests` of this repository | 8 | 3 | 12.1 s | 0.5 s | not run |
| 10 domains | 90 | 50 | 8.5 s | 0.57 s | 0.52 s |
| 40 domains | 360 | 200 | 12.3 s | 1.5 s | 0.61 s |
| 100 domains | 900 | 500 | 16.7 s | 2.6 s | 1.06 s |

Time for the whole run, without the start of dev mode and the baseline run (15 to 40 seconds, paid once):

| Application | Mutants | `dev`, all tests | `dev`, one test class | `maven`, all tests |
|---|---|---|---|---|
| 10 domains | 50 | 30 s | 25 s | about 7 min, extrapolated |
| 40 domains | 200 | 335 s | 131 s | about 41 min, extrapolated |
| 100 domains | 500 | not run in full | 579 s | about 2 h 19 min, extrapolated |

The `maven` column was measured on a sample of 5 mutants per application, and the totals are that median multiplied
by the number of mutants. `dev`, all tests, on 100 domains was measured on a sample of 25 mutants. Every other cell is
a full run.

Every run reported exactly the expected result (three killed and two survived per domain, each mutant killed by the
test written for it) and no run ended in error. In total about 1100 mutants were run in dev mode.

## The same run on GitHub Actions

The `Mutation spike` workflow runs the sample module and a generated application with 40 domains on an
`ubuntu-latest` runner, and fails when the result is not the expected one. One run, on 2026-12-16:

| Application | Mutants | Mode | Median per mutant | Mutants in total |
|---|---|---|---|---|
| `integration-tests` | 3 | `dev`, all tests | 0.41 s | 1 s |
| 40 domains | 200 | `dev`, one test class | 0.54 s | 108 s |
| 40 domains | 5, sampled | `maven`, all tests | 9.8 s | 49 s |

The result was the expected one (120 killed, 80 survived, no error). The first attempt of that run failed before any
mutant ran, because Maven Central answered 429 while dev mode downloaded `quarkus-devui`. Dev mode needs dependencies
that the normal build does not download.

## What this shows

- Keeping the JVM alive removes most of the cost per mutant. With the same tests it is 6 to 15 times less on the
  generated applications and 24 times less on the small module of this repository.
- Running the whole suite for every mutant still grows with the size of the suite (0.57 s, 1.5 s, 2.6 s).
- With one test class per mutant the time grows more slowly (0.52 s, 0.61 s, 1.06 s), 16 to 20 times less than
  `maven` mode. What remains is probably the augmentation and the start of the application, which grow with the
  number of classes. That split was not measured here.

## What this does not show

- The applications are generated and uniform. They have no database, no Dev Services and no test resources. A real
  application starts more slowly and its restart inside dev mode costs more.
- Every figure is a single run on a desktop machine (Ryzen 5 5600GT, 12 threads, JDK 25, Maven 4.0.0-rc-7, Quarkus
  4.0.2) that was busy with other work, with a load average between 6 and 17. Treat the numbers as orders of magnitude.
- The time per mutant rose during two of the long runs (about 20% between the first and the last fifth of the 500
  mutant run, about 45% in the 200 mutant run with all tests). The rise came in steps, not gradually, and the load
  average of the machine was near 17 at the end of the 500 mutant run. A second run of the 200 mutants with one test
  class, with the load average steady between 7 and 8.5, did not show it: the median per tenth of the run went from
  645 ms to 544 ms. The rise is therefore attributed to the load of the machine, not to the JVM.
- In that second run the dev mode JVM was sampled with `jstat` every 5 seconds. It did no full garbage collection,
  and the lowest values of used metaspace rose from 153 MB to 191 MB over the 200 mutants, which looked like a class
  loader leak.
- A third run of the same 200 mutants checked that. Every 12 seconds a full garbage collection was forced with
  `jcmd GC.class_histogram` and the live instances of `QuarkusClassLoader` were counted. The count stayed at 12 or 13
  from the 6th to the 200th restart, used metaspace stayed between 132 MB and 136 MB, and the loaded classes went from
  33261 to 33982. The class loaders of previous restarts are collected, so the growth seen before was unloading that
  had not happened yet, not a leak. In the same run the mutants per sample dropped from about 18 to about 10 while the
  load average of the machine went from 6 to 12, and recovered when it came down.
- "One test class" is a naming convention (`FooResource` to `FooTest`) that happens to be right for the generated
  application. It is not a selection strategy. It only shows what a mutant costs when the right tests are known.
- `--select=affected` uses the `runAffectedTests` tool of dev mode and ran every test for every mutant. In Quarkus
  4.0.2 the tool scans for changed classes, discards the result, and then
  `TestSupport.runAffectedTestsSynchronously` scans again, finds nothing and falls back to running everything. This was
  read in the code and matches what was measured, but it was not confirmed with the Quarkus team.
- Selecting tests from the classes they touch can miss the test that matters here. A test that expects a 403 never
  enters the protected method.
- Mutants ran one at a time. Nothing was run in parallel.

## How to repeat

```
java spike/ScaleAppGenerator.java /tmp/scale-app 40
(cd /tmp/scale-app && mvn test)
java spike/AnnotationMutationRunner.java /tmp/scale-app --mode=dev --select=sibling --csv=/tmp/dev.csv
java spike/AnnotationMutationRunner.java /tmp/scale-app --mode=maven --sample=5 --csv=/tmp/maven.csv
```

In `dev` mode the application listens on port 18080 and the tests on 18081, and `--port` changes both. In `maven`
mode the tests use the port of the module, 8081 by default. Extra arguments are passed to Maven, for example
`-Dquarkus.http.test-port=18081`.
