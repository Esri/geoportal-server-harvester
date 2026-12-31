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
package com.esri.geoportal.harvester.support;

import com.esri.geoportal.harvester.api.defs.TaskDefinition;
import java.util.UUID;

/**
 * Task response.
 */
public final class TaskResponse {
  private final UUID uuid;
  private final TaskDefinition taskDefinition;
  private String owner;
  private boolean isPublic = true;
  private boolean canModify = true;

  /**
   * Creates instance of the task info.
   * @param uuid  uuid of the task info
   * @param taskDefinition task definition
   */
  public TaskResponse(UUID uuid, TaskDefinition taskDefinition) {
    this.uuid = uuid;
    this.taskDefinition = taskDefinition;
  }

  /**
   * Gets uuid of the task info.
   * @return uuid
   */
  public UUID getUuid() {
    return uuid;
  }

  /**
   * Gets task definition.
   * @return task definition
   */
  public TaskDefinition getTaskDefinition() {
    return taskDefinition;
  }
  
  /**
   * Sets ownership metadata.
   * @param owner owner (may be <code>null</code>)
   * @param isPublic visibility
   * @return this response
   */
  public TaskResponse withOwnership(String owner, boolean isPublic) {
    this.owner = owner;
    this.isPublic = isPublic;
    return this;
  }

  /**
   * Gets owner.
   * @return owner or <code>null</code>
   */
  public String getOwner() {
    return owner;
  }

  /**
   * Gets visibility.
   * @return <code>true</code> if public
   */
  public boolean getIsPublic() {
    return isPublic;
  }

  /**
   * Sets whether the current user may modify/delete the task.
   * @param canModify <code>true</code> if modifiable
   * @return this response
   */
  public TaskResponse withCanModify(boolean canModify) {
    this.canModify = canModify;
    return this;
  }

  /**
   * Checks if the current user may modify/delete the task.
   * @return <code>true</code> if modifiable
   */
  public boolean getCanModify() {
    return canModify;
  }
  
  @Override
  public String toString() {
    return String.format("id: %s, taskDefinition: %s", uuid, taskDefinition);
  }
}