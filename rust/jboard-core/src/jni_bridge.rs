//! JNI bridge exporting `Java_org_iosclone_keyboard_core_JboardCore_*` symbols
//! matching the `JboardCore.kt` specification.

use crate::ko_hangul::KoHangulEngine;
use crate::lexicon_fst::LexiconFst;
use crate::spatial_model::SpatialModel;
use crate::text_replacement::TextReplacementEngine;
use crate::vi_telex::ViTelexEngine;

use jni::objects::{JCharArray, JClass, JFloatArray, JObject, JObjectArray, JString};
use jni::sys::{jboolean, jchar, jint, jlong, jobjectArray, jstring, JNI_TRUE};
use jni::JNIEnv;
use std::path::PathBuf;

const LANG_VI: i32 = 1;
const LANG_KO: i32 = 2;

const OFFSETS_FILE_NAME: &str = "touch_offsets.json";

/// Native state owned behind the opaque `Long` handle returned by `nativeInit`.
pub struct JboardCoreState {
    pub en_fst: LexiconFst,
    pub vi_fst: LexiconFst,
    pub ko_fst: LexiconFst,
    pub spatial: SpatialModel,
    pub vi_telex: ViTelexEngine,
    pub ko_hangul: KoHangulEngine,
    pub text_replacement: TextReplacementEngine,
    pub state_dir: PathBuf,
}

impl JboardCoreState {
    fn lexicon_for_lang(&self, lang_code: i32) -> &LexiconFst {
        match lang_code {
            LANG_VI => &self.vi_fst,
            LANG_KO => &self.ko_fst,
            _ => &self.en_fst,
        }
    }

    fn lang_tag(lang_code: i32) -> &'static str {
        match lang_code {
            LANG_VI => "vi",
            LANG_KO => "ko",
            _ => "en",
        }
    }

    fn offsets_path(&self) -> PathBuf {
        self.state_dir.join(OFFSETS_FILE_NAME)
    }
}

#[inline]
unsafe fn state_mut<'a>(handle: jlong) -> Option<&'a mut JboardCoreState> {
    if handle == 0 {
        None
    } else {
        Some(&mut *(handle as *mut JboardCoreState))
    }
}

#[inline]
unsafe fn state_ref<'a>(handle: jlong) -> Option<&'a JboardCoreState> {
    if handle == 0 {
        None
    } else {
        Some(&*(handle as *const JboardCoreState))
    }
}

fn read_jstring(env: &mut JNIEnv, s: &JString) -> String {
    if s.is_null() {
        return String::new();
    }
    env.get_string(s)
        .map(|js| js.into())
        .unwrap_or_default()
}

fn new_string_array(env: &mut JNIEnv, items: &[&str]) -> jobjectArray {
    let Ok(str_class) = env.find_class("java/lang/String") else {
        return std::ptr::null_mut();
    };
    let Ok(empty) = env.new_string("") else {
        return std::ptr::null_mut();
    };
    let Ok(arr): Result<JObjectArray, _> =
        env.new_object_array(items.len() as i32, str_class, empty)
    else {
        return std::ptr::null_mut();
    };
    for (i, item) in items.iter().enumerate() {
        if let Ok(js) = env.new_string(item) {
            let _ = env.set_object_array_element(&arr, i as i32, js);
        }
    }
    arr.into_raw()
}

fn load_fst_from_fd(fd: jint, off: jlong, len: jlong) -> LexiconFst {
    #[cfg(unix)]
    {
        if fd >= 0 && off >= 0 && len > 0 {
            if let Ok(fst) = LexiconFst::from_fd(fd, off as u64, len as usize) {
                return fst;
            }
        }
    }
    #[cfg(not(unix))]
    {
        let _ = (fd, off, len);
    }
    LexiconFst::empty()
}

// ============================================================================
// Lifecycle & FST mmap
// ============================================================================

