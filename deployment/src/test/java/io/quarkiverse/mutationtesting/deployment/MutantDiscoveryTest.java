package io.quarkiverse.mutationtesting.deployment;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.List;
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
import io.quarkiverse.mutationtesting.test.discovery.PermittedResource;
import io.quarkiverse.mutationtesting.test.discovery.SecuredResource;
import io.quarkiverse.mutationtesting.test.discovery.TransactionalService;

class MutantDiscoveryTest {

    private static final String PACKAGE = "io.quarkiverse.mutationtesting.test.discovery.";

    private static Index index;

    private static Map<Mutant, Switchability> mutants;

    @BeforeAll
    static void indexTheClasses() throws IOException {
        index = Index.of(OrderService.class, SecuredResource.class,
                TransactionalService.class, TransactionalService.Plain.class, Constraints.class,
                Constraints.Declared.class, Constraints.Base.class, OrderServiceTest.class,
                OrderServiceTest.Fixture.class);
        mutants = MutantDiscovery.mutants(index, MutantSelection.everything());
    }

    @Test
    void aKindOfAnnotationThatIsSwitchedOffIsNotMutated() {
        String cancel = "cancel:jakarta.annotation.security.RolesAllowed";
        String find = "find:io.quarkus.security.Authenticated";
        String save = "save:jakarta.transaction.Transactional";
        String name = "save:jakarta.validation.constraints.NotBlank@0";
        String order = "save:jakarta.validation.Valid@1";

        assertThat(mutantsOfOrderService(false, true, true)).containsExactly(save, name, order);
        assertThat(mutantsOfOrderService(true, false, true)).containsExactly(cancel, find, name, order);
        assertThat(mutantsOfOrderService(true, true, false)).containsExactly(cancel, find, save);
    }

    private static List<String> mutantsOfOrderService(boolean security, boolean transaction, boolean validation) {
        String orderService = PACKAGE + "OrderService#";
        return MutantDiscovery
                .mutants(index, new MutantSelection(security, transaction, validation, List.of(), List.of())).keySet()
                .stream().map(Mutant::name).filter(name -> name.startsWith(orderService))
                .map(name -> name.substring(orderService.length())).toList();
    }

    @ParameterizedTest
    @CsvSource(delimiter = ';', value = {
            "OrderService; ; OrderService",
            "io.quarkiverse.mutationtesting.test.discovery.OrderService; ; OrderService",
            "TransactionalService; ; TransactionalService, TransactionalService$Plain",
            "TransactionalService$Plain; ; TransactionalService$Plain",
            "OrderService, SecuredResource; ; OrderService, SecuredResource",
            "io.quarkiverse.mutationtesting.test.discovery.*; Constraints, TransactionalService; OrderService, SecuredResource",
            "io.quarkiverse.mutationtesting.**; io.quarkiverse.mutationtesting.test.discovery.*; ",
            "io.quarkiverse.mutationtesting.test.*; ; ",
            "io.quarkiverse.mutation.**; ; ",
            "; SecuredResource, Constraints$Base; Constraints, Constraints$Declared, OrderService, TransactionalService, "
                    + "TransactionalService$Plain" })
    void theClassesToMutateAreChosenByNameOrByPackage(String include, String exclude, String mutated) {
        MutantSelection selection = new MutantSelection(true, true, true, elements(include), elements(exclude));

        assertThat(MutantDiscovery.mutants(index, selection).keySet().stream().map(Mutant::className).distinct()
                .map(name -> name.substring(PACKAGE.length())))
                .containsExactlyElementsOf(elements(mutated));
    }

    private static List<String> elements(String list) {
        return list == null ? List.of() : List.of(list.split(", "));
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
            "SecuredResource#blocked:jakarta.annotation.security.DenyAll, SWITCHABLE",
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

    @Test
    void aMutantIsNotSwitchedWhenTheClassAsksForAPermission() throws IOException {
        Map<Mutant, Switchability> found = MutantDiscovery.mutants(Index.of(PermittedResource.class),
                MutantSelection.everything());

        assertThat(found.values()).containsExactly(Switchability.SAME_KIND_ON_CLASS);
    }
}
