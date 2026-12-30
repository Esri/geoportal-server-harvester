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

import com.esri.geoportal.commons.constants.MimeType;
import static com.esri.geoportal.commons.utils.CrlfUtils.formatForLog;
import com.esri.geoportal.commons.utils.SimpleCredentials;
import com.esri.geoportal.commons.utils.TextScrambler;
import com.esri.geoportal.harvester.api.DataContent;
import com.esri.geoportal.harvester.api.ProcessInstance;
import com.esri.geoportal.harvester.api.base.SimpleIteratorContext;
import com.esri.geoportal.harvester.api.defs.EntityDefinition;
import com.esri.geoportal.harvester.support.TaskResponse;
import com.esri.geoportal.harvester.api.defs.TaskDefinition;
import com.esri.geoportal.harvester.api.defs.TriggerDefinition;
import com.esri.geoportal.harvester.api.ex.DataException;
import com.esri.geoportal.harvester.api.ex.DataProcessorException;
import com.esri.geoportal.harvester.api.ex.InvalidDefinitionException;
import com.esri.geoportal.harvester.engine.managers.History;
import com.esri.geoportal.harvester.engine.managers.HistoryManager;
import com.esri.geoportal.harvester.engine.services.Engine;
import com.esri.geoportal.harvester.engine.utils.HistoryManagerAdaptor;
import static com.esri.geoportal.harvester.engine.utils.JsonSerializer.deserialize;
import com.esri.geoportal.harvester.engine.utils.ProcessReference;
import com.esri.geoportal.harvester.engine.utils.TriggerReference;
import com.esri.geoportal.harvester.support.EventResponse;
import com.esri.geoportal.harvester.support.ProcessResponse;
import com.esri.geoportal.harvester.support.TriggerResponse;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import com.esri.geoportal.harvester.api.defs.LinkDefinition;
import com.esri.geoportal.harvester.beans.OwnershipService;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.apache.commons.lang3.StringUtils;
import org.apache.http.client.HttpResponseException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.media.Content;

/**
 * Task controller.
 * <p>
 * Provides access to tasks.
 * <pre><code>
 * GET /rest/harvester/tasks                      - gets all the tasks
 * GET /rest/harvester/tasks/{taskId}             - gets task information by task id
 * DELETE /rest/harvester/tasks/{taskId}          - deletes existing task by task id
 * POST /rest/harvester/tasks                     - creates a new task (task definition in the request body)
 * PUT /rest/harvester/tasks/{taskId}             - updates a task by task id (task definition in the request body)
 * GET /rest/harvester/tasks/{taskId}/history     - gets task harvesting history
 *
 * POST /rest/harvester/tasks/{taskId}/execute    - executes immediatelly a task by task id
 * POST /rest/harvester/tasks/{taskId}/schedule   - schedule a task by task id (trigger definition in the request body)
 * POST /rest/harvester/tasks/execute             - executes a task (task definition in the request body)
 * POST /rest/harvester/tasks/schedule            - schedules a task (trigger instance definition in the request body)
 * </code></pre> Top five end points provide access to the stored task
 * definitions (CRUD). Remaining end points ('execute' and 'schedule') provide
 * ability to create process instance based on either stored task definition or
 * provided task definition.
 * <br>
 * Example of 'execute' request body:
 * <pre><code>
 *
 * PUT /rest/harvester/tasks/execute
 * {
 *  "processor": null,
 *  "source": {
 *    "type": "WAF",
 *    "properties": {
 *      "waf-host-url": "http://gptsrv12r2/wafMetadata/metadataSamples/"
 *    }
 *  },
 *  "destinations": [
 *    {
 *      "type": "FOLDER",
 *      "properties": {
 *        "folder-root-folder": "c:\\data"
 *      }
 *    }
 *  ]
 * }
 * </code></pre>
 * <br>
 * Example of 'execute' particular task request (no body expected):
 * <pre><code>
 *
 * POST /rest/harvester/tasks/641c741a-37f9-11e6-ac61-9e71128cae77/execute
 * </code></pre>
 * <br>
 * Example of 'schedule' request body:
 * <pre><code>
 *
 * POST /rest/harvester/tasks/schedule
 * {
 *  "type": "AT",
 *  "properties": {
 *    "t-at-time": "10:00"
 *  },
 *  "taskDefinition": {
 *    "processor": null,
 *    "source": {
 *      "type": "WAF",
 *      "properties": {
 *        "waf-host-url": "http://gptsrv12r2/wafMetadata/metadataSamples/"
 *      }
 *    },
 *    "destinations": [
 *      {
 *        "type": "FOLDER",
 *        "properties": {
 *          "folder-root-folder": "c:\\data"
 *        }
 *      }
 *    ]
 *  }
 * }
 * </code></pre>
 * <br>
 * Example of 'schedule' particular task request body:
 * <pre><code>
 *
 * POST /rest/harvester/tasks/31b4f880-37f9-11e6-ac61-9e71128cae77/schedule
 * {
 *  "type": "AT",
 *  "properties": {
 *    "t-at-time": "10:00"
 *  }
 * }
 * </code></pre>
 */
@RestController
@Tag(name = "Task Controller", description = "Provides access to tasks")
public class TaskController {

    private static final Logger LOG = LoggerFactory.getLogger(TaskController.class);

    @Autowired
    private Engine engine;

