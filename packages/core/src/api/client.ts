import axios, {AxiosError, InternalAxiosRequestConfig} from 'axios';
import {getRuntime} from '../runtime';
import {STORAGE_KEYS} from './constants';

// axios doesn't know about our custom `_retry` flag, so widen the config type.
interface RetryableConfig extends InternalAxiosRequestConfig {
    _retry?: boolean;
}

export type RateLimitError = AxiosError<{ message?: string }> & {
    isRateLimited?: boolean;
    retryAfter?: number | null;
}


type DebugDumpError = AxiosError & { isDebugDump?: boolean; dump?: string };

// --- Debug.dd dump handling (ported from web's api.js) ------------------------
// The backend marks dump-and-die responses (Debug.dd) with the x-debug-dump header.
// Dev-only and gated server-side, so it never reaches production. Each app decides
// what to show through `session.onDebugDump`.
const DEBUG_DUMP_HEADER = 'x-debug-dump';

function handleDebugDump(error: DebugDumpError): boolean {
    const response = error?.response;
    if (!response?.headers?.[DEBUG_DUMP_HEADER]) {
        return false;
    }

    const dump =
        typeof response.data === 'string' ? response.data : JSON.stringify(response.data, null, 2);

    const where = `${error.config?.method?.toUpperCase() || ''} ${error.config?.url || ''}`.trim();

    // eslint-disable-next-line no-console
    console.groupCollapsed(`%c🐛 Debug.dd %c${where}`, 'color:#e11d48;font-weight:bold', 'color:#888');
    // eslint-disable-next-line no-console
    console.log(dump);
    // eslint-disable-next-line no-console
    console.groupEnd();

    getRuntime().session.onDebugDump({dump, where});

    error.isDebugDump = true;
    error.dump = dump;
    return true;
}

// Without one, React Native's Android networking waits on a dead connection forever.
const REQUEST_TIMEOUT_MS = 30_000;

export const api = axios.create({ timeout: REQUEST_TIMEOUT_MS });

// --- Request interceptor -----------------------------------------------------
// Sets the base URL, attaches the auth token, and adds language + client-version
// headers. The token now comes from the injected storage (await-able) instead of
// reading localStorage directly, so the exact same code runs on web and mobile.
api.interceptors.request.use(async config => {
    const {storage, config: runtimeConfig, tokenRefresh} = getRuntime();

    config.baseURL = runtimeConfig.baseURL;

    if (runtimeConfig.platform === 'web') {
        config.withCredentials = true;
    }

    const isRefreshRequest = config.url === tokenRefresh.path;
    const token = await storage.getItem(STORAGE_KEYS.TOKEN);
    if (isRefreshRequest) {

        config.headers.delete('Authorization');

    } else if (token) {

        config.headers.set('Authorization', `Bearer ${token}`);

    }

    config.headers.set('Accept-Language', runtimeConfig.getLanguage());
    config.headers.set('X-Client-Version', runtimeConfig.clientVersion);
    config.headers.set('X-Client-Platform', runtimeConfig.platform);

    const isFormData = typeof FormData !== 'undefined' && config.data instanceof FormData;
    const isUrlEncoded =
        typeof URLSearchParams !== 'undefined' && config.data instanceof URLSearchParams;

    if (isFormData) {
        // Let the platform set the multipart boundary itself.
        config.headers.delete('Content-Type');
        // An upload's duration depends on the file and the network, not on the server.
        config.timeout = 0;
    } else if (isUrlEncoded) {
        config.headers.set('Content-Type', 'application/x-www-form-urlencoded');
    } else if (!config.headers.get('Content-Type')) {
        config.headers.set('Content-Type', 'application/json');
    }

    return config;
});

// --- Response interceptor: 401 -> refresh_token flow -------------------------
// While a refresh is in flight, other failed requests queue up and retry once the
// new token arrives, so we never fire two refreshes at once.
type QueueItem = { resolve: (token: string) => void; reject: (err: unknown) => void };
let isRefreshing = false;
let failedQueue: QueueItem[] = [];

