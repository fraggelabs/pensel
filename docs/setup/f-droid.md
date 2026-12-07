# Publicera Pensel på F-Droid

Steg-för-steg-guide för att skicka in Pensel till det officiella F-Droid-arkivet (beslut 0012).

## 1. Förbered GitHub-repo:t
1. Kontrollera att git-historiken inte innehåller några nycklar eller hemligheter (`keystore.properties`, `*.jks`).
2. Merga PR:en till `main` (grön CI inkl. `:app:assembleRelease`).
3. Gör repo:t **publikt** på GitHub: `https://github.com/fraggelabs/pensel` → **Settings → Danger Zone → Change visibility → Make public**.
4. Lägg till en kort beskrivning och gärna skärmbilder under:
   - `fastlane/metadata/android/en-US/images/phoneScreenshots/` (`1.png`, `2.png`, …)
   - `fastlane/metadata/android/en-US/images/tenInchScreenshots/` (`1.png`, `2.png`, …)

## 2. Skapa en release-tagg
Skapa och pusha en git-tagg som matchar `versionName` i `app/build.gradle.kts`:
```powershell
git checkout main
git pull
git tag -a v1.0.0 -m "Pensel 1.0.0"
git push origin v1.0.0
```
Skapa gärna en GitHub Release för `v1.0.0` (valfritt, men uppskattas av F-Droid-granskare).

## 3. Skicka in till F-Droid (`fdroiddata`)
1. Skapa ett konto på <https://gitlab.com/> (om du inte redan har ett) och forka <https://gitlab.com/fdroid/fdroiddata>.
2. Skapa en ny gren i din fork och lägg till filen `metadata/app.pensel.yml` med innehållet nedan.
3. Öppna en **Merge Request** mot `fdroid/fdroiddata` (följ mallen för *New App*). F-Droids CI kör då automatiskt `fdroid lint`, `fdroid scanner` och ett fullständigt bygge från källkod.

### Utkast till `metadata/app.pensel.yml`
```yaml
Categories:
  - Graphics
License: GPL-3.0-or-later
AuthorName: fraggelabs
SourceCode: https://github.com/fraggelabs/pensel
IssueTracker: https://github.com/fraggelabs/pensel/issues

AutoName: Pensel

RepoType: git
Repo: https://github.com/fraggelabs/pensel.git

Builds:
  - versionName: 1.0.0
    versionCode: 1
    commit: v1.0.0
    subdir: app
    gradle:
      - yes

AutoUpdateMode: Version
UpdateCheckMode: Tags
CurrentVersion: 1.0.0
CurrentVersionCode: 1
```

## 4. Framtida uppdateringar
När appen väl är accepterad plockar F-Droid upp nya versioner automatiskt via `AutoUpdateMode: Version` + `UpdateCheckMode: Tags`:
1. Höj `versionCode` och `versionName` i `app/build.gradle.kts`.
2. Lägg till `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt` och `sv-SE/changelogs/<versionCode>.txt`.
3. Tagga `v<versionName>` på `main` och pusha taggen.
