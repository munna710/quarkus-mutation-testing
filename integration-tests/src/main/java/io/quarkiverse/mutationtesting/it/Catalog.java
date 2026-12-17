package io.quarkiverse.mutationtesting.it;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.validation.constraints.NotBlank;

/**
 * Its two methods have the same name, so their mutants cannot be switched at run time.
 */
@ApplicationScoped
public class Catalog {

    public String find(@NotBlank String name) {
        return find(name, 1);
    }

    public String find(@NotBlank String name, int limit) {
        return limit + " of " + name;
    }
}
