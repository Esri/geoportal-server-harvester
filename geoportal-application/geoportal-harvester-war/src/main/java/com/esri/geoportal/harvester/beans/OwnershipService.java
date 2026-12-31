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
package com.esri.geoportal.harvester.beans;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import com.esri.geoportal.harvester.api.defs.EntityDefinition;
import com.esri.geoportal.harvester.api.defs.LinkDefinition;
import com.esri.geoportal.harvester.api.defs.TaskDefinition;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import javax.sql.DataSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

/**
 * Object ownership service for brokers and tasks.
 * <p>
 * Dual mode:
 * <ul>
 * <li>enforced ({@code security.object-ownership.enforced=true}, default): objects have an owner
 * and a public flag; read = owner or public or admin; modify/delete = owner or admin.</li>
 * <li>not enforced: everything is public, owner is informational only (optional), no checks.</li>
 * </ul>
 * Owner and public flag are stored in dedicated DB columns (not in the JSON definition),
 * so they cannot be spoofed through the request payload.
 */
@Service
public class OwnershipService {

  private static final Logger LOG = LoggerFactory.getLogger(OwnershipService.class);
  private static final String ADMIN_AUTHORITY = "ROLE_ADMIN";

  /**
   * Kind of owned object.
   */
  public enum Kind {
    BROKER("BROKERS"), TASK("TASKS");

    private final String table;

    private Kind(String table) {
      this.table = table;
    }
  }

  /**
   * Ownership metadata.
   */
  public static final class Meta {
    private final String owner;
    private final boolean isPublic;

    public Meta(String owner, boolean isPublic) {
      this.owner = owner;
      this.isPublic = isPublic;
    }

    public String getOwner() {
      return owner;
    }

    public boolean isPublic() {
      return isPublic;
    }
  }

  @Autowired
  private DataSource dataSource;

  @Value("${security.object-ownership.enforced:true}")
  private boolean enforced;

  /**
   * Checks if ownership is enforced for the current request: the flag is on and
   * there is an authenticated user (when Spring Security is not applied there is
   * no user, so everything is public).
   * @return <code>true</code> if ownership is enforced
   */
  public boolean isEnforced() {
    return enforced && currentUser() != null;
  }

  /**
   * Gets current user name.
   * @return user name or <code>null</code> if not authenticated
   */
  public String currentUser() {
    Authentication auth = SecurityContextHolder.getContext().getAuthentication();
    if (auth == null || auth instanceof AnonymousAuthenticationToken || !auth.isAuthenticated()) {
      return null;
    }
    return auth.getName();
  }

  /**
   * Checks if current user is an admin.
   * @return <code>true</code> if admin
   */
  public boolean isAdmin() {
    Authentication auth = SecurityContextHolder.getContext().getAuthentication();
    if (auth == null) {
      return false;
    }
    for (GrantedAuthority ga : auth.getAuthorities()) {
      if (ADMIN_AUTHORITY.equals(ga.getAuthority())) {
        return true;
      }
    }
    return false;
  }

  /**
   * Allows read access. Returns <code>true</code> when the object doesn't exist
   * (so that callers keep their normal "not found" handling).
   * @param kind kind
   * @param id id
   * @return <code>true</code> if allowed
   */
  public boolean allowsRead(Kind kind, UUID id) {
    if (!isEnforced() || id == null || isAdmin()) {
      return true;
    }
    Meta meta = readMeta(kind, id);
    return meta == null || canRead(meta);
  }

  /**
   * Allows modify/delete access. Returns <code>true</code> when the object doesn't exist.
   * @param kind kind
   * @param id id
   * @return <code>true</code> if allowed
   */
  public boolean allowsModify(Kind kind, UUID id) {
    if (!isEnforced() || id == null || isAdmin()) {
      return true;
    }
    Meta meta = readMeta(kind, id);
    return meta == null || isOwner(meta);
  }

  /**
   * Allows read access to the object (already loaded metadata).
   * @param meta metadata (may be <code>null</code>)
   * @return <code>true</code> if allowed
   */
  public boolean canRead(Meta meta) {
    if (!isEnforced() || isAdmin()) {
      return true;
    }
    return meta != null && (meta.isPublic() || isOwner(meta));
  }

  /**
   * Allows modify/delete access to the object (already loaded metadata).
   * Users and publishers may only view public objects of others; only the
   * owner or an admin may edit or delete.
   * @param meta metadata (may be <code>null</code>)
   * @return <code>true</code> if allowed
   */
  public boolean canModify(Meta meta) {
    if (!isEnforced() || isAdmin() || meta == null) {
      return true;
    }
    return isOwner(meta);
  }

