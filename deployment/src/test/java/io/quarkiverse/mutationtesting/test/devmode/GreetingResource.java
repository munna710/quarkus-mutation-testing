package io.quarkiverse.mutationtesting.test.devmode;

import jakarta.validation.constraints.NotBlank;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.QueryParam;

@Path("/greeting")
public class GreetingResource {

    @GET
    public String greet(@QueryParam("name") @NotBlank String name) {
        return "Hello " + name;
    }

    @GET
    @Path("/farewell")
    public String farewell(@QueryParam("name") @NotBlank String name) {
        return "Bye " + name;
    }
}
