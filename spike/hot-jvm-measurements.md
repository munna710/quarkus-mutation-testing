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

Two later measurements on the 100 domain application, three alternating rounds each, 20 mutants per round, with one
test class per mutant:

| Round | 100 test classes in the module | 4 test classes in the module |
|---|---|---|
| 1 | 1210 ms | 933 ms |
| 2 | 1118 ms | 948 ms |
| 3 | 1145 ms | 976 ms |

The application code was the same and only the test classes that are not asked for were removed. Each of them costs
about 2 ms per run, 15% to 23% of the time per mutant here. `JunitTestRunner` indexes and loads every test class of
the module and passes all of them to JUnit as selectors, and the requested class is applied as a filter afterwards.

| Round | Mutant applied | No class changed |
|---|---|---|
| 1 | 2027 ms | 1202 ms |
| 2 | 1306 ms | 1142 ms |
| 3 | 1152 ms | 1333 ms |

Running the test class without changing any class costs the same as running it against a mutant (the first round
ran while the load of the machine was rising). The time per mutant is therefore not the price of the mutant: dev
mode augments and starts the test application again for every test run, whatever changed. A mutant that is switched
at run time gains nothing while every mutant is its own dev mode test run.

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

The same on GitHub Actions
([run 49952307479](https://github.com/omatheusmesmo/quarkus-mutation-testing/actions/runs/49952307479)), where the
workflow checks that every domain has three mutants killed and two survived:

| Application | Mutants | Whole run, one at a time | Whole run with batches | Normal run |
|---|---|---|---|---|
| 40 domains | 200 | 165.7 s | 25.5 s | 360 tests in 12.4 s |
| 100 domains | 500 | 366.8 s | 25.0 s | 900 tests in 11.6 s |
| 200 domains | 1000 | 2416.3 s | 59.4 s | 1800 tests in 20.4 s |

With batches the whole run is 2.1 to 2.9 times a normal run, against 13 to 113 times one mutant at a time.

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

Selecting tests from the classes they touch is therefore not safe for annotation mutants, unless a rejected request
also counts as use of the class it was sent to.

The extension now does that. In tests it registers a response filter, `RequestTargetProbe`, that reports the resource
class a request was routed to through `TracingHandler`, the same call dev mode adds to the start of every application
method. With the extension added as a dependency of the same application, and no other change, the same run gave the
expected verdict for all 200 mutants:

| Mutant | Expected | With the selection of Quarkus and the extension |
|---|---|---|
| `@Transactional` on `insideTransaction` | 40 killed | 40 killed |
| `@RolesAllowed` on `admin` | 40 killed | 40 killed |
| `@NotBlank` on `greet` | 40 killed | 40 killed |
| `@RolesAllowed` on `audit` | 40 survived | 40 survived |
| `@NotBlank` on `echo` | 40 survived | 40 survived |

Nine tests ran for 161 mutants and eighteen for 39, in 686 ms per mutant. The probe only sees requests that reach
Quarkus REST. A request rejected earlier, for example by an HTTP permission policy, and a call to a secured bean that
is not a resource, are not covered. This also affects continuous testing without any mutation tool: when someone
changes the roles of a resource method, the test that expects the 403 is not run again.

## Mutants switched at run time, with one start of the application

`mvn test` augments and starts the application once and every test class uses it. In the surefire reports of the
generated applications a test class with 9 tests takes 60 to 74 ms once the application is running, against 0.6 to
1.1 s for the same class as one dev mode test run. Test mode cannot load a changed class, so the mutant has to be
switched at run time.

The extension has a first version of this for `@RolesAllowed` on a method. In tests it replaces the
`SecurityCheckStorage` of Quarkus with one that wraps every security check. The wrapped check skips the original
check while the system property `io.quarkiverse.mutationtesting.active-mutant` names its method. `--mode=switch` of
the runner writes, for every mutant, a subclass of the test class named after the mutated class. The subclass
inherits the tests and switches the mutant on before them and off after them. Then one `mvn surefire:test` runs all
the subclasses.

The same mutants, the two `@RolesAllowed` of every domain, on the desktop machine:

| Application | Mutants | Dev mode, one test class per mutant | Switched at run time | Normal test run |
|---|---|---|---|---|
| 40 domains | 80 | not run for this subset | 6 s of tests, 56 ms median, 18.5 s in all | 13.6 s |
| 100 domains | 200 | 245 s of tests, 1126 ms median, 275.6 s in all | 12 to 13 s of tests, 49 to 50 ms median, 23.7 to 28.9 s in all | 21.5 to 28.8 s |

The verdicts are the same in both columns: every `admin` mutant killed by the test that expects 403, every `audit`
mutant survived. On 100 domains the whole mutation run took 1.1 to 1.3 times the normal test run, and the time per
mutant did not grow with the application.

### The other annotations and the choice of tests

The first version only switched `@RolesAllowed` and chose the test class by the naming convention. Both were changed
afterwards.

- **Security.** `@DenyAll`, `@Authenticated` and `@PermissionsAllowed` go through the same storage as `@RolesAllowed`.
- **Validation.** In tests the extension replaces the `Validator` bean. The replacement validates the method call as
  before and leaves out the violations the mutant would not produce: those of the removed constraint on that
  parameter or return value, or those found inside the value when `@Valid` is removed.
- **Transactions.** There is no bean to replace, so the extension adds an interceptor binding to the methods
  annotated with `@Transactional` and two interceptors, one right before and one right after the transactional
  interceptor of Quarkus. While the mutant is active the inner one runs the method in the transaction of its caller,
  or in none. The outer one throws the exception of the method again, so that the transaction of the caller is not
  marked for rollback.
- **Choice of tests.** The places where a mutant is switched are also where its annotation takes part in a call.
  The extension records there which test class is running, during the run of the tests without mutants. A mutant
  only runs with the test classes that reached its method, and a mutant that no test reaches is reported as
  `NO_COVERAGE` without running anything.

On the application with 40 domains, 200 mutants (80 `@RolesAllowed`, 80 `@NotBlank` on a parameter, 40
`@Transactional`), one run each on the desktop machine:

| Run | Mutants switched | Tests of the mutants | In all | Normal test run |
|---|---|---|---|---|
| `@RolesAllowed` only, test class by name | 80 of 200 | 6 s, 56 ms median | 18.5 s | 13.6 s |
| With validation, test class by name | 160 of 200 | 5 s, 26 ms median | 11.9 s | 8.1 s |
| With transactions, test class by name | 200 of 200 | 9 s, 39 ms median | 20.2 s | 12.5 s |
| Same, test classes from coverage | 200 of 200 | 6 s, 25 ms median | 13.4 s | 8.1 s |

The machine was not equally loaded in these runs, so the rows compare with their own normal test run and not with
each other: the last two took 1.6 times their normal test run. Every mutant got the same result as with the mutation
of the bytecode in dev mode: 120 killed and 80 survived, the same five results in every domain. In dev mode these
mutants took about 600 ms each.

The integration tests of this repository have two test classes for one resource, neither named after it. With the
naming convention the switch mode skipped its three mutants. From coverage it runs the `@RolesAllowed` mutant with
the security tests and the other two with the resource tests, and all three are killed.

What it does not do:

- An overloaded method is not switched, because the extension identifies a method by its name.
- A method that loses its annotation and then falls under an annotation of its class is not switched. This goes for
  security and for `@Transactional`.
- A constraint declared in an interface or an abstract class is not switched.
- `@Transactional` with `MANDATORY` or `NEVER`, and a transactional method that returns a `Uni`, a `Multi` or a
  `CompletionStage`, are not switched.
- Only the built-in constraints of `jakarta.validation.constraints` and `@Valid` were tried. A composed constraint
  reports its violations under other annotations and would not be recognised.
- The coverage is kept per test class, not per test method, and the subclasses are written by the runner, not by
  the extension.
- The beans are replaced and the interceptors added in every test run of an application that has the extension,
  also when no mutant is switched on.
- A test that passes in both subclasses without a mutant and fails in a run between them, because of what an
  earlier run left behind, would still kill a mutant it should not. See the next section.

### A real application

The switch mode was then run on [ThrillhouseBot](https://github.com/devops-thiago/ThrillhouseBot) at commit
`8b966288`, a Quarkus 3.40.1.2 application with Hibernate ORM, Flyway and an H2 database in its tests: 399 classes
and 13072 tests, with 55 `@QuarkusTest` classes. The extension is built against Quarkus 4.0.2 and was added to a copy
of the application as a test dependency, with no other change. The application has no security or validation
annotations, so this run is about `@Transactional` only.

It has 38 methods with `@Transactional`. Two are overloaded and were left out, and the coverage tied the other 36 to
14 test classes. One run each on the desktop machine:

| Run | Mutants | Time | Test executions |
|---|---|---|---|
| All the tests, no mutant | | 748 to 933 s in four runs | 13072 |
| Switched at run time | 36 | 263 s | 794 |
| Bytecode mutation, `mvn surefire:test` per mutant with the test classes that reach it | 38 | 1183 s, 27.8 s median | 908 |

Both ways gave the same result for each of the 36 mutants: 19 killed, 17 survived. The run that records the coverage
is the first row and is not part of the 263 s.

Getting to the same result took three corrections, and each of them is something a generated application did not
show:

- **Annotations that are not inherited.** `@TestProfile` is read from the test class itself, so a subclass ran in
  another application. The subclass now carries the annotations of the test class.
- **Nested test classes.** Their tests are reported under the class they were written in, not under the subclass,
  so the results are now read from what the extension records and not from the output of surefire.
- **Tests that cannot run twice in one application.** The first complete run reported 26 killed. Seven of those
  were wrong: one test of `DashboardResourceTest` and three of `WebhookDraftConversionDeliveryTest` pass the first
  time and fail every time after it, whatever the mutant, because of counters and of deliveries that the application
  has already seen. The subclass without a mutant ran first and did not notice. There are now two such subclasses per
  test class, before and after its mutants, a test that fails in either is not counted, and the 7 mutants that only
  such a test could decide were run once more, each in an application of its own with the mutant on from the start.
  Those 7 runs took 14 to 21 s each and are in the 263 s.

Of the 17 survivors, 13 are methods that only read. Their `@Transactional` changes nothing that these tests look at.
The other four (`ReviewSessionPersistence#create` and `#update`, `SessionCostBackfill#backfill` and
`SeenDeliveries#purgeExpired`) write, and survive in both modes.

## PIT on the same application

PIT 1.31.0 with `pitest-junit5-plugin` 1.2.3 was run on the 10 domain application (90 tests), with its default
mutators and one thread, on the desktop machine. PIT mutates the bodies of the methods, so these are not the mutants
of the other sections. No annotation is among them.

| Tool | Mutants | Kind | Tests per mutant | Whole run | Per mutant |
|---|---|---|---|---|---|
| PIT | 180 | method bodies | 1 | 575 s | about 3.2 s |
| Runner, dev mode, one test class | 50 | annotations | 9 | 28.2 s | 358 ms median |
| Runner, switched at run time | 20 | `@RolesAllowed` | 9 | 7.2 s | 49 ms median |

A normal test run of that application took 6.9 to 9.2 s. PIT killed 150 of its mutants, 20 survived and 10 had no
coverage. Its own report gives 24 s to the coverage phase and 9 min 11 s to the mutation analysis.

Two things about the PIT run:

- It needed `timeoutConstant` raised to 60 s. With the default settings, on the 40 domain application, the coverage
  phase took 2 min 54 s, then 51 of the processes that run the mutants ended as `TIMED_OUT` in 22 minutes, and the run
  was stopped at 25 minutes without finishing its 80 classes.
- Why PIT needs about 3 s per mutant here was not investigated. Other settings of PIT, such as more threads or a
  narrower set of tests, were not tried, and a PIT user who knows the tool may do better.

The comparison says what one mutant costs with each tool on the same application. It does not say that one tool can
replace the other, because they do not create the same mutants.

## What this shows

- Keeping the JVM alive removes most of the cost per mutant. With the same tests it is 6 to 15 times less on the
  generated applications and 24 times less on the small module of this repository.
- Running the whole suite for every mutant still grows with the size of the suite (0.57 s, 1.5 s, 2.6 s).
- With one test class per mutant the time grows more slowly (0.52 s, 0.61 s, 1.06 s), 16 to 20 times less than
  `maven` mode. What remains is the augmentation and the start of the test application, which dev mode repeats for
  every test run and which grow with the number of classes.
- That cost is not tied to the mutant. With one start of the application and the mutant switched at run time, a
  mutant costs about 50 ms on 40 and on 100 domains, and 200 mutants add 10% to 35% to a normal test run.
- The pieces that make this work are build steps and beans of a Quarkus extension: a filter registered in the REST
  layer and a replacement of the security check storage. A script outside the application cannot provide them.
- On the 10 domain application PIT needed about 3.2 s per mutant of a method body. An annotation mutant cost 0.36 s
  in dev mode and 0.05 s when switched at run time.

## What this does not show

- The applications are generated and uniform, except for the one real application, which was only run in switch
  mode and with the bytecode mutation, not in dev mode. The generated ones have no database, no Dev Services and no
  test resources. A real application starts more slowly and its restart inside dev mode costs more.
- One real application is one data point. It has no security or validation annotations, so those two switches were
  only checked on the generated applications and in the tests of the extension.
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
java spike/ScaleAppGenerator.java /tmp/scale-app-switch 40 --with-extension
(cd /tmp/scale-app-switch && mvn test-compile)
java spike/AnnotationMutationRunner.java /tmp/scale-app-switch --mode=switch
java spike/AnnotationMutationRunner.java /tmp/scale-app-switch --mode=maven --select=coverage
```

`--mode=switch`, `--select=coverage` and the test selection of Quarkus with the probe need the extension of this
repository installed (`mvn install`) and in the application as a dependency
(`io.quarkiverse.mutationtesting:quarkus-mutation-testing:999-SNAPSHOT`), which `--with-extension` adds. The run with `--select=affected` also needs
a Quarkus build that has the fix of quarkusio/quarkus#59455.

In `dev` mode the application listens on port 18080 and the tests on 18081, and `--port` changes both. In `maven`
mode the tests use the port of the module, 8081 by default. Extra arguments are passed to Maven, for example
`-Dquarkus.http.test-port=18081`.
