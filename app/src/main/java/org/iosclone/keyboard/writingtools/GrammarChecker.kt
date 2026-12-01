package org.iosclone.keyboard.writingtools

import org.iosclone.keyboard.dictionary.TypoCorrectionCorpus

/**
 * Offline proofreading: spelling, common grammar mistakes, punctuation and
 * capitalisation, written to leave correct text alone.
 *
 * - URLs, e-mail addresses, numbers, times and abbreviations ("e.g.", "p.m.", "U.S.")
 *   are protected before anything else runs.
 * - Every rule looks at the words around it ("its going" → "it's going", but "its own"
 *   stays), and "a"/"an" follow pronunciation ("an hour", "a university", "an FBI agent").
 * - Spelling goes through [speller] (the keyboard's autocorrect, with sentence context)
 *   when one is supplied, else a list of common misspellings.
 */
class GrammarChecker(private val speller: ((word: String, previousWords: List<String>) -> String?)? = null) {

    data class Result(val text: String, val changes: List<String>)

    private var changes = LinkedHashSet<String>()

    fun check(input: String): Result {
        changes = LinkedHashSet()
        if (input.isBlank()) return Result(input, emptyList())
        val masked = ArrayList<String>()
        var t = mask(input, masked)

        t = spacing(t)
        t = spelling(t)
        t = pronounI(t)
        t = contractions(t)
        t = homophones(t)
        t = agreement(t)
        t = verbForms(t)
        t = comparatives(t)
        t = articles(t)
        t = doubledWords(t)
        t = pronounCase(t)
        t = properNouns(t)
        t = capitalise(t)
        t = terminal(t)

        return Result(unmask(t, masked), changes.toList())
    }

    // ------------------------------------------------------------------ protection

    private val protect = listOf(
        Regex("""(?i)\b(?:https?://|www\.)\S+"""),
        Regex("""[\w.+-]+@[\w-]+(?:\.[\w-]+)+"""),
        Regex("""\b\d+(?:[.:,]\d+)+\b"""),
        Regex("""(?i)\b(?:e\.g\.|i\.e\.|etc\.|vs\.|mr\.|mrs\.|ms\.|dr\.|jr\.|sr\.|st\.|a\.m\.|p\.m\.|ph\.d\.|no\.(?=\s*\d))"""),
        Regex("""\b(?:[A-Za-z]\.){2,}"""),
        Regex("""(?<=\s|^)[@#][\w.]+""")
    )

    private fun mask(s: String, store: MutableList<String>): String {
        var t = s
        for (r in protect) t = r.replace(t) { m -> store += m.value; "${store.size - 1}" }
        return t
    }

    private fun unmask(s: String, store: List<String>): String =
        Regex("(\\d+)").replace(s) { store[it.groupValues[1].toInt()] }

    // ------------------------------------------------------------------ helpers

    private fun keepCase(orig: String, repl: String): String = when {
        orig.length > 1 && orig.all { !it.isLetter() || it.isUpperCase() } && repl.length > 1 -> repl.uppercase()
        orig.firstOrNull()?.isUpperCase() == true -> repl.replaceFirstChar { it.uppercaseChar() }
        else -> repl
    }

    /** Replaces every match of [pattern] (case-insensitive) with [f]'s result (null = leave it). */
    private fun fix(t: String, pattern: String, note: String, f: (MatchResult) -> String?): String {
        var changed = false
        val out = Regex(pattern, RegexOption.IGNORE_CASE).replace(t) { m ->
            val r = f(m)
            if (r != null && r != m.value) { changed = true; r } else m.value
        }
        if (changed) changes += note
        return out
    }

    private fun g(m: MatchResult, i: Int) = m.groupValues[i]

    // ------------------------------------------------------------------ rules

    private fun spacing(t0: String): String {
        var t = t0
        t = fix(t, """[ \t]{2,}""", "Fixed spacing") { " " }
        t = fix(t, """\s+([,.!?;:])(?!\S*)""", "Fixed spacing around punctuation") { g(it, 1) }
        t = fix(t, """([a-z][,.!?;:])([a-z])""", "Fixed spacing around punctuation") { "${g(it, 1)} ${g(it, 2)}" }
        return t
    }

