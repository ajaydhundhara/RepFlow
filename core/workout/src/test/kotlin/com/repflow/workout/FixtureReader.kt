package com.repflow.workout

import com.repflow.workout.model.*
import java.util.UUID

/** Minimal test-only JSON reader for the checked-in fixture documents; no runtime JSON dependency. */
internal object FixtureReader {
    fun document(name: String): Map<String, Any?> {
        val text = requireNotNull(javaClass.classLoader.getResource(name)).readText()
        @Suppress("UNCHECKED_CAST")
        return Json(text).parse() as Map<String, Any?>
    }

    fun workout(): WorkoutPlan {
        val root = document("example-routine.json")
        require(root.number("schemaVersion") == 1L)
        return WorkoutPlan(UUID.fromString(root["id"] as String), root.objects("exercises").mapIndexed { i, e ->
            require(e.number("position") == i.toLong())
            ExercisePlan(UUID.fromString(e["id"] as String), e["name"] as String,
                e.objects("sets").mapIndexed { j, s ->
                    require(s.number("position") == j.toLong())
                    SetPlan(UUID.fromString(s["id"] as String), s.number("reps").toInt())
                }, e.number("holdSeconds"), e.number("repGapSeconds"), e.number("setRestSeconds"), e.number("restAfterSeconds"))
        }, root.number("prepareSeconds"), root["name"] as String)
    }

    private class Json(private val text: String) {
        private var index = 0
        fun parse(): Any? { val value = value(); whitespace(); check(index == text.length); return value }
        private fun whitespace() { while (index < text.length && text[index].isWhitespace()) index++ }
        private fun take(char: Char) { whitespace(); check(text[index++] == char) }
        private fun value(): Any? {
            whitespace()
            return when (text[index]) {
                '{' -> {
                    take('{'); val result = linkedMapOf<String, Any?>(); whitespace()
                    if (text[index] != '}') while (true) {
                        val key = string(); take(':'); result[key] = value(); whitespace()
                        if (text[index] != ',') break
                        take(',')
                    }
                    take('}'); result
                }
                '[' -> {
                    take('['); val result = mutableListOf<Any?>(); whitespace()
                    if (text[index] != ']') while (true) {
                        result += value(); whitespace(); if (text[index] != ',') break; take(',')
                    }
                    take(']'); result
                }
                '"' -> string()
                't' -> { check(text.substring(index, index + 4) == "true"); index += 4; true }
                'f' -> { check(text.substring(index, index + 5) == "false"); index += 5; false }
                else -> { val start = index; if (text[index] == '-') index++; while (index < text.length && text[index].isDigit()) index++; text.substring(start, index).toLong() }
            }
        }
        private fun string(): String {
            take('"'); val out = StringBuilder()
            while (text[index] != '"') {
                val c = text[index++]
                if (c == '\\') {
                    out.append(when (val escaped = text[index++]) {
                        'n' -> '\n'; 'r' -> '\r'; 't' -> '\t'; '"', '\\', '/' -> escaped
                        'u' -> text.substring(index, index + 4).toInt(16).toChar().also { index += 4 }
                        else -> error("Unsupported fixture string escape")
                    })
                } else out.append(c)
            }
            take('"'); return out.toString()
        }
    }
}
internal fun Map<String, Any?>.number(key: String) = getValue(key) as Long
@Suppress("UNCHECKED_CAST")
internal fun Map<String, Any?>.objects(key: String) = getValue(key) as List<Map<String, Any?>>
