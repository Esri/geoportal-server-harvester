/*
 * Copyright 2016 Esri, Inc.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package com.esri.geoportal.harvester.rest;

import com.esri.geoportal.harvester.api.defs.EntityDefinition;
import com.esri.geoportal.harvester.api.ex.DataProcessorException;
import com.esri.geoportal.harvester.engine.services.Engine;
import com.esri.geoportal.harvester.engine.utils.BrokerReference.Category;
import com.esri.geoportal.harvester.support.BrokerResponse;
import com.esri.geoportal.harvester.beans.OwnershipService;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.i18n.LocaleContextHolder;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import static com.esri.geoportal.commons.utils.CrlfUtils.formatForLog;
import com.esri.geoportal.harvester.api.defs.TaskDefinition;
import com.esri.geoportal.harvester.engine.utils.BrokerReference;
import com.esri.geoportal.harvester.support.TaskResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.owasp.esapi.ESAPI;

/**
 * Broker controller.
 * <p>
 * Provides access to brokers.
 * <pre><code>
 
   GET /rest/harvester/brokers?category=INBOUND   - lists all inbound brokers (inputs)
   GET /rest/harvester/brokers?category=OUTBOUND  - lists all outbound brokers (outputs)
   GET /rest/harvester/brokers/{brokerId}         - gets broker by id (input or output)
   
   DELETE /rest/harvester/brokers/{brokerId}      - deletes broker by id (input or output)
   POST /rest/harvester/brokers                   - creates new broker (input or output; body of the request defines broker)
   PUT /rest/harvester/brokers/{brokerId}         - updates existing broker by id (input or output; body of the request defines broker)
 * </code></pre>
 * Each GET request returns JSON with broker definition. It is an array of definitions when
 * listing and a single definition when getting by id:
 * <pre><code>
   [
    {
      "uuid":"761e848d-37fc-4540-b707-298edb923156",
      "category":"INBOUND",
      "brokerDefinition":{
        "type":"WAF",
        "label":"My WAF",
        "properties":{
          "waf-host-url":"http://my.waf.com",
          "cred-username":"",
          "cred-password":""
        }
      }
    }
   ]
 * </code></pre>
 * Both PUT and POST require body of a single definition, similar to the one above.
 */
@Tag(name = "Broker Controller", description = "Provides access to brokers")
@RestController
public class BrokerController {
  private static final Logger LOG = LoggerFactory.getLogger(BrokerController.class);
    
  @Autowired
  private Engine engine;

  @Autowired
  private OwnershipService ownership;

  private BrokerResponse toResponse(BrokerReference ref, Map<UUID, OwnershipService.Meta> metas) {
    BrokerResponse response = BrokerResponse.createFrom(ref);
    if (response != null) {
      OwnershipService.Meta stored = metas != null ? metas.get(ref.getUuid()) : ownership.readMeta(OwnershipService.Kind.BROKER, ref.getUuid());
      OwnershipService.Meta meta = ownership.effective(stored);
      response.withOwnership(meta.getOwner(), meta.isPublic()).withCanModify(ownership.canModify(stored));
    }
    return response;
  }