    private val wordRe = Regex("""[A-Za-z]+(?:'[A-Za-z]+)?""")

    /** Regular-looking past tenses of irregular verbs ("buyed" → "bought"). */
    private val OVERREGULAR = mapOf(
        "buyed" to "bought", "goed" to "went", "eated" to "ate", "runned" to "ran", "catched" to "caught",
        "teached" to "taught", "thinked" to "thought", "bringed" to "brought", "brang" to "brought", "drinked" to "drank",
        "swimmed" to "swam", "writed" to "wrote", "speaked" to "spoke", "taked" to "took", "maked" to "made",
        "sayed" to "said", "gived" to "gave", "comed" to "came", "telled" to "told", "finded" to "found",
        "leaved" to "left", "knowed" to "knew", "growed" to "grew", "throwed" to "threw", "falled" to "fell",
        "feeled" to "felt", "keeped" to "kept", "sleeped" to "slept", "builded" to "built", "sended" to "sent",
        "spended" to "spent", "hurted" to "hurt", "cutted" to "cut", "putted" to "put", "losed" to "lost",
        "seed" to "saw", "drived" to "drove", "rided" to "rode", "breaked" to "broke", "forgetted" to "forgot",
        "choosed" to "chose", "flied" to "flew", "standed" to "stood", "understanded" to "understood",
        "winned" to "won", "singed" to "sang", "sitted" to "sat", "meeted" to "met", "readed" to "read", "hided" to "hid"
    )

    private fun spelling(t: String): String {
        var changed = false
        val prev = ArrayList<String>()
        val out = StringBuilder()
        var last = 0
        for (m in wordRe.findAll(t)) {
            out.append(t, last, m.range.first)
            val w = m.value
            val lower = w.lowercase()
            var rep: String? = null
            // Leave acronyms, names in the middle of a sentence and our own contraction rules alone.
            val acronym = w.length > 1 && w.all { it.isUpperCase() }
            val before = t.substring(0, m.range.first).trimEnd()
            val name = w[0].isUpperCase() && before.isNotEmpty() && before.last() !in ".!?\n"
            if (lower in OVERREGULAR && !acronym) {
                rep = OVERREGULAR[lower]; changes += "Fixed verb form"
            } else if (!acronym && !name && lower !in CONTRACTION_FIX && lower != "alot") {
                rep = TypoCorrectionCorpus.findCorrection(lower)?.takeIf { !it.equals(lower, true) && !it.contains('\'') }
                    ?: speller?.invoke(w, prev.toList())?.takeIf { !it.equals(w, true) }
            }
            if (rep != null) { out.append(keepCase(w, rep.lowercase().let { if (it == "i") "I" else it })); changed = true } else out.append(w)
            prev += lower
            if (prev.size > 4) prev.removeAt(0)
            last = m.range.last + 1
        }
        out.append(t, last, t.length)
        if (changed) changes += "Corrected spelling"
        return out.toString()
    }

    private fun pronounI(t: String): String {
        var r = fix(t, """(?<![\w'])i(?=('(m|ll|ve|d))?(?![\w']))""", "Capitalised “I”") { m ->
            if (m.value == "i") "I" else null
        }
        r = Regex("""(?<![\w'])i('(?:m|ll|ve|d))(?![\w'])""").replace(r) { changes += "Capitalised “I”"; "I" + it.groupValues[1] }
        return r
    }

    private val CONTRACTION_FIX = mapOf(
        "dont" to "don't", "doesnt" to "doesn't", "didnt" to "didn't", "cant" to "can't", "wont" to "won't",
        "isnt" to "isn't", "arent" to "aren't", "wasnt" to "wasn't", "werent" to "weren't", "havent" to "haven't",
        "hasnt" to "hasn't", "hadnt" to "hadn't", "couldnt" to "couldn't", "shouldnt" to "shouldn't",
        "wouldnt" to "wouldn't", "im" to "I'm", "ive" to "I've", "youre" to "you're", "theyre" to "they're",
        "thats" to "that's", "whats" to "what's", "theres" to "there's", "heres" to "here's", "youve" to "you've",
        "youll" to "you'll", "theyve" to "they've", "weve" to "we've", "itll" to "it'll", "yall" to "y'all",
        "aint" to "ain't", "shouldve" to "should've", "couldve" to "could've", "wouldve" to "would've"
    )

