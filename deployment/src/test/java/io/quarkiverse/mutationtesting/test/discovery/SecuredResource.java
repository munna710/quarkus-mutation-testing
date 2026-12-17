package io.quarkiverse.mutationtesting.test.discovery;

import jakarta.annotation.security.DenyAll;
import jakarta.annotation.security.RolesAllowed;
import jakarta.transaction.Transactional;

@RolesAllowed("user")
public class SecuredResource {

    @DenyAll
    public void blocked() {
    }

    @Transactional
    public void write() {
    }
}
