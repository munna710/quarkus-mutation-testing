package io.quarkiverse.mutationtesting.deployment;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Map;

import jakarta.annotation.security.RolesAllowed;
import jakarta.transaction.Transactional;
import jakarta.validation.constraints.NotBlank;

import org.jboss.jandex.Index;
import org.jboss.jandex.Indexer;
import org.junit.jupiter.api.Test;

import io.quarkiverse.mutationtesting.SuppressMutant;
import io.quarkiverse.mutationtesting.deployment.MutantSuppressions.Rule;
import io.quarkiverse.mutationtesting.runtime.ActiveMutant;
import io.quarkiverse.mutationtesting.runtime.Mutant;

class MutantSuppressionsTest {

    private static final Mutant CANCEL_TX = new Mutant(AnnotatedService.class.getName(), "cancel", "()V",
            Transactional.class.getName(), ActiveMutant.ON_METHOD);
    private static final Mutant CANCEL_ROLES = new Mutant(AnnotatedService.class.getName(), "cancel", "()V",
            RolesAllowed.class.getName(), ActiveMutant.ON_METHOD);
    private static final Mutant SAVE_NOT_BLANK = new Mutant(AnnotatedService.class.getName(), "save",
            "(Ljava/lang/String;)V", NotBlank.class.getName(), 0);
    private static final Mutant CLASS_ONLY_TX = new Mutant(ClassSuppressedService.class.getName(), "read", "()V",
            Transactional.class.getName(), ActiveMutant.ON_METHOD);
    private static final Mutant METHOD_OVERRIDES_CLASS = new Mutant(ClassSuppressedService.class.getName(), "write",
            "()V", Transactional.class.getName(), ActiveMutant.ON_METHOD);

    @Test
    void annotationOnMethodSuppressesAllOrNamedAnnotationsAndPrecedesClassAnnotation() throws IOException {
        Index index = index(AnnotatedService.class, ClassSuppressedService.class);

        Map<Mutant, String> suppressed = MutantSuppressions.find(index,
                List.of(CANCEL_TX, CANCEL_ROLES, SAVE_NOT_BLANK, CLASS_ONLY_TX, METHOD_OVERRIDES_CLASS),
                List.of());

        assertThat(suppressed).containsExactlyInAnyOrderEntriesOf(Map.of(
                CANCEL_TX, "read-only lookup",
                SAVE_NOT_BLANK, "validated at API edge",
                CLASS_ONLY_TX, "legacy service",
                METHOD_OVERRIDES_CLASS, "method reason"));
    }

    @Test
    void configurationRulesMatchTargetsFromMutantNameToClassPattern() throws IOException {
        Index index = index(AnnotatedService.class);

        assertThat(MutantSuppressions.matchesTarget(CANCEL_TX, CANCEL_TX.name())).isTrue();
        assertThat(MutantSuppressions.matchesTarget(CANCEL_TX,
                AnnotatedService.class.getName() + "#cancel:Transactional")).isTrue();
        assertThat(MutantSuppressions.matchesTarget(CANCEL_TX,
                AnnotatedService.class.getName() + "#cancel:" + Transactional.class.getName())).isTrue();
        assertThat(MutantSuppressions.matchesTarget(CANCEL_TX, "MutantSuppressionsTest$AnnotatedService#cancel")).isTrue();
        assertThat(MutantSuppressions.matchesTarget(CANCEL_TX,
                AnnotatedService.class.getPackageName() + ".*")).isTrue();
        assertThat(MutantSuppressions.matchesTarget(CANCEL_ROLES,
                AnnotatedService.class.getName() + "#cancel:Transactional")).isFalse();

        Map<Mutant, String> suppressed = MutantSuppressions.find(index, List.of(CANCEL_ROLES),
                List.of(new Rule("MutantSuppressionsTest$AnnotatedService#cancel:RolesAllowed",
                        "enforced by gateway")));

        assertThat(suppressed).containsEntry(CANCEL_ROLES, "enforced by gateway");
    }

    private static Index index(Class<?>... classes) throws IOException {
        Indexer indexer = new Indexer();
        for (Class<?> type : classes) {
            try (InputStream in = type.getClassLoader()
                    .getResourceAsStream(type.getName().replace('.', '/') + ".class")) {
                assertThat(in).isNotNull();
                indexer.index(in);
            }
        }
        return indexer.complete();
    }

    static class AnnotatedService {

        @Transactional
        @RolesAllowed("admin")
        @SuppressMutant(annotations = "Transactional", reason = "read-only lookup")
        void cancel() {
        }

        @SuppressMutant(reason = "validated at API edge")
        void save(@NotBlank String id) {
        }
    }

    @SuppressMutant(reason = "legacy service")
    static class ClassSuppressedService {

        @Transactional
        void read() {
        }

        @Transactional
        @SuppressMutant(reason = "method reason")
        void write() {
        }
    }
}
