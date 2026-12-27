package app.freesheet

import java.text.Normalizer
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * How alike two stories, or two groups of them, must be on average to count as the same event. Set on 804 real
 * stories: below 0.36 different events started to be joined. A missed join does less harm than a wrong one.
 */
const val SAME_EVENT = 0.36
private const val APART = 48 * HOUR

private val COMMON = """a about after again against all also am amid among an and any are around as at back be because been before being
    between both but by can could day days did do does during each even ever every few first for from get gets go going had has have he her here
    him his how if in into is it its just last latest like live made make makes many may might more most much my near new news next no not
    now of off on one only or other our out over own people per report reports said say says see set she should since so some still story such
    take takes than that the their them then there these they this those through time to today told too two three four five under
    until up update us use very video want was watch way we week weeks well were what when where which while who why will with would year
    years yet you your""".split(Regex("\\s+")).toSet()
private val BREAK = Regex("[^\\p{L}\\p{N}]+")
private val ACCENT = Regex("\\p{M}+")
private val POSSESSIVE = Regex("['’]s\\b")

/** The telling words of a text, with plurals and verb endings trimmed so "strikes" and "strike" agree. */
fun wordsOf(text: String): List<String> = Normalizer.normalize(text, Normalizer.Form.NFD).replace(ACCENT, "")
    .replace("U.S.", "America").replace("US ", "America ").replace("U.K.", "UK").lowercase().replace(POSSESSIVE, "")
    .split(BREAK).filter { it.length > 1 && it !in COMMON }.map(::stem)

private fun stem(w: String) = when {
    w.length > 5 && w.endsWith("ies") -> w.dropLast(3) + "y"
    w.length > 6 && w.endsWith("ing") -> w.dropLast(3)
    w.length > 5 && w.endsWith("ed") -> w.dropLast(2)
    w.length > 5 && (w.endsWith("shes") || w.endsWith("ches") || w.endsWith("sses")) -> w.dropLast(2)
    w.length > 3 && w.endsWith("s") && !w.endsWith("ss") -> w.dropLast(1)
    else -> w
}.removeSuffix("e")

/**
 * Finds reports of the same event, on the phone. Each story becomes its telling words, where a word few stories
 * use counts for more. Returns a group number for the link of each story that has company.
 */
fun findGroups(stories: List<Story>, alike: Double = SAME_EVENT, trace: ((Story, Story, Double) -> Unit)? = null): Map<String, Int> {
    val all = stories.distinctBy { it.link }
    val counts = all.map { s ->
        HashMap<String, Double>().apply {
            wordsOf(s.title).forEach { merge(it, 2.0, Double::plus) }
            wordsOf(s.summary).forEach { merge(it, 1.0, Double::plus) }
        }
    }
    val spread = HashMap<String, Int>()
    counts.forEach { c -> c.keys.forEach { spread.merge(it, 1, Int::plus) } }
    // Repeating a word adds little, and each story ends up the same length whatever its outlet's style.
    val vectors = counts.map { c ->
        val v = c.mapValues { (w, n) -> (1 + ln(n)) * ln((all.size + 1.0) / spread.getValue(w)) }
        val size = sqrt(v.values.sumOf { it * it }).coerceAtLeast(1e-9)
        v.mapValues { it.value / size }
    }
    val users = HashMap<String, MutableList<Int>>()
    vectors.forEachIndexed { i, v -> v.keys.forEach { users.getOrPut(it) { ArrayList() } += i } }

    val score = Array(all.size) { HashMap<Int, Double>() }
    vectors.forEachIndexed { i, v ->
        val sums = HashMap<Int, Double>()
        val shared = HashMap<Int, Int>()
        for ((w, x) in v) for (j in users.getValue(w)) if (j > i) {
            sums.merge(j, x * vectors[j].getValue(w), Double::plus)
            shared.merge(j, 1, Int::plus)
        }
        for ((j, x) in sums) {
            val a = all[i].time; val b = all[j].time
            // One word in common says little, however rare it is.
            if (a == null || b == null || abs(a - b) > APART || shared.getValue(j) < 2) continue
            score[i][j] = x; score[j][i] = x
            if (trace != null) trace(all[i], all[j], x)
        }
    }

    // Join the most alike pair first. Whole groups are compared, so a chain of loose links cannot tie two events together.
    val group = IntArray(all.size) { it }
    val members = HashMap<Int, List<Int>>().apply { all.indices.forEach { put(it, listOf(it)) } }
    val pairs = score.flatMapIndexed { i, row -> row.filter { it.key > i && it.value >= alike }.map { Triple(i, it.key, it.value) } }.sortedByDescending { it.third }
    for ((i, j, _) in pairs) {
        if (group[i] == group[j]) continue
        val a = members.getValue(group[i]); val b = members.getValue(group[j])
        if (a.sumOf { x -> b.sumOf { y -> score[x][y] ?: 0.0 } } / (a.size * b.size) < alike) continue
        members.remove(group[j]); members[group[i]] = a + b
        b.forEach { group[it] = group[i] }
    }
    return members.filterValues { it.size > 1 }.flatMap { (g, own) -> own.map { all[it].link to g } }.toMap()
}
/** Two parts of one organisation are one voice. */
private fun voice(s: Story) = outletName(s.outlet).let { if (it.startsWith("BBC ")) "BBC" else it }

/** The reports in a group, leaving out AI rewrites, which add no reporting of their own. */
fun reportsIn(group: List<Story>) = group.filter { !isAiWritten(it.outlet) }

/** How many organisations did their own report. */
fun voicesIn(group: List<Story>) = reportsIn(group).map(::voice).toSet().size

/** Worth comparing only if at least two organisations did their own report. */
fun isCoverage(group: List<Story>) = voicesIn(group) > 1