    private fun contractions(t0: String): String {
        var t = fix(t0, """\b(${CONTRACTION_FIX.keys.joinToString("|")})\b""", "Added missing apostrophes") { m ->
            val rep = CONTRACTION_FIX[m.value.lowercase()]!!
            if (rep.startsWith("I'")) rep else keepCase(m.value, rep)
        }
        t = fix(t, """\b(lets)(\s+)(go|do|get|see|make|eat|try|talk|play|start|be|just|not|have|take|meet|find|hope|watch|grab|hang|call|keep)\b""", "Added missing apostrophes") {
            keepCase(g(it, 1), "let's") + g(it, 2) + g(it, 3)
        }
        t = fix(t, """\balot\b""", "Corrected “a lot”") { keepCase(it.value, "a lot") }
        return t
    }

    private val ING = """[a-z]{2,}ing"""
    private val ADJ_STATE = "a|an|the|not|been|being|going|gonna|so|too|very|really|just|all|always|never|ok|okay|fine|cold|hot|late|early|over|true|about|like|hard|easy|nice|good|bad|great|funny|weird|crazy|sad|amazing|awesome|beautiful|right|wrong|time|raining|snowing|done|here|there|ready|welcome|sure|kidding|joking|sorry|lucky|the best|such"
    private val NOUNS = "car|house|home|own|kids|children|parents|friend|friends|family|phone|dog|cat|job|way|name|names|money|room|team|mom|dad|life|lives|work|school|email|number|address|birthday|place|idea|face|account|order|stuff|things|help|message|time|turn|fault|problem|choice|tail|battery|owner|size|shape|value|end|head|body|eyes|wings|fur|price|purpose|color|colour|side|best"

