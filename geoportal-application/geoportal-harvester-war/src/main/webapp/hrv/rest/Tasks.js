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

define(["dojo/_base/declare",
        "dojo/_base/lang",
        "dojo/request/xhr",
        "dojo/Deferred",
        "hrv/utils/TextScrambler"
      ],
  function(declare,lang,xhr,Deferred,TextScrambler){
  
    return {
      list: function() {
        return xhr("rest/harvester/tasks",{handleAs: "json"});
      },
      
      delete: function(id) {
        return xhr.del("rest/harvester/tasks/"+id,{handleAs: "json"});
      },
      
      create: function(taskDefinition, isPublic) {
        return xhr.post("rest/harvester/tasks"+(isPublic===undefined||isPublic===null? "": "?isPublic="+isPublic),{data: taskDefinition, handleAs: "json", headers: {"Content-Type": "application/json"}});
      },
      
      update: function(id, taskDefinition, isPublic) {
        return xhr.put("rest/harvester/tasks/"+id+(isPublic===undefined||isPublic===null? "": "?isPublic="+isPublic),{data: taskDefinition, handleAs: "json", headers: {"Content-Type": "application/json"}});
      },
      
      read: function(id) {
        return xhr("rest/harvester/tasks/"+id,{handleAs: "json"});
      },
      
      execute: function(id, ignoreRobots, incremental) {
        return xhr.post("rest/harvester/tasks/"+id+"/execute?"+(ignoreRobots? "&ignoreRobots="+ignoreRobots: "")+(incremental? "&incremental="+incremental: ""),{handleAs: "json", headers: {"Content-Type": "application/json"}});
      },
      
      schedule: function(id, triggerDefinition, ignoreRobots, incremental) {
        return xhr.post("rest/harvester/tasks/"+id+"/schedule?"+(ignoreRobots? "&ignoreRobots="+ignoreRobots: "")+(incremental? "&incremental="+incremental: ""),{data: triggerDefinition, handleAs: "json", headers: {"Content-Type": "application/json"}});
      },
      
      history: function(id) {
        return xhr("rest/harvester/tasks/"+id+"/history",{handleAs: "json"});
      },
      
      triggers: function(id) {
        return xhr("rest/harvester/tasks/"+id+"/triggers",{handleAs: "json"});
      },
      
      purge: function(id) {
        return xhr.del("rest/harvester/tasks/"+id+"/history",{handleAs: "json"});
      },
      
      export: function(id) {
        return "rest/harvester/tasks/"+id+"/export";
      },
      
      getFailedDocuments: function(eventId) {
        return xhr.get("rest/harvester/tasks/failed/"+eventId, {handleAs: "json"});
      },
      
      getFailedRecord: function(taskId, recordId, userName, password) {
        return xhr.post("rest/harvester/tasks/" +taskId+ "/record", {
          data: { 
            id: recordId,
            userName: userName,
            password: password ? TextScrambler.encode(password) : null
          },
          handleAs: "text",
          headers: {"Content-Type": "application/x-www-form-urlencoded"}
        });
      }
    };
});