#[no_mangle]
#[allow(clippy::too_many_arguments)]
pub extern "system" fn Java_org_iosclone_keyboard_core_JboardCore_nativeInit(
    mut env: JNIEnv,
    _class: JClass,
    en_fd: jint,
    en_off: jlong,
    en_len: jlong,
    vi_fd: jint,
    vi_off: jlong,
    vi_len: jlong,
    ko_fd: jint,
    ko_off: jlong,
    ko_len: jlong,
    state_dir: JString,
) -> jlong {
    let dir_str = read_jstring(&mut env, &state_dir);
    let dir_path = PathBuf::from(dir_str);

    let mut spatial = SpatialModel::new();
    if !dir_path.as_os_str().is_empty() {
        let _ = spatial.load_offsets_from_file(&dir_path.join(OFFSETS_FILE_NAME));
    }

    let state = Box::new(JboardCoreState {
        en_fst: load_fst_from_fd(en_fd, en_off, en_len),
        vi_fst: load_fst_from_fd(vi_fd, vi_off, vi_len),
        ko_fst: load_fst_from_fd(ko_fd, ko_off, ko_len),
        spatial,
        vi_telex: ViTelexEngine::new(),
        ko_hangul: KoHangulEngine::new(),
        text_replacement: TextReplacementEngine::new(),
        state_dir: dir_path,
    });

    Box::into_raw(state) as jlong
}

#[no_mangle]
pub extern "system" fn Java_org_iosclone_keyboard_core_JboardCore_nativeDestroy(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
) {
    if handle != 0 {
        // SAFETY: `handle` was created by `Box::into_raw` in `nativeInit`.
        let _ = unsafe { Box::from_raw(handle as *mut JboardCoreState) };
    }
}

// ============================================================================
// Spatial & Dynamic Hit-Target
// ============================================================================

#[no_mangle]
#[allow(clippy::too_many_arguments)]
pub extern "system" fn Java_org_iosclone_keyboard_core_JboardCore_nativeUpdateKeyGrid(
    env: JNIEnv,
    _class: JClass,
    handle: jlong,
    lang_code: jint,
    chars: JCharArray,
    cx: JFloatArray,
    cy: JFloatArray,
    kw: f32,
    kh: f32,
) {
    let Some(state) = (unsafe { state_mut(handle) }) else {
        return;
    };
    let Ok(char_len) = env.get_array_length(&chars) else {
        return;
    };
    let Ok(cx_len) = env.get_array_length(&cx) else {
        return;
    };
    let Ok(cy_len) = env.get_array_length(&cy) else {
        return;
    };
    let n = char_len.min(cx_len).min(cy_len).max(0) as usize;
    if n == 0 {
        return;
    }

    let mut raw_chars = vec![0u16; n];
    let mut cx_vec = vec![0f32; n];
    let mut cy_vec = vec![0f32; n];
    if env.get_char_array_region(&chars, 0, &mut raw_chars).is_err()
        || env.get_float_array_region(&cx, 0, &mut cx_vec).is_err()
        || env.get_float_array_region(&cy, 0, &mut cy_vec).is_err()
    {
        return;
    }

    let rust_chars: Vec<char> = raw_chars
        .into_iter()
        .map(|u| char::from_u32(u as u32).unwrap_or('\0'))
        .collect();
    state
        .spatial
        .update_key_grid(lang_code, &rust_chars, &cx_vec, &cy_vec, kw, kh);
}

#[no_mangle]
#[allow(clippy::too_many_arguments)]
pub extern "system" fn Java_org_iosclone_keyboard_core_JboardCore_nativeResolveTouch(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    lang_code: jint,
    prefix: JString,
    x: f32,
    y: f32,
    dynamic_enabled: jboolean,
) -> jchar {
    let Some(state) = (unsafe { state_ref(handle) }) else {
        return 0;
    };
    let prefix_str = read_jstring(&mut env, &prefix);
    let lexicon = state.lexicon_for_lang(lang_code);
    let resolved = state.spatial.resolve_touch(
        lang_code,
        &prefix_str,
        x as f64,
        y as f64,
        dynamic_enabled == JNI_TRUE,
        |ch| lexicon.next_char_probability(&prefix_str, ch),
    );
    resolved.map(|c| c as jchar).unwrap_or(0)
}

#[no_mangle]
pub extern "system" fn Java_org_iosclone_keyboard_core_JboardCore_nativeRecordAcceptedTouches(
    env: JNIEnv,
    _class: JClass,
    handle: jlong,
    lang_code: jint,
    chars: JCharArray,
    tx: JFloatArray,
    ty: JFloatArray,
) {
    let Some(state) = (unsafe { state_mut(handle) }) else {
        return;
    };
    let Ok(char_len) = env.get_array_length(&chars) else {
        return;
    };
    let Ok(tx_len) = env.get_array_length(&tx) else {
        return;
    };
    let Ok(ty_len) = env.get_array_length(&ty) else {
        return;
    };
    let n = char_len.min(tx_len).min(ty_len).max(0) as usize;
    if n == 0 {
        return;
    }

    let mut raw_chars = vec![0u16; n];
    let mut tx_vec = vec![0f32; n];
    let mut ty_vec = vec![0f32; n];
    if env.get_char_array_region(&chars, 0, &mut raw_chars).is_err()
        || env.get_float_array_region(&tx, 0, &mut tx_vec).is_err()
        || env.get_float_array_region(&ty, 0, &mut ty_vec).is_err()
    {
        return;
    }
    let rust_chars: Vec<char> = raw_chars
        .into_iter()
        .map(|u| char::from_u32(u as u32).unwrap_or('\0'))
        .collect();

    state
        .spatial
        .record_accepted_touches(lang_code, &rust_chars, &tx_vec, &ty_vec);

    if !state.state_dir.as_os_str().is_empty() {
        let _ = state.spatial.save_offsets_to_file(&state.offsets_path());
    }
}

