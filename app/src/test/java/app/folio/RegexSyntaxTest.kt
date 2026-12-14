package app.folio

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Android compiles regular expressions with ICU, which is stricter than the JVM these tests run on:
 * an unescaped `{` or `}` that isn't a `{n,m}` quantifier compiles here but throws on a phone.
 * (`\{\{[^}]*}}` once made every Wikisource search fail.) This reads the app's own source and
 * checks every regex literal for braces ICU would reject.
 */
class RegexSyntaxTest {
    @Test fun regexLiteralsHaveNoBareBraces() {
        val root = File("src/main/java")
        assertTrue("run from the app module", root.isDirectory)
        val literal = Regex("""Regex\(\s*(?:"{3}(.*?)"{3}|"((?:[^"\\]|\\.)*)")""")
        val problems = root.walkTopDown().filter { it.extension == "kt" }.flatMap { file ->
            file.readLines().withIndex().flatMap { (i, line) ->
                literal.findAll(line).mapNotNull { m ->
                    val pattern = m.groupValues[1].ifEmpty { unescapeKotlin(m.groupValues[2]) }
                    bareBrace(pattern)?.let { "${file.name}:${i + 1}: $it in $pattern" }
                }.toList()
            }
        }.toList()
        assertTrue(problems.joinToString("\n"), problems.isEmpty())
    }

    /** "\\s+" as written in an ordinary Kotlin string, to the pattern it makes. */
    private fun unescapeKotlin(s: String) = s.replace("\\\\", "\u0000").replace("\\\"", "\"").replace("\u0000", "\\")

    /** The first brace ICU would refuse, or null. Interpolated `$name` parts count as plain text. */
    private fun bareBrace(p: String): String? {
        var i = 0
        var inClass = false
        while (i < p.length) {
            val c = p[i]
            when {
                c == '\\' -> i++
                inClass -> if (c == ']') inClass = false
                c == '[' -> { inClass = true; if (p.getOrNull(i + 1) == ']') i++ }
                c == '{' -> {
                    val end = p.indexOf('}', i)
                    if (end < 0 || !p.substring(i + 1, end).matches(Regex("\\d+(,\\d*)?"))) return "bare '{' at $i"
                    i = end
                }
                c == '}' -> return "bare '}' at $i"
            }
            i++
        }
        return null
    }
}
