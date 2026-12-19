pub mod glide_decoder;
pub mod jni_bridge;
pub mod ko_hangul;
pub mod ko_hanja;
pub mod ko_spacing;
pub mod lexicon_fst;
pub mod personal_ngram;
pub mod spatial_autocorrect;
pub mod spatial_model;
pub mod text_replacement;
pub mod vi_telex;

pub use glide_decoder::{decode_glide, GlideContext};
pub use ko_hangul::{KoBackspaceResult, KoFlushResult, KoHangulEngine, KoPushResult};
pub use ko_hanja::{
    is_valid_hanja_query, lookup_hanja, lookup_hanja_words, HanjaCandidate, DEFAULT_HANJA_LIMIT,
};
pub use ko_spacing::{auto_space_ko, find_ko_space_boundaries, split_ko_phrase, KoSpacingResult};
pub use lexicon_fst::{
    decompose_ko_jamo, fold_vi_ascii, weighted_damerau_levenshtein, LexiconError, LexiconFst,
};
pub use personal_ngram::{PersonalNgramStore, PERSONAL_BIGRAMS_FILE};
pub use spatial_autocorrect::{autocorrect_word, AutocorrectContext};
pub use spatial_model::{KeyGeometry, SpatialModel, TouchOffset};
pub use text_replacement::{
    PersonalWordEntry, ShortcutEntry, TextReplacementEngine, TextReplacementPayload,
};
pub use vi_telex::{ViInputMethod, ViTelexConfig, ViTelexEngine, ViTelexResult};
