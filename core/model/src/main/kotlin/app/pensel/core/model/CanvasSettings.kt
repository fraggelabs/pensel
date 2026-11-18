package app.pensel.core.model

import kotlinx.serialization.Serializable

/** Simple procedural canvas backgrounds. Drawn in screen space; never part of the exported artwork unless asked. */
@Serializable
enum class CanvasBackground { Blank, Dots, Grid, Lined }

/** Which side the main tool palette sits on (mirrors for left-handed use). */
@Serializable
enum class Handedness { Right, Left }

@JvmInline
@Serializable
value class LayerId(val value: String)
