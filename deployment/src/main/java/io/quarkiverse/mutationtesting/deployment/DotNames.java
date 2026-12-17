package io.quarkiverse.mutationtesting.deployment;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.Flow;

import jakarta.annotation.security.DenyAll;
import jakarta.annotation.security.PermitAll;
import jakarta.annotation.security.RolesAllowed;
import jakarta.transaction.Transactional;
import jakarta.validation.Valid;

import org.jboss.jandex.DotName;

import io.quarkiverse.mutationtesting.SuppressMutant;
import io.quarkiverse.mutationtesting.runtime.SwitchableTransactional;
import io.quarkus.security.Authenticated;
import io.quarkus.security.PermissionsAllowed;
import io.smallrye.mutiny.Multi;
import io.smallrye.mutiny.Uni;

final class DotNames {

    static final DotName ROLES_ALLOWED = DotName.createSimple(RolesAllowed.class);
    static final DotName DENY_ALL = DotName.createSimple(DenyAll.class);
    static final DotName PERMIT_ALL = DotName.createSimple(PermitAll.class);
    static final DotName AUTHENTICATED = DotName.createSimple(Authenticated.class);
    static final DotName PERMISSIONS_ALLOWED = DotName.createSimple(PermissionsAllowed.class);
    static final DotName PERMISSIONS_ALLOWED_LIST = DotName.createSimple(PermissionsAllowed.List.class);

    static final DotName TRANSACTIONAL = DotName.createSimple(Transactional.class);
    static final DotName SWITCHABLE_TRANSACTIONAL = DotName.createSimple(SwitchableTransactional.class);

    static final DotName VALID = DotName.createSimple(Valid.class);

    static final DotName SUPPRESS_MUTANT = DotName.createSimple(SuppressMutant.class);
    static final DotName SUPPRESS_MUTANT_LIST = DotName.createSimple(SuppressMutant.List.class);

    static final DotName UNI = DotName.createSimple(Uni.class);
    static final DotName MULTI = DotName.createSimple(Multi.class);
    static final DotName COMPLETION_STAGE = DotName.createSimple(CompletionStage.class);
    static final DotName COMPLETABLE_FUTURE = DotName.createSimple(CompletableFuture.class);
    static final DotName FLOW_PUBLISHER = DotName.createSimple(Flow.Publisher.class);

    /**
     * Named by a string because Reactive Streams is not a dependency of this module.
     */
    static final DotName REACTIVE_STREAMS_PUBLISHER = DotName.createSimple("org.reactivestreams.Publisher");

    /**
     * Named by a string because the test framework is not there when the application is not built for tests.
     */
    static final DotName QUARKUS_TEST = DotName.createSimple("io.quarkus.test.junit.QuarkusTest");

    private DotNames() {
    }
}
