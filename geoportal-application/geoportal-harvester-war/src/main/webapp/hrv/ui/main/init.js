 window.dojoConfig = {
        locale: "en",
        parseOnLoad: true,
        // bump this token whenever UI modules/templates/nls change, to defeat stale browser caches
        cacheBust: "v=20261229b",
        packages: [
         {
              name: "esri4",
              location: "https://js.arcgis.com/4.30/esri"
          },
          {
            name: 'hrv',
            location: location.pathname.replace(/\/[^/]*$/, '') + '/hrv'
          }
        ]
      };