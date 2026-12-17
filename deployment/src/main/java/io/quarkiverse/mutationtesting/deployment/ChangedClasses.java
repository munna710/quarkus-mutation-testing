package io.quarkiverse.mutationtesting.deployment;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

import io.quarkus.runtime.configuration.ConfigurationException;

/**
 * Finds the application classes whose source files changed relative to a git base ref for
 * {@code quarkus.mutation-testing.scope=changed}.
 */
final class ChangedClasses {

    private static final List<String> DEFAULT_BASE_CANDIDATES = List.of(
            "origin/main", "origin/master", "main", "master", "HEAD~1", "HEAD");

    private static final Map<String, String> SOURCE_ROOTS = Map.of(
            "src/main/java/", ".java",
            "src/main/kotlin/", ".kt",
            "src/main/scala/", ".scala");

    private ChangedClasses() {
    }

    static Set<String> find(Path projectDirectory, Optional<String> configuredBase) {
        if (projectDirectory == null) {
            throw new ConfigurationException(
                    "Could not determine the project directory for quarkus.mutation-testing.scope=changed");
        }
        GitResult topLevel = runGit(projectDirectory, "rev-parse", "--show-toplevel");
        if (topLevel.exitCode() != 0 || topLevel.output().isBlank()) {
            throw new ConfigurationException(
                    "quarkus.mutation-testing.scope=changed requires a git repository in " + projectDirectory);
        }
        Path gitRoot = Path.of(topLevel.output().trim());
        String base = resolveBase(gitRoot, configuredBase);
        Set<String> paths = new LinkedHashSet<>();
        GitResult diff = runGit(gitRoot, "diff", "--name-only", "--diff-filter=ACMR", base);
        if (diff.exitCode() != 0) {
            throw new ConfigurationException("Could not list changed files against " + base + " in " + gitRoot);
        }
        collectLines(diff.output(), paths);
        GitResult untracked = runGit(gitRoot, "ls-files", "--others", "--exclude-standard");
        if (untracked.exitCode() == 0) {
            collectLines(untracked.output(), paths);
        }
        return classNamesFromPaths(paths, modulePrefix(gitRoot, projectDirectory));
    }

    static Set<String> classNamesFromPaths(Collection<String> paths, String modulePrefix) {
        Set<String> classNames = new TreeSet<>();
        for (String rawPath : paths) {
            String path = rawPath.replace('\\', '/');
            if (!modulePrefix.isEmpty()) {
                if (!path.startsWith(modulePrefix)) {
                    continue;
                }
                path = path.substring(modulePrefix.length());
            }
            for (Map.Entry<String, String> root : SOURCE_ROOTS.entrySet()) {
                String sourceRoot = root.getKey();
                String extension = root.getValue();
                if (path.startsWith(sourceRoot) && path.endsWith(extension)) {
                    String relative = path.substring(sourceRoot.length(), path.length() - extension.length());
                    if (!relative.isEmpty()) {
                        classNames.add(relative.replace('/', '.'));
                    }
                    break;
                }
            }
        }
        return classNames;
    }

    private static String resolveBase(Path gitRoot, Optional<String> configuredBase) {
        if (configuredBase.isPresent() && !configuredBase.get().isBlank()) {
            String ref = configuredBase.get().trim();
            GitResult mergeBase = runGit(gitRoot, "merge-base", ref, "HEAD");
            if (mergeBase.exitCode() == 0 && !mergeBase.output().isBlank()) {
                return mergeBase.output().trim();
            }
            if (runGit(gitRoot, "rev-parse", "--verify", "--quiet", ref).exitCode() == 0) {
                return ref;
            }
            throw new ConfigurationException("Could not resolve quarkus.mutation-testing.changed.base: " + ref);
        }
        String defaultRef = resolveDefaultRef(gitRoot);
        GitResult mergeBase = runGit(gitRoot, "merge-base", defaultRef, "HEAD");
        if (mergeBase.exitCode() == 0 && !mergeBase.output().isBlank()) {
            return mergeBase.output().trim();
        }
        return defaultRef;
    }

    private static String resolveDefaultRef(Path gitRoot) {
        GitResult originHead = runGit(gitRoot, "symbolic-ref", "--quiet", "refs/remotes/origin/HEAD");
        if (originHead.exitCode() == 0 && !originHead.output().isBlank()) {
            return originHead.output().trim();
        }
        for (String candidate : DEFAULT_BASE_CANDIDATES) {
            if (runGit(gitRoot, "rev-parse", "--verify", "--quiet", candidate).exitCode() == 0) {
                return candidate;
            }
        }
        throw new ConfigurationException(
                "Could not determine the base branch for quarkus.mutation-testing.scope=changed;"
                        + " set quarkus.mutation-testing.changed.base");
    }

    private static String modulePrefix(Path gitRoot, Path projectDirectory) {
        try {
            Path realRoot = gitRoot.toRealPath();
            Path realProject = projectDirectory.toRealPath();
            if (!realRoot.equals(realProject) && realProject.startsWith(realRoot)) {
                return realRoot.relativize(realProject).toString().replace('\\', '/') + "/";
            }
            return "";
        } catch (IOException e) {
            return "";
        }
    }

    private static void collectLines(String output, Set<String> target) {
        output.lines().map(String::trim).filter(line -> !line.isEmpty()).forEach(target::add);
    }

    private static GitResult runGit(Path workingDir, String... args) {
        List<String> command = new ArrayList<>(args.length + 1);
        command.add("git");
        command.addAll(List.of(args));
        try {
            Process process = new ProcessBuilder(command)
                    .directory(workingDir.toFile())
                    .redirectErrorStream(true)
                    .start();
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            int exitCode = process.waitFor();
            return new GitResult(exitCode, output);
        } catch (IOException e) {
            throw new ConfigurationException(
                    "Could not run git for quarkus.mutation-testing.scope=changed in " + workingDir, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ConfigurationException("Interrupted while running git in " + workingDir, e);
        }
    }

    private record GitResult(int exitCode, String output) {
    }
}
