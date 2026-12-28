package com.mtgscanner.app.data

/** One numbered rule, such as "702.2a", with its examples. */
data class Rule(val number: String, val text: String, val examples: List<String> = emptyList())

/** Such as "702. Keyword Abilities". */
data class RuleSection(val number: String, val title: String, val rules: List<Rule>)

/** Such as "7. Additional Rules". */
data class RuleChapter(val number: String, val title: String, val sections: List<RuleSection>)

data class Term(val name: String, val text: String) {
    /** The first rule it points to. */
    val rule: String? get() = SEE.find(text)?.groupValues?.get(1)
}

private val SEE = Regex("""rules? (\d{3}(?:\.\d+[a-z]?)?)""")

/** What a search turned up: a term from the glossary, or a rule and the section it's in. */
sealed interface RuleHit {
    data class Glossary(val term: Term) : RuleHit
    data class InRules(val section: RuleSection, val rule: Rule) : RuleHit
}

/** Magic's Comprehensive Rules. */
class RuleBook(val effective: String?, val chapters: List<RuleChapter>, val glossary: List<Term>) {
    private val sections = chapters.flatMap { it.sections }
    fun section(number: String) = sections.find { it.number == number.take(3) }

    /** By number, or with every word in it. What's named after the words comes first. */
    fun search(query: String, limit: Int = 60): List<RuleHit> {
        val text = plain(query)
        if (text.length < 2) return emptyList()
        if (text.first().isDigit()) {
            val exact = sections.flatMap { s -> s.rules.filter { it.number.startsWith(text.trimEnd('.')) }.map { RuleHit.InRules(s, it) } }
            if (exact.isNotEmpty()) return exact.take(limit)
        }
        val words = text.split(" ").filter { it.isNotEmpty() }
        fun fits(where: String) = words.all { it in where }
        // Being called what was typed comes first, then being about it, then the exact words, and then all of them somewhere.
        val terms = searchable.first.filter { fits(it.name) || fits(it.text) }.map {
            it.hit to when { it.name == text -> 0; it.name.startsWith(text) -> 2; fits(it.name) -> 3; text in it.text -> 6; else -> 8 }
        }
        val rules = searchable.second.filter { fits(it.text) }.map {
            // A keyword's first rule is only its name.
            it.hit to when {
                it.text == text -> 1
                it.text.length < 60 && it.text.startsWith(text) -> 4
                words.any { word -> word.length > 3 && word in it.name } -> 5
                text in it.text -> 6
                else -> 7
            }
        }
        return (terms + rules).sortedBy { it.second }.map { it.first }.take(limit)
    }

    /** For rules, [name] is their section's. */
    private class Searchable(val name: String, val text: String, val hit: RuleHit)

    /** Every term and rule, ready to be searched. */
    private val searchable by lazy {
        glossary.map { Searchable(plain(it.name), plain(it.text), RuleHit.Glossary(it)) } to
            sections.flatMap { s -> plain(s.title).let { title -> s.rules.map { Searchable(title, plain(it.text), RuleHit.InRules(s, it)) } } }
    }

    companion object {
        private val CHAPTER = Regex("""^(\d)\. (.+)$""")
        private val SECTION = Regex("""^(\d{3})\. (.+)$""")
        private val RULE = Regex("""^(\d{3}\.\d+[a-z]?)\.? (.+)$""")
        private val EFFECTIVE = Regex("""effective as of ([^.\n]+)""")

        /** Ignores case, and the way quotes and dashes are written. */
        private fun plain(text: String) = text.lowercase().replace('’', '\'').replace('‘', '\'').replace('“', '"').replace('”', '"')
            .replace('—', '-').replace('–', '-').trim().trimEnd('.')

        /** Reads the text file that Wizards publishes. Null if it isn't laid out as expected. */
        fun parse(text: String): RuleBook? {
            val lines = text.removePrefix("\uFEFF").lines().map { it.trim() }
            // The contents list the same headings, so the rules start at the second time each is seen.
            val start = lines.indexOfLast { it == "1. Game Concepts" }
            val words = lines.indexOfLast { it == "Glossary" }
            val credits = lines.indexOfLast { it == "Credits" }
            if (start < 0 || words < start) return null

            val chapters = mutableListOf<Triple<String, String, MutableList<RuleSection>>>()
            var section: Pair<String, String>? = null
            var rules = mutableListOf<Rule>()
            fun close() {
                section?.let { chapters.lastOrNull()?.third?.add(RuleSection(it.first, it.second, rules)) }
                section = null
                rules = mutableListOf()
            }
            lines.subList(start, words).filter { it.isNotEmpty() }.forEach { line ->
                val rule = RULE.find(line)
                val heading = SECTION.find(line)
                val chapter = CHAPTER.find(line)
                when {
                    rule != null -> rules += Rule(rule.groupValues[1], rule.groupValues[2])
                    heading != null -> { close(); section = heading.groupValues[1] to heading.groupValues[2] }
                    chapter != null && section?.first?.startsWith(chapter.groupValues[1]) != true -> {
                        close()
                        chapters += Triple(chapter.groupValues[1], chapter.groupValues[2], mutableListOf())
                    }
                    rules.isEmpty() -> Unit
                    line.startsWith("Example:") -> rules[rules.lastIndex] = rules.last().run { copy(examples = examples + line.removePrefix("Example:").trim()) }
                    else -> rules[rules.lastIndex] = rules.last().run { copy(text = text + "\n" + line) }
                }
            }
            close()

            val glossary = lines.subList(words + 1, if (credits > words) credits else lines.size).joinToString("\n").split(Regex("\n{2,}"))
                .map { it.trim().lines() }.filter { it.size > 1 }.map { Term(it.first(), it.drop(1).joinToString("\n")) }
            return RuleBook(
                EFFECTIVE.find(text)?.groupValues?.get(1)?.trim(), chapters.map { RuleChapter(it.first, it.second, it.third) }, glossary,
            ).takeIf { it.chapters.sumOf { c -> c.sections.size } > 0 }
        }
    }
}
