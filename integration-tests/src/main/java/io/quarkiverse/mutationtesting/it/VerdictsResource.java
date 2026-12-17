package io.quarkiverse.mutationtesting.it;

import jakarta.annotation.security.RolesAllowed;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import jakarta.validation.constraints.NotBlank;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.QueryParam;

/**
 * One method for every way a mutant can end without being killed.
 */
@Path("/verdicts")
@ApplicationScoped
public class VerdictsResource {

    @GET
    @Path("/unchecked")
    @RolesAllowed("admin")
    public String unchecked() {
        return "unchecked";
    }

    @GET
    @Path("/untested")
    @Transactional
    public String untested() {
        return "untested";
    }

    @GET
    @Path("/once")
    public String once(@NotBlank @QueryParam("name") String name) {
        return "once " + name;
    }
}
