# Google Play: appen, Pro-köpet och internt test

Engångsuppsättning för att kunna testa köpet av Pensel Pro på riktigt (beslut 0011). Ta det i ordning.

## 1. Skapa appen
1. Play Console → **Skapa app**.
2. Namn **Pensel**, standardspråk svenska, **App**, **Kostnadsfri** (köpet sker i appen), godkänn villkoren.

## 2. Ladda upp ett första bygge till internt test
Play låter dig inte skapa en produkt i appen förrän ett bygge med faktureringsbehörighet är uppladdat.
1. **Testa och släpp → Testning → Internt test → Skapa ny version**.
2. Godkänn **Play App Signing** (Google håller appnyckeln, du laddar upp med uppladdningsnyckeln).
3. Ladda upp `app/build/outputs/bundle/release/app-release.aab` (Claude bygger den med `./gradlew :app:bundleRelease`).
4. Versionsnamn och anteckningar fylls i automatiskt; spara och **Lansera internt test**.
5. Under **Testare**: skapa en e-postlista med ditt eget Google-konto och kopiera **länken för att gå med**.
   Öppna länken på plattan och godkänn.

## 3. Licenstestare (köp utan att betala)
Play Console → **Inställningar** (på kontonivå, inte appen) → **Licenstestning** → lägg till ditt Google-konto,
svar **RESPOND_NORMALLY**. Då dras inga pengar och köpet kan återkallas.

## 4. Skapa Pro-produkten
1. Appen → **Tjäna pengar → Produkter → Produkter i appen → Skapa produkt**.
2. **Produkt-id: `pensel_pro`** (exakt så – koden letar efter det id:t; det går inte att ändra efteråt).
3. Namn "Pensel Pro", beskrivning "Synk med Google Drive och sex accentfärger." Pris enligt ditt val.
4. **Aktivera** produkten.

## 5. Google-inloggning för releasebygget
Drive-synken känner igen appen på paket + signeringscertifikat, så det signerade bygget behöver egna klienter i
Google Cloud-projektet (samma som för debug, se `google-drive.md`):
1. Play Console → **Testa och släpp → Appintegritet → Appsignering**: kopiera **SHA-1 för appsigneringsnyckeln**.
2. Google Cloud → **Google Auth Platform → Clients → Create client → Android**, paket `app.pensel`, den SHA-1:n.
3. Gör en till med uppladdningsnyckelns SHA-1: `82:16:C1:73:5A:3A:E9:3D:30:12:96:B3:D0:90:A4:C6:DA:8E:5E:7A`.

## 6. Säg till Claude
Då installeras appen från Play på plattan (via testlänken) och köp, återställning och synk testas.

## Inför publicering (senare)
- **Integritetspolicy** (URL) – krävs för Drive-behörigheten och för Play.
- **Datasäkerhet**: Pensel samlar inte in data; ritningar synkas till användarens egen Drive.
- Butiksinformation: kort och lång beskrivning, ikon 512×512, funktionsgrafik 1024×500, skärmbilder (telefon och
  surfplatta).
- Google Auth Platform → **Audience → Publish app** (byt från Testing till In production).

## Uppladdningsnyckeln
`C:\Users\andre\Documents\pensel-nycklar\` innehåller `pensel-upload.jks` och `keystore.properties` (lösenordet).
**Säkerhetskopiera mappen** (t.ex. en lösenordshanterare eller ett krypterat USB-minne). Tappas den bort går det att
be Google byta uppladdningsnyckel, men det tar tid. Den ska aldrig in i git.