    @Autowired
    private HistoryManager historyManager;

    @Autowired
    private OwnershipService ownership;

    private static final ResponseEntity<?> FORBIDDEN = new ResponseEntity<>(HttpStatus.FORBIDDEN);

    @SuppressWarnings("unchecked")
    private static <T> ResponseEntity<T> forbidden() {
        return (ResponseEntity<T>) FORBIDDEN;
    }

    private TaskResponse toResponse(UUID id, TaskDefinition taskDefinition, Map<UUID, OwnershipService.Meta> metas) {
        TaskResponse response = new TaskResponse(id, taskDefinition);
        OwnershipService.Meta stored = metas != null ? metas.get(id) : ownership.readMeta(OwnershipService.Kind.TASK, id);
        OwnershipService.Meta meta = ownership.effective(stored);
        return response.withOwnership(meta.getOwner(), meta.isPublic()).withCanModify(ownership.canModify(stored));
    }

    /**
     * Checks that all brokers referenced by the task definition are readable by the caller.
     */
    private boolean referencedBrokersReadable(TaskDefinition taskDefinition) {
        return referencedBrokersReadable(taskDefinition, java.util.Collections.emptySet());
    }

    /**
     * Checks that all brokers referenced by the task definition are readable by the caller,
     * except references listed in <code>allowedRefs</code> (already stored in the task).
     */
    private boolean referencedBrokersReadable(TaskDefinition taskDefinition, java.util.Set<String> allowedRefs) {
        if (!ownership.isEnforced() || taskDefinition == null) {
            return true;
        }
        if (!isBrokerReadable(taskDefinition.getSource(), allowedRefs)) {
            return false;
        }
        return taskDefinition.getDestinations() == null
                || taskDefinition.getDestinations().stream().allMatch(l -> isLinkReadable(l, allowedRefs));
    }

    /**
     * Collects broker references (source, destinations and drains) of the task definition.
     */
    private static java.util.Set<String> collectBrokerRefs(TaskDefinition taskDefinition) {
        java.util.Set<String> refs = new java.util.HashSet<>();
        if (taskDefinition != null) {
            addRef(refs, taskDefinition.getSource());
            if (taskDefinition.getDestinations() != null) {
                taskDefinition.getDestinations().forEach(l -> collectLinkRefs(refs, l));
            }
        }
        return refs;
    }

    private static void collectLinkRefs(java.util.Set<String> refs, LinkDefinition link) {
        if (link == null) {
            return;
        }
        addRef(refs, link.getAction());
        if (link.getDrains() != null) {
            link.getDrains().forEach(d -> collectLinkRefs(refs, d));
        }
    }

    private static void addRef(java.util.Set<String> refs, EntityDefinition def) {
        if (def != null && StringUtils.isNotBlank(def.getRef())) {
            refs.add(def.getRef().trim().toLowerCase());
        }
    }

    /**
     * Checks that the task's effective visibility is compatible with every referenced broker:
     * a task that is (or stays) public may not reference a private broker (source, destinations
     * or drains), since task definitions embed broker configuration including credentials.
     * Applies to everyone (including Admin) when ownership is enforced.
     *
     * @param taskId existing task id or <code>null</code> for a new task
     * @param isPublic requested visibility or <code>null</code> to keep current/default
     * @param taskDefinition new task definition
     * @return <code>true</code> if allowed
     */
    private boolean canBePublic(UUID taskId, Boolean isPublic, TaskDefinition taskDefinition) {
        return privateBrokersBlockingPublic(taskId, isPublic, taskDefinition).isEmpty();
    }

    /**
     * Gets private brokers which prevent the task from being public (empty when allowed).
     */
    private List<String> privateBrokersBlockingPublic(UUID taskId, Boolean isPublic, TaskDefinition taskDefinition) {
        if (!ownership.isEnforced() || !ownership.effectiveTaskPublic(taskId, isPublic)) {
            return java.util.Collections.emptyList();
        }
        List<String> privateBrokers = ownership.privateReferencedBrokers(taskDefinition);
        if (!privateBrokers.isEmpty()) {
            LOG.warn(formatForLog("Rejected public task %s: it references private broker(s): %s", taskId, privateBrokers));
        }
        return privateBrokers;
    }

    /**
     * Creates 400 response carrying the names of private brokers (URL-encoded, comma separated)
     * in the <code>X-Private-Brokers</code> header so the UI can tell the user which ones to fix.
     */
    private static <T> ResponseEntity<T> privateBrokersResponse(List<String> privateBrokers) {
        MultiValueMap<String, String> headers = new LinkedMultiValueMap<>();
        headers.add("X-Private-Brokers", privateBrokers.stream()
                .map(n -> java.net.URLEncoder.encode(n, java.nio.charset.StandardCharsets.UTF_8))
                .collect(Collectors.joining(",")));
        headers.add("Access-Control-Expose-Headers", "X-Private-Brokers");
        return new ResponseEntity<>(headers, HttpStatus.BAD_REQUEST);
    }

    private boolean isLinkReadable(LinkDefinition link, java.util.Set<String> allowedRefs) {
        if (link == null) {
            return true;
        }
        return isBrokerReadable(link.getAction(), allowedRefs)
                && (link.getDrains() == null || link.getDrains().stream().allMatch(d -> isLinkReadable(d, allowedRefs)));
    }

