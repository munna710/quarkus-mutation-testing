package io.quarkiverse.mutationtesting.test.discovery;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public class Constraints {

    @NotNull
    public String result() {
        return "";
    }

    public void several(@Size.List({ @Size(min = 1), @Size(max = 9) }) String value) {
    }

    public interface Declared {

        void accept(@NotNull String value);
    }

    public abstract static class Base {

        public void accept(@NotNull String value) {
        }
    }
}
