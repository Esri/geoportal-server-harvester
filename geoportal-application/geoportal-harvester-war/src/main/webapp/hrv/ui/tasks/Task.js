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

define([
  "dojo/_base/declare",
  "dijit/_WidgetBase",
  "dijit/_TemplatedMixin",
  "dijit/_WidgetsInTemplateMixin",
  "dojo/i18n!../../nls/resources",
  "dojo/text!./templates/Task.html",
  "dojo/_base/lang",
  "dojo/_base/array",
  "dojo/string",
  "dojo/dom-attr",
  "dojo/html",
  "dojo/topic",
  "dojo/on",
  "dojo/json",
  "dojo/promise/all",
  "dijit/registry",
  "dijit/Dialog",
  "dijit/ConfirmDialog",
  "hrv/rest/Tasks",
  "hrv/rest/Triggers",
  "hrv/ui/tasks/SchedulerEditorPane",
  "hrv/ui/tasks/TaskRenamePane",
  "hrv/ui/tasks/TaskEditorPane",
  "hrv/utils/TaskUtils",
  "hrv/utils/TriggerUtils",
  "dojo/dom-style",
  "hrv/rest/Ownership"
], function (
  declare,
  _WidgetBase,
  _TemplatedMixin,
  _WidgetsInTemplateMixin,
  i18n,
  template,
  lang,
  array,
  string,
  domAttr,
  html,
  topic,
  on,
  json,
  all,
  registry,
  Dialog,
  ConfirmDialog,
  TasksREST,
  TriggersREST,
  SchedulerEditorPane,
  TaskRenamePane,
  TaskEditorPane,
  TaskUtils, TriggerUtils,
  domStyle,
  OwnershipREST
) {
  return declare([_WidgetBase, _TemplatedMixin, _WidgetsInTemplateMixin], {
    i18n: i18n,
    templateString: template,

    constructor: function (args) {
      this.data = args;
      this.label = TaskUtils.makeLabel(this.data.taskDefinition);
    },

    // shows "(public)" next to the task label when ownership is enforced and the task is public
    updatePublicTag: function () {
      if (!this.publicNode) return;
      OwnershipREST.isEnforced().then(lang.hitch(this, function (enforced) {
        domStyle.set(this.publicNode, "display", enforced && this.data && this.data.isPublic === true ? "inline" : "none");
      }));
    },

    postCreate: function () {
      domAttr.set(this.exportNode, "href", TasksREST.export(this.data.uuid));
      this.updatePublicTag();
      // User/Publisher: on public tasks of others only Run, Export and History are available
      if (!this.isModifiable()) {
        domStyle.set(this.editNode, "display", "none");
        domStyle.set(this.scheduleNode, "display", "none");
        domStyle.set(this.renameNode, "display", "none");
        domStyle.set(this.removeNode, "display", "none");
      }
      this.own(
        topic.subscribe(
          "triggers.update",
          lang.hitch(this, function (triggers) {
            var trigger = triggers.find(
              lang.hitch(this, function (trigger) {
                return trigger.taskId === this.data.uuid;
              })
            );
            this.showTriggerMark(trigger);
          })
        )
      );
      this.own(
        topic.subscribe(
          "process.status",
          lang.hitch(this, function(statusInfo) {
            if (this.data.taskDefinition.ref === statusInfo.taskDefinition.ref) {
              // TODO: handle individual status
              this.showRunningMark(statusInfo.status === "working");
            }
          })
        )
      );
    },

    showTriggerMark: function (trigger) {
      html.set(this.scheduledNode, !!trigger ? TriggerUtils.makeSchedulingInfo(trigger.triggerDefinition) : "");
      domStyle.set(this.scheduledNode, "display", !!trigger ? "inline" : "none");
    },

    showRunningMark: function (show) {
      html.set(this.runningNode, show ? this.i18n.tasks.running : "");
      domStyle.set(this.runningNode, "display", show ? "inline" : "none");
    },

    isModifiable: function () {
      return this.data.canModify !== false;
    },

    _onRemove: function () {
      if (!this.isModifiable()) return;
      var dlg = new ConfirmDialog({
        title: this.i18n.tasks.removeDialog.title,
        content: string.substitute(this.i18n.tasks.removeDialog.content, {
          title: TaskUtils.makeLabel(this.data.taskDefinition)
        }),
        class: "h-tasks-remove-dialog",
        onExecute: lang.hitch(this, function () {
          this.emit("remove", { data: this.data });
        })
      });

      this.own(dlg);
      dlg.show();
    },

    _onRun: function () {
      var dlg = new ConfirmDialog({
        title: this.i18n.tasks.runDialog.title,
        content:
          string.substitute(this.i18n.tasks.runDialog.content, {
            title: TaskUtils.makeLabel(this.data.taskDefinition)
          }) +
          "<div class='h-tasks-run-dialog-options'>" +
          "<button data-dojo-type='dijit/form/CheckBox' id='ignoreRobots'></button>" +
          "<label for='ignoreRobots'>" +
          this.i18n.tasks.runDialog.ignoreRobots +
          "</label><br>" +
          "<button data-dojo-type='dijit/form/CheckBox' id='incremental'></button>" +
          "<label for='incremental'>" +
          this.i18n.tasks.runDialog.incremental +
          "</label>" +
          "</div>",
        class: "h-tasks-run-dialog",
        parseOnLoad: true,
        onExecute: lang.hitch(this, function () {
          var ignoreRobots = registry.byId("ignoreRobots");
          this.data.taskDefinition.ignoreRobotsTxt = ignoreRobots.checked;
          var incremental = registry.byId("incremental");
          this.data.taskDefinition.incremental = incremental.checked;
          this.emit("run", { data: this.data });
          ignoreRobots.destroyRecursive();
          incremental.destroyRecursive();
        }),
        onCancel: lang.hitch(this, function () {
          var ignoreRobots = registry.byId("ignoreRobots");
          var incremental = registry.byId("incremental");
          ignoreRobots.destroyRecursive();
          incremental.destroyRecursive();
        })
      });

      this.own(dlg);
      dlg.show();
    },

    _onHistory: function () {
      this.emit("history",{uuid: this.data.uuid});
    },

    _onEdit: function () {
      if (!this.isModifiable()) return;
      var taskEditorPane = new TaskEditorPane({ task: this.data });

      var taskEditorDialog = new Dialog({
        title: this.i18n.tasks.editor.caption,
        content: taskEditorPane,
        onHide: function () {
          taskEditorDialog.destroy();
          taskEditorPane.destroy();
        }
      });
      this.own(taskEditorPane);
      this.own(taskEditorDialog);

      this.own(
        on(
          taskEditorPane,
          "submit",
          lang.hitch(this, function (evt) {
            var taskDefinition = evt.taskDefinition;
            TasksREST.update(this.data.uuid, json.stringify(taskDefinition), evt.isPublic).then(
              lang.hitch(this, function () {
                topic.publish("msg"); // clear any former errors
                this.data.taskDefinition = taskDefinition;
                if (evt.isPublic !== undefined && evt.isPublic !== null) {
                  this.data.isPublic = evt.isPublic;
                  this.updatePublicTag();
                }
                this.label = TaskUtils.makeLabel(this.data.taskDefinition);
                html.set(this.taskName, this.label);
                taskEditorDialog.hide();
                // re-render list (grouping/filters may depend on source/destinations)
                this.emit("renamed");
              }),
              lang.hitch(this, function (error) {
                console.error(error);
                var status = error && error.response && error.response.status;
                // keep the dialog open and show the reason inside it
                taskEditorPane.showError(status === 400? taskEditorPane.privateBrokerMessage(error): status === 403? this.i18n.tasks.errors.forbidden: this.i18n.tasks.errors.update);
              })
            );
          })
        )
      );

      taskEditorDialog.show();
    },

    _onSchedule: function (evt) {
      if (!this.isModifiable()) return;
      TasksREST.triggers(this.data.uuid).then(
        lang.hitch(this, function (triggers) {
          var close = function () {
            schedulerEditorDialog.destroy();
            schedulerEditorPane.destroy();
          };

          var data = {};
          if (triggers.length > 0) {
            data.type = triggers[0].triggerDefinition.type;
            lang.mixin(data, triggers[0].triggerDefinition.properties);
          }
          var schedulerEditorPane = new SchedulerEditorPane(data);

          // create editor dialog box
          var schedulerEditorDialog = new Dialog({
            title: this.i18n.tasks.editor.caption,
            content: schedulerEditorPane,
            onHide: close
          });
          this.own(schedulerEditorPane);
          this.own(schedulerEditorDialog);

          this.own(
            on(
              schedulerEditorPane,
              "submit",
              lang.hitch(this, function (evt) {
                TasksREST.triggers(this.data.uuid).then(
                  lang.hitch(this, function (triggers) {
                    var deferred = [];
                    array.forEach(
                      triggers,
                      lang.hitch(this, function (trigger) {
                        deferred.push(TriggersREST.delete(trigger.uuid));
                      })
                    );

                    all(deferred).then(
                      lang.hitch(this, function (response) {
                        if (evt.triggerDefinition.type !== "NULL") {
                          TasksREST.schedule(
                            this.data.uuid,
                            json.stringify(evt.triggerDefinition),
                            evt.ignoreRobots,
                            evt.incremental
                          ).then(
                            lang.hitch(this, function (response) {
                              close();
                              this.showTriggerMark(response);
                            }),
                            lang.hitch(this, function (error) {
                              console.error(error);
                              topic.publish("msg", new Error(this.i18n.tasks.errors.schedule));
                              close();
                            })
                          );
                        } else {
                          close();
                          this.showTriggerMark(null);
                        }
                      }),
                      lang.hitch(this, function (error) {
                        console.error(error);
                        topic.publish("msg", new Error(this.i18n.tasks.errors.triggersDelete));
                        close();
                      })
                    );
                  }),
                  lang.hitch(this, function (error) {
                    console.error(error);
                    topic.publish("msg", new Error(this.i18n.tasks.errors.accessInfo));
                    close();
                  })
                );
              })
            )
          );

          schedulerEditorDialog.show();
        }),
        lang.hitch(this, function (error) {
          console.error(error);
          topic.publish("msg", new Error(this.i18n.tasks.errors.readScheduling));
        })
      );
    },

    _onRename: function (evt) {
      if (!this.isModifiable()) return;
      var taskRenamePane = new TaskRenamePane(this.data);

      // create editor dialog box
      var taskRenameDialog = new Dialog({
        title: this.i18n.tasks.renamer.caption,
        content: taskRenamePane,
        onHide: close
      });

      this.own(taskRenamePane);
      this.own(taskRenameDialog);

      var close = function () {
        taskRenameDialog.destroy();
        taskRenamePane.destroy();
      };

      this.own(
        on(
          taskRenamePane,
          "rename-submit",
          lang.hitch(this, function (evt) {
            var taskDefinition = evt.taskDefinition;
            TasksREST.update(this.data.uuid, json.stringify(taskDefinition)).then(
              lang.hitch(this, function (response) {
                this.data.taskDefinition = taskDefinition;
                this.label = TaskUtils.makeLabel(this.data.taskDefinition);
                html.set(this.taskName, this.label);
                this.emit("renamed");
              }),
              lang.hitch(this, function (error) {
                console.error(error);
                topic.publish("msg", new Error(this.i18n.tasks.errors.rename));
              })
            );
            close();
          })
        )
      );

      this.own(
        on(
          taskRenamePane,
          "rename-close",
          lang.hitch(this, function () {
            close();
          })
        )
      );

      taskRenameDialog.show();
    }
  });
});
