package app.freesheet

import java.io.File
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import org.json.JSONArray
import org.json.JSONObject

const val EDITION_SIZE = 12
private val EDITION_TIME: LocalTime = LocalTime.of(7, 0)

/** A short list of stories with an end. [day] counts days since 1970, [at] is when the stories were collected. */
data class Edition(val day: Long, val at: Long, val stories: List<Story>)

/** What is kept for later: saved stories, newest first, and the latest morning edition. */
data class Shelf(
    val saved: List<Story> = emptyList(),
    val edition: Edition? = null,
    /** Whether to make an edition every morning. */
    val mornings: Boolean = true,
    /** 0, 1 or 2, for stories shown in full. */
    val textSize: Int = 0,
) {
    fun isSaved(link: String) = saved.any { it.link == link }
    fun toggle(s: Story) = copy(saved = if (isSaved(s.link)) saved.filter { it.link != s.link } else listOf(s) + saved)
    fun find(link: String): Story? = (saved + edition?.stories.orEmpty()).firstOrNull { it.link == link }
}

fun today(now: Long, zone: ZoneId): Long = Instant.ofEpochMilli(now).atZone(zone).toLocalDate().toEpochDay()

/** True from 07:00 until the day's edition exists. */
fun Shelf.editionDue(now: Long, zone: ZoneId): Boolean =
    mornings && edition?.day != today(now, zone) && Instant.ofEpochMilli(now).atZone(zone).toLocalTime() >= EDITION_TIME

/** Milliseconds until the next 07:00. */
fun untilMorning(now: Long, zone: ZoneId): Long {
    val here = Instant.ofEpochMilli(now).atZone(zone)
    val next = here.toLocalDate().plusDays(if (here.toLocalTime() < EDITION_TIME) 0 else 1).atTime(EDITION_TIME).atZone(zone)
    return next.toInstant().toEpochMilli() - now
}

/** Headlines that open or present themselves as a guide. "Firm hacked: how to protect your data" is still news. */
private val GUIDE = Regex("""^how to\b|\bhere[’']s (how to|what to do)\b|^(the )?\d+ (things|tips|(best |easy |simple )?ways)\b|\bguide (to|for)\b""", RegexOption.IGNORE_CASE)

fun isGuide(title: String) = GUIDE.containsMatchIn(title)

/**
 * The first twelve stories of Today, in its order, without how-to guides or any already opened or in the last edition.
 * [desk] must hold only what the reader wants, as [without] gives. Null if there is nothing recent to make it from.
 */
fun makeEdition(desk: Desk, choices: Choices, last: Edition?, now: Long, zone: ZoneId): Edition? {
    val at = desk.checked ?: return null
    if (now - at !in 0..HOUR) return null
    val had = last?.stories.orEmpty().map { it.link }.toSet()
    val picked = desk.page.filter { it.link !in had && !isGuide(it.title) && !choices.wasOpened(it) }.take(EDITION_SIZE)
    return if (picked.isEmpty()) null else Edition(today(now, zone), at, picked)
}

private fun list(stories: List<Story>) = JSONArray(stories.map(Story::toJson))

/** Stories of outlets that have since been removed are kept: the reader asked for them. */
private fun stories(a: JSONArray) = List(a.length()) { storyFromJson(a.getJSONObject(it)) }

fun Shelf.toJson(): String = JSONObject().put("saved", list(saved)).put("mornings", mornings).put("size", textSize)
    .putOpt("edition", edition?.let { JSONObject().put("day", it.day).put("at", it.at).put("stories", list(it.stories)) }).toString()

fun shelfFromJson(json: String): Shelf {
    val o = JSONObject(json)
    return Shelf(
        stories(o.getJSONArray("saved")),
        o.optJSONObject("edition")?.let { Edition(it.getLong("day"), it.getLong("at"), stories(it.getJSONArray("stories"))) },
        o.getBoolean("mornings"), o.getInt("size").coerceIn(0, 2),
    )
}

class ShelfStore(file: File, scope: CoroutineScope) : Store<Shelf>(file, scope, Shelf(), ::shelfFromJson, Shelf::toJson)
