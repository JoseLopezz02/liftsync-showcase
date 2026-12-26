import { initCore } from '@liftsync/core';
import { mobileStorage } from '../utils/storage';
import { mobileSessionHandler } from '../utils/sessionHandler';
import { mobileMultipart } from '../utils/multipart';
import { runtimeConfig } from '../config/env';
import { refreshNativeToken } from '../requests/authRequests';

// Injects the mobile platform adapters into @liftsync/core. Must run once, before
// any core API call. Safe to call repeatedly (guarded).
let initialized = false;

export function bootstrapCore(): void {
  if (initialized) return;
  initCore({
    storage: mobileStorage,
    session: mobileSessionHandler,
    config: runtimeConfig,
    multipart: mobileMultipart,
    tokenRefresh: {
      transport: 'header',
      path: '/auth/refresh',
      refresh: refreshNativeToken,
    },
  });
  initialized = true;
}
