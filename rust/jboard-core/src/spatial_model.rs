//! Asymmetric 2D Gaussian touch model, Adaptive Touch Offset EMA, and
//! Dynamic Hit-Target Resizing (Bayesian posterior).

use crate::personal_ngram::write_bytes_atomic;
use serde::{Deserialize, Serialize};
use std::collections::HashMap;
use std::fs;
use std::path::Path;
use std::time::{Duration, Instant};

/// Horizontal Gaussian spread relative to key width (`sigma_x = 0.48 * kw`).
pub const SIGMA_X_RATIO: f64 = 0.48;
/// Vertical Gaussian spread relative to key height (`sigma_y = 0.56 * kh`).
pub const SIGMA_Y_RATIO: f64 = 0.56;
/// Exponential moving average learning rate for per-key touch offset adaptation.
pub const EMA_ALPHA: f64 = 0.05;
/// Maximum allowed learned touch offset as a fraction of key width/height (`+-15%`).
pub const MAX_OFFSET_RATIO: f64 = 0.15;
/// Horizontal border threshold (`|dx| > 0.28 * kw`) before dynamic nudging is allowed.
pub const BORDER_X_RATIO: f64 = 0.28;
/// Vertical border threshold (`|dy| > 0.30 * kh`) before dynamic nudging is allowed.
pub const BORDER_Y_RATIO: f64 = 0.30;
/// Neighbor search radius relative to key width (`1.1 * kw`).
pub const NEIGHBOR_RADIUS_RATIO: f64 = 1.1;
/// Minimum language probability advantage (`P(K1|prefix) >= 4 * P(K0|prefix)`) to nudge.
pub const MIN_PROB_RATIO: f64 = 4.0;
/// Language prior weight (`lambda`) in Bayesian posterior score.
pub const BAYESIAN_LAMBDA: f64 = 1.0;
/// Probability floor to keep `ln(P)` finite.
const PROB_FLOOR: f64 = 1e-6;

/// A single key center on the keyboard grid.
#[derive(Debug, Clone, Copy)]
pub struct KeyGeometry {
    pub ch: char,
    pub cx: f64,
    pub cy: f64,
}

/// Learned per-key touch offset `(dx, dy)` in pixels.
#[derive(Debug, Clone, Copy, Default, Serialize, Deserialize, PartialEq)]
pub struct TouchOffset {
    pub dx: f64,
    pub dy: f64,
}

/// Key grid layout for a single language (`lang_code`).
#[derive(Debug, Clone, Default)]
pub struct KeyGrid {
    pub keys: Vec<KeyGeometry>,
    pub kw: f64,
    pub kh: f64,
}

#[derive(Debug, Default, Serialize, Deserialize)]
struct PersistedOffsets {
    version: u32,
    /// `lang_code` -> (`char` string -> `TouchOffset`)
    offsets: HashMap<i32, HashMap<String, TouchOffset>>,
}

/// Spatial touch model supporting multiple keyboard languages.
#[derive(Debug, Default)]
pub struct SpatialModel {
    grids: HashMap<i32, KeyGrid>,
    offsets: HashMap<i32, HashMap<char, TouchOffset>>,
    dirty: bool,
    dirty_ops: u32,
    last_persist: Option<Instant>,
}

impl SpatialModel {
    /// Creates an empty `SpatialModel`.
    pub fn new() -> Self {
        Self::default()
    }

    #[inline]
    pub(crate) fn is_dirty(&self) -> bool {
        self.dirty
    }

    #[inline]
    pub(crate) fn mark_dirty(&mut self) {
        if !self.dirty && self.last_persist.is_none() {
            self.last_persist = Some(Instant::now());
        }
        self.dirty = true;
        self.dirty_ops = self.dirty_ops.saturating_add(1);
    }

    #[inline]
    pub(crate) fn should_debounce_flush(&self, max_ops: u32, min_interval: Duration) -> bool {
        self.dirty
            && (self.dirty_ops >= max_ops
                || self
                    .last_persist
                    .map(|t| t.elapsed() >= min_interval)
                    .unwrap_or(false))
    }

