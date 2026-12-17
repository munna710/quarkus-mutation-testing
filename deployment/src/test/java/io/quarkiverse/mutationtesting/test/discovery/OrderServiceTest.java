package io.quarkiverse.mutationtesting.test.discovery;

import jakarta.transaction.Transactional;

import org.junit.jupiter.api.Test;

public class OrderServiceTest {

    @Test
    @Transactional
    public void savesInsideATransaction() {
    }

    public static class Fixture {

        @Transactional
        public void prepare() {
        }
    }
}
