package org.iosclone.keyboard.ui

import java.io.File

/** The grammar test set: (input, expected); expected == input for sentences that must stay as they are. */
object GrammarCases {
    var file = "grammar_cases.tsv"
    val cases: List<Pair<String, String>> get() = load(file)

    fun load(name: String): List<Pair<String, String>> =
        File("src/test/resources/$name").readLines().filter { it.isNotBlank() && !it.startsWith("#") }.map {
            val t = it.indexOf('\t'); if (t < 0) it to it else it.substring(0, t) to it.substring(t + 1)
        }

    class Score(val fixed: Int, val broken: Int, val nErr: Int, val nOk: Int, val misses: List<String>) {
        override fun toString() = "errors fixed exactly: $fixed/$nErr, correct sentences damaged: $broken/$nOk"
    }

    fun score(proofread: (String) -> String): Score {
        var fixed = 0; var broken = 0; var nErr = 0; var nOk = 0
        val miss = ArrayList<String>()
        for ((input, want) in cases) {
            val got = proofread(input)
            if (input == want) { nOk++; if (got != want) { broken++; miss += "DAMAGED: $input → $got" } }
            else { nErr++; if (got == want) fixed++ else miss += "$input → $got (want $want)" }
        }
        return Score(fixed, broken, nErr, nOk, miss)
    }
}