    #[inline]
    pub(crate) fn mark_persisted(&mut self) {
        self.dirty = false;
        self.dirty_ops = 0;
        self.last_persist = Some(Instant::now());
    }

    /// Replaces the key geometry grid for `lang_code` while preserving learned touch offsets.
    pub fn update_key_grid(
        &mut self,
        lang_code: i32,
        chars: &[char],
        cx: &[f32],
        cy: &[f32],
        kw: f32,
        kh: f32,
    ) {
        let len = chars.len().min(cx.len()).min(cy.len());
        let mut keys = Vec::with_capacity(len);
        for i in 0..len {
            keys.push(KeyGeometry {
                ch: chars[i],
                cx: cx[i] as f64,
                cy: cy[i] as f64,
            });
        }
        self.grids.insert(
            lang_code,
            KeyGrid {
                keys,
                kw: (kw as f64).max(1.0),
                kh: (kh as f64).max(1.0),
            },
        );
    }

    /// Returns the learned offset for `(lang_code, ch)`, defaulting to `(0.0, 0.0)`.
    #[inline]
    pub fn get_offset(&self, lang_code: i32, ch: char) -> TouchOffset {
        self.offsets
            .get(&lang_code)
            .and_then(|m| m.get(&ch.to_lowercase().next().unwrap_or(ch)))
            .copied()
            .unwrap_or_default()
    }

    /// Computes asymmetric 2D Mahalanobis squared distance `d_M^2(touch, key)`.
    #[inline]
    pub fn mahalanobis_sq(
        &self,
        lang_code: i32,
        key: &KeyGeometry,
        x: f64,
        y: f64,
        kw: f64,
        kh: f64,
    ) -> f64 {
        let off = self.get_offset(lang_code, key.ch);
        let sx = (SIGMA_X_RATIO * kw).max(1e-3);
        let sy = (SIGMA_Y_RATIO * kh).max(1e-3);
        let dx = x - (key.cx + off.dx);
        let dy = y - (key.cy + off.dy);
        (dx * dx) / (sx * sx) + (dy * dy) / (sy * sy)
    }

    /// Resolves a touch `(x, y)` to a key character using 2D Gaussian distance and,
    /// when `dynamic_enabled` is true and `prefix` is non-empty, Bayesian Dynamic Hit-Target Resizing.
    ///
    /// `next_char_prob` maps a candidate character to its language probability `P(ch | prefix)`.
    pub fn resolve_touch<F>(
        &self,
        lang_code: i32,
        prefix: &str,
        x: f64,
        y: f64,
        dynamic_enabled: bool,
        next_char_prob: F,
    ) -> Option<char>
    where
        F: Fn(char) -> f64,
    {
        if !x.is_finite() || !y.is_finite() {
            return None;
        }
        let grid = self.grids.get(&lang_code)?;
        if grid.keys.is_empty() {
            return None;
        }

        // 1. Find primary key K0 with minimum Mahalanobis squared distance.
        let mut best_idx = 0usize;
        let mut best_d2 = f64::INFINITY;
        for (i, key) in grid.keys.iter().enumerate() {
            let d2 = self.mahalanobis_sq(lang_code, key, x, y, grid.kw, grid.kh);
            if d2 < best_d2 {
                best_d2 = d2;
                best_idx = i;
            }
        }
        if !best_d2.is_finite() {
            return None;
        }

        let k0 = &grid.keys[best_idx];
        if !dynamic_enabled || prefix.is_empty() {
            return Some(k0.ch);
        }

        // 2. Anti-miscorrection border guard: never nudge clear center hits.
        let off0 = self.get_offset(lang_code, k0.ch);
        let abs_dx = (x - (k0.cx + off0.dx)).abs();
        let abs_dy = (y - (k0.cy + off0.dy)).abs();
        if abs_dx <= BORDER_X_RATIO * grid.kw && abs_dy <= BORDER_Y_RATIO * grid.kh {
            return Some(k0.ch);
        }

        // 3. Bayesian posterior over K0 and neighbors within 1.1 * kw.
        let p0 = next_char_prob(k0.ch).max(PROB_FLOOR);
        let score0 = -0.5 * best_d2 + BAYESIAN_LAMBDA * p0.ln();

        let radius_sq = (NEIGHBOR_RADIUS_RATIO * grid.kw).powi(2);
        let mut winner_ch = k0.ch;
        let mut winner_score = score0;

        for (i, key) in grid.keys.iter().enumerate() {
            if i == best_idx {
                continue;
            }
            let cx_diff = key.cx - k0.cx;
            let cy_diff = key.cy - k0.cy;
            if cx_diff * cx_diff + cy_diff * cy_diff > radius_sq {
                continue;
            }

            let pi = next_char_prob(key.ch).max(PROB_FLOOR);
            if pi < MIN_PROB_RATIO * p0 {
                continue;
            }

            let di2 = self.mahalanobis_sq(lang_code, key, x, y, grid.kw, grid.kh);
            let score_i = -0.5 * di2 + BAYESIAN_LAMBDA * pi.ln();
            if score_i > winner_score {
                winner_score = score_i;
                winner_ch = key.ch;
            }
        }

        Some(winner_ch)
    }