    private fun homophones(t0: String): String {
        var t = t0
        // its / it's
        t = fix(t, """\b(its)(\s+)($ING|$ADJ_STATE)\b""", "Fixed “its” / “it’s”") { m ->
            if (g(m, 3).lowercase() in setOf("own", "time")) null else keepCase(g(m, 1), "it's") + g(m, 2) + g(m, 3)
        }
        t = fix(t, """\b(it's)(\s+)(own|tail|battery|owner|size|shape|value|purpose|wings|fur|price|color|colour|legs|eyes|head|body)\b""", "Fixed “its” / “it’s”") {
            keepCase(g(it, 1), "its") + g(it, 2) + g(it, 3)
        }
        // your / you're
        t = fix(t, """\b(your)(\s+)($ING|$ADJ_STATE|my|our)\b""", "Fixed “your” / “you’re”") { m ->
            if (g(m, 3).lowercase() in setOf("own", "way", "time", "turn", "name", "best")) {
                if (g(m, 3).equals("best", true)) keepCase(g(m, 1), "you're") + g(m, 2) + g(m, 3) else null
            } else if (g(m, 3).lowercase() in setOf("being", "going", "doing", "kidding", "joking", "welcome", "right", "wrong", "so", "not", "too", "very", "really", "always", "never", "gonna", "such", "a", "an", "the", "sure", "late", "early", "sorry", "lucky", "amazing", "awesome", "beautiful", "ready", "here", "there", "ok", "okay", "fine", "funny", "crazy", "weird") || g(m, 3).endsWith("ing")) {
                keepCase(g(m, 1), "you're") + g(m, 2) + g(m, 3)
            } else null
        }
        t = fix(t, """\b(your)(\s+)(free|home|done|back|ready|here|there|able|busy|awake|up|out|right|wrong|welcome|sure|late|sick)(?=\s*(?:[.,!?]|$|\s+(?:to|now|then|later|tonight|tomorrow|today|already|yet|lol)\b))""", "Fixed “your” / “you’re”") {
            keepCase(g(it, 1), "you're") + g(it, 2) + g(it, 3)
        }
        t = fix(t, """\b(you're)(\s+)($NOUNS)\b""", "Fixed “your” / “you’re”") { m ->
            if (g(m, 3).lowercase() in setOf("best", "help", "time", "way")) null else keepCase(g(m, 1), "your") + g(m, 2) + g(m, 3)
        }
        // their / there / they're
        t = fix(t, """\b(their)(\s+)(is|are|was|were|will be|has been|have been)\b""", "Fixed “their” / “there”") { keepCase(g(it, 1), "there") + g(it, 2) + g(it, 3) }
        t = fix(t, """\b(over|in|from|put it|go|get|be)(\s+)(their)(?=\s*(?:[.,!?]|$))""", "Fixed “their” / “there”") { g(it, 1) + g(it, 2) + keepCase(g(it, 3), "there") }
        t = fix(t, """\b(their)(\s+)(going|coming|not|so|very|really|always|never|gonna|happy|ready|late|right|wrong|here|there|all|both|$ING)\b""", "Fixed “their” / “they’re”") { m ->
            keepCase(g(m, 1), "they're") + g(m, 2) + g(m, 3)
        }
        t = fix(t, """\b(there)(\s+)($NOUNS)\b""", "Fixed “their” / “there”") { m ->
            if (g(m, 3).lowercase() in setOf("way", "time", "end", "side", "best", "help", "turn")) null else keepCase(g(m, 1), "their") + g(m, 2) + g(m, 3)
        }
        t = fix(t, """\b(there)(\s+)(going|coming|leaving|doing|getting|trying|playing|working|waiting|gonna|always|never|not|so)\b""", "Fixed “there” / “they’re”") { m ->
            if (Regex("""(?i)\b(is|are|was|were|over|out|in)\s*$""").containsMatchIn(t.substring(0, m.range.first))) null
            else keepCase(g(m, 1), "they're") + g(m, 2) + g(m, 3)
        }
        // "they're home / family / friends" is fine; only clear possessions are fixed.
        t = fix(t, """\b(they're)(\s+)(car|house|phone|dog|cat|kids|children|parents|own|names|money|room|team|mom|dad|job|stuff|fault|problem)\b""", "Fixed “their” / “there”") { m ->
            keepCase(g(m, 1), "their") + g(m, 2) + g(m, 3)
        }
        // then / than after comparatives
        val notComparative = setOf("after", "never", "ever", "over", "under", "whether", "either", "neither", "together", "later", "remember", "answer", "number", "water", "paper", "sooner", "however", "whenever", "wherever", "whatever", "forever", "summer", "winter", "dinner", "brother", "sister", "mother", "father", "teacher", "player", "computer", "corner", "letter", "matter", "power", "order", "offer", "enter", "consider", "deliver", "discover", "gather", "manager", "member", "partner", "customer", "user", "driver", "officer", "soccer", "super", "per", "her", "were", "here", "there", "where")
        t = fix(t, """\b(more|less|rather|fewer|other|[a-z]{2,}er)(\s+)(then)\b""", "Fixed “then” / “than”") { m ->
            val w = g(m, 1).lowercase()
            if (w in notComparative) null else g(m, 1) + g(m, 2) + keepCase(g(m, 3), "than")
        }
        t = fix(t, """\b(then)(\s+)(expected|usual|ever|before|i thought|we thought|planned)\b""", "Fixed “then” / “than”") { m ->
            if (Regex("""(?i)\b(more|less|fewer|[a-z]{2,}er)\b""").containsMatchIn(t.substring(0, m.range.first))) keepCase(g(m, 1), "than") + g(m, 2) + g(m, 3) else null
        }
        // to / too
        t = fix(t, """\b(me|you|us|him|her|them|it|this|that|i|we|they|he|she)(\s+)(to)(?=\s*(?:[.,!?)]|$))""", "Fixed “to” / “too”") { g(it, 1) + g(it, 2) + keepCase(g(it, 3), "too") }
        t = fix(t, """\b(to)(\s+)(much|many|late|early|soon|bad|far|long|big|small|hot|cold|fast|slow|expensive|tired|busy|good|hard|easy|young|old|loud|cute)(?=\s*(?:[.,!?]|$|\s+(?:to|for|now|and|but|so|lol)\b))""", "Fixed “to” / “too”") {
            keepCase(g(it, 1), "too") + g(it, 2) + g(it, 3)
        }
        // lose / loose
        t = fix(t, """\b(to|don't|do not|will|won't|gonna|might|can|could|would|not|never|didn't|did|going to|cannot|can't)(\s+)(loose)\b""", "Fixed “lose” / “loose”") { g(it, 1) + g(it, 2) + keepCase(g(it, 3), "lose") }
        // fewer / less
        t = fix(t, """\b(less)(\s+)(people|things|items|cars|mistakes|questions|days|hours|minutes|years|words|times|friends|students|calls|messages|options|problems)\b""", "Fixed “fewer” / “less”") { keepCase(g(it, 1), "fewer") + g(it, 2) + g(it, 3) }
        // could of → could have
        t = fix(t, """\b(could|should|would|might|must)(\s+)(of)\b""", "Fixed “could have”") { g(it, 1) + g(it, 2) + keepCase(g(it, 3), "have") }
        // supposed to / used to
        t = fix(t, """\b(am|is|are|was|were|be|been|being|i'm|you're|we're|they're|he's|she's|it's|not)(\s+)(suppose)(\s+to)\b""", "Fixed “supposed to”") { g(it, 1) + g(it, 2) + keepCase(g(it, 3), "supposed") + g(it, 4) }
        t = fix(t, """(?<!did |didn't |didnt |not )\b(i|we|you|they|he|she|it|get|got)(\s+)(use)(\s+to)\b""", "Fixed “used to”") { g(it, 1) + g(it, 2) + keepCase(g(it, 3), "used") + g(it, 4) }
        // effect / affect
        t = fix(t, """\b(an|the|no|any|side)(\s+)(affect)\b""", "Fixed “effect” / “affect”") { g(it, 1) + g(it, 2) + keepCase(g(it, 3), "effect") }
        return t
    }

