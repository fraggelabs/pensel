# 0010 – Google Drive sync (phase 8)

Date: 2026-11-24 · Status: in progress

Setup of the Google Cloud project: [docs/setup/google-drive.md](../setup/google-drive.md).

## D1 – Where: the hidden app folder (`drive.appdata`)
- The drawings go to the user's own Drive, in the app's hidden folder (`appDataFolder`). Pensel sees only its own
  files there, the user cannot break them by moving or renaming files, and the scope is not a sensitive one, so
  Google needs no security assessment.
- The trade-off: the user does not see the files in Drive. Pensel's own export remains the way to get pictures out.
- Uninstalling Pensel does not remove the folder. The user can delete it under Drive → Settings → Manage apps.

## D2 – Access: `AuthorizationClient`, no sign-in screen of our own
- Play services' `AuthorizationClient` (play-services-auth) asks for `drive.appdata` and returns a short-lived
  access token. The app is matched to the Cloud project by package name and signing SHA-1, so there is no client id
  or secret in the code. The old Google Sign-In API is gone (play-services-auth 22) and is not used.
- The consent dialog needs an activity. Background sync only asks silently; if consent is missing or was
  withdrawn, sync stops and the gallery shows "sign in again".
- Drive is called over plain HTTPS (REST v3) with `HttpURLConnection` and kotlinx.serialization. The Google API
  client library would add several MB and its own HTTP and JSON stack for six calls.

## D3 – Remote layout
- One file per drawing, `<project-id>.pensel`: the drawing's SQLite file as it is on disk (after a checkpoint).
  `appProperties` carry the name and the content time, so the gallery on another device can list it without
  downloading it.
- One thumbnail per drawing, `<project-id>.png`, so a new device shows the gallery at once.
- A deleted drawing keeps its remote file name, but its content is removed and `appProperties.deleted` holds the
  time, so other devices delete their copy too (instead of uploading it again).

## D4 – Merge: object by object, newest edit wins, deletes are kept
Uses the file format v2 from phase 7 (modification times, tombstones, ids unique across devices).
- **Objects and layers:** for each id, the side with the newer modification time wins. A tombstone wins over an
  object that was last changed before the delete; an object changed after the delete comes back.
- **A layer deleted on one device while the other drew on it:** the layer comes back if one of its strokes changed
  after the delete, so no work is lost; otherwise the strokes go with it.
- **Layer order:** taken from the side whose layer list changed last; layers only the other side has keep their
  place relative to their neighbours as far as possible.
- **Name and paper** sync with their own modification times (new meta keys). Camera, background pattern and
  active layer stay per device.
- The decision (which side wins for each key) is pure Kotlin in `:core:model` with JVM tests. Applying it copies
  rows between the two SQLite files in one transaction (`ATTACH`), so a large drawing is never decoded for sync.
- Equal times: the larger serialized row wins, so both devices pick the same and the copies converge.

## D5 – When and what
- WorkManager: a periodic job (every few hours, network required) and a one-off job a short while after a drawing
  is left or a drawing is created, renamed, duplicated or deleted.
- Per drawing, a local sync record (gallery index) holds the remote file id, the remote version last seen and the
  local content time last synced. A drawing is only uploaded or downloaded when one of them moved.
- A drawing that is open on the canvas is skipped and synced after it is closed. After a merge, its cached
  in-memory session is dropped, so reopening shows the merged drawing.

## D6 – Status
- The gallery shows the overall state (off, syncing, up to date, offline, sign in again, error) in the top bar and
  a small mark on drawings not yet uploaded.

## Open items
- Pro gate (phase 9): sync is free in this phase.
- Release signing key and Play app signing need their own Android OAuth clients (phase 9).
