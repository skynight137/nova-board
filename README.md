# NovaBoard

NovaBoard is a SwiftKey-inspired custom Android keyboard (IME) built with
Kotlin and native Android Views. It provides a full keyboard, suggestion strip,
clipboard history, emoji, hotkeys, themes, cursor controls, and on-device voice
input without a third-party keyboard SDK.

## Project stack

- **Platform:** Android application targeting API 26+
- **Language and build:** Kotlin with Gradle Kotlin DSL
- **UI:** Native Android Views with view binding
- **Application IDs:** `com.novaboard.ime` and debug ID
  `com.novaboard.ime.debug`
- **Input service:** `NovaBoardService` implements Android's input method
  service and owns keyboard state
- **Settings:** `MainActivity` exposes keyboard enable and input-method switch
  actions
- **Updates:** Manual APK installation from GitHub Releases
- **Testing:** JVM tests under `android/src/test/java`
- **Dependency source of truth:** `gradle/libs.versions.toml`
- **Build configuration:** `settings.gradle.kts` and `android/build.gradle.kts`

## Project structure

```text
NovaBoard/
├── android/
│   ├── src/main/
│   │   ├── AndroidManifest.xml
│   │   ├── java/com/novaboard/ime/
│   │   │   ├── NovaBoardService.kt
│   │   │   ├── settings/MainActivity.kt
│   │   │   ├── view/KeyboardView.kt
│   │   │   ├── model/KeyboardModel.kt
│   │   │   └── clipboard, emoji, hotkeys, suggestion, and theme packages
│   │   └── res/
│   │       ├── drawable*/
│   │       ├── layout/
│   │       ├── mipmap*/
│   │       ├── values/
│   │       └── xml/method.xml
│   ├── gradle.properties
│   ├── build.gradle.kts
│   └── proguard-rules.pro
├── .github/
├── docs/
├── gradle/libs.versions.toml
├── scripts/
├── build.gradle.kts
├── settings.gradle.kts
├── package.json
└── README.md
```


## Features

- SwiftKey-inspired toolbar and keycap styling with a prediction bar always visible directly
  above the number row
- Expandable tools row: the up chevron opens clipboard, hotkeys,
  voice, GIF, and the overflow (three-dot) menu above the prediction bar; the
  down chevron collapses it without hiding predictions
- Suggestions and next-word prediction
- QWERTY, number, symbol, and cursor-arrow layouts
- Per-touch key previews: pressing multiple keys in parallel displays a preview
  for every pressed character instead of replacing earlier previews
- Multi-touch letter input for pressing more than one key together
- Clipboard history for text and image references with pinning and deletion
- Case-insensitive clipboard search with a no-results state; an empty search
  restores the complete history
- Clipboard stays open after paste so history, search, and pin controls remain
  available
- Scrollable, compact emoji picker with padded, uncropped emoji cells
- KLIPY-powered GIF panel opened from the toolbar or tools menu, with trending
  GIFs, keyword search, direct rich-content insertion into compatible editors,
  and direct-link fallback for editors that reject rich content
- System, light, and dark themes
- Voice typing through Android's on-device `SpeechRecognizer`
- Settings actions to enable NovaBoard and switch the active input method
- Exportable diagnostic report with bounded device, app, and application-log
  information for development support

## Try it

1. Launch the app once to open the settings screen.
2. Tap **Enable NovaBoard** and turn NovaBoard on in Android's keyboard list.
3. Tap **Switch input method**, or long-press the space bar in a text field.
4. Choose NovaBoard and type in any text field.

## Known gaps

- Cut/copy/paste/select-all actions are reserved for the tools-row expansion.
- In Type-Null editors such as Termux, deletion travels as KEYCODE_DEL key
  events, and Enter is sent as a KEYCODE_ENTER key event (terminals ignore
  committed text). Quick delete removes one word at a time, splitting on spaces
  and `/` so URLs delete segment by segment; when the editor withholds its buffer
  it falls back to `getSurroundingText` and then a bounded DEL burst, which may
  remove more than one word in true terminals.
- Image clipboard paste depends on the target editor accepting Android
  `InputContentInfo`; unsupported editors show a clear message.
- GIF insertion uses Android rich content when supported and pastes the GIF URL
  when the target editor rejects rich content. Conversation and prompt fields
  use the URL path directly to avoid editor lifecycle incompatibilities.
- The suggestion dictionary is a small seed list intended to be replaceable by
  a larger frequency list or on-device language model.
- The launcher icon is a placeholder vector monogram.

## Permissions and privacy

NovaBoard uses microphone access for voice typing and vibration for keyboard
feedback. It is an Android input method and does not request an accessibility
service or send keyboard content to a server. Clipboard history and preferences
remain on-device.

## Requirements

For users:

- Android 8.0 or newer (API 26+).

For development:

- JDK 24
- Android SDK platform 37
- Android SDK Build Tools
- Node.js and npm for release tooling

## Build and run

```bash
source "$HOME/env.sh"
./gradlew :android:assembleDebug
```

The debug APK is written to:

```text
android/build/outputs/apk/debug/NovaBoard-debug.apk
```

The debug application ID is `com.novaboard.ime.debug`.

## Verification

For source-only changes:

```bash
source "$HOME/env.sh"
./gradlew :android:testDebugUnitTest
```

For resource, dependency, or packaging changes:

```bash
./gradlew :android:assembleDebug
```

## Releases

Releases use Conventional Commits and semantic-release:

```text
dev  ──> prerelease (automatic push or manual dispatch)
main ──> stable release (automatic push or manual dispatch)
```

The pipeline calculates the next version, updates `android/gradle.properties`,
builds and signs `NovaBoard-<version>.apk`, and publishes the APK and detached
signature to GitHub. The release page is opened manually from the app; there is
no automatic updater.

See [docs/releasing.md](docs/releasing.md) for signing and release details.
The release workflow serializes publication. A `dev` run publishes a
semantic-release prerelease; a `main` run publishes a stable release.

## Contributing

Development happens on the `dev` branch. Keep commits focused, use Conventional
Commit messages, and include verification details in pull requests. See
[CONTRIBUTING.md](CONTRIBUTING.md).

## License

See [LICENSE](LICENSE).