  /**
   * Lists all input brokers.
   * @param category category (optional)
   * @return array of broker infos
   */
   @Operation(description = "Lists all input brokers")
    @ApiResponses(value = {
        @ApiResponse(responseCode = "200", description = "Operation is successful",
                     content = @Content( mediaType = "application/json", 
                     array = @ArraySchema(    
                             schema = @Schema(implementation = BrokerResponse.class)))
                    ),
        @ApiResponse(responseCode = "500", description = "Inetrnal Server Error.",content = @Content(schema = @Schema()))
    })
  @RequestMapping(value = "/rest/harvester/brokers", method = RequestMethod.GET, produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<BrokerResponse[]> listBrokers(@RequestParam(value = "category", required = false) String category) {
    try {
      LOG.debug(formatForLog("GET /rest/harvester/brokers%s",category!=null? "&category="+category: ""));
      Category ctg = null;
      try {
        ctg = Category.parse(category);
      } catch (IllegalArgumentException ex) {
        // ignore
      }
      Map<UUID, OwnershipService.Meta> metas = ownership.loadAll(OwnershipService.Kind.BROKER);
      return new ResponseEntity<>(engine.getBrokersService().getBrokersDefinitions(ctg, LocaleContextHolder.getLocale()).stream()
              .filter(d -> ownership.canRead(metas.get(d.getUuid())))
              .map(d->toResponse(d, metas)).collect(Collectors.toList()).toArray(new BrokerResponse[0]), HttpStatus.OK);
    } catch (DataProcessorException ex) {
      LOG.error(String.format("Error listing all brokers"), ex);
      return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
    }
  }
  
  /**
   * Get a single broker.
   * @param brokerId broker id
   * @return broker info or <code>null</code> if no broker found
   */
   @Operation(description = "Gets broker by broker Id")
    @ApiResponses(value = {
        @ApiResponse(responseCode = "200", description = "Operation is successful.",
                     content = @Content(schema = @Schema(implementation = BrokerResponse.class))),       
        @ApiResponse(responseCode = "500", description = "Inetrnal Server Error.",content = @Content(schema = @Schema()))
    })
  @RequestMapping(value = "/rest/harvester/brokers/{brokerId}", method = RequestMethod.GET, produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<BrokerResponse> getBroker(@PathVariable UUID brokerId) {
    try {
      LOG.debug(formatForLog("GET /rest/harvester/brokers/%s", brokerId));
      if (!ownership.allowsRead(OwnershipService.Kind.BROKER, brokerId)) {
        return new ResponseEntity<>(HttpStatus.FORBIDDEN);
      }
      return new ResponseEntity<>(toResponse(engine.getBrokersService().findBroker(brokerId, LocaleContextHolder.getLocale()), null), HttpStatus.OK);
    } catch (DataProcessorException ex) {
      LOG.error(formatForLog("Error getting broker: %s", brokerId), ex);
      return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
    }
  }
  
  /**
   * Deletes a broker.
   * @param brokerId broker id
   * @return broker info
   */
  @Operation(description = "Deletes a broker by broker Id")
    @ApiResponses(value = {
        @ApiResponse(responseCode = "200", description = "Operation is successful.",
                     content = @Content(schema = @Schema(implementation = BrokerResponse.class))),       
        @ApiResponse(responseCode = "500", description = "Inetrnal Server Error.",content = @Content(schema = @Schema()))
    })
  @RequestMapping(value = "/rest/harvester/brokers/{brokerId}", method = RequestMethod.DELETE, produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<BrokerResponse> deleteBroker(@PathVariable UUID brokerId) {
    try {
      LOG.debug(formatForLog("DELETE /rest/harvester/brokers/%s", brokerId));
      if (!ownership.allowsModify(OwnershipService.Kind.BROKER, brokerId)) {
        return new ResponseEntity<>(HttpStatus.FORBIDDEN);
      }
      engine.getBrokersService().deleteBroker(brokerId);
      return new ResponseEntity<>(BrokerResponse.createFrom(engine.getBrokersService().findBroker(brokerId, LocaleContextHolder.getLocale())), HttpStatus.OK);
    } catch (DataProcessorException ex) {
      LOG.error(formatForLog("Error deleting broker: %s", brokerId), ex);
      return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
    }
  }
  
  /**
   * Adds a new broker.
   * @param brokerDefinition broker definition
   * @return broker info of the newly created broker
   */
  @Operation(description = "Add a new broker")
    @ApiResponses(value = {
        @ApiResponse(responseCode = "200", description = "Operation is successful.",
                     content = @Content(schema = @Schema(implementation = BrokerResponse.class))),       
        @ApiResponse(responseCode = "500", description = "Inetrnal Server Error.",content = @Content(schema = @Schema()))
    })
  @RequestMapping(value = "/rest/harvester/brokers", method = RequestMethod.POST, produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<BrokerResponse> createBroker(@io.swagger.v3.oas.annotations.parameters.RequestBody(
                    description = "Broker definition",
                    required = true,
                    content = @Content(
                            mediaType = "application/json",
                            schema = @Schema(implementation = EntityDefinition.class)
                    )) @RequestBody EntityDefinition brokerDefinition,
                    @RequestParam(value = "isPublic", required = false) Boolean isPublic) {
    try {
      LOG.debug(ESAPI.encoder().encodeForHTML(String.format("POST /rest/harvester/brokers <-- %s", brokerDefinition)));
      BrokerReference created = engine.getBrokersService().createBroker(brokerDefinition, LocaleContextHolder.getLocale());
      if (created != null) {
        // owner is always set by the server from the authenticated user
        ownership.registerNew(OwnershipService.Kind.BROKER, created.getUuid(), isPublic);
      }
      return new ResponseEntity<>(toResponse(created, null), HttpStatus.OK);
    } catch (DataProcessorException ex) {
      LOG.error(String.format("Error creating broker: %s", brokerDefinition), ex);
      return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
    }
  }
  
  /**
   * Update broker by broker id.
   * @param brokerDefinition broker definition
   * @param brokerId broker id
   * @return broker info of the task which has been replaced
   */
  @Operation(description = "Updates a broker by broker Id")
    @ApiResponses(value = {
        @ApiResponse(responseCode = "200", description = "Operation is successful.",
                     content = @Content(schema = @Schema(implementation = BrokerResponse.class))),       
        @ApiResponse(responseCode = "500", description = "Inetrnal Server Error.",content = @Content(schema = @Schema()))
    })
  @RequestMapping(value = "/rest/harvester/brokers/{brokerId}", method = RequestMethod.PUT, produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<BrokerResponse> updateBroker(@io.swagger.v3.oas.annotations.parameters.RequestBody(
                    description = "Broker definition",
                    required = true,
                    content = @Content(
                            mediaType = "application/json",
                            schema = @Schema(implementation = EntityDefinition.class)
                    )
            ) @RequestBody EntityDefinition brokerDefinition, @PathVariable UUID brokerId,
            @RequestParam(value = "isPublic", required = false) Boolean isPublic) {
    try {
      LOG.debug(formatForLog("PUT /rest/harvester/brokers/%s <-- %s", brokerId, brokerDefinition));
      if (!ownership.allowsModify(OwnershipService.Kind.BROKER, brokerId)) {
        return new ResponseEntity<>(HttpStatus.FORBIDDEN);
      }
      // a broker referenced by a public task can't be made private: the task definition embeds
      // the broker configuration (incl. credentials) and would keep exposing it. Only checked on
      // an actual public -> private transition (the editor always sends isPublic).
      if (ownership.isEnforced() && Boolean.FALSE.equals(isPublic) && isCurrentlyPublic(brokerId) && referencedByPublicTask(brokerId)) {
        LOG.warn(formatForLog("Rejected making broker %s private: it is referenced by a public task", brokerId));
        return new ResponseEntity<>(HttpStatus.BAD_REQUEST);
      }
      BrokerReference brokerReference = engine.getBrokersService().updateBroker(brokerId, brokerDefinition, LocaleContextHolder.getLocale());
      if (brokerReference == null) {
        return new ResponseEntity<>(HttpStatus.BAD_REQUEST);
      }
      engine.getTasksService().updateTaskDefinitions(brokerDefinition);
      if (brokerReference != null && isPublic != null) {
        // owner stays immutable; only visibility can be changed (owner/admin only, checked above)
        ownership.setPublic(OwnershipService.Kind.BROKER, brokerId, isPublic);
      }
      return new ResponseEntity<>(toResponse(brokerReference, null), HttpStatus.OK);
    } catch (DataProcessorException ex) {
      LOG.error(formatForLog("Error updating broker: %s <-- %s", brokerId, brokerDefinition), ex);
      return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
    }
  }
  
  private boolean isCurrentlyPublic(UUID brokerId) {
    OwnershipService.Meta meta = ownership.readMeta(OwnershipService.Kind.BROKER, brokerId);
    return meta != null && meta.isPublic();
  }
  
  private boolean referencedByPublicTask(UUID brokerId) throws DataProcessorException {
    Map<UUID, OwnershipService.Meta> taskMetas = ownership.loadAll(OwnershipService.Kind.TASK);
    return !engine.getTasksService().selectTaskDefinitions(d -> {
      OwnershipService.Meta meta = taskMetas.get(d.getKey());
      return meta != null && meta.isPublic() && ownership.referencesBroker(d.getValue(), brokerId);
    }).isEmpty();
  }
  
}