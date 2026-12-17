package io.quarkiverse.mutationtesting.test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.QueryParam;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import io.quarkiverse.mutationtesting.runtime.ActiveMutant;
import io.quarkus.test.QuarkusExtensionTest;
import io.restassured.RestAssured;

public class SwitchableValidatorTest {

    @RegisterExtension
    static final QuarkusExtensionTest unitTest = new QuarkusExtensionTest()
            .withApplicationRoot(jar -> jar.addClasses(ValidatedResource.class, Registry.class, Item.class));

    @Inject
    Registry registry;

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
}