  private boolean isOwner(Meta meta) {
    String user = currentUser();
    return user != null && user.equals(meta.getOwner());
  }

  /**
   * Checks if the current user is the recorded owner of the object (regardless of
   * enforcement mode and admin role).
   * @param kind kind
   * @param id id (may be <code>null</code>)
   * @return <code>true</code> if the current user is the owner
   */
  public boolean isOwner(Kind kind, UUID id) {
    if (id == null || currentUser() == null) {
      return false;
    }
    Meta meta = readMeta(kind, id);
    return meta != null && isOwner(meta);
  }

  /**
   * Users who started processes (process id to user name). Processes live in memory
   * only, so in-memory tracking is sufficient.
   */
  private final Map<UUID, String> processStarters = new java.util.concurrent.ConcurrentHashMap<>();

  /**
   * Records the current user as the starter of the process (no-op if not authenticated).
   * @param processId process id
   */
  public void registerProcessStarter(UUID processId) {
    String user = currentUser();
    if (processId != null && user != null) {
      processStarters.put(processId, user);
    }
  }

  /**
   * Checks if the current user started the process.
   * @param processId process id
   * @return <code>true</code> if the current user started the process
   */
  public boolean isProcessStarter(UUID processId) {
    String user = currentUser();
    return processId != null && user != null && user.equals(processStarters.get(processId));
  }

  /**
   * Forgets the starter of the process (when the process is purged).
   * @param processId process id
   */
  public void unregisterProcessStarter(UUID processId) {
    if (processId != null) {
      processStarters.remove(processId);
      processTriggers.remove(processId);
    }
  }

  /**
   * Processes launched by triggers (process id to trigger id).
   */
  private final Map<UUID, UUID> processTriggers = new java.util.concurrent.ConcurrentHashMap<>();

  /**
   * Records the creator of the trigger (persisted in TRIGGERS.ownerName) as the starter
   * of a process launched by that trigger. Called from the trigger thread, so there is no
   * current user; the creator is resolved from the database.
   * @param triggerId trigger id
   * @param processId process id
   */
  public void registerScheduledProcess(UUID triggerId, UUID processId) {
    if (triggerId == null || processId == null) {
      return;
    }
    processTriggers.put(processId, triggerId);
    String creator = readTriggerCreator(triggerId);
    if (creator != null) {
      processStarters.put(processId, creator);
    }
  }

  /**
   * Allows read access to a task by task id given as text. Unknown tasks/ids are allowed.
   * @param taskId task id (may be <code>null</code>)
   * @return <code>true</code> if allowed
   */
  public boolean allowsReadTask(UUID taskId) {
    return taskId == null ? (!isEnforced() || isAdmin()) : allowsRead(Kind.TASK, taskId);
  }

  /**
   * Records the current user as the creator of the trigger (persisted in TRIGGERS.ownerName,
   * so it survives restarts and is removed together with the trigger row).
   * @param triggerId trigger id
   */
  public void registerTriggerCreator(UUID triggerId) {
    String user = currentUser();
    if (triggerId == null || user == null) {
      return;
    }
    try (
            Connection connection = dataSource.getConnection();
            PreparedStatement st = connection.prepareStatement("UPDATE TRIGGERS SET ownerName = ? WHERE id = ?")) {
      st.setString(1, user);
      st.setString(2, triggerId.toString());
      st.executeUpdate();
    } catch (SQLException ex) {
      LOG.warn("Error storing trigger creator", ex);
    }
    // the trigger may have fired before its creator was stored (activation happens on schedule)
    processTriggers.forEach((processId, tId) -> {
      if (triggerId.equals(tId)) {
        processStarters.putIfAbsent(processId, user);
      }
    });
  }

  /**
   * Reads the persisted creator of the trigger.
   * @param triggerId trigger id
   * @return creator user name or <code>null</code>
   */
  private String readTriggerCreator(UUID triggerId) {
    try (
            Connection connection = dataSource.getConnection();
            PreparedStatement st = connection.prepareStatement("SELECT ownerName FROM TRIGGERS WHERE id = ?")) {
      st.setString(1, triggerId.toString());
      try (ResultSet rs = st.executeQuery()) {
        return rs.next() ? rs.getString(1) : null;
      }
    } catch (SQLException ex) {
      LOG.warn("Error reading trigger creator", ex);
      return null;
    }
  }

