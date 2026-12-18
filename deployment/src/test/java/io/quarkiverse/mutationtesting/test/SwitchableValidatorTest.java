package io.quarkiverse.mutationtesting.test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import java.util.Set;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.QueryParam;

import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkiverse.mutationtesting.runtime.ActiveMutant;
import io.quarkus.test.QuarkusExtensionTest;
import io.restassured.RestAssured;

public class SwitchableValidatorTest {

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar.addClasses(ValidatedResource.class, Registry.class, Item.class, Catalog.class,
                    ShelfCatalog.class));

    @Inject
    Registry registry;

    @Inject
    Catalog catalog;

    @AfterEach
    public void switchOff() {
        System.clearProperty(ActiveMutant.PROPERTY);
    }

    @Test
    public void activeMutantRemovesTheConstraintOfItsParameterOnlyWhileItIsActive() {
        RestAssured.get("/validated/greet").then().statusCode(400);

        switchOn(ValidatedResource.class, "greet", NotBlank.class, 0);
        RestAssured.get("/validated/greet").then().statusCode(200);
        RestAssured.get("/validated/echo").then().statusCode(400);

        System.clearProperty(ActiveMutant.PROPERTY);
        RestAssured.get("/validated/greet").then().statusCode(400);
    }

    @Test
    public void activeMutantLeavesTheOtherConstraintsOfTheParameterInPlace() {
        RestAssured.get("/validated/echo?text=ab").then().statusCode(400);

        switchOn(ValidatedResource.class, "echo", NotBlank.class, 0);
        RestAssured.get("/validated/echo?text=ab").then().statusCode(400);

        switchOn(ValidatedResource.class, "echo", Size.class, 0);
        RestAssured.get("/validated/echo?text=ab").then().statusCode(200);
    }

    @Test
    public void activeMutantLeavesTheOtherParametersOfTheMethodInPlace() {
        switchOn(ValidatedResource.class, "pair", NotBlank.class, 0);

        RestAssured.get("/validated/pair?first=&second=b").then().statusCode(200);
        RestAssured.get("/validated/pair?first=a&second=").then().statusCode(400);
    }

    @Test
    public void activeMutantRemovesTheCascadeOfValid() {
        assertThatThrownBy(() -> registry.register(new Item(""))).isInstanceOf(ConstraintViolationException.class);

        switchOn(Registry.class, "register", Valid.class, 0);
        assertThat(registry.register(new Item(""))).isEmpty();

        System.clearProperty(ActiveMutant.PROPERTY);
        assertThatThrownBy(() -> registry.register(new Item(""))).isInstanceOf(ConstraintViolationException.class);
    }

    @Test
    public void activeMutantRemovesTheConstraintOfTheReturnValue() {
        assertThatThrownBy(() -> registry.find("missing")).isInstanceOf(ConstraintViolationException.class);

        System.setProperty(ActiveMutant.PROPERTY, Registry.class.getName() + "#find:" + NotNull.class.getName());
        assertThat(registry.find("missing")).isNull();
    }

    @Test
    public void activeMutantRemovesTheConstraintThatAnInterfaceDeclares() {
        assertThatThrownBy(() -> catalog.find(null)).isInstanceOf(ConstraintViolationException.class);

        switchOn(Catalog.class, "find", NotNull.class, 0);
        assertThat(catalog.find(null)).isEqualTo("none");
    }

    @Test
    public void activeMutantLeavesTheConstraintOfTheSameKindThatTheImplementationAdds() {
        assertThat(violationsOf(() -> catalog.title(""))).hasSize(2);

        System.setProperty(ActiveMutant.PROPERTY, Catalog.class.getName() + "#title:" + Size.class.getName());
        assertThat(violationsOf(() -> catalog.title(""))).hasSize(1);
        assertThat(violationsOf(() -> catalog.title("abc"))).hasSize(1);
    }

    private static Set<ConstraintViolation<?>> violationsOf(ThrowingCallable call) {
        return catchThrowableOfType(ConstraintViolationException.class, call).getConstraintViolations();
    }

    private static void switchOn(Class<?> type, String method, Class<?> annotation, int parameter) {
        System.setProperty(ActiveMutant.PROPERTY,
                type.getName() + "#" + method + ":" + annotation.getName() + "@" + parameter);
    }

    @Path("/validated")
    public static class ValidatedResource {

        @GET
        @Path("/greet")
        public String greet(@NotBlank @QueryParam("name") String name) {
            return "Hello " + name;
        }

        @GET
        @Path("/echo")
        public String echo(@NotBlank @Size(min = 3) @QueryParam("text") String text) {
            return text;
        }

        @GET
        @Path("/pair")
        public String pair(@NotBlank @QueryParam("first") String first, @NotBlank @QueryParam("second") String second) {
            return first + second;
        }
    }

    @ApplicationScoped
    public static class Registry {

        public String register(@Valid Item item) {
            return item.name;
        }

        @NotNull
        public String find(String name) {
            return null;
        }
    }

    public static class Item {

        @NotBlank
        public String name;

        public Item(String name) {
            this.name = name;
        }
    }

    public interface Catalog {

        String find(@NotNull String id);

        @Size(min = 1)
        String title(String id);
    }

    @ApplicationScoped
    public static class ShelfCatalog implements Catalog {

        @Override
        public String find(String id) {
            return id == null ? "none" : id;
        }

        @Override
        @Size(min = 5)
        public String title(String id) {
            return id;
        }
    }
}
