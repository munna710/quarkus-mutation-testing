package io.quarkiverse.mutationtesting.test.discovery;

import java.util.concurrent.CompletionStage;

import jakarta.annotation.security.RolesAllowed;
import jakarta.transaction.Transactional;

import io.smallrye.mutiny.Uni;

@Transactional
public class TransactionalService {

    @Transactional(Transactional.TxType.REQUIRES_NEW)
    public void inNewTransaction() {
    }

    @RolesAllowed("admin")
    public void secured() {
    }

    public static class Plain {

        @Transactional(Transactional.TxType.REQUIRES_NEW)
        public void inNewTransaction() {
        }

        @Transactional(Transactional.TxType.MANDATORY)
        public void mandatory() {
        }

        @Transactional(Transactional.TxType.NEVER)
        public void never() {
        }

        @Transactional
        public Uni<String> later() {
            return null;
        }

        @Transactional
        public CompletionStage<String> stage() {
            return null;
        }
    }
}
