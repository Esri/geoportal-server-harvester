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
        "dojo/text!./templates/BrokerEditorPane.html",
        "dojo/_base/lang",
        "dojo/_base/array",
        "dojo/dom-construct",
        "dojo/query",
        "dojo/topic",
        "dijit/form/Form",
        "dijit/form/CheckBox",
        "hrv/rest/Ownership",
        "hrv/rest/Connectors",
        "hrv/ui/main/UIRenderer"
      ],
  function(declare,
           _WidgetBase,_TemplatedMixin,_WidgetsInTemplateMixin,
           i18n,template,
           lang,array,domConstruct,query,topic,
           Form,CheckBox,OwnershipREST,
           ConnectorsREST,
           Renderer
          ){
  
    return declare([_WidgetBase, _TemplatedMixin, _WidgetsInTemplateMixin],{
      i18n: i18n,
      templateString: template,
      connectorTemplates: {},
      rendHandler: null,
      readOnly: false,
      
      constructor: function(args) {
        this.data = args;
      },
    
      postCreate: function(){
        ConnectorsREST[this.category]().then(
          lang.hitch(this,this.processConnectors),
          lang.hitch(this,function(error){
            topic.publish("msg",this.i18n.brokers.errors[this.category]);
          })
        );
        if (this.data) {
          this.typeSelector.setDisabled(true);
        }
        if (this.readOnly) {
          this.footerNode.style.display = "none";
        }
        this.initIsPublic();
      },
      
      applyReadOnly: function() {
        if (!this.readOnly) return;
        array.forEach(this.formWidget.getDescendants(), function(w){
          if (w && w.set) {
            w.set("disabled", true);
          }
        });
        // also disable any plain inputs/buttons rendered by connector templates
        query("input, select, textarea, button", this.formNode).forEach(function(node){
          node.disabled = true;
        });
      },
      
      initIsPublic: function() {
        // default: private; when ownership is not enforced everything is public (checkbox locked)
        this.isPublicCheck.set("checked", !!(this.data && this.data.isPublic));
        if (this.readOnly) {
          this.isPublicCheck.set("disabled", true);
        }
        OwnershipREST.isEnforced().then(lang.hitch(this,function(enforced){
          if (!enforced) {
            this.isPublicCheck.set("checked", true);
            this.isPublicCheck.set("disabled", true);
          }
        }));
      },

      processConnectors: function(response) {
        array.forEach(response.sort(function(a, b){
          var t1 = a.label;
          t1 = t1? t1.toLowerCase(): "";
          var t2 = b.label;
          t2 = t2? t2.toLowerCase(): "";
          if (t1<t2) return -1;
          if (t1>t2) return 1;
          return 0;
        }),lang.hitch(this,this.processConnectorTemplate));
        if (this.data) {
          this.typeSelector.set('value',this.data.brokerDefinition.type);
          setTimeout(lang.hitch(this,function(){
            this.formWidget.setValues(this.data.brokerDefinition);
            this.formWidget.setValues(this.data.brokerDefinition.properties);
            this.rendHandler.init(this.data.brokerDefinition.properties);
            this.applyReadOnly();
          }),100);
        }
        if (response.length>0) {
          this.updateArgumentsForm(response[0].arguments);
        }
      },
      
      processConnectorTemplate: function(connectorTemplate) {
        this.connectorTemplates[connectorTemplate.type] = connectorTemplate;
        this.typeSelector.addOption({label: connectorTemplate.label, value: connectorTemplate.type});
      },
      
      updateArgumentsForm: function(args) {
        this.resetForm();
        this.rendHandler = Renderer.render(this.formNode,args);
        // keep the "Public" row as the last line of the form
        domConstruct.place(this.isPublicLineNode, this.formNode, "last");
      },
      
      resetForm: function() {
        if (this.rendHandler) {
          this.rendHandler.destroy();
          this.rendHandler = null;
        }
        var isPublicLineNode = this.isPublicLineNode;
        var formNodes = array.filter(query("> div", this.formNode), function(node){
          return node !== isPublicLineNode;
        }).splice(2);
        array.forEach(formNodes,function(node){
          domConstruct.destroy(node);
        });
      },
      
      _onTypeChanged: function(type) {
        this.updateArgumentsForm(this.connectorTemplates[type].arguments);
      },
      
      onOAuth:function()
      {
          alert("hello");
      },
      /**
       * Shows an error message inside the dialog (null/empty hides it).
       */
      showError: function(message) {
        if (!this.errorNode) return;
        this.errorNode.textContent = message || "";
        this.errorNode.style.display = message? "block": "none";
      },
      
      _onSubmit: function() {
        if (this.readOnly) return;
        this.showError(null);
        if (this.formWidget.validate()) {
          var values = this.formWidget.getValues();
          var brokerDefinition = {
            type: values.type,
            label: values.label,
            properties: {}
          };
          this.rendHandler.read(brokerDefinition.properties);
          if (this.data && this.data.uuid) {
            brokerDefinition.uuid = this.data.uuid;
          }
          if (this.data && this.data.brokerDefinition && this.data.brokerDefinition.type) {
            brokerDefinition.type = this.data.brokerDefinition.type;
          }
          delete brokerDefinition.properties.type;
          delete brokerDefinition.properties.label;
          this.emit("submit",{brokerDefinition: brokerDefinition, isPublic: this.isPublicCheck.get("checked")});
        }
      }
    });
});
