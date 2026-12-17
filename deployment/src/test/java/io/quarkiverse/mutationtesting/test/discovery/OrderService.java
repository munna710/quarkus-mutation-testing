package io.quarkiverse.mutationtesting.test.discovery;

import jakarta.annotation.security.RolesAllowed;
import jakarta.transaction.Transactional;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;

import io.quarkus.security.Authenticated;

public class OrderService {

    @RolesAllowed("admin")
    public void cancel(String id) {
    }

    @Transactional
    public void save(@NotBlank String name, @Valid Object order) {
    }

    @Authenticated
    public String find(String id) {
        return id;
    }

    public String find(String id, int page) {
        return id;
    }

    public void untouched() {
    }
}
