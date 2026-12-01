package org.iosclone.keyboard.dictionary

/**
 * Wrong-word slips that autocorrect fixes from context as you type, like iOS: each
 * rule looks at the last few words when a word ends and only fires on unambiguous
 * phrases ("your welcome", "could of", "to much"), never on correct text.
 */
object ContextFixes {
    private class Rule(val re: Regex, val fix: (MatchResult) -> String)

    private fun keep(orig: String, repl: String) =
        if (orig.firstOrNull()?.isUpperCase() == true) repl.replaceFirstChar { it.uppercaseChar() } else repl

    private val rules = listOf(
        Rule(Regex("""(?i)\b(your)(\s+)(welcome|kidding|joking|right|wrong|so welcome|the best|amazing|awesome|sweet|beautiful|crazy|gonna|going|not|being)(\s+)$""")) {
            keep(it.groupValues[1], "you're") + it.groupValues[2] + it.groupValues[3] + it.groupValues[4]
        },
        Rule(Regex("""(?i)\b(could|should|would|might|must)(\s+)(of)(\s+)$""")) {
            it.groupValues[1] + it.groupValues[2] + "have" + it.groupValues[4]
        },
        Rule(Regex("""(?i)\b(their|there)(\s+)(going|coming|gonna|leaving)(\s+)$""")) {
            keep(it.groupValues[1], "they're") + it.groupValues[2] + it.groupValues[3] + it.groupValues[4]
        },
        // Only at the end of a phrase: "too much!", "it's too late." ("to many places" is fine).
        Rule(Regex("""(?i)\b(to)(\s+)(much|late|early|soon)([.!?,])$""")) { m ->
            keep(m.groupValues[1], "too") + m.groupValues[2] + m.groupValues[3] + m.groupValues[4]
        },
        Rule(Regex("""(?i)\b(alot)(\s+)$""")) { keep(it.groupValues[1], "a lot") + it.groupValues[2] },
        Rule(Regex("""(?i)\b(more|less|better|worse|bigger|smaller|faster|older|younger|rather)(\s+)(then)(\s+)$""")) {
            it.groupValues[1] + it.groupValues[2] + "than" + it.groupValues[4]
        }
    )

    /**
     * For the text before the cursor (ending in the space / punctuation just typed),
     * returns (characters to replace, replacement) or null.
     */
    fun fix(textBefore: String): Pair<Int, String>? {
        val tail = textBefore.takeLast(48)
        for (r in rules) {
            val m = r.re.find(tail) ?: continue
            if (m.range.last != tail.lastIndex) continue
            val out = r.fix(m)
            if (out != m.value) return m.value.length to out
        }
        return null
    }
}