  /**
   * Checks if the current user created the trigger.
   * @param triggerId trigger id
   * @return <code>true</code> if the current user created the trigger
   */
  public boolean isTriggerCreator(UUID triggerId) {
    String user = currentUser();
    if (triggerId == null || user == null) {
      return false;
    }
    return user.equals(readTriggerCreator(triggerId));
  }

  /**
   * Allows read access to the trigger: triggers of stored tasks follow task read access,
   * inline triggers (no stored task) are visible to Admin and their creator.
   * @param triggerId trigger id
   * @param taskId task id (may be <code>null</code> for inline triggers)
   * @return <code>true</code> if allowed
   */
  public boolean allowsReadTrigger(UUID triggerId, UUID taskId) {
    if (taskId != null) {
      return allowsRead(Kind.TASK, taskId);
    }
    return !isEnforced() || isAdmin() || isTriggerCreator(triggerId);
  }

  /**
   * Checks if the current user can see the trigger (scheduled process) in the home tab.
   * Same rule as for processes: Admin (or no enforcement), the trigger creator, the owner of
   * the trigger's task, or anyone when every broker used by the task is public. A public task
   * alone does not make other users' schedules visible.
   * @param triggerId trigger id
   * @param taskId task id (may be <code>null</code> for inline triggers)
   * @param taskDefinition task definition of the trigger (may be <code>null</code>)
   * @param brokerMetas preloaded broker metadata (<code>null</code> to read on demand)
   * @return <code>true</code> if allowed
   */
  public boolean allowsSeeTrigger(UUID triggerId, UUID taskId, TaskDefinition taskDefinition, Map<UUID, Meta> brokerMetas) {
    if (!isEnforced() || isAdmin()) {
      return true;
    }
    if (isTriggerCreator(triggerId)) {
      return true;
    }
    if (taskId != null && isOwner(Kind.TASK, taskId)) {
      return true;
    }
    if (taskId != null && !canRead(readMeta(Kind.TASK, taskId))) {
      return false;
    }
    return taskDefinition != null && usesOnlyPublicBrokers(taskDefinition, brokerMetas);
  }

  /**
   * Checks if every broker used by the task (source and all destinations, including drains)
   * refers to a stored, public broker. Inline or unknown brokers are not public.
   * @param taskDefinition task definition
   * @param brokerMetas preloaded broker metadata (<code>null</code> to read on demand)
   * @return <code>true</code> if all brokers are public
   */
  public boolean usesOnlyPublicBrokers(TaskDefinition taskDefinition, Map<UUID, Meta> brokerMetas) {
    if (taskDefinition == null || !isPublicBroker(taskDefinition.getSource(), brokerMetas)) {
      return false;
    }
    List<LinkDefinition> destinations = taskDefinition.getDestinations();
    return destinations != null && !destinations.isEmpty()
            && destinations.stream().allMatch(link -> isPublicLink(link, brokerMetas));
  }

  private boolean isPublicLink(LinkDefinition link, Map<UUID, Meta> brokerMetas) {
    return link != null
            && isPublicBroker(link.getAction(), brokerMetas)
            && (link.getDrains() == null || link.getDrains().stream().allMatch(drain -> isPublicLink(drain, brokerMetas)));
  }

  private boolean isPublicBroker(EntityDefinition def, Map<UUID, Meta> brokerMetas) {
    if (def == null || def.getRef() == null || def.getRef().isBlank()) {
      return false;
    }
    UUID brokerId;
    try {
      brokerId = UUID.fromString(def.getRef());
    } catch (IllegalArgumentException ex) {
      return false;
    }
    Meta meta = brokerMetas != null ? brokerMetas.get(brokerId) : readMeta(Kind.BROKER, brokerId);
    return meta != null && meta.isPublic();
  }

  /**
   * Checks if the task definition references the broker (source, destinations or drains).
   * @param taskDefinition task definition
   * @param brokerId broker id
   * @return <code>true</code> if referenced
   */
  public boolean referencesBroker(TaskDefinition taskDefinition, UUID brokerId) {
    if (taskDefinition == null || brokerId == null) {
      return false;
    }
    return isRef(taskDefinition.getSource(), brokerId)
            || (taskDefinition.getDestinations() != null
                && taskDefinition.getDestinations().stream().anyMatch(l -> linkReferences(l, brokerId)));
  }

