define(["dojo/request/xhr",
        "dojo/Deferred"
      ],
  function(xhr, Deferred){
    return {
      /**
       * Resolves to true if object ownership is enforced. Any failure (endpoint
       * not available, security not applied) resolves to false: everything is public.
       */
      isEnforced: function() {
        var def = new Deferred();
        xhr("rest/harvester/security/ownership-config", {handleAs: "json"}).then(
          function(response) { def.resolve(!!(response && response.enforced)); },
          function() { def.resolve(false); }
        );
        return def.promise;
      }
    };
});
