package com.esri.geoportal.harvester.rest;

import com.esri.geoportal.harvester.api.ProcessInstance;
import com.esri.geoportal.harvester.api.defs.EntityDefinition;
import com.esri.geoportal.harvester.api.defs.LinkDefinition;
import com.esri.geoportal.harvester.api.defs.Task;
import com.esri.geoportal.harvester.api.ex.DataProcessorException;
import com.esri.geoportal.harvester.api.general.Link;
import com.esri.geoportal.harvester.api.specs.InputBroker;
import com.esri.geoportal.harvester.beans.OwnershipService;
import com.esri.geoportal.harvester.engine.defaults.DefaultProcessesService;
import com.esri.geoportal.harvester.engine.services.Engine;
import com.esri.geoportal.harvester.engine.services.ProcessesService;
import com.esri.geoportal.harvester.engine.services.TasksService;
import com.esri.geoportal.harvester.engine.utils.Statistics;
import com.esri.geoportal.harvester.support.ProcessStatisticsResponse;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.junit.Test;
import static org.junit.Assert.*;

public class ProcessControllerTest {
  private final List<Map.Entry<UUID, ProcessInstance>> processes = new ArrayList<>();
  private final Map<UUID, OwnershipService.Meta> brokers = new HashMap<>();
  private final Set<UUID> ownTasks = new HashSet<>();
  private final UUID publicSource = broker(true);
  private final UUID publicDestination = broker(true);
  private final UUID privateBroker = broker(false);

  @Test
  public void nonAdminSeesOwnProcessesAndProcessesUsingOnlyPublicBrokers() throws Exception {
    UUID othersPrivate = addProcess(publicSource, privateBroker);
    UUID othersPublic = addProcess(publicSource, publicDestination);
    UUID ownTask = addProcess(privateBroker, privateBroker);
    ownTasks.add(taskIdOf(ownTask));
    UUID inlineSource = addProcess(null, publicDestination);

    Set<UUID> visible = list(false);

    assertEquals(new HashSet<>(Arrays.asList(othersPublic, ownTask)), visible);
    assertFalse(visible.contains(othersPrivate));
    assertFalse(visible.contains(inlineSource));
  }

  @Test
  public void adminSeesAllProcesses() throws Exception {
    UUID othersPrivate = addProcess(publicSource, privateBroker);
    UUID othersPublic = addProcess(publicSource, publicDestination);

    assertEquals(new HashSet<>(Arrays.asList(othersPrivate, othersPublic)), list(true));
  }

  private UUID broker(boolean isPublic) {
    UUID id = UUID.randomUUID();
    brokers.put(id, new OwnershipService.Meta("user1", isPublic));
    return id;
  }

  private final Map<UUID, UUID> processTasks = new HashMap<>();

  private UUID taskIdOf(UUID processId) {
    return processTasks.get(processId);
  }

  private UUID addProcess(UUID sourceId, UUID destinationId) {
    UUID processId = UUID.randomUUID();
    UUID taskId = UUID.randomUUID();
    processTasks.put(processId, taskId);

    EntityDefinition source = entity(sourceId);
    InputBroker inputBroker = InputBroker.class.cast(Proxy.newProxyInstance(
        InputBroker.class.getClassLoader(), new Class<?>[]{InputBroker.class},
        (proxy, method, args) -> method.getName().equals("getEntityDefinition") ? source : null));
    LinkDefinition linkDefinition = new LinkDefinition();
    linkDefinition.setAction(entity(destinationId));
    Link link = Link.class.cast(Proxy.newProxyInstance(
        Link.class.getClassLoader(), new Class<?>[]{Link.class},
        (proxy, method, args) -> method.getName().equals("getLinkDefinition") ? linkDefinition : null));

    Task task = new Task("test", taskId.toString(), null, inputBroker, Arrays.asList(link));
    ProcessInstance process = ProcessInstance.class.cast(Proxy.newProxyInstance(
        ProcessInstance.class.getClassLoader(), new Class<?>[]{ProcessInstance.class},
        (proxy, method, args) -> {
          switch (method.getName()) {
            case "getTask": return task;
            case "getStatus": return ProcessInstance.Status.completed;
            default: throw new UnsupportedOperationException(method.getName());
          }
        }));
    processes.add(Map.entry(processId, process));
    return processId;
  }

  private static EntityDefinition entity(UUID ref) {
    EntityDefinition entity = new EntityDefinition();
    if (ref != null) {
      entity.setRef(ref.toString());
    }
    return entity;
  }

  private Set<UUID> list(boolean admin) throws Exception {
    ProcessStatisticsResponse[] body = controller(admin).listAllProcesses().getBody();
    assertNotNull(body);
    return Arrays.stream(body).map(ProcessStatisticsResponse::getUuid).collect(Collectors.toSet());
  }

  private ProcessController controller(boolean admin) throws Exception {
    ProcessesService service = new DefaultProcessesService(null, null, null) {
      @Override
      public List<Map.Entry<UUID, ProcessInstance>> selectProcesses(
          Predicate<? super Map.Entry<UUID, ProcessInstance>> predicate) throws DataProcessorException {
        return processes.stream().filter(predicate).collect(Collectors.toList());
      }

      @Override
      public Statistics getStatistics(UUID processId) {
        return null;
      }
    };
    TasksService tasks = TasksService.class.cast(Proxy.newProxyInstance(
        TasksService.class.getClassLoader(), new Class<?>[]{TasksService.class},
        (proxy, method, args) -> null));
    Engine engine = Engine.class.cast(Proxy.newProxyInstance(
        Engine.class.getClassLoader(), new Class<?>[]{Engine.class},
        (proxy, method, args) -> {
          switch (method.getName()) {
            case "getProcessesService": return service;
            case "getTasksService": return tasks;
            default: throw new UnsupportedOperationException(method.getName());
          }
        }));
    OwnershipService ownership = new OwnershipService() {
      @Override
      public boolean isEnforced() {
        return true;
      }

      @Override
      public String currentUser() {
        return "user2";
      }

      @Override
      public boolean isAdmin() {
        return admin;
      }

      @Override
      public boolean isProcessStarter(UUID processId) {
        return false;
      }

      @Override
      public boolean isOwner(OwnershipService.Kind kind, UUID id) {
        return kind == OwnershipService.Kind.TASK && ownTasks.contains(id);
      }

      @Override
      public OwnershipService.Meta readMeta(OwnershipService.Kind kind, UUID id) {
        return kind == OwnershipService.Kind.BROKER ? brokers.get(id) : new OwnershipService.Meta("user1", true);
      }
    };
    ProcessController controller = new ProcessController();
    set(controller, "engine", engine);
    set(controller, "ownership", ownership);
    return controller;
  }

  private static void set(Object target, String name, Object value) throws Exception {
    Field field = ProcessController.class.getDeclaredField(name);
    field.setAccessible(true);
    field.set(target, value);
  }
}