    private val MODALS = setOf("does", "did", "do", "will", "would", "can", "could", "should", "may", "might", "must", "to", "let", "make", "help", "doesn't", "didn't", "won't", "can't", "if", "wish", "shall")
    private val THIRD_PERSON = mapOf(
        "go" to "goes", "do" to "does", "have" to "has", "want" to "wants", "need" to "needs", "like" to "likes",
        "say" to "says", "know" to "knows", "think" to "thinks", "make" to "makes", "get" to "gets", "come" to "comes",
        "take" to "takes", "see" to "sees", "love" to "loves", "hate" to "hates", "work" to "works", "play" to "plays",
        "live" to "lives", "feel" to "feels", "look" to "looks", "seem" to "seems", "try" to "tries", "watch" to "watches",
        "eat" to "eats", "drink" to "drinks", "call" to "calls", "tell" to "tells", "give" to "gives", "run" to "runs"
    )

    private fun precededByModal(t: String, at: Int): Boolean {
        val before = t.substring(0, at).trimEnd()
        val w = Regex("""([A-Za-z']+)$""").find(before)?.value?.lowercase() ?: return false
        return w in MODALS
    }

    private fun agreement(t0: String): String {
        var t = t0
        t = fix(t, """\b(he|she|it)(\s+)(don't|dont)\b""", "Fixed subject–verb agreement") { m ->
            if (precededByModal(t, m.range.first)) null else g(m, 1) + g(m, 2) + keepCase(g(m, 3), "doesn't")
        }
        t = fix(t, """\b(he|she|it)(\s+)(${THIRD_PERSON.keys.joinToString("|")})\b""", "Fixed subject–verb agreement") { m ->
            val clauseStart = Regex("""(?i)(^|[.!?,;]\s*|\b(and|but|so|because|when|that|think|guess|hope|know|said|says)\s+)$""").containsMatchIn(t.substring(0, m.range.first))
            if (precededByModal(t, m.range.first) || (g(m, 1).equals("it", true) && !clauseStart)) null else g(m, 1) + g(m, 2) + keepCase(g(m, 3), THIRD_PERSON[g(m, 3).lowercase()]!!)
        }
        // "my friend dont" → "doesn't" (a singular noun after my / the / this …)
        t = fix(t, """\b(my|his|her|the|this|that|our|your|their)(\s+)([a-z]*[a-rt-z])(\s+)(don't|dont)\b""", "Fixed subject–verb agreement") { m ->
            if (g(m, 3).lowercase() in setOf("children", "people", "men", "women", "police", "feet", "teeth", "mice", "data", "staff", "family", "team")) null
            else g(m, 1) + g(m, 2) + g(m, 3) + g(m, 4) + keepCase(g(m, 5), "doesn't")
        }
        t = fix(t, """\b(we|you|they)(\s+)(was)\b""", "Fixed subject–verb agreement") { g(it, 1) + g(it, 2) + keepCase(g(it, 3), "were") }
        t = fix(t, """\b(we|you|they)(\s+)(is)\b""", "Fixed subject–verb agreement") { g(it, 1) + g(it, 2) + keepCase(g(it, 3), "are") }
        t = fix(t, """\b(he|she|it)(\s+)(were)\b""", "Fixed subject–verb agreement") { m ->
            if (precededByModal(t, m.range.first) || Regex("""(?i)\b(if|wish|as though|as if)\s*$""").containsMatchIn(t.substring(0, m.range.first))) null
            else g(m, 1) + g(m, 2) + keepCase(g(m, 3), "was")
        }
        t = fix(t, """\b(he|she)(\s+)(are)\b""", "Fixed subject–verb agreement") { g(it, 1) + g(it, 2) + keepCase(g(it, 3), "is") }
        t = fix(t, """\b(where|what|how|why|who|when)(\s+)(is|was)(\s+)(you|we|they)\b""", "Fixed subject–verb agreement") { m ->
            g(m, 1) + g(m, 2) + keepCase(g(m, 3), if (g(m, 3).equals("is", true)) "are" else "were") + g(m, 4) + g(m, 5)
        }
        t = fix(t, """\b(I)(\s+)(is|are)\b""", "Fixed subject–verb agreement") { g(it, 1) + g(it, 2) + keepCase(g(it, 3), "am") }
        t = fix(t, """\b(I)(\s+)(has)\b""", "Fixed subject–verb agreement") { g(it, 1) + g(it, 2) + keepCase(g(it, 3), "have") }
        return t
    }

