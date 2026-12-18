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
     * which the switch cannot apply: {@code @Transactional}, or a security annotation that asks for a permission.
     */
    SAME_KIND_ON_CLASS("the class has an annotation of the same kind"),

    /**
     * A constraint declared in an interface or an abstract class is reported for the implementing class.
     */
    DECLARED_IN_ABSTRACT_TYPE("it is declared in an interface or an abstract class"),

    /**
     * {@code @Transactional} with {@code MANDATORY} or {@code NEVER} rejects the call before the method.
     */
    TRANSACTION_REJECTS_CALL("this kind of transaction rejects the call instead of starting a transaction"),

    /**
     * The method returns its result later, such as a {@code Uni}, and the interceptors act on completion.
     */
    LATER_RESULT("the method returns its result later");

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
