define(['hrv/security/auth-base'], function (authBase) {
  'use strict';

  const {
    HOME_URL,
    BASE,
    AUTHZ_ENDPOINT,
    REDIRECT_URI,
    CLIENT_ID,
    SCOPES,
    createPkce,
    randomUrlSafe,
    openPopup
  } = authBase;

  const errBox = document.getElementById('err');

  // Build /oauth2/authorize inputs in the PARENT and return both URL and PKCE
  async function buildAuthorize() {
    const { code_verifier, code_challenge } = await createPkce();
    const state = randomUrlSafe(24);

    // Optional: keep in parent for debugging/consistency
    sessionStorage.setItem('pkce_code_verifier', code_verifier);
    sessionStorage.setItem('pkce_state', state);

    const p = new URLSearchParams({
      client_id: CLIENT_ID,
      response_type: 'code',
      redirect_uri: REDIRECT_URI,
      scope: SCOPES.join(' '),
      code_challenge: code_challenge,
      code_challenge_method: 'S256',
      state
    });

    return {
      url: `${AUTHZ_ENDPOINT}?${p.toString()}`,
      code_verifier,
      state
    };
  }

  // Receive tokens from popup (callback-popup.html -> postMessage)
  window.addEventListener('message', (ev) => {
    if (ev.origin !== window.location.origin) return;
    const data = ev.data || {};

    if (data.type === 'oauth_result') {
      if (data.error) {
        if (errBox) {
          errBox.textContent = data.error;
          errBox.style.display = 'block';
        }
        return;
      }

      // Store tokens in parent (SPA)
      sessionStorage.setItem('access_token', data.access_token ?? '');
      if (data.refresh_token) sessionStorage.setItem('refresh_token', data.refresh_token);
      if (data.id_token) sessionStorage.setItem('id_token', data.id_token);
      sessionStorage.setItem('token_type', data.token_type ?? 'Bearer');
      sessionStorage.setItem('expires_in', String(data.expires_in ?? ''));

      // Navigate the PARENT to SPA Home
      window.location.replace(HOME_URL);
    }
  });

  // Buttons
  const btnLocal = document.getElementById('btnLocal');
  const btnArcgis = document.getElementById('btnArcgis');

  // Hide both until UI config (from hrv.properties) is loaded
  btnArcgis.style.display = 'none';
  btnLocal.style.display = 'none';

  function applyUiConfig(cfg) {
    btnArcgis.style.display = cfg.arcGISAuthEnabled ? 'block' : 'none';
    btnLocal.style.display = cfg.localAccountAuthEnabled ? 'block' : 'none';

    if (cfg.arcGISAuthEnabled && !cfg.localAccountAuthEnabled) {
      btnArcgis.classList.remove("outline");
      btnArcgis.classList.add("primary");
    }
  }

  fetch(BASE + '/rest/harvester/security/ui-config', { credentials: 'include' })
    .then(function (r) { return r.ok ? r.json() : Promise.reject(new Error('HTTP ' + r.status)); })
    .then(applyUiConfig)
    .catch(function (e) {
      console.warn('Cannot load UI config', e);
      if (errBox) {
        errBox.textContent = 'Unable to load sign-in configuration.';
        errBox.style.display = 'block';
      }
    });

  // Local Account flow (popup)
  btnLocal.addEventListener('click', () => {
    openPopup('custom-login.html', 'local_login');
  });

  // ArcGIS OAuth2 flow 
  btnArcgis.addEventListener('click', () => {
    window.location.href = BASE + '/oauth2/authorization/arcgis';
  });

  // Popup -> Parent requesting parent-built PKCE authorize URL
  window.addEventListener('message', async (ev) => {
    if (ev.origin !== window.location.origin) return;
    const msg = ev.data || {};

    if (msg.type === 'start_authorize') {
      const auth = await buildAuthorize();
      ev.source.postMessage(
        { type: 'navigate_authorize', url: auth.url, code_verifier: auth.code_verifier, state: auth.state },
        ev.origin
      );
    }
  });
});