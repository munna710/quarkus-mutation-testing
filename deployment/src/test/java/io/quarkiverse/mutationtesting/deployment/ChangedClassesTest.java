package io.quarkiverse.mutationtesting.deployment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import io.quarkus.runtime.configuration.ConfigurationException;

class ChangedClassesTest {

    @Test
    void extractsClassNamesFromMainSourcePathsAndFiltersByModulePrefix() {
        List<String> paths = List.of(
                "orders/src/main/java/com/acme/OrderService.java",
                "orders/src/main/kotlin/com/acme/OrderMapper.kt",
                "orders/src/main/scala/com/acme/OrderRules.scala",
                "orders/src/test/java/com/acme/OrderServiceTest.java",
                "orders/src/main/resources/application.properties",
                "billing/src/main/java/com/acme/InvoiceService.java");

        assertThat(ChangedClasses.classNamesFromPaths(paths, "orders/")).containsExactly(
                "com.acme.OrderMapper",
                "com.acme.OrderRules",
                "com.acme.OrderService");
    }

    @Test
    void findsChangedAndUntrackedMainClassesInAGitRepository(@TempDir Path repo) throws Exception {
        git(repo, "init", "-b", "main");
        git(repo, "config", "user.name", "Test User");
        git(repo, "config", "user.email", "test@example.com");

        Path orderService = writeSource(repo, "src/main/java/com/acme/OrderService.java", "class OrderService {}");
        writeSource(repo, "src/main/java/com/acme/PaymentService.java", "class PaymentService {}");
        Path orderTest = writeSource(repo, "src/test/java/com/acme/OrderServiceTest.java", "class OrderServiceTest {}");
        git(repo, "add", ".");
        git(repo, "commit", "-m", "initial");

        git(repo, "checkout", "-b", "feat/change");
        Files.writeString(orderService, "class OrderService { void cancel() {} }", StandardCharsets.UTF_8);
        Files.writeString(orderTest, "class OrderServiceTest { void cancels() {} }", StandardCharsets.UTF_8);
        writeSource(repo, "src/main/java/com/acme/AuditService.java", "class AuditService {}");

        assertThat(ChangedClasses.find(repo, Optional.of("main"))).containsExactly(
                "com.acme.AuditService",
                "com.acme.OrderService");
        assertThat(ChangedClasses.find(repo, Optional.empty())).containsExactly(
                "com.acme.AuditService",
                "com.acme.OrderService");
        assertThatThrownBy(() -> ChangedClasses.find(repo, Optional.of("nonexistent-ref")))
                .isInstanceOf(ConfigurationException.class);
    }

    @Test
    void mutantSelectionRestrictsToNamedClassesAndTheirNestedClasses() {
        MutantSelection selected = new MutantSelection(true, true, true, List.of(), List.of(),
                Optional.of(Set.of("com.acme.OrderService")));

        assertThat(selected.selects("com.acme.OrderService")).isTrue();
        assertThat(selected.selects("com.acme.OrderService$Inner")).isTrue();
        assertThat(selected.selects("com.acme.PaymentService")).isFalse();

        MutantSelection noneChanged = new MutantSelection(true, true, true, List.of(), List.of(),
                Optional.of(Set.of()));

        assertThat(noneChanged.selects("com.acme.OrderService")).isFalse();
    }

    private static Path writeSource(Path repo, String relativePath, String content) throws IOException {
        Path file = repo.resolve(relativePath);
        Files.createDirectories(file.getParent());
        return Files.writeString(file, content, StandardCharsets.UTF_8);
    }

    private static void git(Path workingDir, String... args) throws Exception {
        List<String> command = new java.util.ArrayList<>();
        command.add("git");
        command.addAll(List.of(args));
        Process process = new ProcessBuilder(command)
                .directory(workingDir.toFile())
                .redirectErrorStream(true)
                .start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int exit = process.waitFor();
        if (exit != 0) {
            throw new IllegalStateException("git " + String.join(" ", args) + " failed (" + exit + "): " + output);
        }
    }
}
