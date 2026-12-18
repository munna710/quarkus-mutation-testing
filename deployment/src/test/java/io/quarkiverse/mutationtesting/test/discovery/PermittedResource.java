package io.quarkiverse.mutationtesting.test.discovery;

import jakarta.annotation.security.DenyAll;

import io.quarkus.security.PermissionsAllowed;

@PermissionsAllowed("read")
public class PermittedResource {

    @DenyAll
    public void blocked() {
    }
}