    private boolean isBrokerReadable(EntityDefinition def, java.util.Set<String> allowedRefs) {
        if (def == null || StringUtils.isBlank(def.getRef())) {
            return true;
        }
        if (allowedRefs != null && allowedRefs.contains(def.getRef().trim().toLowerCase())) {
            return true;
        }
        try {
            return ownership.allowsRead(OwnershipService.Kind.BROKER, UUID.fromString(def.getRef().trim()));
        } catch (IllegalArgumentException ex) {
            return true;
        }
    }

    /**
     * Lists all available tasks.
     *
     * @return array of task information
     */
    @Operation(description = "Returns list of tasks.")
    @ApiResponses(value = {
        @ApiResponse(responseCode = "200", description = "Operation is successful",
                content = @Content(mediaType = "application/json",
                        array = @ArraySchema(
                                schema = @Schema(implementation = TaskResponse.class)))
        ),
        @ApiResponse(responseCode = "500", description = "Inetrnal Server Error.", content = @Content(schema = @Schema()))
    })
    @RequestMapping(value = "/rest/harvester/tasks", method = RequestMethod.GET, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<TaskResponse[]> listTasks() {
        try {
            LOG.debug(String.format("GET /rest/harvester/tasks"));
            Map<UUID, OwnershipService.Meta> metas = ownership.loadAll(OwnershipService.Kind.TASK);
            return new ResponseEntity<>(engine.getTasksService().selectTaskDefinitions(d -> ownership.canRead(metas.get(d.getKey()))).stream().map(d -> toResponse(d.getKey(), d.getValue(), metas)).collect(Collectors.toList()).toArray(new TaskResponse[0]), HttpStatus.OK);
        } catch (DataProcessorException ex) {
            LOG.error(String.format("Error listing tasks."), ex);
            return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    /**
     * Gets task by id.
     *
     * @param taskId task id
     * @return task info or <code>null</code> if no task found
     */
    @Operation(description = "Gets task by id.")
    @ApiResponses(value = {
        @ApiResponse(responseCode = "200", description = "Operation is successful.",
                content = @Content(schema = @Schema(implementation = TaskResponse.class))),
        @ApiResponse(responseCode = "400", description = "Task not found.",
                content = @Content(schema = @Schema())),
        @ApiResponse(responseCode = "500", description = "Inetrnal Server Error.", content = @Content(schema = @Schema()))
    })
    @RequestMapping(value = "/rest/harvester/tasks/{taskId}", method = RequestMethod.GET, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<TaskResponse> getTask(@Parameter(description = "task id") @PathVariable UUID taskId) {
        try {
            LOG.debug(formatForLog("GET /rest/harvester/tasks/%s", taskId));
            if (!ownership.allowsRead(OwnershipService.Kind.TASK, taskId)) {
                return forbidden();
            }
            TaskDefinition taskDefinition = engine.getTasksService().readTaskDefinition(taskId);

            if (taskDefinition == null) {
                return new ResponseEntity<>(HttpStatus.BAD_REQUEST);
            }
            return new ResponseEntity<>(toResponse(taskId, taskDefinition, null), HttpStatus.OK);
        } catch (DataProcessorException ex) {
            LOG.error(formatForLog("Error getting task: %s", taskId), ex);
            return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    /**
     * Gets currently running processes by task id.
     *
     * @param taskId task id
     * @return processes in the working state, or an empty array if none match
     */
    @Operation(description = "Lists currently running processes for the given task id. Only working processes are returned.")
    @ApiResponses(value = {
        @ApiResponse(responseCode = "200", description = "Running processes, or an empty array if none match.",
                content = @Content(mediaType = "application/json",
                        array = @ArraySchema(schema = @Schema(implementation = ProcessResponse.class)))),
        @ApiResponse(responseCode = "400", description = "Invalid task id.", content = @Content(schema = @Schema())),
        @ApiResponse(responseCode = "500", description = "Internal Server Error.", content = @Content(schema = @Schema()))
    })
    @RequestMapping(value = "/rest/harvester/tasks/{taskId}/processes", method = RequestMethod.GET, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ProcessResponse[]> getTaskProcesses(@Parameter(description = "task id") @PathVariable UUID taskId) {
        try {
            LOG.debug(formatForLog("GET /rest/harvester/tasks/%s/processes", taskId));
            // the task must exist and be readable (deleted/unknown tasks: Admin only when ownership is enforced)
            if (ownership.isEnforced() && !ownership.isAdmin()) {
                OwnershipService.Meta meta = ownership.readMeta(OwnershipService.Kind.TASK, taskId);
                if (meta == null || !ownership.canRead(meta)) {
                    return forbidden();
                }
            }

            ProcessResponse[] processes = engine.getProcessesService().selectProcesses(e
                    -> taskId.toString().equals(e.getValue().getTask().getRef())
                       && e.getValue().getStatus() == ProcessInstance.Status.working
            ).stream()
                    .map(e -> new ProcessResponse(e.getKey(), e.getValue().getTask().getTaskDefinition(), e.getValue().getStatus()))
                    .toArray(ProcessResponse[]::new);
            return new ResponseEntity<>(processes, HttpStatus.OK);
        } catch (DataProcessorException ex) {
            LOG.error(formatForLog("Error getting processes for task: %s", taskId), ex);
            return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    /**
     * Exports task by id.
     *
     * @param taskId task id
     * @return task info or <code>null</code> if no task found
     */
    @Operation(description = "Exports task by id.")
    @ApiResponses(value = {
        @ApiResponse(responseCode = "200", description = "Operation is successful.",
                content = @Content(schema = @Schema(implementation = String.class))),
        @ApiResponse(responseCode = "400", description = "Task not found.",
                content = @Content(schema = @Schema())),
        @ApiResponse(responseCode = "500", description = "Inetrnal Server Error.", content = @Content(schema = @Schema()))
    })
    @RequestMapping(value = "/rest/harvester/tasks/{taskId}/export", method = RequestMethod.GET)
    public ResponseEntity<String> export(@PathVariable UUID taskId) {
        try {
            LOG.debug(formatForLog("GET /rest/harvester/tasks/%s", taskId));
            if (!ownership.allowsRead(OwnershipService.Kind.TASK, taskId)) {
                return forbidden();
            }
            TaskDefinition taskDefinition = engine.getTasksService().readTaskDefinition(taskId);
            if (taskDefinition == null) {
                return new ResponseEntity<>(HttpStatus.BAD_REQUEST);
            }
            MultiValueMap<String, String> headers = new LinkedMultiValueMap<>();
            String fileName = StringUtils.trimToEmpty(taskDefinition.getName());
            if (fileName.isEmpty()) {
                fileName = taskId.toString();
            } else {
                fileName = fileName.replaceAll("[^a-zA-Z0-9.-]", "_");
            }
            headers.add("Content-disposition", String.format("attachment; filename=\"%s.json\"", fileName));
            ObjectMapper mapper = new ObjectMapper();
            mapper.configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
            mapper.setSerializationInclusion(JsonInclude.Include.NON_NULL);
            ResponseEntity<String> responseEntity = new ResponseEntity<>(mapper.writeValueAsString(taskDefinition), headers, HttpStatus.OK);
            return responseEntity;
        } catch (DataProcessorException | JsonProcessingException ex) {
            LOG.error(formatForLog("Error getting task: %s", taskId), ex);
            return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    /**
     * Gets history by task id.
     *
     * @param taskId task id
     * @return list of all events for the given task
     */
    @Operation(description = "History for task by task id.")
    @ApiResponses(value = {
        @ApiResponse(responseCode = "200", description = "Operation is successful.",
                content = @Content(
                        array = @ArraySchema(
                                schema = @Schema(implementation = EventResponse.class)))
        ),
        @ApiResponse(responseCode = "500", description = "Inetrnal Server Error.", content = @Content(schema = @Schema()))
    })
    @RequestMapping(value = "/rest/harvester/tasks/{taskId}/history", method = RequestMethod.GET, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<List<EventResponse>> getTaskHistory(@PathVariable UUID taskId) {
        try {
            LOG.debug(formatForLog("GET /rest/harvester/tasks/%s/history", taskId));
            if (!ownership.allowsRead(OwnershipService.Kind.TASK, taskId)) {
                return forbidden();
            }

            List<History.Event> history = engine.getTasksService().getHistory(taskId);
            return new ResponseEntity<>(history.stream().map(e -> new EventResponse(e)).collect(Collectors.toList()), HttpStatus.OK);
        } catch (DataProcessorException ex) {
            LOG.error(formatForLog("Error getting task: %s", taskId), ex);
            return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    @Operation(description = "Get failed dowcuments by event id.")
    @ApiResponses(value = {
        @ApiResponse(responseCode = "200", description = "Operation is successful.",
                content = @Content(
                        array = @ArraySchema(
                                schema = @Schema(implementation = String.class)))),
        @ApiResponse(responseCode = "500", description = "Inetrnal Server Error.", content = @Content(schema = @Schema()))
    })
    @RequestMapping(value = "/rest/harvester/tasks/failed/{eventId}", method = RequestMethod.GET, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<List<String>> getFailedDocuments(@PathVariable UUID eventId) {
        try {
            LOG.debug(formatForLog("GET /rest/harvester/tasks/failed/%s", eventId));
            if (!ownership.allowsReadEvent(eventId)) {
                return forbidden();
            }

            List<String> failedDocuments = engine.getTasksService().getFailedDocuments(eventId);
            return new ResponseEntity<>(failedDocuments, HttpStatus.OK);
        } catch (DataProcessorException ex) {
            LOG.error(formatForLog("Error getting failed documents: %s", eventId), ex);
            return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    /**
     * Purge history by task id.
     *
     * @param taskId task id
     * @return list of all events for the given task
     */
    @Operation(description = "Purge history by task id")
    @ApiResponses(value = {
        @ApiResponse(responseCode = "200", description = "Operation is successful."),
        @ApiResponse(responseCode = "500", description = "Inetrnal Server Error.")
    })
    @RequestMapping(value = "/rest/harvester/tasks/{taskId}/history", method = RequestMethod.DELETE, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Void> purgeHistory(@PathVariable UUID taskId) {
        try {
            LOG.debug(formatForLog("DELETE /rest/harvester/tasks/%s/history", taskId));
            if (!ownership.allowsModify(OwnershipService.Kind.TASK, taskId)) {
                return forbidden();
            }

            engine.getTasksService().purgeHistory(taskId);
            return new ResponseEntity<>(HttpStatus.OK);
        } catch (DataProcessorException ex) {
            LOG.error(formatForLog("Error purging history for task: %s", taskId), ex);
            return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    /**
     * Deletes task by id.
     *
     * @param taskId task id
     * @return task info of the deleted task or <code>null</code> if no tasks
     * have been deleted
     */
    @Operation(description = "Deletes task by task id")
    @ApiResponses(value = {
        @ApiResponse(responseCode = "200", description = "Operation is successful."),
        @ApiResponse(responseCode = "500", description = "Inetrnal Server Error.")
    })
    @RequestMapping(value = "/rest/harvester/tasks/{taskId}", method = RequestMethod.DELETE, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<TaskResponse> deleteTask(@PathVariable UUID taskId) {
        try {
            LOG.debug(formatForLog("DELETE /rest/harvester/tasks/%s", taskId));
            if (!ownership.allowsModify(OwnershipService.Kind.TASK, taskId)) {
                return forbidden();
            }

            TaskDefinition taskDefinition = engine.getTasksService().readTaskDefinition(taskId);
            if (taskDefinition != null) {
                List<TriggerReference> triggers = engine.getTriggersService().listActivatedTriggers(taskId);
                for (TriggerReference ref : triggers) {
                    engine.getTriggersService().deactivateTriggerInstance(ref.getUuid());
                }
                engine.getTasksService().deleteTaskDefinition(taskId);
            }
            return new ResponseEntity<>(new TaskResponse(taskId, taskDefinition), HttpStatus.OK);
        } catch (DataProcessorException | InvalidDefinitionException ex) {
            LOG.error(formatForLog("Error deleting task: %s", taskId), ex);
            return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    /**
     * Adds a new task.
     *
     * @param taskDefinition task definition
     * @return task info of the newly created task
     */
    @Operation(description = "Create new task")
    @ApiResponses(value = {
        @ApiResponse(responseCode = "200", description = "Operation is successful.",
                content = @Content(schema = @Schema(implementation = TaskResponse.class))),
        @ApiResponse(responseCode = "500", description = "Inetrnal Server Error.", content = @Content(schema = @Schema()))
    })
    @RequestMapping(value = "/rest/harvester/tasks", method = RequestMethod.POST, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<TaskResponse> addTask(@io.swagger.v3.oas.annotations.parameters.RequestBody(
            description = "Task definition",
            required = true,
            content = @Content(
                    mediaType = "application/json",
                    schema = @Schema(implementation = TaskDefinition.class)
            )
    ) @RequestBody TaskDefinition taskDefinition,
            @RequestParam(value = "isPublic", required = false) Boolean isPublic) {
        try {
            LOG.debug(formatForLog("POST /rest/harvester/tasks <-- %s", taskDefinition));
            if (!referencedBrokersReadable(taskDefinition)) {
                return forbidden();
            }
            // a public task must not reference a private broker (its configuration would be exposed)
            List<String> blocking = privateBrokersBlockingPublic(null, isPublic, taskDefinition);
            if (!blocking.isEmpty()) {
                return privateBrokersResponse(blocking);
            }
            UUID id = engine.getTasksService().addTaskDefinition(taskDefinition);
            // owner is always set by the server from the authenticated user
            ownership.registerNew(OwnershipService.Kind.TASK, id, isPublic);
            return new ResponseEntity<>(toResponse(id, taskDefinition, null), HttpStatus.OK);
        } catch (DataProcessorException ex) {
            LOG.error(formatForLog("Error adding task: %s", taskDefinition), ex);
            return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    /**
     * Updates task by id.
     *
     * @param taskDefinition task definition
     * @param taskId task id
     * @return task info of the deleted task or <code>null</code> if no tasks
     * have been deleted
     */
    @Operation(description = "Update task with task id")
    @ApiResponses(value = {
        @ApiResponse(responseCode = "200", description = "Operation is successful.",
                content = @Content(schema = @Schema(implementation = TaskResponse.class))),
        @ApiResponse(responseCode = "500", description = "Inetrnal Server Error.", content = @Content(schema = @Schema()))
    })
    @RequestMapping(value = "/rest/harvester/tasks/{taskId}", method = RequestMethod.PUT, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<TaskResponse> updateTask(@io.swagger.v3.oas.annotations.parameters.RequestBody(
            description = "Task definition",
            required = true,
            content = @Content(
                    mediaType = "application/json",
                    schema = @Schema(implementation = TaskDefinition.class)
            )) @RequestBody TaskDefinition taskDefinition, @Parameter(description = "task id") @PathVariable UUID taskId,
            @RequestParam(value = "isPublic", required = false) Boolean isPublic) {
        try {
            LOG.debug(formatForLog("PUT /rest/harvester/tasks/%s <-- %s", taskId, taskDefinition));
            if (!ownership.allowsModify(OwnershipService.Kind.TASK, taskId)) {
                LOG.warn(formatForLog("Rejected update of task %s: current user is not the owner", taskId));
                return forbidden();
            }
            // only brokers newly added by this update must be readable; references already stored
            // in the task are kept (e.g. a broker that became private after the task was created)
            TaskDefinition current = engine.getTasksService().readTaskDefinition(taskId);
            java.util.Set<String> existingRefs = collectBrokerRefs(current);
            if (!referencedBrokersReadable(taskDefinition, existingRefs)) {
                LOG.warn(formatForLog("Rejected update of task %s: it references a broker not readable by the current user", taskId));
                return forbidden();
            }
            // effective visibility after the update (requested, or the current one when isPublic
            // is omitted) must not expose the configuration of a private broker
            List<String> blocking = privateBrokersBlockingPublic(taskId, isPublic, taskDefinition);
            if (!blocking.isEmpty()) {
                return privateBrokersResponse(blocking);
            }
            TaskDefinition oldTaskDef = engine.getTasksService().updateTaskDefinition(taskId, taskDefinition);
            if (oldTaskDef != null && isPublic != null) {
                // owner stays immutable; only visibility can be changed (owner/admin only, checked above)
                ownership.setPublic(OwnershipService.Kind.TASK, taskId, isPublic);
            }
            return new ResponseEntity<>(oldTaskDef != null ? toResponse(taskId, oldTaskDef, null) : null, HttpStatus.OK);
        } catch (DataProcessorException ex) {
            LOG.error(formatForLog("Error updating task: %s <-- %s", taskId, taskDefinition), ex);
            return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    /**
     * Executes task by id.
     *
     * @param taskId task id
     * @param ignoreRobots optional flag to ignore robots.txt
     * @param incremental optional incremental harvest flag
     * @return task info of the deleted task or <code>null</code> if no tasks
     * have been deleted
     */
    @Operation(description = "Execute task by task id")
    @ApiResponses(value = {
        @ApiResponse(responseCode = "200", description = "Operation is successful.",
                content = @Content(schema = @Schema(implementation = ProcessResponse.class))),
        @ApiResponse(responseCode = "400", description = "Task not found.",
                content = @Content(schema = @Schema())),
        @ApiResponse(responseCode = "500", description = "Inetrnal Server Error.", content = @Content(schema = @Schema()))
    })
    @RequestMapping(value = "/rest/harvester/tasks/{taskId}/execute", method = RequestMethod.POST, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ProcessResponse> executeTask(@PathVariable UUID taskId, @RequestParam(required = false) Boolean ignoreRobots, @RequestParam(required = false) Boolean incremental) {
        try {
            LOG.debug(formatForLog("POST /rest/harvester/tasks/%s/execute", taskId));
            // running is allowed on any readable task (own, public or admin); the stored
            // definition is not modified (ignoreRobots/incremental apply to this run only)
            if (!ownership.allowsRead(OwnershipService.Kind.TASK, taskId)) {
                return forbidden();
            }
            TaskDefinition taskDefinition = engine.getTasksService().readTaskDefinition(taskId);
            if (taskDefinition == null) {
                return new ResponseEntity<>(HttpStatus.BAD_REQUEST);
            }
            if (incremental == null) {
                incremental = taskDefinition.isIncremental();
            } else {
                taskDefinition.setIncremental(incremental);
            }
            if (ignoreRobots != null) {
                taskDefinition.setIgnoreRobotsTxt(ignoreRobots);
            }

            // obtain last harvest data
            History history = engine.getTasksService().getHistory(taskId);
            History.Event lastEvent = history != null ? history.getLastEvent() : null;

            // make iterator context
            SimpleIteratorContext iteratorContext = new SimpleIteratorContext();
            iteratorContext.setLastHarvest(incremental && lastEvent != null ? lastEvent.getStartTimestamp() : null);

            ProcessReference ref = engine.getExecutionService().execute(taskDefinition, iteratorContext);
            ownership.registerProcessStarter(ref.getProcessId());
            ref.getProcess().addListener(new HistoryManagerAdaptor(taskId, ref, historyManager));
            ref.getProcess().init();
            ref.getProcess().begin();
            return new ResponseEntity<>(new ProcessResponse(
                    ref.getProcessId(),
                    taskDefinition,
                    ref.getProcess().getStatus()), HttpStatus.OK);
        } catch (InvalidDefinitionException ex) {
            return new ResponseEntity<>(HttpStatus.BAD_REQUEST);
        } catch (DataProcessorException ex) {
            return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);

        } catch (Exception ex) {
            return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    /**
     * Executes task immediately using task definition.
     *
     * @param taskDefinition task definition
     * @return task info of the deleted task or <code>null</code> if no tasks
     * have been deleted
     */
    @Operation(description = "Execute task immediately using task definition")
    @ApiResponses(value = {
        @ApiResponse(responseCode = "200", description = "Operation is successful.",
                content = @Content(schema = @Schema(implementation = ProcessResponse.class))),
        @ApiResponse(responseCode = "400", description = "Invalid task definition",
                content = @Content(schema = @Schema())),
        @ApiResponse(responseCode = "500", description = "Inetrnal Server Error.", content = @Content(schema = @Schema()))
    })
    @RequestMapping(value = "/rest/harvester/tasks/execute", method = RequestMethod.POST, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ProcessResponse> executeTask(@io.swagger.v3.oas.annotations.parameters.RequestBody(
            description = "Task definition",
            required = true,
            content = @Content(
                    mediaType = "application/json",
                    schema = @Schema(implementation = TaskDefinition.class)
            )) @RequestBody TaskDefinition taskDefinition) {
        try {
            LOG.debug(formatForLog("POST /rest/harvester/tasks/execute <-- %s", taskDefinition));
            if (!referencedBrokersReadable(taskDefinition)) {
                return forbidden();
            }
            ProcessReference ref = engine.getExecutionService().execute(taskDefinition, new SimpleIteratorContext());
            ownership.registerProcessStarter(ref.getProcessId());
            ref.getProcess().init();
            ref.getProcess().begin();
            return new ResponseEntity<>(new ProcessResponse(
                    ref.getProcessId(),
                    taskDefinition,
                    ref.getProcess().getStatus()), HttpStatus.OK);
        } catch (InvalidDefinitionException ex) {
            return new ResponseEntity<>(HttpStatus.BAD_REQUEST);
        } catch (DataProcessorException ex) {
            return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
        } catch (Exception ex) {
            return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    /**
     * Schedules task by id.
     *
     * @param triggerDefinition trigger definition
     * @param taskId task id
     * @param ignoreRobots optional flag to ignore robots.txt
     * @param incremental optional incremental harvest flag
     * @return task info of the deleted task or <code>null</code> if no tasks
     * have been deleted
     */
    @Operation(description = "Schedules task by id")
    @ApiResponses(value = {
        @ApiResponse(responseCode = "200", description = "Operation is successful.",
                content = @Content(schema = @Schema(implementation = TriggerResponse.class))),
        @ApiResponse(responseCode = "400", description = "Invalid trigger definition.", content = @Content(schema = @Schema())),
        @ApiResponse(responseCode = "500", description = "Inetrnal Server Error.", content = @Content(schema = @Schema()))
    })
    @RequestMapping(value = "/rest/harvester/tasks/{taskId}/schedule", method = RequestMethod.POST, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<TriggerResponse> scheduleTask(@io.swagger.v3.oas.annotations.parameters.RequestBody(
            description = "Trigger definition",
            required = true,
            content = @Content(
                    mediaType = "application/json",
                    schema = @Schema(implementation = TriggerDefinition.class)
            )) @RequestBody EntityDefinition triggerDefinition, @PathVariable UUID taskId, @RequestParam(required = false) Boolean ignoreRobots, @RequestParam(required = false) Boolean incremental) {
        try {
            LOG.debug(formatForLog("POST /rest/harvester/tasks/%s/schedule <-- %s", taskId, triggerDefinition));
            if (!ownership.allowsModify(OwnershipService.Kind.TASK, taskId)) {
                return forbidden();
            }
            TaskDefinition taskDefinition = engine.getTasksService().readTaskDefinition(taskId);
            if (taskDefinition == null) {
                return new ResponseEntity<>(HttpStatus.BAD_REQUEST);
            }
            if (incremental == null) {
                incremental = taskDefinition.isIncremental();
            } else {
                taskDefinition.setIncremental(incremental);
            }
            if (ignoreRobots != null) {
                taskDefinition.setIgnoreRobotsTxt(ignoreRobots);
            }

            TriggerDefinition triggerInstanceDefinition = new TriggerDefinition();
            triggerInstanceDefinition.setType(triggerDefinition.getType());
            triggerInstanceDefinition.setTaskDefinition(taskDefinition);
            triggerInstanceDefinition.setProperties(triggerDefinition.getProperties());

            // obtain last harvest data
            History history = engine.getTasksService().getHistory(taskId);
            History.Event lastEvent = history != null ? history.getLastEvent() : null;

            // make iterator context
            SimpleIteratorContext iteratorContext = new SimpleIteratorContext();
            iteratorContext.setLastHarvest(incremental && lastEvent != null ? lastEvent.getStartTimestamp() : null);

            TriggerReference trigRef = engine.getTriggersService().schedule(taskId, triggerInstanceDefinition, iteratorContext);
            ownership.registerTriggerCreator(trigRef.getUuid());
            return new ResponseEntity<>(new TriggerResponse(trigRef.getUuid(), taskId, trigRef.getTriggerDefinition()), HttpStatus.OK);
        } catch (InvalidDefinitionException ex) {
            return new ResponseEntity<>(HttpStatus.BAD_REQUEST);
        } catch (DataProcessorException ex) {
            return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    @Operation(description = "List triggers")
    @ApiResponses(value = {
        @ApiResponse(responseCode = "200", description = "Operation is successful.",
                content = @Content(
                        array = @ArraySchema(
                                schema = @Schema(implementation = TriggerResponse.class))))
    })
    @RequestMapping(value = "/rest/harvester/tasks/{taskId}/triggers", method = RequestMethod.GET, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<List<TriggerResponse>> listTriggers(@PathVariable UUID taskId) {
        LOG.debug(formatForLog("GET /rest/harvester/tasks/%s/triggers", taskId));
        if (!ownership.allowsRead(OwnershipService.Kind.TASK, taskId)) {
            return forbidden();
        }
        List<TriggerResponse> triggerResponses = engine.getTriggersService().listActivatedTriggers(taskId).stream()
                .map(t -> new TriggerResponse(t.getUuid(), t.getTaskId(), t.getTriggerDefinition()))
                .collect(Collectors.toList());
        return new ResponseEntity<>(triggerResponses, HttpStatus.OK);
    }

    /**
     * Schedules task using trigger definition.
     *
     * @param trigDef trigger definition
     * @return task info of the deleted task or <code>null</code> if no tasks
     * have been deleted
     */
    @Operation(description = "Schedules task using trigger definition")
    @ApiResponses(value = {
        @ApiResponse(responseCode = "200", description = "Operation is successful.",
                content = @Content(schema = @Schema(implementation = TriggerResponse.class))),
        @ApiResponse(responseCode = "400", description = "Invalid trigger definition.", content = @Content(schema = @Schema())),
        @ApiResponse(responseCode = "500", description = "Inetrnal Server Error.", content = @Content(schema = @Schema()))
    })
    @RequestMapping(value = "/rest/harvester/tasks/schedule", method = RequestMethod.POST, produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<TriggerResponse> scheduleTask(@io.swagger.v3.oas.annotations.parameters.RequestBody(
            description = "Task definition",
            required = true,
            content = @Content(
                    mediaType = "application/json",
                    schema = @Schema(implementation = TriggerDefinition.class)
            )) @RequestBody TriggerDefinition trigDef) {
        try {
            LOG.debug(formatForLog("POST /rest/harvester/tasks/schedule <-- %s", trigDef));
            if (!referencedBrokersReadable(trigDef.getTaskDefinition())) {
                return forbidden();
            }
            TriggerReference trigRef = engine.getTriggersService().schedule(null, trigDef, new SimpleIteratorContext());
            // inline schedule has no stored task: persist the creator so they can list/deactivate it
            ownership.registerTriggerCreator(trigRef.getUuid());
            return new ResponseEntity<>(new TriggerResponse(trigRef.getUuid(), null, trigRef.getTriggerDefinition()), HttpStatus.OK);
        } catch (InvalidDefinitionException ex) {
            return new ResponseEntity<>(HttpStatus.BAD_REQUEST);
        } catch (DataProcessorException ex) {
            return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    @Operation(description = "Import Task")
    @ApiResponses(value = {
        @ApiResponse(responseCode = "200", description = "Operation is successful.",
                content = @Content(schema = @Schema(implementation = TaskResponse.class))),
        @ApiResponse(responseCode = "400", description = "Error uoloading task.", content = @Content(schema = @Schema())),
        @ApiResponse(responseCode = "500", description = "Inetrnal Server Error.", content = @Content(schema = @Schema()))
    })

    @RequestMapping(value = "/rest/harvester/tasks/upload", method = RequestMethod.POST)
    public ResponseEntity<TaskResponse> handleImport(@Parameter(description = "Task file", required = true,
            schema = @Schema(type = "string", format = "binary")) @RequestParam("file") MultipartFile file) {
        try (InputStream inputStream = file.getInputStream()) {
            try {
                TaskDefinition taskDefinition = deserialize(inputStream, TaskDefinition.class);
                LOG.debug(formatForLog("POST /rest/harvester/tasks/upload <-- %s", taskDefinition));
                if (!referencedBrokersReadable(taskDefinition)) {
                    return forbidden();
                }
                UUID id = engine.getTasksService().addTaskDefinition(taskDefinition);
                ownership.registerNew(OwnershipService.Kind.TASK, id, null);
                return new ResponseEntity<>(toResponse(id, taskDefinition, null), HttpStatus.OK);
            } catch (IOException | DataProcessorException ex) {
                LOG.error(String.format("Error uploading task"), ex);
                return new ResponseEntity<>(HttpStatus.BAD_REQUEST);
            }
        } catch (IOException ex) {
            LOG.error(String.format("Error uploading task"), ex);
            return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    @RequestMapping(value = "/rest/harvester/tasks/{taskId}/record", method = RequestMethod.POST)
    public ResponseEntity<byte[]> handleRecord(@PathVariable UUID taskId, @RequestParam(required = true) String id, @RequestParam(required = false) String userName, @RequestParam(required = false) String password) {
        try {
            if (!ownership.allowsRead(OwnershipService.Kind.TASK, taskId)) {
                return forbidden();
            }
            TaskDefinition taskDefinition = engine.getTasksService().readTaskDefinition(taskId);
            if (taskDefinition == null) {
                return new ResponseEntity<>(HttpStatus.BAD_REQUEST);
            }

            SimpleCredentials credentials = !StringUtils.isBlank(userName) && !StringUtils.isBlank(password)
                    ? new SimpleCredentials(userName, TextScrambler.decode(password))
                    : null;

            DataContent content = engine.getTasksService().fetchContent(taskId, id, credentials);

            MimeType mimeType = content.getContentType().stream().findFirst().orElse(null);
            if (mimeType != null) {
                MultiValueMap<String, String> headers = new LinkedMultiValueMap<>();
                headers.add("Content-Type", mimeType.getName());
                return new ResponseEntity<>(content.getContent(mimeType), headers, HttpStatus.OK);
            } else {
                return new ResponseEntity<>(new byte[0], HttpStatus.OK);
            }
        } catch (DataException ex) {
            LOG.error(formatForLog("Error fetching record: %s <-- %s", taskId, taskId), ex);
            if (ex.getCause() instanceof HttpResponseException) {
                HttpResponseException cause = (HttpResponseException) ex.getCause();
                return new ResponseEntity<>(HttpStatus.resolve(cause.getStatusCode()));
            }
            return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
        } catch (IOException ex) {
            LOG.error(formatForLog("Error fetching record: %s <-- %s", taskId, taskId), ex);
            return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
        } catch (Exception ex) {
            LOG.error(formatForLog("Error fetching record: %s <-- %s", taskId, taskId), ex);
            return new ResponseEntity<>(HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }
}
