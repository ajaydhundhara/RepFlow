package com.repflow.workout.model

import java.util.Collections
import java.util.UUID

data class SetPlan(val id: UUID, val reps: Int)

data class ExercisePlan(
    val id: UUID,
    val name: String,
    val sets: List<SetPlan>,
    val holdSeconds: Long = 5,
    val repGapSeconds: Long = 2,
    val setRestSeconds: Long = 30,
    val restAfterSeconds: Long = 30,
)

data class WorkoutPlan(
    val id: UUID,
    val exercises: List<ExercisePlan>,
    val prepareSeconds: Long = 5,
    val name: String = "Your workout",
) {
    /** Copy every caller-owned collection; even a MutableList cast cannot mutate the snapshot. */
    fun snapshot(): WorkoutPlan = copy(exercises = Collections.unmodifiableList(exercises.map {
        it.copy(name = it.name.trim(), sets = Collections.unmodifiableList(it.sets.toList()))
    }))
}

enum class HoldSecondMode { TICKS, SPOKEN, OFF }
data class Guidance(val voiceEnabled: Boolean = true, val holdSecondMode: HoldSecondMode = HoldSecondMode.TICKS, val hapticsEnabled: Boolean = false)
data class SessionSnapshot(val sessionId: UUID, val plan: WorkoutPlan, val guidance: Guidance = Guidance())

data class ValidationError(val field: String, val message: String)
data class PlanTotals(val guidedReps: Long, val sets: Int, val exercises: Int, val timedSeconds: Long)
data class ValidationResult(val errors: List<ValidationError>, val totals: PlanTotals?) {
    val isValid: Boolean get() = errors.isEmpty()
}

object PlanValidator {
    fun validate(plan: WorkoutPlan): ValidationResult {
        val errors = mutableListOf<ValidationError>()
        fun range(field: String, value: Long, min: Long, max: Long) {
            if (value !in min..max) errors += ValidationError(field, "Must be between $min and $max.")
        }
        range("exercises", plan.exercises.size.toLong(), 1, 50)
        range("prepareSeconds", plan.prepareSeconds, 0, 30)
        val exerciseIds = hashSetOf<UUID>()
        val setIds = hashSetOf<UUID>()
        plan.exercises.forEachIndexed { i, exercise ->
            val key = "exercises[$i]"
            if (!exerciseIds.add(exercise.id)) errors += ValidationError("$key.id", "Exercise IDs must be unique.")
            val name = exercise.name.trim()
            range("$key.name", name.codePointCount(0, name.length).toLong(), 1, 60)
            range("$key.sets", exercise.sets.size.toLong(), 1, 20)
            range("$key.holdSeconds", exercise.holdSeconds, 1, 600)
            range("$key.repGapSeconds", exercise.repGapSeconds, 0, 300)
            range("$key.setRestSeconds", exercise.setRestSeconds, 0, 600)
            range("$key.restAfterSeconds", exercise.restAfterSeconds, 0, 600)
            exercise.sets.forEachIndexed { j, set ->
                range("$key.sets[$j].reps", set.reps.toLong(), 1, 200)
                if (!setIds.add(set.id)) errors += ValidationError("$key.sets[$j].id", "Set IDs must be unique.")
            }
        }
        // Validate bounds before multiplication: hostile Long.MAX_VALUE input cannot wrap.
        if (errors.isNotEmpty()) return ValidationResult(errors.toList(), null)
        var seconds = Math.multiplyExact(plan.exercises.size.toLong(), plan.prepareSeconds)
        var reps = 0L
        var sets = 0
        plan.exercises.forEachIndexed { i, exercise ->
            exercise.sets.forEach { set ->
                reps = Math.addExact(reps, set.reps.toLong())
                seconds = Math.addExact(seconds, Math.multiplyExact(set.reps.toLong(), exercise.holdSeconds))
                seconds = Math.addExact(seconds, Math.multiplyExact(set.reps - 1L, exercise.repGapSeconds))
            }
            sets += exercise.sets.size
            seconds = Math.addExact(seconds, Math.multiplyExact(exercise.sets.size - 1L, exercise.setRestSeconds))
            if (i < plan.exercises.lastIndex) seconds = Math.addExact(seconds, exercise.restAfterSeconds)
        }
        if (seconds > 4 * 60 * 60) return ValidationResult(listOf(ValidationError("timedSeconds", "Configured intervals must not exceed 4 hours.")), null)
        return ValidationResult(emptyList(), PlanTotals(reps, sets, plan.exercises.size, seconds))
    }
}
