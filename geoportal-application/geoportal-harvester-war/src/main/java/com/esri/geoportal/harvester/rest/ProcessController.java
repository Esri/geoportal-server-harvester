/*
 * Copyright 2016 Esri, Inc..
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
import com.esri.geoportal.harvester.api.ProcessInstance;
import com.esri.geoportal.harvester.api.defs.EntityDefinition;
import com.esri.geoportal.harvester.api.defs.LinkDefinition;
import com.esri.geoportal.harvester.api.defs.TaskDefinition;
import com.esri.geoportal.harvester.api.defs.UITemplate;
import com.esri.geoportal.harvester.beans.OwnershipService;
import com.esri.geoportal.harvester.support.ProcessResponse;
import com.esri.geoportal.harvester.api.ex.DataProcessorException;
import com.esri.geoportal.harvester.engine.managers.History;
import com.esri.geoportal.harvester.engine.managers.History.Event;
import com.esri.geoportal.harvester.engine.services.Engine;
import com.esri.geoportal.harvester.engine.utils.Statistics;
import com.esri.geoportal.harvester.support.ProcessStatisticsResponse;
import com.esri.geoportal.harvester.support.TaskResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.logging.Level;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RestController;

/**
 * Process controller.
 * Provides access to processes.
 * <pre><code>
   GET /rest/harvester/processes                  - gets a list of all processes
   GET /rest/harvester/processes/{processId}      - gets a single process
   DELETE /rest/harvester/processes/{processId}   - aborts a single process
 * </code></pre>
 */
@Tag(name = "Process Controller", description = "Provides access to processes.")
@RestController
public class ProcessController {
  private static final Logger LOG = LoggerFactory.getLogger(ProcessController.class);
  
  @Autowired
  private Engine engine;
  
  @Autowired
  private OwnershipService ownership;
  
  /**
   * Checks if the current user can stop (abort) the given process. Processes are
   * visible as described in {@link #canRead}, but only Admin, the owner of the process' task or the user
   * who started the process (e.g. a public task run by another user) can stop them.
   * When security is not applied (no authenticated user) everything is allowed.
   * @param processId process id
   * @param process process (may be <code>null</code>)
   * @return <code>true</code> if allowed
   */
  private boolean canAbort(UUID processId, ProcessInstance process) {
    if (!ownership.isEnforced() || ownership.isAdmin()) {
      return true;
    }
    if (ownership.isProcessStarter(processId)) {
      return true;
    }
    UUID taskId = taskIdOf(process);
    return taskId != null && ownership.isOwner(OwnershipService.Kind.TASK, taskId);
  }

  private static UUID taskIdOf(ProcessInstance process) {
    try {
      String ref = process != null && process.getTask() != null ? process.getTask().getRef() : null;
      return ref != null && !ref.isBlank() ? UUID.fromString(ref) : null;
    } catch (IllegalArgumentException ex) {
      return null;
    }
  }

  /**
   * Checks if the current user can see the given process (its task definition and
   * statistics). Allowed for: no security / ownership not enforced, Admin, the user who
   * started the process, the owner of the process' task, or anyone when every broker
   * used by the task (source and all destinations) is public. A public task alone does
   * not make other users' processes visible.
   * @param processId process id
   * @param process process (may be <code>null</code>)
   * @param brokerMetas preloaded broker ownership metadata (<code>null</code> to read on demand)
   * @return <code>true</code> if allowed
   */
  private boolean canRead(UUID processId, ProcessInstance process, Map<UUID, OwnershipService.Meta> brokerMetas) {
    if (!ownership.isEnforced() || ownership.isAdmin()) {
      return true;
    }
    if (ownership.isProcessStarter(processId)) {
      return true;
    }
    UUID taskId = taskIdOf(process);
    if (taskId != null && ownership.isOwner(OwnershipService.Kind.TASK, taskId)) {
      return true;
    }
    if (taskId != null && !ownership.canRead(ownership.readMeta(OwnershipService.Kind.TASK, taskId))) {
      return false;
    }
    TaskDefinition taskDefinition = process != null && process.getTask() != null ? process.getTask().getTaskDefinition() : null;
    return taskDefinition != null && usesOnlyPublicBrokers(taskDefinition, brokerMetas);
  }

  private boolean canRead(UUID processId, ProcessInstance process) {
    return canRead(processId, process, null);
  }

  private boolean usesOnlyPublicBrokers(TaskDefinition taskDefinition, Map<UUID, OwnershipService.Meta> brokerMetas) {
    if (!isPublicBroker(taskDefinition.getSource(), brokerMetas)) {
      return false;
    }
    List<LinkDefinition> destinations = taskDefinition.getDestinations();
    return destinations != null && !destinations.isEmpty()
            && destinations.stream().allMatch(link -> isPublicLink(link, brokerMetas));
  }

