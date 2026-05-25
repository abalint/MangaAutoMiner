# Manga Auto Miner

Android bridge app that automates [manga → Anki] mining. The user pastes content (and optionally an image) from their manga reader; the app creates a card in their chosen AnkiDroid deck.

---

## Current status (MVP)

Single-module Android app, Kotlin + Jetpack Compose, min SDK 26 / target 34.

### Implemented

- **AnkiDroid integration via ContentProvider** (`com.ichi2.anki.flashcards`)
  - Lists decks and note types (models)
  - Inserts notes with field values
  - Copies images into AnkiDroid's media store and embeds them as `<img src="…">`
  - Runtime permission flow for `READ_WRITE_DATABASE`
- **Main screen**
  - Paste JSON into a multiline text field
  - Pick an image with the system photo picker (preview shown)
  - "Add to Anki" submit button with success/failure feedback
- **Settings screen**
  - Deck picker (dropdown, sourced from AnkiDroid)
  - Note type picker (dropdown, sourced from AnkiDroid)
  - Field mapping: for each Anki field on the chosen note type, enter the JSON key to pull the value from
  - Image target field selector: designates which field receives the pasted image
- **Persistence:** DataStore for deck id, model id, field mapping, image field, OpenAI model, extraction prompt, cached model list. API key in EncryptedSharedPreferences.
- **AI extraction (OpenAI)**
  - API key stored in EncryptedSharedPreferences (AES256-GCM, Android Keystore-backed master key)
  - Model picker sourced from `GET /v1/models`, cached locally, refreshed only via a manual button
  - "Extract & add with AI" button on the main screen: image → `chat/completions` with Structured Outputs (`response_format=json_schema`, `strict=true`) → auto-submit through the same Anki path
  - Editable extraction prompt with a sensible default

### Project layout

```
app/src/main/
  AndroidManifest.xml
  res/values/{strings,themes}.xml
  java/com/mangaautominer/
    MainActivity.kt                    permission + nav host
    MainViewModel.kt                   state, submit + submitFromImage logic
    ai/OpenAiClient.kt                 listModels + structured-output extraction
    anki/FlashCardsContract.kt         hardcoded ContentProvider constants
    anki/AnkiClient.kt                 list decks/models, addImage, addNote
    data/SettingsRepository.kt         DataStore-backed settings
    data/SecureKeyStore.kt             EncryptedSharedPreferences for the API key
    ui/MainScreen.kt
    ui/SettingsScreen.kt
    ui/theme/Theme.kt
```

### How to build / run

1. Open the project directory in Android Studio (it will generate the Gradle wrapper), or run `gradle wrapper` locally with Gradle 8.7+.
2. Install AnkiDroid on the target device or emulator and create at least one deck + note type.
3. Build & run; grant the AnkiDroid permission prompt on first launch.

### Known MVP limitations

- Only top-level JSON keys are read (no dot-path / nested support).
- No preview-before-save step — submit writes directly to the deck.
- No tag input.
- Errors are shown inline only; no toasts or retry.
- Field mapping requires manual entry of JSON keys (no auto-detect from a sample payload).

---

## Future state

### Near-term

- **Card preview** before commit: show the rendered fields and let the user edit or cancel.
- **Auto-detect JSON keys**: paste a sample JSON in Settings, app suggests a field mapping based on key names.
- **Per-field prompts / hints**: let the user attach a short instruction to individual mapped JSON keys so the model knows what each one is.
- **Alternate AI providers** beyond OpenAI (Anthropic, local OCR + small LLM, etc.) behind the same `extractFields` interface.

### Mid-term

- **Nested JSON path support** (e.g., `definitions[0].gloss`) in field mapping.
- **Tags**: a JSON key (or constant) that populates Anki tags.
- **Multiple profiles**: different deck/model/mapping combos for different manga or card types, with a quick switcher on the main screen.
- **History / undo**: list of recently created cards with a link out to AnkiDroid and a "delete last" action.

### Long-term

- **Direct integration with manga readers** (share intent / deep link) if a reader the user actually uses supports it.
- **Audio attachment** (TTS or pronunciation lookup) per card.
- **Sentence enrichment**: definition lookup, frequency data, pitch accent — populated automatically into mapped fields.
- **Sync across devices** for settings/profiles.

---

## Design notes

- The app talks to AnkiDroid via the **raw ContentProvider**, not the `com.ichi2.anki:api` helper library — the helper is only distributed through JitPack as part of the full Anki-Android repo, which is heavy. The contract is small enough to hardcode (`anki/FlashCardsContract.kt`).
- Field values inside Anki's `flds` column are joined by the unit separator (``), not commas or pipes.
- The app calls `grantUriPermission("com.ichi2.anki", imageUri, FLAG_GRANT_READ_URI_PERMISSION)` before inserting into `/media`, so AnkiDroid can read photo-picker URIs.
- The OpenAI flow ends by handing the extracted JSON back into the existing `MainViewModel.submit()` path so all the AnkiDroid logic (media upload, field assembly, note insert) is shared with the manual-paste flow — there is exactly one place where cards get written.
- The Structured Outputs schema is built dynamically from `AppSettings.fieldMapping.values` (the JSON keys the user has typed). The image-target field is excluded because its mapping value is blank.
