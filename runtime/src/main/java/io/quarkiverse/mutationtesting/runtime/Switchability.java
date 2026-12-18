package io.quarkiverse.mutationtesting.runtime;

/**
 * Whether a mutant can be switched on at run time with the same result as removing the annotation from the
 * class file, and if not, why.
 */
public enum Switchability {

    SWITCHABLE(""),

    /**
     * There is no switch for this annotation in this place.
     */
    NO_SWITCH_FOR_ANNOTATION("there is no switch for this annotation in this place"),

    /**
     * A method is identified by its name, so overloads cannot be told apart.
     */
    OVERLOADED_METHOD("the class has more than one method with this name"),

    /**
     * The class has an annotation of the same kind, which would apply once the one of the method is gone and
     * which the switch cannot apply: a security annotation that asks for a permission.
     */
    SAME_KIND_ON_CLASS("the class has an annotation of the same kind");

    private final String reason;

    Switchability(String reason) {
        this.reason = reason;
    }

    /**
     * Why the mutant is not switched, as the end of a sentence for the person who reads the report.
     */
    public String reason() {
        return reason;
    }
}
