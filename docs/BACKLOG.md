# Jboard Engineering Backlog

> Features planned for future waves **after** core typing, language accuracy (VI / EN / KO), and stability reach target parity with Samsung Keyboard & Gboard.

---

## [BACKLOG-01] In-App Theme Store (fully bundled) & Multi-Theme Library

**Status:** In progress. The in-app store and two base themes (Samsung Style, Gboard Style) are built; see "Done". Colour and picture themes have not started.  
**Goal:** A theme store screen inside Jboard with every theme shipped in the APK. Browsing, previewing and applying never touch the network.

### Decisions
- **Bundled, not downloaded.** A larger APK is accepted in exchange for **0 `INTERNET`**. New store themes arrive with app updates.
- **No web store or Web Theme Designer.** This replaces the earlier GitHub Pages plan.
- **Size budget (proposed):** at most +40 MB over the 36 MB v2.3.7 release APK, enforced by a build check.

### Done (2026-12-23)
- `KeyboardModel`: a keyboard's shape (sizes, corners, icons, labels, symbol pages, key popup, tool row). `SAMSUNG` and `GBOARD` were measured from the real keyboards on an S20+.
- `ThemeCatalog` + `assets/themes/catalog.json`: a theme is a model plus light and dark colours. A new colour theme is a new JSON entry, no code.
- `ThemeLibrary`: applies a theme, keeps the user's own settings and brings them back with Jboard, one-step undo.
- `ThemeStoreSheet` (Look & Size → Theme Store): previews drawn by the real keyboard views, light / dark, Apply, Undo.
- Not measured from the originals: landscape, tablets, Gboard's number row, Samsung without its number row, and Search / Go / Send on the Return key.

### Phase 0: Fix the current theme code
- `ThemeFile.import` merges the current per-key styles into the loaded theme, so one theme leaks into the next. Applying a theme must replace them.
- `ThemeFile` omits background pictures, background dim and key pictures.
- `FullBackupManager` saves the background dim but not the pictures.
- Loading a theme file reads it whole with no size cap.
- Decode background pictures off the main thread, cropped to the keyboard size.

### Phase 1: Theme model and library
- Versioned `ThemeSpecV2`: light and dark colours, glass, key styles, optional background and dim.
- `ThemeRepository` over two sources: read-only store themes in `assets/themes/<id>/`, and the user's themes in `filesDir/themes/<id>/`.
- Migrate the current look (`AppearanceStore` + `KeyboardBackgrounds`) to "My Theme" without changing how it looks.
- Save, rename, duplicate, delete, and separate day / night themes. Editing a store theme creates a copy.

### Phase 2: In-app store, colour themes
- `ThemeStoreScreen`: Featured, categories, search, Favourites, My Themes.
- Theme page: live keyboard preview in light and dark, then **Apply**, **Use for Day / Night**, **Customize**. Undo after applying.
- Grid thumbnails are generated from the real keyboard renderer at build time, never drawn by hand.
- Launch set: about 30 colour themes, including the current presets.

### Phase 3: Picture themes and photo creator
- About 60 picture themes. One WebP master each (about 1440 px wide) with a focal point, cropped for portrait and landscape.
- `PhotoThemeCreatorSheet`: crop, dim, key opacity, automatic text contrast.
- Every bundled picture must be original or licensed for redistribution, with its source and licence recorded in `THIRD_PARTY_NOTICES.md`.

### Phase 4: Sharing (optional)
- Export / import `.jtheme` (ZIP, at most 5 MB) through the file picker and share sheet, with Zip-Slip, entry count, unpacked size and image dimension limits.

### Acceptance gates
- The manifest guard still passes with no network permission.
- Tests load every bundled theme and check its schema, text contrast, files and licence entry.
- Applying A then B gives the same result as applying B alone.
- Typing latency and memory are measured on device before and after with a picture theme active.
