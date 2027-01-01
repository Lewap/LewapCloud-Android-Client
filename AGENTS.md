# AGENTS.md — LewapCloud-Android-Client

> **⚠️ KEEP THIS FILE UPDATED.** This is the API contract between the Android
> client and the LewapCloud server, plus the client's stack decisions and
> conventions. Whenever the server API changes (new endpoint, changed request/
> response shape, new error), update the contract section below **in the same
> change set** — the server repo's `AGENTS.md` carries the reciprocal rule.

LewapCloud-Android-Client is the native client for **LewapCloud**, a private,
self-hosted file storage service. The server is a separate project (Spring Boot
3.2, Java 17) that lives in the sibling repository `../LewapCloud` and is
attached to this workspace as the `lewapcloud-server` OpenCode reference.

**This contract is distilled from the server source.** For anything not covered
here, read the server reference (priority order):

1. `../LewapCloud/README.md` — full API reference + HTTPS setup
2. `../LewapCloud/backend/src/main/java/com/example/lewapcloud/controller/` —
   exact endpoint behavior (`AuthController`, `FileController`,
   `SearchController`, `UserController`)
3. `../LewapCloud/backend/src/main/java/com/example/lewapcloud/model/` —
   entities (`FileItem`, `User`, `Session`, `UserRole`)
4. `../LewapCloud/backend/src/main/java/com/example/lewapcloud/service/` —
   business rules (session timeout, name validation, ownership checks)

---

## 1. Stack (decided)

| Concern        | Choice                                                        |
| -------------- | ------------------------------------------------------------- |
| Language       | Kotlin                                                         |
| UI             | Jetpack Compose (Material 3) — decided                         |
| IDE / SDK      | Android Studio (installed on the dev machine)                  |
| Networking     | *decide at scaffold:* Retrofit2 + OkHttp + kotlinx.serialization (recommended) or Ktor client |
| DI             | *decide at scaffold:* Hilt (recommended) or manual DI          |
| Local storage  | DataStore Preferences for server URL + session token (token is a bearer credential; note the tradeoff) |
| Image loading  | Coil 3 (`coil-compose` + `coil-network-okhttp`, reusing the authenticated OkHttp client); pinch-zoom via `net.engawapg.lib:zoomable` (pinned 2.11.1 for Kotlin 2.3.x) |
| minSdk         | 26 (recommended; network-security-config trust anchors need ≥24) |
| targetSdk      | 35 (recommended)                                               |
| Package name   | *decide with user at scaffold* (server uses `com.example.lewapcloud`) |

The app talks **only** to the server's REST API over HTTPS. There is no
offline mode in the MVP.

---

## 2. Server basics

- Base URL: `https://<host>:8082` — port **8082**, same port for HTTP and
  HTTPS (the server runs plain HTTP unless started with the `https` profile;
  the client should assume HTTPS and make the base URL configurable in-app).
- All API routes are under `/api`.
- Auth: **session-token** (not JWT). Login returns an opaque token; send it on
  every request except `/api/auth/**` as:

  ```
  Authorization: Bearer <sessionToken>
  ```

- Sessions: **1 hour idle timeout**; every authenticated request refreshes the
  session's activity timestamp. Multiple concurrent sessions per user are
  allowed (no cap). Resetting a user's password drops all of that user's
  sessions.
- Roles: `"USER"` and `"ADMIN"` (strings). Admins get read-only access to
  other users' files and full user management.
- Default first-run account is `admin` / `admin123` — do **not** hardcode or
  prefill this in the app; it is a server-side convenience seed.

---

## 3. Error format (uniform)

Every non-2xx response body is a single-key JSON object:

```json
{ "error": "<human-readable message>" }
```

Status codes the client must handle:

| Code | Meaning |
| ---- | ------- |
| 400  | Validation failure (bad/missing/invalid parameter, invalid name, folder download) |
| 401  | Login failed (bad credentials) **or** session invalid/expired on any other endpoint → treat as "log out, show login" |
| 403  | Forbidden — non-admin used an admin-only feature (`ownerId`, `/api/files/all`, `/api/users/**`) |
| 404  | Resource not found — **also returned instead of 403** for another user's files (existence is deliberately not leaked) |
| 405  | Wrong HTTP method |
| 409  | Duplicate name (sibling with same name already exists: create folder, upload, rename) |
| 413  | Upload exceeds the server's 100 MB limit |
| 500  | Server error (the server deliberately never maps transient DB errors to 401) |

---

## 4. Data models (JSON shapes)

### FileItem

Returned by all file endpoints (Jackson, camelCase; timestamps are ISO-8601
local strings without timezone, e.g. `"2026-12-21T14:03:22.123"`):

```json
{
  "id": 123,
  "userId": 1,
  "name": "photo.jpg",
  "path": "Documents/photo.jpg",
  "fileType": "file",
  "size": 20480,
  "mimeType": "image/jpeg",
  "storageName": "9f3a…c1.jpg",
  "createdAt": "2026-12-21T14:03:22.123",
  "updatedAt": "2026-12-21T14:03:22.123",
  "isFolder": false,
  "parentId": 5
}
```

Notes:
- `fileType` is `"file"` or `"folder"`; `isFolder` is the authoritative
  boolean (field name is `isFolder`, **not** `folder`).
- `parentId` is `null` for root-level items.
- `mimeType` and `storageName` are nullable (`storageName` is null for
  folders; `mimeType` may be null for older uploads).
- `path` is the server's logical path; `storageName` is the physical file name
  on the server disk. Neither is needed by the client for API calls — use `id`.

### UserResponse (admin endpoints)

```json
{ "id": 1, "username": "alice", "role": "USER", "createdAt": "2026-12-01T09:00:00" }
```

The password hash is never exposed.

---

## 5. API contract

### 5.1 Authentication — `/api/auth/**` (public, no token required)

| Endpoint | Request | Success | Errors |
| -------- | ------- | ------- | ------ |
| `POST /api/auth/login` | body `{"username": "...", "password": "..."}` | 200 `{"message", "sessionToken", "userId", "username", "role"}` | 400 missing fields; 401 bad credentials `{"error"}` |
| `POST /api/auth/logout` | `Authorization: Bearer <token>` header required | 200 `{"message": "Logout successful"}` | 400 malformed/missing header |
| `POST /api/auth/refresh` | `Authorization: Bearer <token>` | 200 `{"sessionToken": "<NEW token>", "userId": N}` — **client must replace the stored token** | 400 invalid/expired token |
| `GET /api/auth/validate` | `Authorization: Bearer <token>` | 200 `{"valid": true, "userId", "username", "role"}` or `{"valid": false}` — **always 200**, check `valid` | — |

Client flow: login → store token; on app start → `validate`; on any 401 from a
secured endpoint → clear token, show login. `refresh` is optional (the session
auto-renews on activity) but useful for long-lived foreground sessions.

### 5.2 Files — `/api/files/**` (token required)