function processQueue(error: unknown, token: string | null = null): void {
    failedQueue.forEach(p => (error ? p.reject(error) : p.resolve(token as string)));
    failedQueue = [];
}

api.interceptors.response.use(
    response => response,
    async (error: AxiosError) => {
        const {storage, session, tokenRefresh} = getRuntime();
        const originalRequest = error.config as RetryableConfig | undefined;

        // Intercept dump-and-die before anything else, so it never looks like a real failure.
        if (handleDebugDump(error)) {
            return Promise.reject(error);
        }

        if (error.response?.status === 426) {
            session.onUpgradeRequired();
            return Promise.reject(error);
        }

        if (error.response?.status === 401 && originalRequest && !originalRequest._retry) {
            // Never recursively refresh a failed refresh request.
            if (originalRequest.url === tokenRefresh.path) {
                return Promise.reject(error);
            }

            const sentAuth = originalRequest.headers?.has?.('Authorization') ?? false;
            if (!sentAuth) return Promise.reject(error);

            const isBrowser = tokenRefresh.transport === 'cookie';
            const refreshToken = isBrowser ? null : await storage.getItem(STORAGE_KEYS.REFRESH_TOKEN);

            // Browsers send their HttpOnly cookie; only native clients need a stored token.
            if (!isBrowser && !refreshToken) {
                await storage.removeItem(STORAGE_KEYS.TOKEN);
                await storage.removeItem(STORAGE_KEYS.REFRESH_TOKEN);
                session.onUnauthenticated();
                return Promise.reject(error);
            }

            originalRequest._retry = true;
            if (isRefreshing) {
                return new Promise<string>((resolve, reject) => {
                    failedQueue.push({resolve, reject});
                }).then(token => {
                    originalRequest.headers.set('Authorization', `Bearer ${token}`);
                    return api(originalRequest);
                });
            }

            isRefreshing = true;

            try {
                const data: { token: string; refreshToken?: string | null } = tokenRefresh.transport === 'cookie'
                    ? await tokenRefresh.refresh()
                    : await tokenRefresh.refresh(refreshToken!);

                await storage.setItem(STORAGE_KEYS.TOKEN, data.token);
                if (!isBrowser && data.refreshToken) {
                    await storage.setItem(STORAGE_KEYS.REFRESH_TOKEN, data.refreshToken);
                }

                processQueue(null, data.token);
                originalRequest.headers.set('Authorization', `Bearer ${data.token}`);
                return api(originalRequest);
            } catch (refreshError) {

                processQueue(refreshError, null);
                // Only a rejected refresh token ends the session; network, 5xx, 429 and 426 keep it for the next try.
                const status = axios.isAxiosError(refreshError) ? refreshError.response?.status : undefined;
                if (status === 401 || status === 403) {
                    await storage.removeItem(STORAGE_KEYS.TOKEN);
                    await storage.removeItem(STORAGE_KEYS.REFRESH_TOKEN);
                    session.onUnauthenticated();
                }
                return Promise.reject(refreshError);

            } finally {
                isRefreshing = false;
            }
        }

        if (error.response && error.response.status === 429) {

            const rateLimitError = error as RateLimitError;
            const retryAfterHeader =
                error.response.headers?.['retry-after'] ||
                error.response.headers?.['Retry-After'];

            const rawRetry = typeof retryAfterHeader === 'string'
                ? retryAfterHeader : String(retryAfterHeader || '');

            const parsed = parseInt(rawRetry, 10);
            const retryAfter = Number.isNaN(parsed) ? null : parsed;


            rateLimitError.isRateLimited = true;
            rateLimitError.retryAfter = Number.isNaN(retryAfter) ? null : retryAfter;

            session.onRateLimited({
                message: rateLimitError.response?.data?.message,
                retryAfter: rateLimitError.retryAfter,
                url: originalRequest?.url,
            });

            return Promise.reject(rateLimitError);
        }

        return Promise.reject(error);
    }
);
