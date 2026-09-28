package com.repflow.workout.model

/** Pure validation shared by recovery and external checkpoint codecs. */
object CheckpointValidator {
    fun isValid(checkpoint: SessionCheckpoint): Boolean {
        val restored = checkpoint.state
        val session = restored.session
        val totals = session?.let { PlanValidator.validate(it.plan).totals }
        val p = restored.position
        val exercise = session?.plan?.exercises?.getOrNull(p.exercise)
        val set = exercise?.sets?.getOrNull(p.set)
        val saved = restored.savedPhase
        return checkpoint.schemaVersion == 1 && totals != null && set != null && p.rep in 0 until set.reps &&
            restored.revision in 0..(Long.MAX_VALUE - 1_000_000) && restored.remainingMs in 0..restored.phaseDurationMs &&
            restored.counts.reps in 0..totals.guidedReps && restored.counts.sets in 0..totals.sets && restored.counts.exercises in 0..totals.exercises &&
            restored.phase != Phase.IDLE && restored.activeElapsedMs in 0..(Long.MAX_VALUE - 14_500_000) && restored.pausedElapsedMs in 0..(Long.MAX_VALUE - 14_500_000) &&
            (restored.phase !in listOf(Phase.PAUSED, Phase.RESUME_COUNTDOWN, Phase.CANCELLED) || (saved != null && saved.phase.isActive && saved.phase != Phase.RESUME_COUNTDOWN && saved.remainingMs in 0..saved.durationMs)) &&
            (restored.phase != Phase.PAUSED || (restored.remainingMs == saved?.remainingMs && restored.pauseReason != null && restored.deliberatelyPaused == (restored.pauseReason == PauseReason.USER))) &&
            (restored.phase != Phase.COMPLETED || restored.counts == CompletionCounts(totals.guidedReps, totals.sets, totals.exercises)) &&
            validPositionAndDuration(restored)
    }

    private fun validPositionAndDuration(state: WorkoutState): Boolean {
        val effective = when (state.phase) {
            Phase.PAUSED, Phase.RESUME_COUNTDOWN, Phase.CANCELLED -> state.savedPhase?.phase ?: return false
            else -> state.phase
        }
        if (!effective.isActive && effective != Phase.COMPLETED) return false
        if (effective == Phase.RESUME_COUNTDOWN) return false
        val p = state.position
        val exercises = requireNotNull(state.session).plan.exercises
        val exercise = exercises[p.exercise]
        val set = exercise.sets[p.set]
        if (effective == Phase.REP_GAP && p.rep == set.reps - 1) return false
        if (effective == Phase.SET_REST && (p.rep != set.reps - 1 || p.set == exercise.sets.lastIndex)) return false
        if ((effective == Phase.EXERCISE_REST || effective == Phase.COMPLETED) && (p.rep != set.reps - 1 || p.set != exercise.sets.lastIndex)) return false
        if (effective == Phase.EXERCISE_REST && p.exercise == exercises.lastIndex) return false
        if (effective == Phase.COMPLETED && p.exercise != exercises.lastIndex) return false
        if ((effective == Phase.ANNOUNCE_EXERCISE || effective == Phase.PREPARE_EXERCISE) && (p.set != 0 || p.rep != 0)) return false
        if (effective == Phase.ANNOUNCE_SET && p.rep != 0) return false
        val priorExercises = exercises.take(p.exercise)
        val finalRepDone = effective.isRest || effective == Phase.COMPLETED
        val setDone = effective == Phase.SET_REST || effective == Phase.EXERCISE_REST || effective == Phase.COMPLETED
        val exerciseDone = effective == Phase.EXERCISE_REST || effective == Phase.COMPLETED
        val expected = CompletionCounts(
            priorExercises.sumOf { e -> e.sets.sumOf { it.reps.toLong() } } + exercise.sets.take(p.set).sumOf { it.reps.toLong() } + p.rep + if (finalRepDone) 1 else 0,
            priorExercises.sumOf { it.sets.size } + p.set + if (setDone) 1 else 0,
            p.exercise + if (exerciseDone) 1 else 0,
        )
        val duration = when (effective) {
            Phase.ANNOUNCE_EXERCISE -> if (state.session.guidance.voiceEnabled) 8_000L else 0L
            Phase.ANNOUNCE_SET -> if (state.session.guidance.voiceEnabled) 4_000L else 0L
            Phase.PREPARE_EXERCISE -> state.session.plan.prepareSeconds * 1_000
            Phase.HOLD -> exercise.holdSeconds * 1_000
            Phase.REP_GAP -> exercise.repGapSeconds * 1_000
            Phase.SET_REST -> exercise.setRestSeconds * 1_000
            Phase.EXERCISE_REST -> exercise.restAfterSeconds * 1_000
            else -> 0L
        }
        val phaseDuration = if (state.phase == Phase.RESUME_COUNTDOWN) 3_000 else if (state.phase == Phase.CANCELLED) 0 else duration
        return state.counts == expected && state.phaseDurationMs == phaseDuration &&
            (state.savedPhase == null || state.savedPhase.durationMs == duration)
    }
}