| Endpoint | Request | Success | Errors |
| -------- | ------- | ------- | ------ |
| `GET /api/files` | query `parentId` (optional; omit = root), `ownerId` (optional, **admin only**) | 200 `[FileItem]` | 403 non-admin passed `ownerId` |
| `GET /api/files/root` | query `ownerId` (optional, admin only) | 200 `[FileItem]` | 403 |
| `GET /api/files/folders` | — (caller's own folders only; no `ownerId`) | 200 `[FileItem]` | — |
| `GET /api/files/all` | — (**admin only**; flat list of every user's files, newest first) | 200 `[FileItem]` | 403 non-admin |
| `GET /api/files/photos` | query `page` (default 0), `size` (default 50) — caller's own image files only (`fileType='file'` AND `mimeType LIKE 'image/%'`), `createdAt DESC`; no `ownerId` in Phase 1 | 200 `[FileItem]` (bare array; see pagination note) | — |
| `GET /api/files/{id}/thumbnail` | query `size` (default 512; snaps to 256/512/1024) | 200 `image/jpeg` + `Cache-Control: max-age=1d, private`; **falls back to the original bytes** when the image can't be decoded server-side (e.g. HEIC) | 404 not found / not owned |
| `POST /api/files` | **query params** `name` (required), `parentId` (optional) — creates a folder | 201 `FileItem` (`isFolder: true`) | 400 invalid name; 409 duplicate sibling |
| `POST /api/files/upload` | multipart/form-data, part name **`file`**, query `parentId` (optional) | 201 `FileItem` | 400 invalid name; 409 duplicate; 413 >100 MB |
| `GET /api/files/{id}/download` | — | 200 binary, `Content-Disposition: attachment` (UTF-8 filename), `application/octet-stream` | 400 folder; 404 not found / not owned / content missing |
| `GET /api/files/{id}/preview` | — | 200 binary; **inline** for `image/*`, `video/*`, `audio/*`, `application/pdf`, `text/plain`; **attachment** otherwise (SVG/HTML/XML/JS are never inline) | same as download |
| `PUT /api/files/{id}` | body `{"name": "..."}` — rename (**owner only**) | 200 updated `FileItem` | 400 invalid name; 404 not found / not owner; 409 duplicate |
| `DELETE /api/files/{id}` | — (**owner only**; folders delete recursively) | 200 `{"message": "File deleted successfully"}` | 404 not found / not owner |

`ownerId` semantics: passing your own id is fine; passing another user's id
requires admin; a non-admin passing any other id gets **403** (rejected, not
silently ignored). Admins reading another user's files get 404 (not 403) when
the file doesn't exist or isn't theirs — same for rename/delete ownership
failures.

Photos pagination: `GET /api/files/photos` returns a bare `[FileItem]` array
paginated with `page`/`size`; the server clamps `page >= 0` and `size` to
1–200 (invalid values are clamped, never rejected with 400). The end of the
list is signalled by a short page (`data.size < size`) — there is no total
count. Thumbnails are generated server-side on first request (disk cache,
sizes 256/512/1024) and deleted together with the file.

### 5.3 Search — `/api/search/**` (token required)

| Endpoint | Request | Success | Errors |
| -------- | ------- | ------- | ------ |
| `GET /api/search` | query `q` (required), `ownerId` (optional, admin only) | 200 `[FileItem]` (flat list, name match) | 400 missing `q`; 403 non-admin `ownerId` |

### 5.4 User management — `/api/users/**` (**admin only**, enforced server-side)

| Endpoint | Request | Success | Errors |
| -------- | ------- | ------- | ------ |
| `GET /api/users` | — | 200 `[UserResponse]` | 401/403 for non-admin |
| `POST /api/users` | body `{"username", "password"}` | 201 `UserResponse` | 400 validation; 409 duplicate username |
| `PUT /api/users/{id}/password` | body `{"password"}` | 200 `{"message": "Password reset successfully"}` — **drops that user's sessions** | 400/404 |
| `DELETE /api/users/{id}` | — | 200 `{"message": "User deleted successfully"}` — deletes user **and all their files** | 400/404 |

The client should hide all user-management UI for `role != "ADMIN"` (the server
enforces it anyway; hiding is UX, not security).

### 5.5 Name rules (server-side `FileNameValidator`)

Names are rejected (400) when: blank, >255 chars, contain `/` or `\`, are
exactly `.` or `..`, or contain control characters. Uploaded file names are
sanitized server-side. Pre-validate on the client for better UX, but treat the
server as the source of truth. Duplicate = same name among siblings in the same
folder → 409.

### 5.6 Admin backup (admin only)

All endpoints live under `/api/admin/backup`, require the bearer token, and
are **admin-only** (enforced server-side; the client hides the UI for
`role != "ADMIN"` — UX, not security). The web GUI's backup panel is a plain
client of this contract; the Android app mirrors it.

| Endpoint | Request | Success | Errors |
| -------- | ------- | ------- | ------ |
| `GET /status` | — | 200 `BackupStatus` (below) | — |
| `POST /run` | query `target` (optional; restricts the run to one target name) | **202** `{"message"}` — run starts in the background, bypassing the due-gate | 409 "A backup run is already in progress"; 400 unknown target |
| `GET /targets` | — | 200 `[BackupTarget]` (below) | — |
| `POST /targets` | body `BackupTargetRequest` | 201 `BackupTarget` | 400 validation; 409 duplicate name |
| `PUT /targets/{id}` | body `BackupTargetRequest` — **name is immutable** (keys the backup state and remote snapshots) | 200 `BackupTarget` | 400 name change / validation; 404 unknown id |
| `DELETE /targets/{id}` | — | **204** (no body) — saved state is removed, files already backed up on the target host are **NOT** deleted | 404 unknown id |
| `POST /targets/{id}/test` | — | 200 `{"ok": true}` or `{"ok": false, "error": "..."}` — immediate reachability probe, recorded in the backup state | 404 unknown id |

**Note:** the test endpoint's failure body is `{"ok": false, "error": "..."}`,
**not** the uniform `{"error": ...}` shape (§3) — handle it separately.

`BackupStatus` (GET /status):

```json
{
  "schedulerEnabled": true,
  "running": false,
  "checkIntervalMs": 60000,
  "backupIntervalMs": 3600000,
  "keepSnapshots": 7,
  "targets": [
    {
      "name": "nas", "host": "192.168.1.10", "port": 22, "enabled": true,
      "lastProbeOk": true, "lastProbeAt": "2026-12-31T10:00:00",
      "lastSuccess": "2026-12-31T09:00:00",
      "lastError": null, "lastErrorAt": null
    }
  ]
}
```

`BackupTarget` (GET /targets item; also the 201/200 response of POST/PUT):

```json
{ "id": 1, "name": "nas", "host": "192.168.1.10", "port": 22,
  "user": "backup", "keyPath": "", "remotePath": "/backups/lewap", "enabled": true }
```

`BackupTargetRequest` (POST/PUT body): same fields minus `id`. Server
validation (400): `name` required on create, ≤255 chars; `host`, `user`,
`remotePath` required; `remotePath` must be absolute (start with `/`);
`port` 1–65535 (defaults to 22); `keyPath` optional; `host`/`user`/`keyPath`/
`remotePath`/`name` must not contain whitespace or control characters (they
are interpolated into rsync/ssh argument strings). The client pre-validates
with the same rules (`BackupViewModel.validateTarget`).

Per-target state inside `BackupStatus.targets` is merged onto the target
records **by `name`** (the web GUI does the same). Timestamps are ISO-8601
local strings without timezone — parse like `FileItem.createdAt` (§4). The
client polls `GET /status` every 5 s while the backup screen is resumed.

### 5.7 Albums

Photo albums are logical, metadata-driven groupings of the caller's own image
files (server feature `feature/photo-albums`). Photos are stored once in
`files` and **never moved**; membership is many-to-many (`album_photos`), so
one photo can belong to several albums. Deleting a photo removes it from
every album; deleting an album keeps the photos. Albums are visible in the
Photos tab only — not in the file browser. There is **no `ownerId`**: albums
always belong to the caller, and another user's album is a **404**
(existence-not-leaked, like files). All routes require the bearer token.

| Endpoint | Request | Success | Errors |
| -------- | ------- | ------- | ------ |
| `GET /api/albums` | — | 200 `[AlbumResponse]` (newest first) | — |
| `POST /api/albums` | body `{"name": "..."}` | 201 `Album` | 400 invalid name; 409 duplicate name (per user) |
| `PUT /api/albums/{id}` | body `{"name": "..."}` | 200 `Album` | 400 invalid name; 404 not found / not owner; 409 duplicate |
| `DELETE /api/albums/{id}` | — | 200 `{"message"}` — membership dropped, **photos survive** | 404 |
| `GET /api/albums/{id}/photos` | query `page` (default 0), `size` (default 50) — newest **added** first; same clamping as §5.2 photos (short page = end) | 200 `[FileItem]` | 404 |
| `POST /api/albums/{id}/photos` | body `{"fileId": N}` — file must be owned, not a folder, `image/*` | 200 `{"message"}` — **idempotent** (re-adding is a no-op, never 409) | 400 non-image/folder/missing fileId; 404 album or file not found / not owned |
| `DELETE /api/albums/{id}/photos/{fileId}` | — (membership only; the photo survives) | 200 `{"message"}` | 404 not a member |

`Album` (201/200 response of POST/PUT):

```json
{ "id": 1, "userId": 1, "name": "Holiday",
  "createdAt": "2026-12-21T14:03:22.123", "updatedAt": "2026-12-21T14:03:22.123" }
```

`AlbumResponse` (GET /api/albums item) — `coverFileId` is the most recently
added photo's id (render via the existing thumbnail endpoint); null for an
empty album:

```json
{ "id": 1, "name": "Holiday", "photoCount": 12, "coverFileId": 345,
  "createdAt": "2026-12-21T14:03:22.123" }
```

Album names use the same rules as file names (§5.5, `FileNameValidator`);
uniqueness is per user (albums are flat). Timestamps parse like
`FileItem.createdAt` (§4).

---

## 6. TLS / certificate trust (required)

The server uses a **local private CA** (generated by `../LewapCloud/scripts/gen-certs.sh`).
Android apps do **not** trust user-installed CAs by default, so the client must
bundle the CA cert:

1. Copy `~/.lewapcloud/certs/ca.crt` into the app as
   `app/src/main/res/raw/lewapca.crt` (PEM).
2. Declare it in `app/src/main/res/xml/network_security_config.xml`. The app
   uses a `<base-config>` (not per-host `<domain>` entries) because the server
   URL is user-configurable and the server's LAN IP can change between
   deploys — a base-config keeps the app working with any server URL without
   rebuilding per IP:

```xml
<?xml version="1.0" encoding="utf-8"?>
<network-security-config>
  <base-config cleartextTrafficPermitted="false">
    <trust-anchors>
      <certificates src="@raw/lewapca"/>
      <!-- System CAs are included so the server can later switch to a real
           (public) certificate without an app update; drop this line to
           keep trust limited to the private CA. -->
      <certificates src="system"/>
    </trust-anchors>
  </base-config>
</network-security-config>
```

3. Reference it from the manifest: `android:networkSecurityConfig="@xml/network_security_config"`.

Certificate topology:
- **Emulator**: run `adb reverse tcp:8082 tcp:8082` and use
  `https://localhost:8082` — matches the cert's default SANs
  (localhost/127.0.0.1/::1), no cert regeneration needed.
- **Physical device on LAN**: use `https://<server-lan-ip>:8082` and
  regenerate the server cert with that IP: `./scripts/gen-certs.sh -i <lan-ip>`
  (in the server repo). The CA is reused; only the server cert changes, so the
  bundled `ca.crt` stays valid. The server repo's `scripts/deploy-server.sh`
  automates this (regenerates the cert with `--ip <phone-ip>`, copies it to
  the Termux phone, restarts the server); see the server repo's
  `DEPLOYMENT.md` for the full device-installation procedure.
- The base URL is user-configurable (settings screen) because the server address
  changes between emulator/device/other networks.

---

## 7. Client behavior rules

- **401 handling**: any 401 from a secured endpoint = session expired → clear
  stored token, navigate to login. Do not retry blindly.
- **Token rotation**: if `refresh` is used, atomically replace the stored token.
- **Uploads**: part name must be exactly `file`; enforce/warn on the 100 MB
  server limit client-side; show progress (OkHttp progress interceptor or
  `RequestBody` wrapper).
- **Opening files**: download via `GET /api/files/{id}/download` (or preview),
  save to app-specific cache/downloads, then hand to the OS via `FileProvider`
  + `ACTION_VIEW` with the correct MIME type (the GUI does the same via Web
  Share API).
- **Saving files**: the "Download" action streams the same endpoint into the
  device's public Downloads folder with a progress row — `MediaStore.Downloads`
  with `IS_PENDING` on API 29+ (no permission, OS resolves duplicate names);
  on API 26–28, write to `DIRECTORY_DOWNLOADS` + insert a MediaStore row,
  requesting `WRITE_EXTERNAL_STORAGE` at runtime. One foreground download at a
  time; new downloads are ignored while one is in flight.
- **Multi-select download**: long-press a file to enter selection mode (files
  only — folders can't be selected); the toolbar offers select-all and
  "download selected", which saves the chosen files sequentially with
  `(i/N)` progress. Selection is cleared on navigation, new search, or when
  the batch finishes.
- **Folder navigation**: `parentId`-based; root = omitted `parentId`. Keep a
  breadcrumb stack client-side.
- **Read-only mode**: when browsing another user's files (admin `ownerId`),
  hide/disable rename, delete, upload, and folder creation.
- **Timestamps**: parse ISO-8601 local (no zone) with
  `LocalDateTime`-style parsing; display in device local time.

---

## 8. MVP scope (proposed)

1. Login / logout + session persistence + validate-on-start
2. Server URL settings screen
3. File browser: folder navigation, breadcrumbs, list with icons/sizes/dates
4. Upload (single file, progress)
5. Download + open via share/`ACTION_VIEW`; save to the device's public
   Downloads folder (MediaStore on API 29+, legacy path + runtime
   `WRITE_EXTERNAL_STORAGE` on 26–28), with progress
6. Rename, delete (with confirmation)
7. Search
8. Auto-logout on 401

Phase 2 (later): admin panel (user management, "viewing as" other users,
all-files list), background sync, push-style refresh.

Implemented beyond the original MVP (feature `feature/photo-gallery`):
**Photos tab** — Proton-Drive-style image gallery switchable from Storage
(segmented control in the top app bar of both screens): 3-column grid with
server-generated thumbnails + infinite scroll (`GET /api/files/photos`), and
a fullscreen swipeable viewer (pager + pinch/double-tap zoom via `zoomable`,
full-res via `GET /api/files/{id}/preview`, open / download / delete, tap to
toggle chrome).

Implemented beyond the original MVP (feature `feature/photo-albums`, client
side): **Albums in the Photos tab** (§5.7) — a horizontal album strip above
the grid (cover thumbnails + counts, "New album" card, create dialog with
client-side name pre-validation); tapping an album opens a detail screen
(same grid + infinite scroll via `GET /api/albums/{id}/photos`, rename /
delete in the top bar — delete keeps the photos). The viewer's top bar gains
an albums action opening a membership bottom sheet (checkmark per album,
tap to add/remove; "New album…" creates and adds in one step). The sheet
closes on pager page change; removing the last photo from the album the
viewer is scoped to auto-pops the viewer (same as a delete).

Implemented beyond the original MVP (feature `feature/admin-backup`):
**Admin hub + Backup** (ADMIN only, §5.6) — an "Admin" section in Settings
and a "Backup" item in the file browser's More-actions menu open the admin
hub, whose first section is the Backup screen: scheduler/running badges +
interval summary, "Run now" (all targets), per-target rows (enabled/probe
badges, `user@host → remotePath`, last success/error) with Run/Test/Edit/
Delete, and an add/edit target dialog (name read-only when editing). Polls
`GET /status` every 5 s while the screen is resumed. User management and
"viewing as"/all-files remain deferred — they plug into the hub as pure
additions (one more section + route + screen).

---

## 9. Cross-repo sync rule

- **Server API changed?** Update §3–§5 of this file in the same change set.
  The server repo's `AGENTS.md` §10 carries the reciprocal reminder: server
  changes the client depends on (REST API, request/response shapes, auth,
  error codes) must update this contract in the same change.
- **Client conventions changed?** Update this file too.
- When in doubt, read the server source via the `lewapcloud-server` reference
  rather than guessing — it is the source of truth.