    /// Updates per-key touch offsets via EMA (`alpha = 0.05`, clamped to `+-15%` of key size)
    /// from an accepted (uncorrected) word's touch points.
    pub fn record_accepted_touches(
        &mut self,
        lang_code: i32,
        chars: &[char],
        tx: &[f32],
        ty: &[f32],
    ) {
        let Some(grid) = self.grids.get(&lang_code) else {
            return;
        };
        let kw = grid.kw;
        let kh = grid.kh;
        let max_dx = MAX_OFFSET_RATIO * kw;
        let max_dy = MAX_OFFSET_RATIO * kh;

        // Collect key centers locally to avoid simultaneous immutable/mutable borrows.
        let len = chars.len().min(tx.len()).min(ty.len());
        let lang_offsets = self.offsets.entry(lang_code).or_default();

        for i in 0..len {
            if !tx[i].is_finite() || !ty[i].is_finite() {
                continue;
            }
            let norm_ch = chars[i].to_lowercase().next().unwrap_or(chars[i]);
            let Some(key) = grid
                .keys
                .iter()
                .find(|k| k.ch.to_lowercase().next().unwrap_or(k.ch) == norm_ch)
            else {
                continue;
            };

            let raw_dx = tx[i] as f64 - key.cx;
            let raw_dy = ty[i] as f64 - key.cy;
            if !raw_dx.is_finite() || !raw_dy.is_finite() {
                continue;
            }
            let entry = lang_offsets.entry(norm_ch).or_default();
            entry.dx = ((1.0 - EMA_ALPHA) * entry.dx + EMA_ALPHA * raw_dx).clamp(-max_dx, max_dx);
            entry.dy = ((1.0 - EMA_ALPHA) * entry.dy + EMA_ALPHA * raw_dy).clamp(-max_dy, max_dy);
        }
    }

    /// Resets all learned touch offsets (e.g. from Settings "Reset touch learning").
    pub fn reset_offsets(&mut self) {
        self.offsets.clear();
    }

    /// Normalized spatial substitution cost in `[0.0, 1.0]` between two keys on `lang_code`
    /// for Weighted Damerau-Levenshtein scoring.
    pub fn substitution_cost(&self, lang_code: i32, a: char, b: char) -> f64 {
        let al = a.to_lowercase().next().unwrap_or(a);
        let bl = b.to_lowercase().next().unwrap_or(b);
        if al == bl {
            return 0.0;
        }
        let Some(grid) = self.grids.get(&lang_code) else {
            return 1.0;
        };
        let ka = grid
            .keys
            .iter()
            .find(|k| k.ch.to_lowercase().next().unwrap_or(k.ch) == al);
        let kb = grid
            .keys
            .iter()
            .find(|k| k.ch.to_lowercase().next().unwrap_or(k.ch) == bl);
        match (ka, kb) {
            (Some(ka), Some(kb)) => {
                let dx = (ka.cx - kb.cx) / grid.kw;
                let dy = (ka.cy - kb.cy) / grid.kh;
                let dist = (dx * dx + dy * dy).sqrt();
                // Adjacent keys (dist ~ 1.0) cost ~0.55; distant keys saturate at 1.0.
                (0.55 * dist).clamp(0.2, 1.0)
            }
            _ => 1.0,
        }
    }