#[no_mangle]
pub extern "system" fn Java_org_iosclone_keyboard_core_JboardCore_nativeResetTouchOffsets(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
) {
    let Some(state) = (unsafe { state_mut(handle) }) else {
        return;
    };
    state.spatial.reset_offsets();
    if !state.state_dir.as_os_str().is_empty() {
        let _ = std::fs::remove_file(state.offsets_path());
    }
}

// ============================================================================
// Vietnamese Telex (bamboo-core)
// ============================================================================

#[no_mangle]
pub extern "system" fn Java_org_iosclone_keyboard_core_JboardCore_nativeViConfig(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
    modern_ios_tone: jboolean,
    w_to_u: jboolean,
    en_passthrough: jboolean,
) {
    let Some(state) = (unsafe { state_mut(handle) }) else {
        return;
    };
    state.vi_telex.set_config(
        modern_ios_tone == JNI_TRUE,
        w_to_u == JNI_TRUE,
        en_passthrough == JNI_TRUE,
    );
}

#[no_mangle]
pub extern "system" fn Java_org_iosclone_keyboard_core_JboardCore_nativeViPush(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    ch: jchar,
) -> jobjectArray {
    let Some(state) = (unsafe { state_mut(handle) }) else {
        return new_string_array(&mut env, &["", ""]);
    };
    if let Some(c) = char::from_u32(ch as u32) {
        state.vi_telex.push_char_in_place(c);
    }
    let composed = state.vi_telex.composed_text();
    let raw = state.vi_telex.raw_buffer();
    new_string_array(&mut env, &[composed, raw])
}