  private boolean isPublicLink(LinkDefinition link, Map<UUID, OwnershipService.Meta> brokerMetas) {
    return link != null
            && isPublicBroker(link.getAction(), brokerMetas)
            && (link.getDrains() == null || link.getDrains().stream().allMatch(drain -> isPublicLink(drain, brokerMetas)));
  }

  /**
   * Checks if the entity refers to a stored, public broker. Inline (unreferenced) or
   * unknown brokers are not considered public.
   */
  private boolean isPublicBroker(EntityDefinition def, Map<UUID, OwnershipService.Meta> brokerMetas) {
    if (def == null || def.getRef() == null || def.getRef().isBlank()) {
      return false;
    }
    UUID brokerId;
    try {
      brokerId = UUID.fromString(def.getRef());
    } catch (IllegalArgumentException ex) {
      return false;
    }
    OwnershipService.Meta meta = brokerMetas != null
            ? brokerMetas.get(brokerId)
            : ownership.readMeta(OwnershipService.Kind.BROKER, brokerId);
    return meta != null && meta.isPublic();
  }
  
  /**
   * List all processes.
   * @return all processes
   */
  @Operation(description = "Lists all processes.")
    @ApiResponses(value = {
        @ApiResponse(responseCode = "200", description = "Operation is successful",
                     content = @Content( mediaType = "application/json", 
                     array = @ArraySchema(    
                             schema = @Schema(implementation = ProcessStatisticsResponse.class)))
                    ),        
        @ApiResponse(responseCode = "500", description = "Inetrnal Server Error.",content = @Content(schema = @Schema()))
    })
  @RequestMapping(value = "/rest/harvester/processes", method = RequestMethod.GET, produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<ProcessStatisticsResponse[]> listAllProcesses() {
    try {
      LOG.debug(String.format("GET /rest/harvester/processes"));
      return new ResponseEntity<>(filterProcesses(e->canRead(e.getKey(), e.getValue())),HttpStatus.OK);
    } catch (DataProcessorException ex) {
      LOG.error(String.format("Error listing all processes"), ex);
      return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
    }
  }
  
  /**
   * Get access to the given process.
   * @param processId process id
   * @return process info
   */
  @Operation(description = "Get information for the given process id.")
    @ApiResponses(value = {
        @ApiResponse(responseCode = "200", description = "Operation is successful.",
                     content = @Content(schema = @Schema(implementation = ProcessStatisticsResponse.class))),
        @ApiResponse(responseCode = "500", description = "Inetrnal Server Error.",content = @Content(schema = @Schema()))
    })
  @RequestMapping(value = "/rest/harvester/processes/{processId}", method = RequestMethod.GET, produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<ProcessStatisticsResponse> getProcessInfo(@PathVariable UUID processId) {
    try {
      LOG.debug(formatForLog("GET /rest/harvester/processes/%s", processId));
      ProcessInstance process = engine.getProcessesService().getProcess(processId);
      if (process == null) {
        return new ResponseEntity<>(null, HttpStatus.OK);
      }
      // authorize before loading statistics/history or returning the task definition
      if (!canRead(processId, process)) {
        return new ResponseEntity<>(HttpStatus.FORBIDDEN);
      }
      Statistics statistics = engine.getProcessesService().getStatistics(processId);
      
      UUID taskId = taskIdOf(process);
      if (statistics==null && taskId!=null) {
        // If statistics is null that mean the proces has completed (no longer in the memory).
        // Obtain statistics from the history.
        History history = engine.getTasksService().getHistory(taskId);
        if (history!=null) {
          for (Event evt: history) {
            if (evt.getUuid().equals(processId)) {
              final History.Report rpt = evt.getReport();
              statistics = createStatistics(evt, rpt);
              break;
            }
          }
        }
      }
      
      return new ResponseEntity<>(new ProcessStatisticsResponse(processId, process.getTask().getTaskDefinition(), process.getStatus(), statistics).withCanAbort(canAbort(processId, process)),HttpStatus.OK);
    } catch (DataProcessorException ex) {
      LOG.error(formatForLog("Error getting process info: %s", processId), ex);
      return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
    }
  }
  
  private Statistics createStatistics(Event evt, History.Report rpt) {
    return new Statistics() {
      @Override
      public Date getEndDate() {
        return evt.getEndTimestamp();
      }

      @Override
      public long getHarvestFailed() {
        return rpt.failedToHarvest;
      }

      @Override
      public long getPublishFailed() {
        return rpt.failedToPublish;
      }

      @Override
      public Date getStartDate() {
        return evt.getStartTimestamp();
      }

      @Override
      public long getAcquired() {
        return rpt.acquired;
      }

      @Override
      public long getSucceeded() {
        return rpt.created + rpt.updated;
      }

      @Override
      public boolean isFailure() {
        return rpt.failed > 0;
      }
    };
  }
  
  /**
   * Aborts (deletes) an existing process.
   * @param processId process id
   * @return process info
   */
  @Operation(description = "Aborts (deletes) an existing process")
    @ApiResponses(value = {
        @ApiResponse(responseCode = "200", description = "Operation is successful.",
                     content = @Content(schema = @Schema(implementation = ProcessResponse.class))),
        @ApiResponse(responseCode = "500", description = "Inetrnal Server Error.",content = @Content(schema = @Schema()))
    })
  @RequestMapping(value = "/rest/harvester/processes/{processId}", method = RequestMethod.DELETE, produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<ProcessResponse> abortProcess(@PathVariable UUID processId) {
    try {
      LOG.debug(formatForLog("DELETE /rest/harvester/processes/%s", processId));
      ProcessInstance process = engine.getProcessesService().getProcess(processId);
      if (!canAbort(processId, process)) {
        return new ResponseEntity<>(HttpStatus.FORBIDDEN);
      }
      if (process!=null) {
        try {
          process.abort();
        } catch (IllegalStateException ex) {
          LOG.warn("Unable to abort the process.", ex);
        }
      }
      return new ResponseEntity<>(process!=null? new ProcessResponse(
              processId, 
              process.getTask().getTaskDefinition(), 
              process.getStatus()): null, HttpStatus.OK);
    } catch (DataProcessorException ex) {
      LOG.error(formatForLog("Error aborting process: %s", processId), ex);
      return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
    }
  }
  
  /**
   * Removes completed processes from the list of processes.
   * @return process info array
   */
   @Operation(description = "Removes completed processes from the list of processes.")
    @ApiResponses(value = {
        @ApiResponse(responseCode = "200", description = "Operation is successful",
                     content = @Content( mediaType = "application/json", 
                     array = @ArraySchema(    
                             schema = @Schema(implementation = ProcessResponse.class)))
                    ),        
        @ApiResponse(responseCode = "500", description = "Inetrnal Server Error.",content = @Content(schema = @Schema()))
    })
  @RequestMapping(value = "/rest/harvester/processes", method = RequestMethod.DELETE, produces = MediaType.APPLICATION_JSON_VALUE)
  public ResponseEntity<ProcessResponse[]> purge() {
    try {
      LOG.debug(String.format("DELETE /rest/harvester/processes"));
      // Admin (or no security) purges all completed processes; other users only purge completed
      // processes they are allowed to manage (own task or started by them). Others' records stay.
      List<Map.Entry<UUID, ProcessInstance>> completed = engine.getProcessesService().removeCompleted(e -> canAbort(e.getKey(), e.getValue()));
      // only report purged processes the caller is allowed to read (check before forgetting the starter)
      ProcessResponse[] visible = completed.stream()
              .filter(e->canRead(e.getKey(), e.getValue()))
              .map(e->new ProcessResponse(
                      e.getKey(),
                      e.getValue().getTask().getTaskDefinition(), 
                      e.getValue().getStatus()))
              .collect(Collectors.toList()).toArray(new ProcessResponse[0]);
      completed.forEach(e -> ownership.unregisterProcessStarter(e.getKey()));
      return new ResponseEntity<>(visible, HttpStatus.OK);
    } catch (DataProcessorException ex) {
      LOG.error(String.format("Error purging processes"), ex);
      return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
    }
  }

  /**
   * Filters processes.
   * @param predicate predicate
   * @return array of filtered processes
   */
  private ProcessStatisticsResponse[] filterProcesses(Predicate<? super Map.Entry<UUID, ProcessInstance>> predicate) throws DataProcessorException {
    return engine.getProcessesService().selectProcesses(predicate).stream()
            .map(e->{ 
              Statistics statistics = null;
              try {
                statistics = engine.getProcessesService().getStatistics(e.getKey());
                if (statistics==null && taskIdOf(e.getValue())!=null) {
                  History history = engine.getTasksService().getHistory(taskIdOf(e.getValue()));
                  if (history!=null) {
                    for (Event evt: history) {
                      if (evt.getUuid().equals( e.getKey())) {
                        final History.Report rpt = evt.getReport();
                        statistics = createStatistics(evt, rpt);
                        break;
                      }
                    }
                  }
                }
              } catch (DataProcessorException ex) {
                LOG.warn("Error filterig processes", ex);
              }
              return new ProcessStatisticsResponse(
                    e.getKey(),
                    e.getValue().getTask().getTaskDefinition(), 
                    e.getValue().getStatus(), statistics).withCanAbort(canAbort(e.getKey(), e.getValue())); 
            })
            .collect(Collectors.toList()).toArray(new ProcessStatisticsResponse[0]);
  }
  
}
