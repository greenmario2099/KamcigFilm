# Kamcig Film

A film camera app for Android phones that give apps RAW pictures, built and measured on the Galaxy S23 Ultra and the Galaxy S22 (Exynos). It develops RAW photos the way film does, with real grain, halation and film curves, in about a quarter of a second. Every film is calculated from physical properties, and you can make your own with up to six layers. Private project.

| Where | What |
|---|---|
| `NOTES.md` | **Read this first:** current state, next steps, rules and traps |
| `DECISIONS.md` | Every function, what else was possible and why it is the way it is |
| `FEATURES.md`, `PLAN.md`, `PLAN_FILTERS.md` | What the app can do, and the plans |
| `engine/` | The photo engine: C and Vulkan (`host/`, `shaders/`), film data (`film/`, `data/`), finished films and shaders (`assets/`), tests (`tests/`) |
| `android/` | The app: Kotlin, Compose, Camera2 |
| `results/evidence/` | The measurements behind the decisions |

## Build

Needs the Android SDK with NDK 28.2.13676358, JDK 17, Python with NumPy and Pillow, and Cygwin gcc for the tests on the PC. Create `android/local.properties` with the line `sdk.dir=...`.

```bash
cd android && bash build.sh :app:testDebugUnitTest :app:assembleRelease   # the app
bash engine/build.sh && bash engine/tests/all.sh new                      # engine and its tests
```

The app is signed with `~/.android/debug.keystore` of the PC it was made on. **Keep a copy of that file:** an app signed with another key cannot be installed over this one, and uninstalling deletes the originals stored in it.

## Not in here

- Personal photos and phone recordings (`testdata/from_*`) and the two comparison pictures made from them.
- The public test photos (`testdata/`), because of their size. The engine tests need them, the app does not. The sky photos are from the HDR+ dataset, see `testdata/sky/SOURCE.txt`.
- Pictures that the tests make again, and finished APKs. From 0.6.1 on every version has a tag.

Film data in `engine/data/spektrafilm` is by Andrea Volpato, CC BY-SA 4.0 (licence beside it); the Vision3 500T curves were read from Kodak's data sheet.
