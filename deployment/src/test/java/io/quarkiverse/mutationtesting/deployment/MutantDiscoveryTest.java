package io.quarkiverse.mutationtesting.deployment;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.Map;

import org.jboss.jandex.Index;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import io.quarkiverse.mutationtesting.runtime.Mutant;
import io.quarkiverse.mutationtesting.runtime.Switchability;
import io.quarkiverse.mutationtesting.test.discovery.Constraints;
import io.quarkiverse.mutationtesting.test.discovery.OrderService;
import io.quarkiverse.mutationtesting.test.discovery.OrderServiceTest;
import io.quarkiverse.mutationtesting.test.discovery.SecuredResource;
import io.quarkiverse.mutationtesting.test.discovery.TransactionalService;

class MutantDiscoveryTest {

    private static final String PACKAGE = "io.quarkiverse.mutationtesting.test.discovery.";

    private static Map<Mutant, Switchability> mutants;

    @BeforeAll
    static void indexTheClasses() throws IOException {
        mutants = MutantDiscovery.mutants(Index.of(OrderService.class, SecuredResource.class,
                TransactionalService.class, TransactionalService.Plain.class, Constraints.class,
                Constraints.Declared.class, Constraints.Base.class, OrderServiceTest.class,
                OrderServiceTest.Fixture.class));
    }

    @Test
    void everyTargetAnnotationOfAMethodOrParameterIsOneMutant() {
        assertThat(mutants.keySet()).map(Mutant::name).filteredOn(name -> name.startsWith(PACKAGE + "OrderService#"))
                .containsExactly(
                        PACKAGE + "OrderService#cancel:jakarta.annotation.security.RolesAllowed",
                        PACKAGE + "OrderService#find:io.quarkus.security.Authenticated",
                        PACKAGE + "OrderService#save:jakarta.transaction.Transactional",
                        PACKAGE + "OrderService#save:jakarta.validation.constraints.NotBlank@0",
                        PACKAGE + "OrderService#save:jakarta.validation.Valid@1");
    }

    @Test
    void theDescriptorTellsWhichOverloadCarriesTheMutant() {
        assertThat(mutants.keySet()).filteredOn(mutant -> mutant.method().equals(PACKAGE + "OrderService#find"))
                .singleElement()
                .extracting(Mutant::methodDescriptor).isEqualTo("(Ljava/lang/String;)Ljava/lang/String;");
    }

    @Test
    void aTestClassAndTheClassesNestedInItAreNotMutated() {
        assertThat(mutants.keySet()).map(Mutant::className).noneMatch(name -> name.startsWith(PACKAGE + "OrderServiceTest"));
    }

    @ParameterizedTest
    @CsvSource({
            "OrderService#cancel:jakarta.annotation.security.RolesAllowed, SWITCHABLE",
            "OrderService#save:jakarta.transaction.Transactional, SWITCHABLE",
            "OrderService#save:jakarta.validation.constraints.NotBlank@0, SWITCHABLE",
            "OrderService#save:jakarta.validation.Valid@1, SWITCHABLE",
            "Constraints#result:jakarta.validation.constraints.NotNull, SWITCHABLE",
            "TransactionalService$Plain#inNewTransaction:jakarta.transaction.Transactional, SWITCHABLE",
            "SecuredResource#write:jakarta.transaction.Transactional, SWITCHABLE",
            "TransactionalService#secured:jakarta.annotation.security.RolesAllowed, SWITCHABLE",
            "OrderService#find:io.quarkus.security.Authenticated, OVERLOADED_METHOD",
            "SecuredResource#blocked:jakarta.annotation.security.DenyAll, SAME_KIND_ON_CLASS",
            "TransactionalService#inNewTransaction:jakarta.transaction.Transactional, SAME_KIND_ON_CLASS",
            "Constraints$Declared#accept:jakarta.validation.constraints.NotNull@0, DECLARED_IN_ABSTRACT_TYPE",
            "Constraints$Base#accept:jakarta.validation.constraints.NotNull@0, DECLARED_IN_ABSTRACT_TYPE",
            "TransactionalService$Plain#mandatory:jakarta.transaction.Transactional, TRANSACTION_REJECTS_CALL",
            "TransactionalService$Plain#never:jakarta.transaction.Transactional, TRANSACTION_REJECTS_CALL",
            "TransactionalService$Plain#later:jakarta.transaction.Transactional, LATER_RESULT",
            "TransactionalService$Plain#stage:jakarta.transaction.Transactional, LATER_RESULT",
            "Constraints#several:jakarta.validation.constraints.Size$List@0, NO_SWITCH_FOR_ANNOTATION"
    })
    void aMutantIsSwitchedAtRunTimeOnlyWhenTheResultIsTheSame(String name, Switchability expected) {
        assertThat(mutants.entrySet()).filteredOn(entry -> entry.getKey().name().equals(PACKAGE + name)).singleElement()
                .extracting(Map.Entry::getValue).isEqualTo(expected);
    }
}
