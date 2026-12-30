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

import static com.esri.geoportal.commons.utils.CrlfUtils.formatForLog;
import com.esri.geoportal.harvester.api.defs.UITemplate;
import com.esri.geoportal.harvester.api.ex.DataProcessorException;
import com.esri.geoportal.harvester.api.ex.InvalidDefinitionException;
import com.esri.geoportal.harvester.beans.OwnershipService;
import com.esri.geoportal.harvester.engine.services.Engine;
import com.esri.geoportal.harvester.engine.utils.TriggerReference;
import com.esri.geoportal.harvester.support.TaskResponse;
import com.esri.geoportal.harvester.support.TriggerResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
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
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;

/**
 * Trigger controller.
 * Provides access to triggers information.
 * <pre><code>
   GET /rest/harvester/triggers/types          - gets a list of all triggers
   GET /rest/harvester/triggers                - gets a list of all active trigger instances
   DELETE /rest/harvester/triggers/{triggerId} - deactivates a single trigger
 * </code></pre>
 */
@RestController
@Tag(name = "Trigger Controller", description = "Provides access to triggers.")
public class TriggerController {
  private static final Logger LOG = LoggerFactory.getLogger(TriggerController.class);
  
  @Autowired
  private Engine engine;
  
  @Autowired
  private OwnershipService ownership;
  
  
  /**
   * Lists all triggers.
   * @return array of trigger templates
   */
   @Operation(description = "Lists all triggers (array of trigger templates).")
    @ApiResponses(value = {
        @ApiResponse(responseCode = "200", description = "Operation is successful",
                     content = @Content( mediaType = "application/json", 
                     array = @ArraySchema(    
                             schema = @Schema(implementation = UITemplate.class)))
                    )
    })
  @RequestMapping(value = "/rest/harvester/triggers/types", method = RequestMethod.GET, produces = MediaType.APPLICATION_JSON_VALUE)
  public UITemplate[] listTriggerTypes() {
    LOG.debug(String.format("GET /rest/harvester/triggers/types"));
    return engine.getTemplatesService().getTriggersTemplates(LocaleContextHolder.getLocale()).toArray(new UITemplate[0]);
  }
  
  /**
   * List all active triggers.
   * @return list of all activated triggers.
   */
  @Operation(description = "Lists all active triggers.")
    @ApiResponses(value = {
        @ApiResponse(responseCode = "200", description = "Operation is successful",
                     content = @Content( mediaType = "application/json", 
                     array = @ArraySchema(    
                             schema = @Schema(implementation = TriggerResponse.class)))
                    )
    })
  @RequestMapping(value = "/rest/harvester/triggers", method = RequestMethod.GET, produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<List<TriggerResponse>> listTriggers() {
    LOG.debug(String.format("GET /rest/harvester/triggers"));
    // same visibility rule as processes: Admin, creator, task owner or all brokers public
    Map<UUID, OwnershipService.Meta> brokerMetas = ownership.isEnforced() && !ownership.isAdmin()
            ? ownership.loadAll(OwnershipService.Kind.BROKER) : null;
    List<TriggerResponse> triggerResponses = engine.getTriggersService().listActivatedTriggers().stream()
            .filter(t -> ownership.allowsSeeTrigger(t.getUuid(), t.getTaskId(),
                    t.getTriggerDefinition() != null ? t.getTriggerDefinition().getTaskDefinition() : null, brokerMetas))
            .map(t->new TriggerResponse(t.getUuid(), t.getTaskId(), t.getTriggerDefinition())
                    .withCanCancel(ownership.allowsModifyTrigger(t.getUuid(), t.getTaskId())))
            .collect(Collectors.toList());
    return new ResponseEntity<>(triggerResponses,HttpStatus.OK);
  }
  
  /**
   * Deactivates trigger.
   * @param triggerId trigger id
   * @return trigger response
   */
  @Operation(description = "Deactivates trigger.")
    @ApiResponses(value = {
        @ApiResponse(responseCode = "200", description = "Operation is successful.",
                     content = @Content(schema = @Schema(implementation = TaskResponse.class))),
        @ApiResponse(responseCode = "400", description = "Bad Request",
                content = @Content(schema = @Schema())),
        @ApiResponse(responseCode = "500", description = "Inetrnal Server Error.",content = @Content(schema = @Schema()))
    })
  @RequestMapping(value = "/rest/harvester/triggers/{triggerId}", method = RequestMethod.DELETE, produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<TriggerResponse> deactivateTrigger(@PathVariable UUID triggerId) {
    try {
      LOG.debug(formatForLog("DELETE /rest/harvester/triggers/%s", triggerId));
      if (ownership.isEnforced()) {
        for (TriggerReference t : engine.getTriggersService().listActivatedTriggers()) {
          if (triggerId.equals(t.getUuid())) {
            // task schedules: task owner/admin; inline schedules (no stored task): creator/admin
            if (!ownership.allowsModifyTrigger(t.getUuid(), t.getTaskId())) {
              return new ResponseEntity<>(HttpStatus.FORBIDDEN);
            }
            break;
          }
        }
      }
      TriggerReference trigRef = engine.getTriggersService().deactivateTriggerInstance(triggerId);
      return new ResponseEntity<>(new TriggerResponse(trigRef.getUuid(), trigRef.getTaskId(), trigRef.getTriggerDefinition()),HttpStatus.OK);
    } catch (InvalidDefinitionException ex) {
      return new ResponseEntity<>(HttpStatus.BAD_REQUEST);
    } catch (DataProcessorException ex) {
      return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
    }
  }
  
}
