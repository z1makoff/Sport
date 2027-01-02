package com.z1makoff.sport.core

/*
 * Live pulse from the wrist (research topic 4). Right after a set the wrist reads ~20 bpm low
 * (Charge 5: −21 bpm at 5 s, about right only from 60 s), so the first minute of rest is never
 * taken as "recovered". The pulse can only make a rest longer, never shorter.
 */

/** The first part of a rest when the wrist reading is not trusted. */
const val PULSE_BLIND_MS = 60_000L

/** Say "Пульс N" once per rest: only after 60 s of rest and with the pulse at or under [limit]. */
fun pulseReadyCue(restMs: Long, bpm: Int, limit: Int, announced: Boolean): Boolean =
    limit > 0 && !announced && restMs >= PULSE_BLIND_MS && bpm <= limit

/** The rest timer ran out but the pulse is still above [limit]: suggest resting longer. */
fun pulseStillHigh(restMs: Long, bpm: Int?, limit: Int): Boolean =
    limit > 0 && bpm != null && restMs >= PULSE_BLIND_MS && bpm > limit

/** The number on screen is shown dimmed with a note during a set and the first 60 s of rest. */
fun pulseUnreliable(inSetOrRest: Boolean, resting: Boolean, restMs: Long): Boolean =
    inSetOrRest && (!resting || restMs < PULSE_BLIND_MS)
