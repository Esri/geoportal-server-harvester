define(["dojo/request/xhr",
        "dojo/Deferred"
      ],
  function(xhr, Deferred){
    return {
      /**
       * Resolves to true unless the server explicitly disables ownership.
       * Failures preserve the editors' current or private visibility selection.
       */
      isEnforced: function() {
        var def = new Deferred();
        xhr("rest/harvester/security/ownership-config", {handleAs: "json"}).then(
          function(response) { def.resolve(!(response && response.enforced === false)); },
          function() { def.resolve(true); }
        );
        return def.promise;
      }
    };
});
