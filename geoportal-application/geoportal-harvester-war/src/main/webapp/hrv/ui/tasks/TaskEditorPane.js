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
        "dijit/_WidgetBase",
        "dijit/_TemplatedMixin",
        "dijit/_WidgetsInTemplateMixin",
        "dojo/i18n!../../nls/resources",
        "dojo/text!./templates/TaskEditorPane.html",
        "dojo/_base/lang",
        "dojo/_base/array",
        "dojo/query",
        "dojo/dom-construct",
        "dojo/dom-attr",
        "dojo/topic",
        "dijit/form/CheckBox",
        "dijit/form/RadioButton",
        "dijit/form/Form",
        "hrv/rest/Brokers",
        "hrv/rest/Ownership"
      ],
  function(declare,
           _WidgetBase,_TemplatedMixin,_WidgetsInTemplateMixin,
           i18n,template,
           lang,array,query,domConstruct,domAttr,topic,
           CheckBox,RadioButton,Form,
           BrokersREST,OwnershipREST){
  
    return declare([_WidgetBase, _TemplatedMixin, _WidgetsInTemplateMixin],{
      i18n: i18n,
      templateString: template,
      radios: [],
      checks: [],
      // existing task (TaskResponse) when editing; null when creating
      task: null,
      
      constructor: function(args) {
        this.data = args;
      },
    
      postCreate: function(){
        this.radios = [];
        this.checks = [];
        if (this.task && this.task.taskDefinition) {
          domAttr.set(this.taskName, "value", this.task.taskDefinition.name || "");
        }
        // default: private (or current visibility when editing); when ownership is not enforced everything is public (checkbox locked)
        this.isPublicCheck.set("checked", !!(this.task && this.task.isPublic));
        OwnershipREST.isEnforced().then(lang.hitch(this,function(enforced){
          if (!enforced) {
            this.isPublicCheck.set("checked", true);
            this.isPublicCheck.set("disabled", true);
          }
        }));
        BrokersREST.input().then(
          lang.hitch(this,this.processInputs),
          lang.hitch(this,function(error){
            topic.publish("msg", new Error(this.i18n.brokers.errors.inbound));
          })
        );
        BrokersREST.output().then(
          lang.hitch(this,this.processOutputs),
          lang.hitch(this,function(error){
            topic.publish("msg", new Error(this.i18n.brokers.errors.outbound));
          })
        );
      },
      
      processInputs: function(response) {
        response = response.sort(function(a,b){
          var t1 = a.brokerDefinition.label;
          t1 = t1? t1.toLowerCase(): "";
          var t2 = b.brokerDefinition.label;
          t2 = t2? t2.toLowerCase(): "";
          if (t1<t2) return -1;
          if (t1>t2) return 1;
          return 0;
        });
        array.forEach(response,lang.hitch(this,this.addInput));
      },
      
      /**
       * Checks if the entity definition (from the task) refers to the broker.
       * Matches by broker reference (uuid) or, if not available, by type and label.
       */
      matchesBroker: function(entityDefinition, broker) {
        if (!entityDefinition || !broker) return false;
        if (entityDefinition.ref) {
          return entityDefinition.ref === broker.uuid || 
                 (!!broker.brokerDefinition && entityDefinition.ref === broker.brokerDefinition.ref);
        }
        return !!broker.brokerDefinition &&
               entityDefinition.type === broker.brokerDefinition.type &&
               entityDefinition.label === broker.brokerDefinition.label;
      },
      
      isEditedSource: function(input) {
        return !!(this.task && this.task.taskDefinition) && this.matchesBroker(this.task.taskDefinition.source, input);
      },
      
      isEditedDestination: function(output) {
        var destinations = this.task && this.task.taskDefinition && this.task.taskDefinition.destinations;
        return !!destinations && array.some(destinations, lang.hitch(this, function(link){
          return link && this.matchesBroker(link.action, output);
        }));
      },
      
      addInput: function(input) {
        var count = query("> div", this.inputsNode).length;
        var div = domConstruct.create("div",{class: "h-task-editor-input h-task-editor-broker"},this.inputsNode);
        var radioDiv = domConstruct.create("button",{class: "h-task-editor-input-radio"},div);
        var radio = new RadioButton({
          id: input.uuid,
          value: input.uuid,
          name: "input",
          checked: this.task? this.isEditedSource(input): count===0,
          brokerDefinition: input.brokerDefinition
        }, radioDiv);
        this.own(radio);
        radio.startup();
        this.radios.push(radio);
        var label = domConstruct.create("label",{"for": input.uuid, class: "h-task-editor-input-label", innerHTML: input.brokerDefinition.label},div);
      },
      
      processOutputs: function(response) {
        response = response.sort(function(a,b){
          var t1 = a.brokerDefinition.label;
          t1 = t1? t1.toLowerCase(): "";
          var t2 = b.brokerDefinition.label;
          t2 = t2? t2.toLowerCase(): "";
          if (t1<t2) return -1;
          if (t1>t2) return 1;
          return 0;
        });
        array.forEach(response,lang.hitch(this,this.addOutput));
      },
      
      addOutput: function(output) {
        var div = domConstruct.create("div",{class: "h-task-editor-output h-task-editor-broker"},this.outputsNode);
        var checkDiv = domConstruct.create("input",{class: "h-task-editor-output-check"},div);
        var check = new CheckBox({
          id: output.uuid,
          value: output.uuid,
          name: "output",
          checked: this.isEditedDestination(output),
          brokerDefinition: output.brokerDefinition
        }, checkDiv);
        this.own(check);
        check.startup();
        this.checks.push(check);
        var label = domConstruct.create("label",{"for": output.uuid, class: "h-task-editor-output-label", innerHTML: output.brokerDefinition.label},div);
      },
      
      /**
       * Finds the output checkbox representing the link's top-level action (or null when the
       * link is not representable in this editor, e.g. a filter/transformer chain or a broker
       * not listed for the current user).
       */
      findCheckForLink: function(link) {
        if (!link || !link.action) return null;
        return array.filter(this.checks, lang.hitch(this, function(check){
          return this.matchesBroker(link.action, {uuid: check.value, brokerDefinition: check.brokerDefinition});
        }))[0] || null;
      },
      
      _onSubmit: function() {
        var original = this.task && this.task.taskDefinition;
        // when editing keep all other task properties (keywords, incremental, ignoreRobotsTxt, processor, ref, ...)
        var taskDefinition = lang.mixin(original? lang.clone(original): {}, {
          name: domAttr.get(this.taskName, "value"),
          source: null,
          destinations: original && original.destinations? array.filter(lang.clone(original.destinations), lang.hitch(this, function(link){
            return !array.some(this.checks, lang.hitch(this, function(check){
              return link && this.matchesBroker(link.action, {uuid: check.value, brokerDefinition: check.brokerDefinition});
            }));
          })): []
        });
        array.forEach(this.radios,lang.hitch(this,function(radio){
          if (radio.checked) {
            taskDefinition.source = radio.brokerDefinition;
          }
        }));
        // editing: keep the original source when it is not representable here (e.g. not listed for this user)
        if (!taskDefinition.source && original && original.source) {
          var sourceListed = array.some(this.radios, lang.hitch(this, function(radio){
            return this.matchesBroker(original.source, {uuid: radio.value, brokerDefinition: radio.brokerDefinition});
          }));
          if (!sourceListed) {
            taskDefinition.source = lang.clone(original.source);
          }
        }
        
        // 1) walk the original destination graph in order:
        //    - links represented by an output checkbox are kept (unchanged, with drains) only if still checked
        //    - links NOT represented in this editor (filter/transformer chains, unlisted brokers) are preserved unchanged
        var usedChecks = [];
        if (original && original.destinations) {
          array.forEach(original.destinations, lang.hitch(this, function(link){
            if (!link) return;
            var check = this.findCheckForLink(link);
            if (!check) {
              taskDefinition.destinations.push(lang.clone(link));
            } else if (check.checked) {
              taskDefinition.destinations.push(lang.clone(link));
              usedChecks.push(check);
            }
          }));
        }
        // 2) add newly checked output brokers
        array.forEach(this.checks, lang.hitch(this, function(check){
          if (check.checked && array.indexOf(usedChecks, check) < 0) {
            taskDefinition.destinations.push({action: check.brokerDefinition});
          }
        }));
        
        if (!taskDefinition.source) {
          topic.publish("msg", new Error(this.i18n.tasks.errors.noInput));
          return;
        }
        this.emit("submit",{taskDefinition: taskDefinition, isPublic: this.isPublicCheck.get("checked")});
      }
    });
});
