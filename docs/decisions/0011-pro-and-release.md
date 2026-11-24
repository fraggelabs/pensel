# 0011 – Pensel Pro and release preparation

Phase 9. Status: implemented; the purchase itself is verified only once the app is on a Play testing track.

## D1 – One purchase, no subscription
- Pensel Pro is one non-consumable in-app product, `pensel_pro`, bought once through Google Play. No subscription:
  a sketching app is a tool, and nothing Pro does costs Pensel money per month (sync uses the user's own Drive).
- The price is set in Play Console, not in code; the sheet shows Play's localised price.
- Everything that existed before phase 9 stays free: drawing, layers, export, themes, Material You colours.

## D2 – What Pro unlocks
- **Google Drive sync** (decision 0010). Turning sync on opens the Pro sheet while Pro is locked. Losing Pro (a
  refund) pauses sync without forgetting that the user wanted it; buying again resumes it. Drawings already in Drive
  stay there.
- **Six accent colours**: indigo, petrol, forest, violet, amber, graphite (planned in decision 0009). Each is a full
  set of primary roles in light and dark theme, checked like turquoise: the accent has at least 3:1 against the
  panels (`#F0F0F2` light, `#221F1D` dark) and its text at least 4.5:1. Amber keeps dark text in both themes; in light
  theme `#B67E00` is the lightest amber that passes both checks. A chosen Pro accent shows as turquoise while Pro is
  locked and comes back with Pro.
- The accent picker is a row of swatches in the ⋯ panel and in the gallery's theme panel. Both show the same
  `ThemeSettings` (theme, colours, accent as choice groups); in the gallery the theme button grows into that panel
  like the canvas toolbar's buttons (`ExpandingToolButton`), instead of the plain dropdown menu it was. The
  sync button does the same: a fixed-width panel with status, account and actions ("Sync now" keeps it open), and so does sort (a choice group: Edited / Created / Name). All three gallery
  buttons now work like the canvas toolbar. While Material You colours
  are in use (they bring their own accent) the swatches stay visible but greyed out (38 % opacity), so the choice is not
  hidden; tapping one switches back to Pensel's colours with that accent. Locked swatches show a lock; TalkBack reads
  "…, requires Pensel Pro". No explanatory text under the colour choices: panels and menus keep their size whatever
  is picked.

## D3 – Purchase handling (`:core:billing`, `ProManager`)
- Play Billing Library 9.1 (`billing-ktx`), with pending one-time purchases enabled and automatic service reconnection.
- Purchases are acknowledged at once (Play refunds unacknowledged purchases after three days).
- The last answer is cached in settings (`pro_owned`), so Pro is unlocked offline and from the first frame. Only a
  full purchase query that lacks Pro locks it again; errors and partial updates never do (`ProEntitlement`, tested).
- No server-side verification: Pensel has no backend. The risk (a patched APK unlocking Pro locally) is accepted for
  a one-time purchase of this size; nothing a cracked copy gets costs Pensel anything.
- Debug builds have a developer switch in the Pro sheet that unlocks Pro without buying, so the Pro features can be
  tried before the app is on Play. Release builds ignore it (`developerBuild = BuildConfig.DEBUG`).

## D4 – Release signing
- Play App Signing holds the app signing key; Pensel signs uploads with an **upload key** (RSA 4096, alias
  `pensel-upload`) kept outside the repository. `keystore.properties` in the project root points at it; both are
  git-ignored. Without the file (CI) release builds are unsigned.
- Upload key SHA-1: `82:16:C1:73:5A:3A:E9:3D:30:12:96:B3:D0:90:A4:C6:DA:8E:5E:7A`.
- Drive sign-in matches the app by package and signing certificate, so release needs its own Android OAuth clients:
  one for the Play app signing key (from Play Console → App integrity) and one for the upload key.
- Version 0.9.0 (code 1) for the first internal test.

## Open
- Store listing (texts, screenshots, feature graphic), privacy policy URL (needed for the Drive scope in production)
  and the Data safety form – see `docs/setup/google-play.md`.
- Verify a real purchase, a refund and "Restore purchase" with a licence tester on the internal track.
