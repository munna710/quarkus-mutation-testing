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

The `Mutation spike` workflow runs the sample module and generated applications with 40, 100 and 200 domains on
`ubuntu-latest` runners, and fails when the result is not the expected one. Median time per mutant in the run of
2026-12-17:

| Application | Tests | Mutants | `maven`, all tests | `dev`, all tests | `dev`, one test class |
|---|---|---|---|---|---|
| 40 domains | 360 | 200 | 12.2 s | 1.3 s | 0.65 s |
| 100 domains | 900 | 500 | 12.6 s | 2.2 s | 0.93 s |
| 200 domains | 1800 | 1000 | 15.2 s | 4.1 s | 1.5 s |

`dev`, one test class, is a full run. `maven` is a sample of 5 mutants and `dev`, all tests, a sample of 25. Every run
reported the expected result (three killed and two survived per domain, no error). The run before this one gave 0.41 s,
0.89 s and 1.7 s for the last column, so two runs on these runners differ by up to about 60% on the small
application and about 10% on the large one.

The first attempt of an earlier run failed before any mutant ran, because Maven Central answered 429 while dev mode
downloaded `quarkus-devui`. Dev mode needs dependencies that the normal build does not download.

## Compared with a normal run of the tests

The runner also times one `mvn surefire:test` of the module without mutants and compares the whole mutation run with
it, the start of dev mode and the baseline run included. Same run on GitHub Actions, `dev` with one test class:

| Application | Normal run | Mutation run | Time | Test executions |
|---|---|---|---|---|
| 40 domains, 200 mutants | 360 tests in 12.2 s | 149 s | 12 times | 1800, 5 times |
| 100 domains, 500 mutants | 900 tests in 13.1 s | 493 s | 38 times | 4500, 5 times |
| 200 domains, 1000 mutants | 1800 tests in 15.3 s | 1551 s | 102 times | 9000, 5 times |

One mutant costs 5% to 10% of a normal run of the tests (0.65 s of 12.2 s, 1.5 s of 15.3 s). With one Maven build for
every mutant it costs about 100% (12.2 s of 12.2 s, 15.2 s of 15.3 s).

The cost of the whole application grows faster than the application. Twice the classes means twice the mutants, and
every mutant also costs about twice as much, because the application is restarted for every mutant.

## Where the time of one mutant goes

A 40 second Java Flight Recorder profile of the dev mode JVM was taken while it ran mutants of the 100 domain
application with one test class per mutant. The share of time was estimated from the 10 ms intervals in which each
phase had a running thread:

| Phase | Share |
|---|---|
| Augmentation (build steps) | about 66% |
| Test discovery | about 24% |
| Start of the application | about 5% |
| Running the tests | about 2.5% |

The build steps with the most samples were `ResteasyReactiveProcessor`, `ArcProcessor`, `ApplicationArchiveBuildStep`
and `ConfigGenerationBuildStep`. In the discovery phase the samples were in the annotation scan of JUnit and in
reading Jandex indexes, also when a single test class was asked for. This is one profile, read from stack samples,
and 37% of the intervals had no running Java thread at all.

## Mutants of a few classes

`--include` limits the mutants to the classes that match a pattern, as a pull request that changes two classes would.
On the 100 domain application, on the desktop machine:

| Mutants | Mutant time | Start of dev mode and baseline | Whole run | Normal run |
|---|---|---|---|---|
| 10 (6 killed, 4 survived) | 11 s | 32 s | 44 s | 900 tests in 19.4 s |

The whole run is 2.3 times a normal run, and most of it is the fixed cost. The baseline still runs every test twice,
which is not needed when only a few test classes are going to be used.

## One restart for many mutants

`--batch` applies one mutant per class at the same time and runs all the tests once. A mutant is killed when a test of
the test class named after its class fails. The generated applications have five mutants per class, so the whole
application needs five restarts. On the desktop machine:

| Application | Mutants | One at a time, one test class | Batches | Whole run with batches | Normal run |
|---|---|---|---|---|---|
| 40 domains | 200 | 131 s | 10 s | 37 s | 360 tests in 14.8 s |
| 100 domains | 500 | 579 s | 18 s | 48 s | 900 tests in 19.8 s |

The whole run is about 2.4 times a normal run. All 200 and all 500 mutants got the same verdict as when they ran one
at a time.

This works this well because the classes of the generated applications do not depend on each other and the naming
convention says which mutant a failing test belongs to. In a real application two mutants of the same batch can
affect the same test, and saying which mutant a failing test killed needs coverage data. A failing test that belongs
to no mutant of the batch makes the runner report the batch as an error. Running such a batch again one mutant at a
time is not implemented.

## The test selection of Quarkus misses the tests that matter

With the fix of [quarkusio/quarkus#59455](https://github.com/quarkusio/quarkus/pull/59455) built locally, the 40
domain application was run on that build with `--select=affected`, so that dev mode chooses the tests from the classes
each test touched. On the desktop machine:

| Mutant | Expected | With the selection of Quarkus |
|---|---|---|
| `@Transactional` on `insideTransaction` | 40 killed | 40 killed |
| `@RolesAllowed` on `admin` | 40 killed | 40 survived |
| `@NotBlank` on `greet` | 40 killed | 40 survived |
| `@RolesAllowed` on `audit` | 40 survived | 40 survived |
| `@NotBlank` on `echo` | 40 survived | 40 survived |

80 of the 120 mutants that should be killed were reported as survived. Seven of the nine tests of the class ran for
each mutant (median 7, at most 14), in 667 ms per mutant. The two tests left out are consistent with the ones that
kill these mutants: the test that expects 403 and the test that expects 400. In both the request is rejected before
the resource method is called, so the test never touches the class of the mutant and is not selected. Which two tests
were left out was not read from the log, it is inferred from the verdicts.

Selecting tests from the classes they touch is therefore not safe for annotation mutants. A mutation tool for these
annotations needs its own record of which test caused which security check or validation to be evaluated.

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
- `--select=affected` uses the `runAffectedTests` tool of dev mode and ran every test for every mutant on Quarkus
  4.0.2. The tool scans for changed classes, discards the result, and then
  `TestSupport.runAffectedTestsSynchronously` scans again, finds nothing and falls back to running everything. This is
  reported in [quarkusio/quarkus#59454](https://github.com/quarkusio/quarkus/issues/59454) with a fix in
  [quarkusio/quarkus#59455](https://github.com/quarkusio/quarkus/pull/59455).
- Nothing was run in parallel. Every run used one dev mode JVM.

## How to repeat

```
java spike/ScaleAppGenerator.java /tmp/scale-app 40
(cd /tmp/scale-app && mvn test)
java spike/AnnotationMutationRunner.java /tmp/scale-app --mode=dev --select=sibling --csv=/tmp/dev.csv
java spike/AnnotationMutationRunner.java /tmp/scale-app --mode=maven --sample=5 --csv=/tmp/maven.csv
java spike/AnnotationMutationRunner.java /tmp/scale-app --mode=dev --batch
java spike/AnnotationMutationRunner.java /tmp/scale-app --mode=dev --select=sibling '--include=Domain00[01]Resource'
```

In `dev` mode the application listens on port 18080 and the tests on 18081, and `--port` changes both. In `maven`
mode the tests use the port of the module, 8081 by default. Extra arguments are passed to Maven, for example
`-Dquarkus.http.test-port=18081`.