    private val PARTICIPLE = mapOf(
        "went" to "gone", "ate" to "eaten", "saw" to "seen", "came" to "come", "did" to "done", "ran" to "run",
        "took" to "taken", "wrote" to "written", "gave" to "given", "broke" to "broken", "spoke" to "spoken",
        "knew" to "known", "drank" to "drunk", "swam" to "swum", "began" to "begun", "sang" to "sung", "rode" to "ridden",
        "drove" to "driven", "chose" to "chosen", "forgot" to "forgotten", "flew" to "flown", "threw" to "thrown",
        "grew" to "grown", "fell" to "fallen", "stole" to "stolen", "wore" to "worn", "hid" to "hidden",
        "became" to "become", "shook" to "shaken", "froze" to "frozen", "woke" to "woken", "tore" to "torn"
    )
    private val BASE = mapOf(
        "went" to "go", "saw" to "see", "told" to "tell", "came" to "come", "ate" to "eat", "took" to "take",
        "got" to "get", "made" to "make", "said" to "say", "gave" to "give", "knew" to "know", "thought" to "think",
        "bought" to "buy", "ran" to "run", "wrote" to "write", "brought" to "bring", "sent" to "send", "spent" to "spend",
        "met" to "meet", "heard" to "hear", "kept" to "keep", "felt" to "feel", "paid" to "pay", "sold" to "sell",
        "taught" to "teach", "caught" to "catch", "slept" to "sleep", "drove" to "drive", "forgot" to "forget",
        "broke" to "break", "wanted" to "want", "needed" to "need", "liked" to "like", "tried" to "try",
        "called" to "call", "asked" to "ask", "played" to "play", "worked" to "work", "watched" to "watch",
        "finished" to "finish", "started" to "start", "loved" to "love", "looked" to "look", "talked" to "talk",
        "walked" to "walk", "seen" to "see", "gone" to "go", "eaten" to "eat", "done" to "do"
    )

