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
package com.esri.geoportal.harvester.support;

import com.esri.geoportal.harvester.api.defs.EntityDefinition;
import com.esri.geoportal.harvester.engine.utils.BrokerReference;
import com.esri.geoportal.harvester.engine.utils.BrokerReference.Category;
import java.util.UUID;

/**
 * Broker response.
 */
public final class BrokerResponse {
  private final UUID uuid;
  private final Category category;
  private final EntityDefinition brokerDefinition;
  private final String resourceLocator;
  private String owner;
  private boolean isPublic = true;
  private boolean canModify = true;

  /**
   * Creates instance of the broker response.
   * @param brokerRef broker reference
   */
  private BrokerResponse(BrokerReference brokerRef) {
    this.uuid = brokerRef.getUuid();
    this.category = brokerRef.getCategory();
    this.brokerDefinition = brokerRef.getBrokerDefinition();
    this.resourceLocator = brokerRef.getResourceLocator();
  }
  
  /**
   * Creates from broker reference.
   * @param brokerRef broker reference
   * @return broker response or <code>null</code> if no broker reference provided
   */
  public static BrokerResponse createFrom(BrokerReference brokerRef) {
    return brokerRef!=null? new BrokerResponse(brokerRef): null;
  }

  /**
   * Gets broker uuid.
   * @return broker uuid
   */
  public UUID getUuid() {
    return uuid;
  }

  /**
   * Gets broker category.
   * @return broker category
   */
  public Category getCategory() {
    return category;
  }

  /**
   * Gets broker definition.
   * @return broker definition
   */
  public EntityDefinition getBrokerDefinition() {
    return brokerDefinition;
  }

  /**
   * Gets resource locator.
   * @return resource locator
   */
  public String getResourceLocator() {
    return resourceLocator;
  }

  /**
   * Sets ownership metadata.
   * @param owner owner (may be <code>null</code>)
   * @param isPublic visibility
   * @return this response
   */
  public BrokerResponse withOwnership(String owner, boolean isPublic) {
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
   * Sets whether the current user may modify/delete the broker.
   * @param canModify <code>true</code> if modifiable
   * @return this response
   */
  public BrokerResponse withCanModify(boolean canModify) {
    this.canModify = canModify;
    return this;
  }

  /**
   * Checks if the current user may modify/delete the broker.
   * @return <code>true</code> if modifiable
   */
  public boolean getCanModify() {
    return canModify;
  }
}