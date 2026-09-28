package com.repflow.app.ui.editor

import com.repflow.app.data.repository.*
import com.repflow.workout.model.*
import java.util.UUID
import kotlinx.serialization.Serializable

@Serializable data class DraftSet(val id: String, val reps: String)
@Serializable data class EditorDraft(
    val id: String, val name: String = "", val setCount: String = "3", val sameReps: Boolean = true,
    val generalReps: String = "10", val sets: List<DraftSet> = List(3) { DraftSet(UUID.randomUUID().toString(), "10") },
    val hold: String = "5", val gap: String = "2", val setRest: String = "30", val exerciseRest: String = "30",
) {
    fun withGeneral(value: String) = copy(generalReps = value, sets = if (sameReps) sets.map { it.copy(reps = value) } else sets)
    fun resize(count: Int): EditorDraft {
        require(count in 1..20)
        return copy(setCount = count.toString(), sets = if (count <= sets.size) sets.take(count) else sets + List(count - sets.size) { DraftSet(UUID.randomUUID().toString(), generalReps) })
    }
    fun unify() = copy(sameReps = true, sets = sets.map { it.copy(reps = generalReps) })
    fun parsed(): ExercisePlan? {
        fun number(value: String): Long? = if (value.matches(Regex("[0-9]+"))) value.toLongOrNull() else null
        val count = number(setCount) ?: return null
        if (count != sets.size.toLong()) return null
        return ExercisePlan(UUID.fromString(id), name.trim(), sets.map { s ->
            val reps = number(s.reps)?.takeIf { it <= Int.MAX_VALUE }?.toInt() ?: return null
            SetPlan(UUID.fromString(s.id), reps)
        }, number(hold) ?: return null, number(gap) ?: return null, number(setRest) ?: return null, number(exerciseRest) ?: return null)
    }
    fun errors(routine: WorkoutPlan?): Map<String, String> {
        val errors = linkedMapOf<String, String>()
        fun number(key: String, text: String, min: Long, max: Long) {
            if (!text.matches(Regex("[0-9]+")) || text.toLongOrNull() !in min..max) errors[key] = "Enter a whole number from $min to $max."
        }
        val trimmed = name.trim()
        if (trimmed.codePointCount(0, trimmed.length) !in 1..60) errors["name"] = "Enter an exercise name of 1–60 characters."
        number("setCount", setCount, 1, 20)
        if ("setCount" !in errors && setCount.toInt() != sets.size) errors["setCount"] = "Apply the set count to update the sets."
        number("generalReps", generalReps, 1, 200)
        sets.forEachIndexed { i, s -> number("rep$i", s.reps, 1, 200) }
        number("hold", hold, 1, 600); number("gap", gap, 0, 300)
        number("setRest", setRest, 0, 600); number("exerciseRest", exerciseRest, 0, 600)
        if (errors.isEmpty() && routine != null) {
            val exercise = requireNotNull(parsed())
            val list = routine.exercises.toMutableList()
            val index = list.indexOfFirst { it.id == exercise.id }
            if (index < 0) list.add(exercise) else list[index] = exercise
            val validation = PlanValidator.validate(routine.copy(exercises = list))
            if (!validation.isValid) errors["routine"] = validation.errors.first().message
        }
        return errors
    }
    companion object {
        fun from(exercise: ExercisePlan, meta: EditorMetadata) = EditorDraft(exercise.id.toString(), exercise.name, exercise.sets.size.toString(), meta.sameReps,
            meta.generalReps.toString(), exercise.sets.map { DraftSet(it.id.toString(), it.reps.toString()) }, exercise.holdSeconds.toString(), exercise.repGapSeconds.toString(), exercise.setRestSeconds.toString(), exercise.restAfterSeconds.toString())
    }
}