    private fun verbForms(t0: String): String {
        var t = t0
        t = fix(t, """\b(have|has|had|I've|you've|we've|they've|haven't|hasn't|hadn't)(\s+)(${PARTICIPLE.keys.joinToString("|")})\b""", "Fixed verb form") { m ->
            g(m, 1) + g(m, 2) + keepCase(g(m, 3), PARTICIPLE[g(m, 3).lowercase()]!!)
        }
        t = fix(t, """\b(did|didn't|didnt|does|doesn't|do|don't|will|won't|would|can|can't|could|should|may|might|must)(\s+)(you\s+|we\s+|they\s+|he\s+|she\s+|it\s+|I\s+|not\s+)?(${BASE.keys.joinToString("|")})\b""", "Fixed verb form") { m ->
            val v = g(m, 4).lowercase()
            if (v == "done" && g(m, 1).lowercase() in setOf("will", "would", "can", "could", "should", "may", "might", "must")) null
            else g(m, 1) + g(m, 2) + g(m, 3) + keepCase(g(m, 4), BASE[v]!!)
        }
        // "I have gone there yesterday" → "I went there yesterday" (a finished past time)
        val pastOf = mapOf("gone" to "went", "eaten" to "ate", "seen" to "saw", "come" to "came", "done" to "did", "run" to "ran",
            "taken" to "took", "written" to "wrote", "given" to "gave", "broken" to "broke", "spoken" to "spoke", "known" to "knew",
            "drunk" to "drank", "begun" to "began", "driven" to "drove", "forgotten" to "forgot", "flown" to "flew", "been" to "was",
            "bought" to "bought", "made" to "made", "had" to "had", "got" to "got", "told" to "told", "said" to "said",
            "met" to "met", "lost" to "lost", "left" to "left", "sent" to "sent", "found" to "found")
        val pastTime = """yesterday|last\s+(?:night|week|weekend|month|year|time|monday|tuesday|wednesday|thursday|friday|saturday|sunday)|\d+\s+\w+\s+ago|ago\b|the other day"""
        t = fix(t, """\b(I|you|we|they|he|she|it)(\s+)(have|has|'ve)(\s+)(${pastOf.keys.joinToString("|")}|[a-z]+ed)\b(?=[^.!?\n]*\b(?:$pastTime))""", "Fixed verb tense") { m ->
            // "since …", "for ten years", "already", "just", "ever" keep the perfect.
            val rest = t.substring(m.range.first).split(Regex("[.!?\n]"))[0]
            if (Regex("""(?i)\b(since|already|just|ever|never|yet|for\s+(?:\d+|a|an|ten|two|three|many|several|some)\b)""").containsMatchIn(rest)) return@fix null
            val v = g(m, 5).lowercase()
            if (g(m, 1).lowercase() in setOf("he", "she", "it") && v == "been") g(m, 1) + g(m, 2) + "was"
            else if (v == "been") g(m, 1) + g(m, 2) + (if (g(m, 1).equals("I", true)) "was" else "were")
            else g(m, 1) + g(m, 2) + (pastOf[v] ?: g(m, 5))
        }
        // "I seen it" → "I saw it", "we done that" → "we did that"
        t = fix(t, """\b(I|you|we|they|he|she)(\s+)(seen|done)(?=\s+(?:it|him|her|them|that|this|the|a|my|your|his|their|our|yesterday|today|before)\b)""", "Fixed verb form") { m ->
            g(m, 1) + g(m, 2) + keepCase(g(m, 3), if (g(m, 3).lowercase() == "seen") "saw" else "did")
        }
        return t
    }

    private val COMPARATIVE = Regex("""(?i)^(taller|bigger|better|worse|faster|slower|smaller|larger|older|younger|smarter|easier|harder|happier|cheaper|stronger|weaker|longer|shorter|higher|lower|nicer|prettier|funnier|richer|poorer|closer|cooler|hotter|colder|warmer|louder|quieter|safer|busier|crazier|tallest|biggest|best|worst|fastest|smallest|largest|oldest|youngest|smartest|easiest|hardest|happiest|cheapest|strongest|longest|shortest|highest|lowest|nicest|prettiest|funniest)$""")

