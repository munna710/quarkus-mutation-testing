package io.quarkiverse.mutationtesting.runtime;

import java.util.Map;
import java.util.function.Supplier;

import io.quarkus.runtime.annotations.Recorder;
import io.quarkus.security.spi.runtime.SecurityCheck;

@Recorder
public class SwitchableSecurityRecorder {

    /**
     * @param checks the security check of the annotation of each class, by the name of the class
     */
    public Supplier<ClassSecurityChecks> checksOfClasses(Map<String, SecurityCheck> checks) {
        ClassSecurityChecks checksOfClasses = new ClassSecurityChecks(checks);
        return new Supplier<>() {
            @Override
            public ClassSecurityChecks get() {
                return checksOfClasses;
            }
        };
    }
}
