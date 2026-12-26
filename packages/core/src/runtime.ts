// The dependency-injection seam. Core is platform-agnostic

import type { NativeTextPart } from './types';

export interface Storage {
  getItem(key: string): Promise<string | null>;
  setItem(key: string, value: string): Promise<void>;
  removeItem(key: string): Promise<void>;
}

export interface RateLimitNotice {
  message?: string;
  retryAfter: number | null;
  url?: string;
}

export interface DebugDumpNotice {
  dump: string;
  where: string;
}

export interface SessionHandler {
  // Called when the user can no longer be authenticated (refresh rejected with
  // 401/403, or no refresh token). The app clears its own state and sends the user to login.
  onUnauthenticated(): void;
  onUpgradeRequired(): void;
  onRateLimited(notice: RateLimitNotice): void;
  onDebugDump(notice: DebugDumpNotice): void;
}

export interface RuntimeConfig {
  baseURL: string; // web: '/api' · mobile: 'http://<LAN-IP>:8080/api'
  getLanguage(): string;
  clientVersion: string; // X-Client-Version (the app build version)
  platform: 'web' | 'ios' | 'android'; // X-Client-Platform
}

export interface Multipart {
  jsonPart(json: string): Blob | NativeTextPart;
}

export type TokenRefresh = {
  path: string;
} & (
  | { transport: 'cookie'; refresh(): Promise<{ token: string }> }
  | {
      transport: 'header';
      refresh(refreshToken: string): Promise<{ token: string; refreshToken: string | null }>;
    }
);

interface CoreRuntime {
  storage: Storage;
  session: SessionHandler;
  config: RuntimeConfig;
  multipart: Multipart;
  tokenRefresh: TokenRefresh;
}

let runtime: CoreRuntime | null = null;

export function initCore(r: CoreRuntime): void {
  runtime = r;
}

export function getRuntime(): CoreRuntime {
  if (!runtime) {
    throw new Error(
      '@liftsync/core is not initialized — call initCore({ storage, session, config, multipart, tokenRefresh }) once at app startup.'
    );
  }
  return runtime;
}