  private boolean linkReferences(LinkDefinition link, UUID brokerId) {
    return link != null
            && (isRef(link.getAction(), brokerId)
                || (link.getDrains() != null && link.getDrains().stream().anyMatch(d -> linkReferences(d, brokerId))));
  }

  private static boolean isRef(EntityDefinition def, UUID brokerId) {
    return def != null && def.getRef() != null && brokerId.toString().equalsIgnoreCase(def.getRef().trim());
  }

  /**
   * Lists labels (or ids) of the referenced brokers which are private (source, destinations, drains).
   * @param taskDefinition task definition
   * @return list of private broker labels (empty if none)
   */
  public List<String> privateReferencedBrokers(TaskDefinition taskDefinition) {
    List<String> result = new java.util.ArrayList<>();
    if (taskDefinition != null) {
      collectPrivate(taskDefinition.getSource(), result);
      if (taskDefinition.getDestinations() != null) {
        taskDefinition.getDestinations().forEach(l -> collectPrivateLink(l, result));
      }
    }
    return result;
  }

  private void collectPrivateLink(LinkDefinition link, List<String> result) {
    if (link == null) {
      return;
    }
    collectPrivate(link.getAction(), result);
    if (link.getDrains() != null) {
      link.getDrains().forEach(d -> collectPrivateLink(d, result));
    }
  }

  private void collectPrivate(EntityDefinition def, List<String> result) {
    if (!isReferencedBrokerPublic(def)) {
      String name = def.getLabel() != null && !def.getLabel().isBlank() ? def.getLabel() : def.getRef();
      if (!result.contains(name)) {
        result.add(name);
      }
    }
  }

  /**
   * Checks if the task definition may be shared publicly: every <b>referenced</b> (stored)
   * broker - source, destinations and all nested drains - must be public. Task definitions
   * embed the broker configuration (including credentials), so a public task referencing a
   * private broker would expose that broker's configuration through task list/read/export.
   * Inline (unreferenced) brokers belong to the task itself and are not checked; references
   * to unknown (deleted) brokers have no ownership to protect.
   * @param taskDefinition task definition
   * @return <code>true</code> if the task may be public
   */
  public boolean referencedBrokersPublic(TaskDefinition taskDefinition) {
    if (taskDefinition == null) {
      return true;
    }
    if (!isReferencedBrokerPublic(taskDefinition.getSource())) {
      return false;
    }
    return taskDefinition.getDestinations() == null
            || taskDefinition.getDestinations().stream().allMatch(this::isReferencedLinkPublic);
  }

  private boolean isReferencedLinkPublic(LinkDefinition link) {
    return link == null
            || (isReferencedBrokerPublic(link.getAction())
                && (link.getDrains() == null || link.getDrains().stream().allMatch(this::isReferencedLinkPublic)));
  }

  private boolean isReferencedBrokerPublic(EntityDefinition def) {
    if (def == null || def.getRef() == null || def.getRef().isBlank()) {
      return true;
    }
    UUID brokerId;
    try {
      brokerId = UUID.fromString(def.getRef());
    } catch (IllegalArgumentException ex) {
      return true;
    }
    Meta meta = readMeta(Kind.BROKER, brokerId);
    return meta == null || meta.isPublic();
  }

  /**
   * Gets effective visibility a task will have after create/update.
   * @param taskId existing task id (<code>null</code> for a new task)
   * @param requested requested visibility (<code>null</code> if not specified)
   * @return <code>true</code> if the task will be public
   */
  public boolean effectiveTaskPublic(UUID taskId, Boolean requested) {
    if (!enforced) {
      // not enforced: everything is public
      return true;
    }
    if (requested != null) {
      return requested;
    }
    if (taskId == null) {
      // new task default (see registerNew)
      return false;
    }
    Meta meta = readMeta(Kind.TASK, taskId);
    return meta != null && meta.isPublic();
  }

  /**
   * Allows deactivation of the trigger: triggers of stored tasks follow task modify access,
   * inline triggers (no stored task) may be deactivated by Admin and their creator.
   * @param triggerId trigger id
   * @param taskId task id (may be <code>null</code> for inline triggers)
   * @return <code>true</code> if allowed
   */
  public boolean allowsModifyTrigger(UUID triggerId, UUID taskId) {
    if (taskId != null) {
      return allowsModify(Kind.TASK, taskId);
    }
    return !isEnforced() || isAdmin() || isTriggerCreator(triggerId);
  }