    private fun comparatives(t: String): String =
        fix(t, """\b(more|most)\s+([a-z]+)\b""", "Removed double comparative") { m ->
            if (COMPARATIVE.matches(g(m, 2))) keepCase(g(m, 1), g(m, 2)) else null
        }

    private fun articles(t: String): String =
        fix(t, """\b(a|an)(\s+)([A-Za-z][A-Za-z'-]*)""", "Fixed “a” / “an”") { m ->
            val want = if (startsWithVowelSound(g(m, 3))) "an" else "a"
            if (g(m, 1).lowercase() == want) null else keepCase(g(m, 1), want) + g(m, 2) + g(m, 3)
        }

    fun startsWithVowelSound(word: String): Boolean {
        val acronym = word.length >= 2 && word.all { it.isUpperCase() || it.isDigit() }
        val w = word.lowercase()
        if (acronym && !(word.length >= 4 && word.any { it in "AEIOU" })) return word[0] in "AEFHILMNORSX"
        if (Regex("""^(hour|honest|honou?r|heir|herb)""").containsMatchIn(w)) return true
        if (Regex("""^(uni(?!n|mp|nt|ns|nh|nv)|use|usu|usa|uti|ura|ure|uri|uro|eu|ewe|one\b|one-|once|ufo|uk\b|u\b|ubiq|uvu)""").containsMatchIn(w)) return false
        return w[0] in "aeiou"
    }

    private val NEVER_DOUBLED = "the|a|an|to|of|and|in|on|is|it|i|you|for|at|my|with|be|are|was|we|they|your|this"

    private fun doubledWords(t: String): String =
        fix(t, """\b($NEVER_DOUBLED)\s+\1\b""", "Removed repeated word") { g(it, 1) }

    private fun pronounCase(t0: String): String {
        val subj = mapOf("me" to "I", "him" to "he", "her" to "she", "them" to "they", "us" to "we")
        // "me and him went" → "he and I went" (start of a sentence, before a verb)
        return fix(t0, """(^|[.!?]\s+)(me|him|her|them|us)\s+and\s+(me|him|her|them|us)(?=\s+(?:went|are|were|was|have|had|will|can|could|should|go|got|did|do|like|love|want|need|met|saw|played|made)\b)""", "Fixed pronouns") { m ->
            val a = g(m, 2).lowercase(); val b = g(m, 3).lowercase()
            val other = if (a == "me") b else a
            g(m, 1) + "${subj[other]} and I"
        }
    }

    private fun properNouns(t: String): String =
        fix(t, """\b(monday|tuesday|wednesday|thursday|friday|saturday|sunday|january|february|april|june|july|august|september|october|november|december|english|spanish|french|german|american|british|christmas|easter|halloween)\b""", "Capitalised names of days and months") { m ->
            if (g(m, 1)[0].isUpperCase()) null else g(m, 1).replaceFirstChar { it.uppercaseChar() }
        }

    private fun capitalise(t: String): String =
        fix(t, """(^\s*|[.!?]\s+|\n\s*)([a-z])""", "Capitalised the start of sentences") { m ->
            g(m, 1) + g(m, 2).uppercase()
        }

    private val QUESTION_START = Regex("""(?i)^(what|what's|where|where's|when|why|who|who's|whom|whose|which|how|how's|can|could|would|will|should|shall|do|does|did|is|are|am|was|were|have|has|may|might|wanna)\b|^(don't|doesn't|didn't|isn't|aren't|won't|can't|wouldn't|couldn't|shouldn't)\s+(you|we|they|he|she|it|i)\b""")

    private fun terminal(t: String): String {
        val trimmed = t.trimEnd()
        if (trimmed.isEmpty()) return t
        val last = trimmed.last()
        if (last in ".!?…:;)]\"'”’" || last == '' || !(last.isLetterOrDigit())) return t
        val sentenceStart = maxOf(trimmed.lastIndexOfAny(charArrayOf('.', '!', '?', '\n')) + 1, 0)
        val sentence = trimmed.substring(sentenceStart).trim()
        if (sentence.split(Regex("\\s+")).size < 2) return t
        changes += "Added end punctuation"
        return trimmed + (if (QUESTION_START.containsMatchIn(sentence)) "?" else ".") + t.substring(trimmed.length)
    }
}
