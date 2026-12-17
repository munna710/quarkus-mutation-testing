package io.quarkiverse.mutationtesting.runtime;

/**
 * Whether a mutant can be switched on at run time with the same result as removing the annotation from the
 * class file, and if not, why.
 */
public enum Switchability {

    SWITCHABLE,

    /**
     * There is no switch for this annotation in this place.
     */
    NO_SWITCH_FOR_ANNOTATION,

    /**
     * A method is identified by its name, so overloads cannot be told apart.
     */
    OVERLOADED_METHOD,

    /**
     * The class has an annotation of the same kind, which would apply once the one of the method is gone.
     */
    SAME_KIND_ON_CLASS,

    /**
     * A constraint declared in an interface or an abstract class is reported for the implementing class.
     */
    DECLARED_IN_ABSTRACT_TYPE,

    /**
     * {@code @Transactional} with {@code MANDATORY} or {@code NEVER} rejects the call before the method.
     */
    TRANSACTION_REJECTS_CALL,

    /**
     * The method returns its result later, such as a {@code Uni}, and the interceptors act on completion.
     */
    LATER_RESULT
}
