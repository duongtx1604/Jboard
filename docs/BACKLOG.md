# Jboard Engineering Backlog

> Features planned for future waves **after** core typing, language accuracy (VI / EN / KO), and stability reach target parity with Samsung Keyboard & Gboard.

---

## [BACKLOG-01] Next-Gen Theme Engine v2, Multi-Theme Manager & Privacy-First Theme Store

**Status:** Deferred to post-core phase (design approved/archived from planning phase).  
**Goal:** Replace the current flat 14-key `SharedPreferences` appearance model with a strict, zero-jank 120Hz theme system inspired by **FlorisBoard (Snygg / `.flex`)**, **Fcitx5-Android**, **HeliBoard**, **Gboard**, and **Samsung Keys Cafe** while preserving Jboard's **100% Offline (`0 INTERNET`)** privacy invariant.

### Planned Scope
1. **Strict Schema & Packaging (`.jtheme`):**
   - `ThemeSpecV2` (`manifest.json` + `theme.json` + `preview.webp` + optional `bg_portrait.webp` / `bg_landscape.webp`) inside a Zip-Slip-safe ZIP archive (`<= 5 MB`).
   - Immutable `CompiledTheme` runtime snapshot (`revision: Long`) — zero JSON parsing or allocations during `onDraw()`.
2. **Zero-Jank 120Hz Custom Wallpaper Pipeline (`BackgroundBaker`):**
   - Async single-thread background baking (`BitmapFactory` + `CENTER_CROP` + `dimPercent` + rounded corners) to exact viewport `(w × h)` using `RGB_565` when opaque (~1.5 MB vs current 10.2 MB `1600×1600 ARGB_8888`).
   - Bounded 2-slot LRU cache (active Portrait + active Landscape) paired with `gridCacheBitmap` (`< 1ms` draw).
3. **Multi-Theme Library & Auto Day/Night Pairing (`ThemeRepository` & `ThemeGalleryScreen`):**
   - Unlimited saved themes in `filesDir/themes/<id>/` + 12–16 curated built-in themes (Classic Light/Dark, OLED Pure Black, Material You, Catppuccin Mocha/Latte, Nord, Rosé Pine, Tokyo Night, Dracula, Sakura Glass, Forest Minimal).
   - Separate Light & Dark theme bindings for automatic system day/night switching.
   - Automatic migration of existing `AppearanceStore` + `KeyboardBackgrounds` into `"My Custom Theme"`.
4. **Custom Photo Theme Creator (`PhotoThemeCreatorSheet`):**
   - Pinned live keyboard preview with portrait/landscape crop, dim slider, key opacity, key border/glass toggle, and automatic text contrast.
5. **Privacy-First Theme Store (Phase 2):**
   - Keep Jboard IME **100% Offline (0 `INTERNET` permission)**.
   - Host a static GitHub Pages Theme Store & Web Theme Designer where users download `.jtheme` packs and install them into Jboard in 1 tap via `ACTION_VIEW` / SAF.
