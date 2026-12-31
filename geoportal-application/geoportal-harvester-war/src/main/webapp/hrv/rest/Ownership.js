define(["dojo/request/xhr",
        "dojo/Deferred"
      ],
  function(xhr, Deferred){
    var cached = null;
    return {
      /**
       * Resolves to true unless the server explicitly disables ownership.
       * Failures preserve the editors' current or private visibility selection.
       * The result is cached (configuration doesn't change at runtime).
       */
      isEnforced: function() {
        if (cached) return cached;
        var def = new Deferred();
        xhr("rest/harvester/security/ownership-config", {handleAs: "json"}).then(
          function(response) { def.resolve(!(response && response.enforced === false)); },
          function() { cached = null; def.resolve(true); }
        );
        cached = def.promise;
        return cached;
      }
    };
});
