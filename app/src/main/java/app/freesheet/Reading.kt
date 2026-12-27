package app.freesheet

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val NUMBERS = listOf("No", "One", "Two", "Three", "Four", "Five", "Six", "Seven", "Eight", "Nine", "Ten", "Eleven", "Twelve")
private fun count(n: Int) = "${NUMBERS.getOrNull(n) ?: n} ${if (n == 1) "story" else "stories"}"

@Composable
fun SavedScreen(shelf: Shelf, now: Long, mornings: (Boolean) -> Unit, start: () -> Unit, open: (Story) -> Unit) {
    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), contentPadding = PaddingValues(top = 28.dp, bottom = 28.dp)) {
        item("top") {
            Column(Edge.padding(bottom = 20.dp), Arrangement.spacedBy(20.dp)) {
                Title("Saved")
                Column(Modifier.fillMaxWidth().clip(Rounded).background(Yellow).padding(18.dp), Arrangement.spacedBy(8.dp)) {
                    Text("Morning edition", Modifier.semantics { heading() }, style = headline(24, 28), color = Print)
                    val e = shelf.edition
                    Text(
                        if (e != null) "${count(e.stories.size)}, collected at ${clock(e.at, now)}. When you reach the end, you are done."
                        else if (shelf.mornings) "Twelve stories, collected after 07:00 over Wi-Fi, or when you next open the app after that."
                        else "Twelve stories each morning, with an end. Switched off.",
                        style = Body.copy(color = Print),
                    )
                    if (e != null) Button(start, Modifier.padding(top = 6.dp).heightIn(min = 48.dp), colors = ButtonDefaults.buttonColors(Print, Color.White)) {
                        Text("Start reading", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    }
                    Row(
                        Modifier.fillMaxWidth().toggleable(shelf.mornings, role = Role.Switch, onValueChange = mornings).heightIn(min = 48.dp),
                        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
                    ) {
                        Text("Make one every morning", Modifier.weight(1f), color = Print, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        GreenSwitch(shelf.mornings, onYellow = true)
                    }
                }
            }
        }
        if (shelf.saved.isEmpty()) item("none") {
            Text("Nothing saved yet. Open a story and tap the bookmark at the top to keep it here.", Edge, style = Body)
        }
        items(shelf.saved, key = { it.link }) { s ->
            HorizontalDivider(Edge, color = Rule)
            Column(Modifier.fillMaxWidth().clickable(role = Role.Button) { open(s) }.then(Edge).padding(vertical = 16.dp), Arrangement.spacedBy(6.dp)) {
                Text(s.title, style = headline(20, 24))
                Text(outletName(s.outlet) + if (s.body.isNotEmpty()) ". Ready to read offline" else ". Needs internet, opens on their site", style = Small)
            }
        }
    }
}

@Composable
fun EditionScreen(edition: Edition, another: Boolean, now: Long, list: LazyListState, open: (Story) -> Unit, back: () -> Unit) {
    LazyColumn(Modifier.fillMaxSize().statusBarsPadding(), list, PaddingValues(top = 8.dp, bottom = 40.dp)) {
        item("top") {
            IconButton(back, Modifier.padding(start = 8.dp).size(48.dp)) { Icon(painterResource(R.drawable.ic_back), "Back", tint = Ink) }
            Column(Edge.padding(top = 8.dp, bottom = 12.dp), Arrangement.spacedBy(4.dp)) {
                Title("Morning edition")
                Text("${count(edition.stories.size)}, collected at ${clock(edition.at, now)}", style = Small)
            }
        }
        itemsIndexed(edition.stories, key = { _, s -> s.link }, contentType = { i, _ -> if (i == 0) "lead" else "row" }) { i, s ->
            if (i > 0) HorizontalDivider(Edge, color = Rule)
            if (i == 0) Lead(s, now, 0, emptyList()) { open(s) } else StoryRow(s, now, 0, emptyList()) { open(s) }
        }
        item("end") {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp).fillMaxWidth().clip(Rounded).background(Yellow).padding(18.dp), Arrangement.spacedBy(8.dp)) {
                Text("That's the morning edition", Modifier.semantics { heading() }, style = headline(24, 28), color = Print)
                Text("You are done." + if (another) " The next one comes tomorrow." else "", style = Body.copy(color = Print))
                Button(back, Modifier.heightIn(min = 48.dp), colors = ButtonDefaults.buttonColors(Print, Color.White)) { Text("Finish", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
            }
        }
    }
}

/** The words of a story whose licence allows showing them in full, with the credit it asks for. */
@Composable
fun FullStory(s: Story, licence: Licence, textSize: Int, original: () -> Unit, terms: () -> Unit) {
    val lines = remember(s.body) { s.body.split('\n') }
    val minutes = remember(s.body) { (s.body.split(' ', '\n').size / 230).coerceAtLeast(1) }
    val day = s.time?.let { " on ${day(it)}" }.orEmpty()
    Text("${s.author.ifEmpty { "Written by ${outletName(s.outlet)}" }}. Originally appeared on ${outletName(s.outlet)}$day. $minutes minute read.", style = Small.copy(fontSize = 14.sp, lineHeight = 20.sp))
    TextButton(original, contentPadding = PaddingValues(0.dp)) { Text("See the original", color = Green, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
    val size = listOf(18, 21, 24)[textSize]
    val words = TextStyle(fontFamily = FontFamily.Serif, fontSize = size.sp, lineHeight = (size * 1.55f).sp, color = Ink)
    lines.forEach { line ->
        val text = line.trimStart(HEADING, BULLET, QUOTE)
        when (line.first()) {
            HEADING -> Text(text, Modifier.padding(top = 8.dp).semantics { heading() }, style = headline(size + 4, size + 9))
            BULLET -> Row(Modifier.semantics(mergeDescendants = true) {}) { Text("\u2022  ", style = words); Text(text, style = words) }
            QUOTE -> Text(text, Modifier.padding(start = 20.dp), style = words.copy(fontStyle = FontStyle.Italic, color = Soft))
            else -> Text(text, style = words)
        }
    }
    HorizontalDivider(color = Rule)
    Text("Shown in full because ${outletName(s.outlet)} licenses its words for reuse (${licence.name}). Pictures, videos and links are left out here and are on the original page.", style = Small.copy(fontSize = 14.sp, lineHeight = 21.sp))
    TextButton(terms, contentPadding = PaddingValues(0.dp)) { Text("Read the licence", color = Green, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
}
