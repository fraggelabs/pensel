# Google Cloud-projekt för Drive-synk (fas 8)

Pensel synkar ritningarna till den **dolda appmappen** i användarens Google Drive (behörigheten `drive.appdata`).
Appen ser bara sina egna filer där. Användaren ser inte mappen bland sina vanliga filer, och appen kommer inte åt
något annat i Drive. Behörigheten räknas inte som känslig, så Google kräver ingen säkerhetsgranskning.

Appen frågar efter behörigheten med Googles `AuthorizationClient`. Den matchar appen mot projektet via
**paketnamn och signaturens SHA-1**. Därför finns inget client-id och ingen hemlighet i koden, och du behöver inte
skicka något till Claude.

Konsolens menyer byter ibland namn. Om något heter lite annorlunda, leta efter motsvarande sida.

## 1. Skapa projektet
1. Gå till <https://console.cloud.google.com/> och logga in med ditt Google-konto.
2. Öppna projektväljaren högst upp och välj **Nytt projekt**.
3. Döp projektet till **Pensel**. Organisation får vara "Ingen organisation". Välj **Skapa**.
4. Kontrollera att projektet Pensel är valt i projektväljaren.

## 2. Aktivera Drive API
1. Gå till **API:er och tjänster → Bibliotek** (APIs & Services → Library).
2. Sök efter **Google Drive API**, öppna den och välj **Aktivera**.

## 3. Google Auth Platform (samtyckesskärmen)
1. Gå till **Google Auth Platform** (tidigare "OAuth consent screen") och välj **Kom igång**.
2. Under **Varumärke** (Branding) anger du:
   - appnamn: **Pensel**
   - e-post för användarsupport: din adress
3. Under **Målgrupp** (Audience) väljer du **Extern**.
4. Ange din e-post som kontaktadress, godkänn villkoren och välj **Skapa**.
5. Låt publiceringsstatus stå kvar på **Testning**.
6. Under **Målgrupp → Testanvändare** lägger du till de Google-konton du ska testa med, till exempel ditt eget.

I testläget gäller två begränsningar:
- Bara testanvändarna kan ge appen behörighet.
- Googles godkännande går ut efter 7 dagar. Då frågar appen igen.

Inför släppet (fas 9) byter du till **I produktion**. För `drive.appdata` krävs ingen säkerhetsgranskning, bara en
kontroll av varumärket med logotyp, integritetspolicy och domän.

## 4. Behörighet
1. Gå till **Dataåtkomst** (Data access) och välj **Lägg till eller ta bort behörigheter**.
2. Kryssa i `https://www.googleapis.com/auth/drive.appdata`. Hittar du den inte i listan, klistra in adressen under
   "Lägg till behörigheter manuellt".
3. Välj **Uppdatera** och sedan **Spara**.

## 5. Android-klient
1. Gå till **Klienter** (Clients) och välj **Skapa klient**.
2. Välj typen **Android**.
3. Fyll i:
   - **Namn:** `Pensel debug`
   - **Paketnamn:** `app.pensel`
   - **SHA-1:**
     ```
     90:D2:6B:FB:82:47:DE:3F:58:66:7D:D9:09:22:C3:7C:9B:EF:30:C2
     ```
     Det här är debugnyckeln på den här datorn (`%USERPROFILE%\.android\debug.keystore`).
4. Välj **Skapa**. Du behöver inte ladda ner något.

Senare (fas 9) kommer fler klienter att behövas:
- en Android-klient per signaturnyckel, det vill säga släppnyckeln eller Play-signeringsnyckeln från Play Console
- en egen klient om paketnamnet byts

Benchmark- och profiling-byggena har andra paketnamn och synkar inte.

## 6. Klart
Säg till Claude att projektet är skapat. Inga nycklar eller id:n behövs.

Om appen senare säger att behörigheten nekades eller att klienten saknas, kontrollera i tur och ordning:
1. paketnamnet
2. SHA-1
3. att ditt konto finns bland testanvändarna
4. att Drive API är aktiverat

Ändringar i konsolen kan ta några minuter att slå igenom.
