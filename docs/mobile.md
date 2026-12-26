# One backend, three clients

LiftSync is a web app, an iOS app and an Android app. They call the same API. The two mobile apps are one React Native project, and all three share one TypeScript package that makes every request to the API: [`packages/core`](../packages/core/src).

This page covers what the API and that package needed for the phones.

## One API client

The shared package has a single HTTP client. It adds the token, the language and the app version to each request, and it handles the errors that mean the same everywhere: 401, 426 and 429.

It doesn't know where it is running. Each app gives it five things at startup, and the package only sees the interfaces:

| What | Web | iOS and Android |
|---|---|---|
| Storage for the access token | Browser storage | Keychain or Keystore |
| Refresh token | `HttpOnly` cookie | Header, read from the Keychain or Keystore |
| What to do when the session ends | Browser event | Change of state in the app |
| Configuration | Relative URL, `web` | Full URL, `ios` or `android` |
| JSON part of a file upload | `Blob` | React Native text part |

The two ways of refreshing a session are one type with two shapes. The cookie one never returns a refresh token, and the header one has to handle it:

```ts
export type TokenRefresh = {
  path: string;
} & (
  | { transport: 'cookie'; refresh(): Promise<{ token: string }> }
  | {
      transport: 'header';
      refresh(refreshToken: string): Promise<{ token: string; refreshToken: string | null }>;
    }
);
```

## One refresh at a time

A screen can send several requests at once. When the access token expires, all of them get a 401. The first one refreshes the token, and the rest wait in a queue and repeat with the new one. Without the queue, each would try to use the same refresh token, and [the first one to use it replaces it](security.md#refresh-tokens).

Phones also lose their connection often. A refresh that fails because of the network is not a reason to sign someone out, so the app ends the session only when the server answers 401 or 403:

```ts
const status = axios.isAxiosError(refreshError) ? refreshError.response?.status : undefined;
if (status === 401 || status === 403) {
```

## Old versions of the app

A web page is up to date after a reload. An installed app can stay on an old version for months, and one day the API will change in a way that version doesn't understand.

Every request carries the platform and the version of the app. The backend has a minimum supported version in its configuration, and [`MobileVersionInterceptor`](../backend/src/main/java/com/liftsync/config/interceptor/MobileVersionInterceptor.java) answers 426 to anything older. The app then asks the user to update. The web is never blocked.

This protects compatibility, not access.

## One request for the home screen

The athlete's home screen shows today's training, meals, pending questionnaires and coach. `GET /api/athletes/today` returns all of it, so that screen loads with one request and not one per section. It runs 17 SQL statements and [takes 8.7 ms](testing.md#what-the-report-shows).

"Today" is decided with the athlete's time zone, not the server's.

## Video from the phone

The app uploads the file from disk straight to S3, and sends the trim and the crop as numbers. The [video worker](video-pipeline.md) does the cut. On iOS the clip is recorded or converted to 1080p H.264 first, so the upload is smaller. Android sends the original.

## Push notifications

A push token belongs to an installed app, not to a person. When someone else signs in on the same phone, the backend deletes the previous owner's registration. Otherwise that person's notifications would keep arriving on a phone they no longer use.

How they are sent is in [messaging](messaging.md#push-notifications).

## What the app stores ask for

Apple and Google expect some features from an app that has accounts and a chat. Each one needed work on the backend:

- **Sign in with Apple**, next to Google and Microsoft. [Security](security.md#sign-in-with-google-microsoft-and-apple)
- **Deleting the account from the app.** It is deactivated right away and deleted after seven days, with its files in S3. Until then, a link sent by email brings it back. [Scheduled jobs](scheduling.md#files-before-rows)
- **Reporting a user.** The report is saved and emailed to the moderators, and an administrator can suspend the account.
- **Blocking a user.** It ends the coaching between the two, deletes their chat and stops new requests.

## Code

[`client.ts`](../packages/core/src/api/client.ts) · [`runtime.ts`](../packages/core/src/runtime.ts) · [web setup](../frontend/src/core/bootstrap.js) · [mobile setup](../mobile/src/core/bootstrap.ts) · [`MobileVersionInterceptor`](../backend/src/main/java/com/liftsync/config/interceptor/MobileVersionInterceptor.java)