    pub(crate) fn serialize_offsets_json(&self) -> std::io::Result<String> {
        let mut persisted = PersistedOffsets {
            version: 1,
            offsets: HashMap::new(),
        };
        for (&lang, map) in &self.offsets {
            let mut inner = HashMap::with_capacity(map.len());
            for (&ch, &off) in map {
                inner.insert(ch.to_string(), off);
            }
            persisted.offsets.insert(lang, inner);
        }
        serde_json::to_string(&persisted)
            .map_err(|e| std::io::Error::new(std::io::ErrorKind::InvalidData, e))
    }

    /// Persists learned touch offsets atomically as JSON to `path`
    /// (sibling `.tmp.<pid>.<seq>`, `sync_all`, `rename`, removing temp file on error).
    pub fn save_offsets_to_file(&self, path: &Path) -> std::io::Result<()> {
        let json = self.serialize_offsets_json()?;
        write_bytes_atomic(path, json.as_bytes(), "touch_offsets.json")
    }

    /// Loads previously persisted touch offsets from `path` if it exists.
    pub fn load_offsets_from_file(&mut self, path: &Path) -> std::io::Result<()> {
        if !path.exists() {
            return Ok(());
        }
        let data = fs::read_to_string(path)?;
        let persisted: PersistedOffsets = serde_json::from_str(&data)
            .map_err(|e| std::io::Error::new(std::io::ErrorKind::InvalidData, e))?;
        self.offsets.clear();
        for (lang, map) in persisted.offsets {
            let mut inner = HashMap::with_capacity(map.len());
            for (k, off) in map {
                if let Some(ch) = k.chars().next() {
                    if off.dx.is_finite() && off.dy.is_finite() {
                        inner.insert(ch, off);
                    }
                }
            }
            self.offsets.insert(lang, inner);
        }
        Ok(())
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn sample_qwerty_row() -> SpatialModel {
        let mut model = SpatialModel::new();
        // 100x120 keys along row 0: q, w, e, r, t, y
        let chars = ['q', 'w', 'e', 'r', 't', 'y'];
        let cx = [50.0, 150.0, 250.0, 350.0, 450.0, 550.0];
        let cy = [60.0, 60.0, 60.0, 60.0, 60.0, 60.0];
        model.update_key_grid(0, &chars, &cx, &cy, 100.0, 120.0);
        model
    }

    #[test]
    fn test_asymmetric_gaussian_sigma_vertical_more_forgiving_than_horizontal() {
        let model = sample_qwerty_row();
        let k = KeyGeometry {
            ch: 'e',
            cx: 250.0,
            cy: 60.0,
        };
        // Same 30px displacement on equal 100x100 key: vertical d2 < horizontal d2 because sigma_y(0.56) > sigma_x(0.48).
        let d2_x = model.mahalanobis_sq(0, &k, 280.0, 60.0, 100.0, 100.0);
        let d2_y = model.mahalanobis_sq(0, &k, 250.0, 90.0, 100.0, 100.0);
        assert!(d2_y < d2_x);
    }

    #[test]
    fn test_resolve_touch_center_hit_never_nudged() {
        let model = sample_qwerty_row();
        // Tap dead-center on 'r' (350, 60), even if 'e' has 100x higher probability.
        let ch = model.resolve_touch(0, "th", 350.0, 60.0, true, |c| match c {
            'e' => 0.99,
            'r' => 0.001,
            _ => 0.0001,
        });
        assert_eq!(ch, Some('r'));
    }

    #[test]
    fn test_resolve_touch_border_hit_nudges_when_prob_ratio_ge_4x() {
        let model = sample_qwerty_row();
        // Border between 'e' (250) and 'r' (350): tap at x=305 (dx from 'r' = 45 > 0.28*100 = 28).
        // Primary geometric key is 'r', but 'e' has 20x higher probability after "th".
        let ch = model.resolve_touch(0, "th", 305.0, 60.0, true, |c| match c {
            'e' => 0.40,
            'r' => 0.02,
            _ => 0.001,
        });
        assert_eq!(ch, Some('e'));
    }

    #[test]
    fn test_resolve_touch_border_hit_does_not_nudge_below_4x_ratio() {
        let model = sample_qwerty_row();
        // Tap at x=305 (border of 'r'), but 'e' only has 3x probability (< 4x threshold).
        let ch = model.resolve_touch(0, "th", 305.0, 60.0, true, |c| match c {
            'e' => 0.30,
            'r' => 0.10,
            _ => 0.001,
        });
        assert_eq!(ch, Some('r'));
    }

    #[test]
    fn test_resolve_touch_dynamic_disabled_uses_pure_geometry() {
        let model = sample_qwerty_row();
        let ch = model.resolve_touch(0, "th", 305.0, 60.0, false, |c| match c {
            'e' => 0.99,
            'r' => 0.0001,
            _ => 0.0001,
        });
        assert_eq!(ch, Some('r'));
    }

    #[test]
    fn test_resolve_touch_empty_prefix_uses_pure_geometry() {
        let model = sample_qwerty_row();
        let ch = model.resolve_touch(0, "", 305.0, 60.0, true, |c| match c {
            'e' => 0.99,
            'r' => 0.0001,
            _ => 0.0001,
        });
        assert_eq!(ch, Some('r'));
    }

    #[test]
    fn test_ema_offset_converges_and_clamps_within_15_percent() {
        let mut model = sample_qwerty_row();
        // Repeatedly tap 40px right and 50px down from 'e' (250, 60) on 100x120 key.
        // Max allowed offsets: dx <= 15.0 (0.15*100), dy <= 18.0 (0.15*120).
        for _ in 0..200 {
            model.record_accepted_touches(0, &['e'], &[290.0], &[110.0]);
        }
        let off = model.get_offset(0, 'e');
        assert!((off.dx - 15.0).abs() < 1e-6);
        assert!((off.dy - 18.0).abs() < 1e-6);

        // Negative side clamps to -15% as well.
        for _ in 0..400 {
            model.record_accepted_touches(0, &['e'], &[180.0], &[0.0]);
        }
        let off_neg = model.get_offset(0, 'e');
        assert!((off_neg.dx + 15.0).abs() < 1e-6);
        assert!((off_neg.dy + 18.0).abs() < 1e-6);
    }

    #[test]
    fn test_ema_single_step_matches_alpha_005() {
        let mut model = sample_qwerty_row();
        // Tap 10px right, -20px up from 'e' (250, 60).
        model.record_accepted_touches(0, &['e'], &[260.0], &[40.0]);
        let off = model.get_offset(0, 'e');
        assert!((off.dx - 0.5).abs() < 1e-6);
        assert!((off.dy + 1.0).abs() < 1e-6);
    }

    #[test]
    fn test_reset_offsets_clears_learned_bias() {
        let mut model = sample_qwerty_row();
        model.record_accepted_touches(0, &['e'], &[260.0], &[70.0]);
        assert!(model.get_offset(0, 'e').dx > 0.0);
        model.reset_offsets();
        assert_eq!(model.get_offset(0, 'e'), TouchOffset::default());
    }

    #[test]
    fn test_substitution_cost_adjacent_cheaper_than_distant() {
        let model = sample_qwerty_row();
        assert_eq!(model.substitution_cost(0, 'e', 'e'), 0.0);
        let adj = model.substitution_cost(0, 'e', 'r');
        let far = model.substitution_cost(0, 'q', 'y');
        assert!(adj < far);
        assert!(adj > 0.0 && adj < 1.0);
        assert_eq!(far, 1.0);
    }

    #[test]
    fn test_persist_and_reload_offsets_roundtrip() {
        let mut model = sample_qwerty_row();
        model.record_accepted_touches(0, &['e', 'r'], &[260.0, 340.0], &[70.0, 50.0]);
        let expected_e = model.get_offset(0, 'e');
        let expected_r = model.get_offset(0, 'r');

        let tmp = std::env::temp_dir().join("jboard_spatial_test_offsets.json");
        model.save_offsets_to_file(&tmp).unwrap();

        let mut loaded = sample_qwerty_row();
        loaded.load_offsets_from_file(&tmp).unwrap();
        let _ = fs::remove_file(&tmp);

        assert!((loaded.get_offset(0, 'e').dx - expected_e.dx).abs() < 1e-9);
        assert!((loaded.get_offset(0, 'r').dy - expected_r.dy).abs() < 1e-9);
    }

    #[test]
    fn test_rejects_non_finite_touch_coordinates() {
        let mut model = sample_qwerty_row();
        for &(x, y) in &[
            (f64::NAN, 60.0),
            (250.0, f64::NAN),
            (f64::INFINITY, 60.0),
            (250.0, f64::NEG_INFINITY),
            (f64::NAN, f64::INFINITY),
        ] {
            assert_eq!(model.resolve_touch(0, "", x, y, false, |_| 0.5), None);
            assert_eq!(model.resolve_touch(0, "th", x, y, true, |_| 0.5), None);
        }

        // Seed a valid offset on 'e', then feed non-finite touches alongside a valid touch on 'r'.
        model.record_accepted_touches(0, &['e'], &[260.0], &[70.0]);
        let before_e = model.get_offset(0, 'e');
        model.record_accepted_touches(
            0,
            &['e', 'e', 'q', 'r'],
            &[f32::NAN, f32::INFINITY, 50.0, 340.0],
            &[60.0, 60.0, f32::NEG_INFINITY, 50.0],
        );
        let after_e = model.get_offset(0, 'e');
        assert_eq!(after_e, before_e);
        assert!(after_e.dx.is_finite() && after_e.dy.is_finite());
        assert_eq!(model.get_offset(0, 'q'), TouchOffset::default());
        assert!(model.get_offset(0, 'r').dx < 0.0);
    }

    #[test]
    fn test_save_offsets_relative_path_atomic() {
        struct RemoveOnDrop(std::path::PathBuf);
        impl Drop for RemoveOnDrop {
            fn drop(&mut self) {
                let _ = fs::remove_file(&self.0);
            }
        }

        let mut model = sample_qwerty_row();
        model.record_accepted_touches(0, &['e'], &[262.0], &[68.0]);
        let expected = model.get_offset(0, 'e');

        let rel_name = format!("jboard_rel_offset_test_{}.json", std::process::id());
        let rel_path = Path::new(&rel_name);
        assert_eq!(rel_path.parent(), Some(Path::new("")));
        let _guard = RemoveOnDrop(rel_path.to_path_buf());

        model
            .save_offsets_to_file(rel_path)
            .expect("relative-path atomic save must succeed");

        let mut loaded = sample_qwerty_row();
        loaded.load_offsets_from_file(rel_path).unwrap();
        assert!((loaded.get_offset(0, 'e').dx - expected.dx).abs() < 1e-9);
        assert!((loaded.get_offset(0, 'e').dy - expected.dy).abs() < 1e-9);

        // No leftover temp file for this relative filename.
        let tmp_prefix = format!(".{rel_name}.tmp.");
        let leftovers: Vec<_> = fs::read_dir(".")
            .unwrap()
            .filter_map(|e| e.ok())
            .filter(|e| e.file_name().to_string_lossy().starts_with(&tmp_prefix))
            .collect();
        assert!(leftovers.is_empty(), "leftover tmp files: {leftovers:?}");
    }
}
