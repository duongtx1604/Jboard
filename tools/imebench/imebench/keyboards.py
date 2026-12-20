"""Known keyboards (any other IME id works too: pass `pkg/.Service`)."""
PRESETS = {
    "jboard": "com.jboard.keyboard/.service.JboardInputMethodService",
    "gboard": "com.google.android.inputmethod.latin/com.android.inputmethod.latin.LatinIME",
    "samsung": "com.samsung.android.honeyboard/.service.HoneyBoardService",
    "swiftkey": "com.touchtype.swiftkey/com.touchtype.KeyboardService",
    "heliboard": "helium314.keyboard/.latin.LatinIME",
    "futo": "org.futo.inputmethod.latin/.LatinIME",
    "openboard": "org.dslul.openboard.inputmethod.latin/.LatinIME",
}


def resolve(name: str) -> tuple[str, str, str]:
    """Returns (key, ime_id, package) for a preset name or a full IME id."""
    ime = PRESETS.get(name, name)
    if "/" not in ime:
        raise ValueError(f"unknown keyboard '{name}': use one of {sorted(PRESETS)} or a full IME id pkg/.Service")
    key = name if name in PRESETS else ime.split("/")[0].split(".")[-1]
    return key, ime, ime.split("/")[0]
