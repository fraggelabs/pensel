# Släppa nya versioner för GitHub Releases & Obtainium

Pensel distribueras direkt via **GitHub Releases** och installeras/uppdateras automatiskt via **Obtainium** (beslut 0013).

## 1. Släppa en ny version
1. Höj `versionCode` (heltal) och `versionName` (t.ex. `"1.1.0"`) i `app/build.gradle.kts` på en ny gren, öppna PR och merga till `main` när CI är grön.
2. Tagga `main` med exakt samma version (med prefixet `v`) och pusha taggen:
   ```powershell
   git checkout main
   git pull --ff-only
   git tag -a v1.1.0 -m "Pensel 1.1.0"
   git push origin v1.1.0
   ```
3. GitHub Actions (`.github/workflows/release.yml`) kör då automatiskt:
   - Kontrollerar att taggen matchar `versionName` i `app/build.gradle.kts`
   - Kör `test` och `lintDebug`
   - Bygger och signerar `pensel-v1.1.0.apk` med nyckeln i GitHub Actions Secrets
   - Verifierar signaturen med `apksigner verify` och skapar `pensel-v1.1.0.apk.sha256`
   - Publicerar GitHub Release `v1.1.0` med autogenererade release notes
4. Obtainium upptäcker den nya releasen automatiskt och erbjuder en sömlös uppdatering på plats!

## 2. Installera via Obtainium
- Tryck på **"Get it on Obtainium"**-knappen i `README.md` på mobilen eller surfplattan, eller lägg till `https://github.com/fraggelabs/pensel` manuellt i Obtainium.
- **Viktigt första gången om du har debug-bygget installerat:** Debug-appen (`app.pensel`) är signerad med debugnyckeln. Exportera eventuella ritningar via *Importera och säkerhetskopiera → Säkerhetskopiera alla (`.zip`)*, avinstallera debug-appen, installera via Obtainium och återställ din `.zip`-backup. Alla framtida uppdateringar via Obtainium uppgraderas därefter direkt utan avinstallation.

## 3. Valfritt: Lägg till i Obtainiums appkatalog
Om du vill att användare ska kunna söka fram Pensel direkt på <https://apps.obtainium.imranr.dev/> kan du skicka en PR till `ImranR98/apps.obtainium.imranr.dev` med URL `https://github.com/fraggelabs/pensel`.

## 4. Säkerhetskopiera signeringsnyckeln
Nyckeln ligger både krypterad i GitHub Actions Secrets (`SIGNING_*`) och lokalt i `C:\Users\andre\Documents\pensel-nycklar\pensel-upload.jks`. **Säkerhetskopiera mappen** (t.ex. i lösenordshanterare) — tappar man nyckeln kan användare inte längre uppgradera utan att installera om appen.
