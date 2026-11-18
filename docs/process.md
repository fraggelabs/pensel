# Arbetsprocess

1. **En gren och en PR per fas** (eller per delsteg om fasen är stor). Grennamn: `fas-<n>/<kort-beskrivning>`, t.ex. `fas-1b/ink-spike`. Övriga ändringar: `fix/…`, `ci/…`, `docs/…`.
2. **CI** (`.github/workflows/ci.yml`) kör på varje PR: `assembleDebug`, `test` och `lintDebug`. Debug-APK:n och rapporterna sparas som artefakter i 14 dagar.
3. **PR-beskrivningen är fasrapporten** enligt mallen: implementerat / automattestat / verifierat på emulator / verifierat på Tab S9+ / ej verifierat. Testresultat redovisas bara om de faktiskt körts.
4. **Merge** sker först när CI är grön och ägaren har testat och godkänt. Squash merge, så att `main` får en commit per PR. Grenen raderas efter merge.
5. **`main`** tar inte emot direkta pushar; allt går via PR.

CI täcker inte ritkänsla, S Pen, latens eller prestanda – det verifieras manuellt på Galaxy Tab S9+ och redovisas i PR:en.