  /**
   * Allows read access to the task owning the event.
   * @param eventId event id
   * @return <code>true</code> if allowed
   */
  public boolean allowsReadEvent(UUID eventId) {
    if (!isEnforced() || isAdmin()) {
      return true;
    }
    try (
            Connection connection = dataSource.getConnection();
            PreparedStatement st = connection.prepareStatement("SELECT taskid FROM EVENTS WHERE id = ?")) {
      st.setString(1, eventId.toString());
      try (ResultSet rs = st.executeQuery()) {
        if (rs.next()) {
          return allowsRead(Kind.TASK, UUID.fromString(rs.getString(1)));
        }
      }
    } catch (SQLException | IllegalArgumentException ex) {
      LOG.warn("Error checking event ownership", ex);
      return false;
    }
    return true;
  }

  /**
   * Reads metadata.
   * @param kind kind
   * @param id id
   * @return metadata or <code>null</code> if object doesn't exist
   */
  public Meta readMeta(Kind kind, UUID id) {
    try (
            Connection connection = dataSource.getConnection();
            PreparedStatement st = connection.prepareStatement("SELECT ownerName, isPublic FROM " + kind.table + " WHERE id = ?")) {
      st.setString(1, id.toString());
      try (ResultSet rs = st.executeQuery()) {
        if (rs.next()) {
          return new Meta(rs.getString(1), rs.getBoolean(2));
        }
      }
    } catch (SQLException ex) {
      throw new IllegalStateException("Error reading ownership metadata", ex);
    }
    return null;
  }

  /**
   * Loads metadata of all objects of the kind.
   * @param kind kind
   * @return map id to metadata
   */
  public Map<UUID, Meta> loadAll(Kind kind) {
    HashMap<UUID, Meta> map = new HashMap<>();
    try (
            Connection connection = dataSource.getConnection();
            PreparedStatement st = connection.prepareStatement("SELECT id, ownerName, isPublic FROM " + kind.table);
            ResultSet rs = st.executeQuery()) {
      while (rs.next()) {
        try {
          map.put(UUID.fromString(rs.getString(1)), new Meta(rs.getString(2), rs.getBoolean(3)));
        } catch (IllegalArgumentException ex) {
          LOG.warn("Invalid id in ownership metadata", ex);
        }
      }
    } catch (SQLException ex) {
      throw new IllegalStateException("Error loading ownership metadata", ex);
    }
    return map;
  }

  /**
   * Gets effective metadata for the response: public is always <code>true</code> when not enforced.
   * @param meta stored metadata (may be <code>null</code>)
   * @return effective metadata
   */
  public Meta effective(Meta meta) {
    String owner = meta != null ? meta.getOwner() : null;
    boolean pub = !isEnforced() || meta == null || meta.isPublic();
    return new Meta(owner, pub);
  }

  /**
   * Registers a newly created object: owner is set from the authenticated user
   * (never from the request).
   * @param kind kind
   * @param id id
   * @param isPublic requested visibility (<code>null</code> for default)
   */
  public void registerNew(Kind kind, UUID id, Boolean isPublic) {
    boolean pub = isEnforced() ? Boolean.TRUE.equals(isPublic) : true;
    write(kind, id, currentUser(), pub);
  }

  /**
   * Changes visibility. Caller is responsible for checking modify access.
   * @param kind kind
   * @param id id
   * @param isPublic visibility
   */
  public void setPublic(Kind kind, UUID id, boolean isPublic) {
    try (
            Connection connection = dataSource.getConnection();
            PreparedStatement st = connection.prepareStatement("UPDATE " + kind.table + " SET isPublic = ? WHERE id = ?")) {
      st.setBoolean(1, isPublic);
      st.setString(2, id.toString());
      st.executeUpdate();
    } catch (SQLException ex) {
      throw new IllegalStateException("Error updating visibility", ex);
    }
  }

  private void write(Kind kind, UUID id, String owner, boolean isPublic) {
    try (
            Connection connection = dataSource.getConnection();
            PreparedStatement st = connection.prepareStatement("UPDATE " + kind.table + " SET ownerName = ?, isPublic = ? WHERE id = ?")) {
      st.setString(1, owner);
      st.setBoolean(2, isPublic);
      st.setString(3, id.toString());
      st.executeUpdate();
    } catch (SQLException ex) {
      LOG.warn("Error storing ownership metadata", ex);
    }
  }
}
