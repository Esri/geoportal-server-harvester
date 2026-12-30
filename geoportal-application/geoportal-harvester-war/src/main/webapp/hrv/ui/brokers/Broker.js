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
        "dojo/text!./templates/Broker.html",
        "dojo/_base/lang",
        "dojo/string",
        "dojo/topic",
        "dojo/on",
        "dojo/json",
        "dijit/Dialog",
        "dijit/ConfirmDialog",
        "hrv/rest/Brokers",
        "hrv/ui/brokers/BrokerEditorPane",
        "esri4/identity/IdentityManager",
        "hrv/rest/Ownership"
      ],
  function(declare,
           _WidgetBase,_TemplatedMixin,_WidgetsInTemplateMixin,
           i18n,template,
           lang,string,topic,on,json,
           Dialog,ConfirmDialog,
           BrokersREST,BrokerEditorPane,
           esriId,OwnershipREST
          ){
  
    return declare([_WidgetBase, _TemplatedMixin, _WidgetsInTemplateMixin],{
      i18n: i18n,
      templateString: template,
      typeLC: null,
      
      constructor: function(args) {
        this.data = args;
        this.typeLC = this.data.brokerDefinition.type.toLowerCase();
      },
    
      postCreate: function(){
        this.updatePublicTag();
        // User/Publisher: public brokers of others can only be viewed
        if (!this.isModifiable()) {
          this.editNode.innerHTML = this.i18n.brokers.view;
          this.removeNode.style.display = "none";
        }
      },
      
      // shows "(public)" next to the broker label when ownership is enforced and the broker is public
      updatePublicTag: function() {
        if (!this.publicNode) return;
        OwnershipREST.isEnforced().then(lang.hitch(this, function(enforced){
          this.publicNode.style.display = enforced && this.data && this.data.isPublic === true? "inline": "none";
        }));
      },
      
      isModifiable: function() {
        return this.data.canModify !== false;
      },
      
      // message for a failed update: 400 when making private a broker used by a public task
      updateErrorMessage: function(error, evt) {
        var status = error && error.response && error.response.status;
        if (status === 400 && evt && evt.isPublic === false && this.data && this.data.isPublic === true) {
          return this.i18n.brokers.errors.usedByPublicTask;
        }
        return this.i18n.brokers.errors.updating;
      },
      
      _onEdit: function() {
        var readOnly = !this.isModifiable();
        var brokerEditorPane = new BrokerEditorPane({
          category: this.category==="INBOUND"? "inbound": this.category==="OUTBOUND"? "outbound": null,
          data: this.data,
          readOnly: readOnly
        });
        
        // create editor dialog box
        var brokerEditorDialog = new Dialog({
          title: this.i18n.brokers.editor.caption,
          content: brokerEditorPane,
          class: "h-broker-editor",
          onHide: function() {
            topic.publish("msg"); // clear any former errors
            brokerEditorDialog.destroy();
            brokerEditorPane.destroy();
          }
        });
        
        // listen to "submit" button click
        this.own(on(brokerEditorPane,"submit",lang.hitch(this, function(evt){
            if (readOnly) return;
            var brokerDefinition = evt.brokerDefinition;
            var brokerDefinitionProp = evt.brokerDefinition.properties;
            var portalUrl = brokerDefinitionProp["agp-host-url"] ;            
            
            if(brokerDefinitionProp["agp-oauth"]=== "true"){
                esriId.getCredential(portalUrl,{oAuthPopupConfirmation:false}).then(
                    lang.hitch(this,function(credential){                     
                        var token = credential.token;  
                        brokerDefinitionProp["agp-token"]= token;

                        // use API to update broker
                        BrokersREST.update(brokerDefinition.uuid,json.stringify(brokerDefinition),evt.isPublic).then(
                        lang.hitch({brokerEditorPane: brokerEditorPane, brokerEditorDialog: brokerEditorDialog, self: this},function(){
                          topic.publish("msg"); // clear any former errors
                          if (evt.isPublic !== undefined && evt.isPublic !== null) {
                            this.self.data.isPublic = evt.isPublic;
                            this.self.updatePublicTag();
                          }
                          this.brokerEditorDialog.destroy();
                          this.brokerEditorPane.destroy();
                          //TODO reload Broker
                         // this.self.load();
                        }),
                        lang.hitch(this,function(error){
                          console.debug(error);
                          brokerEditorPane.showError(this.updateErrorMessage(error, evt));
                        })
                    );
                }));
            }
            else
            {
                brokerDefinitionProp["agp-token"]= "";
                // use API to update broker
                BrokersREST.update(brokerDefinition.uuid,json.stringify(brokerDefinition),evt.isPublic).then(
                lang.hitch({brokerEditorPane: brokerEditorPane, brokerEditorDialog: brokerEditorDialog, self: this},function(){
                  topic.publish("msg"); // clear any former errors
                  if (evt.isPublic !== undefined && evt.isPublic !== null) {
                    this.self.data.isPublic = evt.isPublic;
                    this.self.updatePublicTag();
                  }
                  this.brokerEditorDialog.destroy();
                  this.brokerEditorPane.destroy();  
                  if (typeof this.self.load === "function") {
                    this.self.load();
                  }
                }),
                lang.hitch(this,function(error){
                  console.debug(error);
                  brokerEditorPane.showError(this.updateErrorMessage(error, evt));
                }));                
            }
        })));      
       
        brokerEditorDialog.show();
      },
      
      _onRemove: function() {
        if (!this.isModifiable()) return;
        var dlg = new ConfirmDialog({
          title: this.i18n.brokers.removeDialog.title,
          content: string.substitute(this.i18n.brokers.removeDialog.content,{title: this.data.brokerDefinition.label}),
          "class": "h-brokers-remove-dialog",
          onExecute: lang.hitch(this,function(){
            this.emit("remove",{data: this.data});
          })
        });
        dlg.show();
      }
    });
});
