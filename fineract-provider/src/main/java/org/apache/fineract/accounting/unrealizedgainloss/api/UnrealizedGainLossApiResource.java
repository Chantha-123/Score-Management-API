/**
 * Licensed to the Apache Software Foundation (ASF) under one
 * or more contributor license agreements. See the NOTICE file
 * distributed with this work for additional information
 * regarding copyright ownership. The ASF licenses this file
 * to you under the Apache License, Version 2.0 (the
 * "License"); you may not use this file except in compliance
 * with the License. You may obtain a copy of the License at
 *
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing,
 * software distributed under the License is distributed on an
 * "AS IS" BASIS, WITHOUT WARRANTIES OR CONDITIONS OF ANY
 * KIND, either express or implied. See the License for the
 * specific language governing permissions and limitations
 * under the License.
 */
package org.apache.fineract.accounting.unrealizedgainloss.api;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import javax.ws.rs.Consumes;
import javax.ws.rs.GET;
import javax.ws.rs.Path;
import javax.ws.rs.PathParam;
import javax.ws.rs.Produces;
import javax.ws.rs.QueryParam;
import javax.ws.rs.core.Context;
import javax.ws.rs.core.MediaType;
import javax.ws.rs.core.UriInfo;
import lombok.RequiredArgsConstructor;
import org.apache.fineract.accounting.unrealizedgainloss.data.UnrealizedGainLossData;
import org.apache.fineract.accounting.unrealizedgainloss.service.UnrealizedGainLossReadPlatformService;
import org.apache.fineract.infrastructure.core.api.ApiRequestParameterHelper;
import org.apache.fineract.infrastructure.core.serialization.ApiRequestJsonSerializationSettings;
import org.apache.fineract.infrastructure.core.serialization.DefaultToApiJsonSerializer;
import org.apache.fineract.infrastructure.security.service.PlatformSecurityContext;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

/**
 * Read only: unrealized gains and losses are made when an accounting closure is created and removed when it is deleted.
 */
@Path("/unrealizedgainloss")
@Component
@Scope("singleton")
@Tag(name = "Unrealized Gain Loss", description = "Daily unrealized foreign exchange gain or loss, in USD, on the KHR asset, liability and equity balances of a branch, posted when its accounting is closed.")
@RequiredArgsConstructor
public class UnrealizedGainLossApiResource {

    private static final Set<String> RESPONSE_DATA_PARAMETERS = new HashSet<>(Arrays.asList("id", "officeId", "officeName", "glClosureId",
            "closingDate", "revaluationDate", "currencyCode", "previousRate", "currentRate", "amount", "transactionId", "details"));

    private final String resourceNameForPermission = "UNREALIZEDGAINLOSS";

    private final PlatformSecurityContext context;
    private final UnrealizedGainLossReadPlatformService readPlatformService;
    private final DefaultToApiJsonSerializer<UnrealizedGainLossData> apiJsonSerializerService;
    private final ApiRequestParameterHelper apiRequestParameterHelper;

    @GET
    @Consumes({ MediaType.APPLICATION_JSON })
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(tags = { "Unrealized Gain Loss" }, summary = "List Unrealized Gains and Losses", description = "Returns the daily "
            + "unrealized gains (positive amount) and losses (negative amount). Optional filters: officeId, glClosureId, fromDate, toDate.\n\n"
            + "Example Requests:\n\nunrealizedgainloss\n\nunrealizedgainloss?officeId=1&glClosureId=3\n\n"
            + "unrealizedgainloss?fromDate=2026-12-01&toDate=2026-12-31")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "OK", content = @Content(array = @ArraySchema(schema = @Schema(implementation = UnrealizedGainLossData.class)))) })
    public String retrieveAll(@Context final UriInfo uriInfo,
            @QueryParam("officeId") @Parameter(description = "officeId") final Long officeId,
            @QueryParam("glClosureId") @Parameter(description = "glClosureId") final Long glClosureId,
            @QueryParam("fromDate") @Parameter(description = "fromDate (yyyy-MM-dd)") final String fromDateStr,
            @QueryParam("toDate") @Parameter(description = "toDate (yyyy-MM-dd)") final String toDateStr) {

        this.context.authenticatedUser().validateHasReadPermission(this.resourceNameForPermission);

        final DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd");
        final LocalDate fromDate = fromDateStr != null ? LocalDate.parse(fromDateStr, formatter) : null;
        final LocalDate toDate = toDateStr != null ? LocalDate.parse(toDateStr, formatter) : null;

        final List<UnrealizedGainLossData> unrealizedGainLosses = this.readPlatformService.retrieveAll(officeId, glClosureId, fromDate,
                toDate);

        final ApiRequestJsonSerializationSettings settings = this.apiRequestParameterHelper.process(uriInfo.getQueryParameters());
        return this.apiJsonSerializerService.serialize(settings, unrealizedGainLosses, RESPONSE_DATA_PARAMETERS);
    }

    @GET
    @Path("{unrealizedGainLossId}")
    @Consumes({ MediaType.APPLICATION_JSON })
    @Produces({ MediaType.APPLICATION_JSON })
    @Operation(tags = {
            "Unrealized Gain Loss" }, summary = "Retrieve an Unrealized Gain or Loss", description = "Includes the amount per GL account.\n\n"
                    + "Example Requests:\n\nunrealizedgainloss/1")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "OK", content = @Content(schema = @Schema(implementation = UnrealizedGainLossData.class))) })
    public String retrieveOne(
            @PathParam("unrealizedGainLossId") @Parameter(description = "unrealizedGainLossId") final Long unrealizedGainLossId,
            @Context final UriInfo uriInfo) {

        this.context.authenticatedUser().validateHasReadPermission(this.resourceNameForPermission);

        final UnrealizedGainLossData unrealizedGainLoss = this.readPlatformService.retrieveById(unrealizedGainLossId);

        final ApiRequestJsonSerializationSettings settings = this.apiRequestParameterHelper.process(uriInfo.getQueryParameters());
        return this.apiJsonSerializerService.serialize(settings, unrealizedGainLoss, RESPONSE_DATA_PARAMETERS);
    }
}
