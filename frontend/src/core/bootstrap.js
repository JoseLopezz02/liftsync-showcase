import { initCore, STORAGE_KEYS } from '@liftsync/core';
import { getLocale } from '../utils/localStorage';
import { refreshBrowserToken } from '../requests/authRequests';

// Injects the web platform adapters into @liftsync/core. Runs once, on import,
// before any core API call. This is the web counterpart of the mobile app's
// src/bootstrap.ts. Import this module first in the app entry (Main.jsx).

const webStorage = {
  getItem: async key => localStorage.getItem(key),
  setItem: async (key, value) => {
    localStorage.setItem(key, value);
  },
  removeItem: async key => {
    localStorage.removeItem(key);
  },
};


const webSessionHandler = {
  onUnauthenticated: () => {
    window.dispatchEvent(new Event('sessionExpired'));
    window.dispatchEvent(new Event('logout'));
  },
  onUpgradeRequired: () => {
    window.dispatchEvent(new Event('upgradeRequired'));
  },
  onRateLimited: detail => {
    window.dispatchEvent(new CustomEvent('rateLimited', { detail }));
  },
  onDebugDump: detail => {
    window.dispatchEvent(new CustomEvent('debug:dump', { detail }));
  },
};


const getLanguage = () => {
  const locale = getLocale() || navigator?.language;
  switch (locale) {
    case 'es-ES':
    case 'es':
      return 'es';
    default:
      return 'en';
  }
};

const webRuntimeConfig = {
  baseURL: '/api',
  getLanguage,
  clientVersion: '1.0.1',
  platform: 'web',
};

const webMultipart = {
  jsonPart: json => new Blob([json], { type: 'application/json' }),
};

localStorage.removeItem(STORAGE_KEYS.REFRESH_TOKEN);

initCore({
  storage: webStorage,
  session: webSessionHandler,
  config: webRuntimeConfig,
  multipart: webMultipart,
  tokenRefresh: {
    transport: 'cookie',
    path: '/auth/browser/refresh',
    refresh: refreshBrowserToken,
  },
});