#[no_mangle]
pub extern "system" fn Java_org_iosclone_keyboard_core_JboardCore_nativeViBackspace(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jobjectArray {
    let Some(state) = (unsafe { state_mut(handle) }) else {
        return new_string_array(&mut env, &["", ""]);
    };
    state.vi_telex.backspace_in_place();
    let composed = state.vi_telex.composed_text();
    let raw = state.vi_telex.raw_buffer();
    new_string_array(&mut env, &[composed, raw])
}

#[no_mangle]
pub extern "system" fn Java_org_iosclone_keyboard_core_JboardCore_nativeViRebuild(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    existing_word: JString,
) -> jobjectArray {
    let Some(state) = (unsafe { state_mut(handle) }) else {
        return new_string_array(&mut env, &["", ""]);
    };
    let word = read_jstring(&mut env, &existing_word);
    let res = state.vi_telex.rebuild_from_text(&word);
    new_string_array(&mut env, &[&res.composed, &res.raw])
}

#[no_mangle]
pub extern "system" fn Java_org_iosclone_keyboard_core_JboardCore_nativeViCommitWord(
    env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jstring {
    let Some(state) = (unsafe { state_mut(handle) }) else {
        return env
            .new_string("")
            .map(|s| s.into_raw())
            .unwrap_or(std::ptr::null_mut());
    };
    let committed = state.vi_telex.commit_word();
    env.new_string(committed)
        .map(|s| s.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

#[no_mangle]
pub extern "system" fn Java_org_iosclone_keyboard_core_JboardCore_nativeViReset(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
) {
    if let Some(state) = unsafe { state_mut(handle) } {
        state.vi_telex.reset();
    }
}

// ============================================================================
// Korean 2-beolsik Hangul
// ============================================================================

#[no_mangle]
pub extern "system" fn Java_org_iosclone_keyboard_core_JboardCore_nativeKoPush(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    ch: jchar,
) -> jobjectArray {
    let Some(state) = (unsafe { state_mut(handle) }) else {
        return new_string_array(&mut env, &["", "", ""]);
    };
    if let Some(c) = char::from_u32(ch as u32) {
        state.ko_hangul.push_char_in_place(c);
    }
    let delta = state.ko_hangul.committed_delta();
    let composing = state.ko_hangul.composing();
    let full = state.ko_hangul.full_word();
    new_string_array(&mut env, &[delta, composing, full])
}

#[no_mangle]
pub extern "system" fn Java_org_iosclone_keyboard_core_JboardCore_nativeKoBackspace(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jobjectArray {
    let Some(state) = (unsafe { state_mut(handle) }) else {
        return new_string_array(&mut env, &["", "", "0"]);
    };
    let handled = state.ko_hangul.backspace_in_place();
    let composing = state.ko_hangul.composing();
    let full = state.ko_hangul.full_word();
    let flag = if handled { "1" } else { "0" };
    new_string_array(&mut env, &[composing, full, flag])
}

#[no_mangle]
pub extern "system" fn Java_org_iosclone_keyboard_core_JboardCore_nativeKoFlush(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
) -> jobjectArray {
    let Some(state) = (unsafe { state_mut(handle) }) else {
        return new_string_array(&mut env, &["", ""]);
    };
    let res = state.ko_hangul.flush();
    new_string_array(&mut env, &[&res.flushed_tail, &res.full_word])
}

#[no_mangle]
pub extern "system" fn Java_org_iosclone_keyboard_core_JboardCore_nativeKoReset(
    _env: JNIEnv,
    _class: JClass,
    handle: jlong,
) {
    if let Some(state) = unsafe { state_mut(handle) } {
        state.ko_hangul.reset();
    }
}

// ============================================================================
// FST Suggestions & Text Replacement
// ============================================================================

#[no_mangle]
pub extern "system" fn Java_org_iosclone_keyboard_core_JboardCore_nativeSuggest(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    lang_code: jint,
    prefix: JString,
    limit: jint,
) -> jobjectArray {
    let Some(state) = (unsafe { state_ref(handle) }) else {
        return new_string_array(&mut env, &[]);
    };
    let prefix_str = read_jstring(&mut env, &prefix);
    let max_items = limit.max(0) as usize;
    if prefix_str.is_empty() || max_items == 0 {
        return new_string_array(&mut env, &[]);
    }

    let mut merged: Vec<String> = Vec::with_capacity(max_items);

    // 1. Personal dictionary words take priority for exact/prefix matches.
    let personal = state.text_replacement.suggest_personal_words(
        JboardCoreState::lang_tag(lang_code),
        &prefix_str,
        max_items,
    );
    for w in personal {
        if !merged.iter().any(|e| e.eq_ignore_ascii_case(&w)) {
            merged.push(w);
        }
    }

    // 2. Fill remaining slots from the mmap FST lexicon.
    if merged.len() < max_items {
        let fst_hits = state
            .lexicon_for_lang(lang_code)
            .suggest_prefix(&prefix_str, max_items);
        for (w, _) in fst_hits {
            if merged.len() >= max_items {
                break;
            }
            if !merged.iter().any(|e| e.eq_ignore_ascii_case(&w)) {
                merged.push(w);
            }
        }
    }

    let refs: Vec<&str> = merged.iter().map(String::as_str).collect();
    new_string_array(&mut env, &refs)
}

#[no_mangle]
pub extern "system" fn Java_org_iosclone_keyboard_core_JboardCore_nativeSyncShortcuts(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    json: JString,
) {
    let Some(state) = (unsafe { state_mut(handle) }) else {
        return;
    };
    let json_str = read_jstring(&mut env, &json);
    let _ = state.text_replacement.sync_from_json(&json_str);
}

#[no_mangle]
pub extern "system" fn Java_org_iosclone_keyboard_core_JboardCore_nativeMatchShortcut(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    raw: JString,
    composed: JString,
    trigger_is_boundary: jboolean,
    active_lang: JString,
) -> jstring {
    let Some(state) = (unsafe { state_ref(handle) }) else {
        return JObject::null().into_raw();
    };
    let raw_str = read_jstring(&mut env, &raw);
    let composed_str = read_jstring(&mut env, &composed);
    let active_lang_str = read_jstring(&mut env, &active_lang);
    match state.text_replacement.match_shortcut_for_lang(
        &raw_str,
        &composed_str,
        trigger_is_boundary == JNI_TRUE,
        &active_lang_str,
    ) {
        Some(phrase) => env
            .new_string(phrase)
            .map(|s| s.into_raw())
            .unwrap_or_else(|_| JObject::null().into_raw()),
        None => JObject::null().into_raw(),
    }
}
