/*
* Licensed to the Apache Software Foundation (ASF) under one or more
* contributor license agreements.  See the NOTICE file distributed with
* this work for additional information regarding copyright ownership.
* The ASF licenses this file to You under the Apache License, Version 2.0
* (the "License"); you may not use this file except in compliance with
* the License.  You may obtain a copy of the License at
*
*      http://www.apache.org/licenses/LICENSE-2.0
*
* Unless required by applicable law or agreed to in writing, software
* distributed under the License is distributed on an "AS IS" BASIS,
* WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
* See the License for the specific language governing permissions and
* limitations under the License.
*/
package io.quarkiverse.mutationtesting.it;

import jakarta.annotation.security.RolesAllowed;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.inject.Inject;
import jakarta.transaction.TransactionSynchronizationRegistry;
import jakarta.transaction.Transactional;
import jakarta.validation.constraints.NotBlank;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.QueryParam;

@Path("/mutation-testing")
@ApplicationScoped
public class MutationTestingResource {
    @Inject
    DiscountService discountService;

    @Inject
    TransactionSynchronizationRegistry transactionRegistry;

    @GET
    public String hello() {
        return "Hello mutation-testing";
    }

    @GET
    @Path("/price")
    public long price(@QueryParam("unit") long unitPriceInCents, @QueryParam("quantity") int quantity) {
        return discountService.priceInCents(unitPriceInCents, quantity);
    }

    @GET
    @Path("/admin")
    @RolesAllowed("admin")
    public String admin() {
        return "secret";
    }

    @GET
    @Path("/transaction")
    @Transactional
    public boolean insideTransaction() {
        return transactionRegistry.getTransactionStatus() == jakarta.transaction.Status.STATUS_ACTIVE;
    }

    @GET
    @Path("/greet")
    public String greet(@NotBlank @QueryParam("name") String name) {
        return "Hello " + name;
    }
}
