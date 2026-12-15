package net.simoncor.pacer.stretch

import androidx.annotation.StringRes
import net.simoncor.pacer.R

/** A point in a 100 x 100 box, y pointing down. */
data class P(val x: Float, val y: Float)

/** A stick figure: joints for one pose. Side view faces right; [Prop] adds a wall or pole. */
data class Pose(
    val head: P,
    val neck: P,
    val hip: P,
    val elbowA: P,
    val handA: P,
    val elbowB: P,
    val handB: P,
    val kneeA: P,
    val footA: P,
    val kneeB: P,
    val footB: P,
)

enum class Prop { NONE, WALL, POLE }

data class Stretch(
    @param:StringRes val name: Int,
    @param:StringRes val cue: Int,
    val holdSeconds: Int,
    val perSide: Boolean,
    val prop: Prop,
    /** The figure eases from [from] into [to] and back, like breathing into the stretch. */
    val from: Pose,
    val to: Pose,
)

object Stretches {
    val all: List<Stretch> = listOf(
        Stretch(
            R.string.stretch_calf,
            R.string.stretch_calf_cue,
            30,
            true,
            Prop.WALL,
            from = Pose(
                head = P(62f, 22f), neck = P(60f, 30f), hip = P(47f, 58f),
                elbowA = P(71f, 34f), handA = P(84f, 30f), elbowB = P(71f, 37f), handB = P(84f, 33f),
                kneeA = P(60f, 73f), footA = P(62f, 92f), kneeB = P(36f, 76f), footB = P(26f, 92f),
            ),
            to = Pose(
                head = P(67f, 23f), neck = P(64f, 31f), hip = P(51f, 57f),
                elbowA = P(73f, 38f), handA = P(84f, 30f), elbowB = P(73f, 41f), handB = P(84f, 33f),
                kneeA = P(64f, 72f), footA = P(62f, 92f), kneeB = P(37f, 75f), footB = P(22f, 92f),
            ),
        ),
        Stretch(
            R.string.stretch_quad,
            R.string.stretch_quad_cue,
            30,
            true,
            Prop.NONE,
            from = Pose(
                head = P(50f, 12f), neck = P(50f, 20f), hip = P(50f, 52f),
                elbowA = P(60f, 31f), handA = P(70f, 38f), elbowB = P(45f, 38f), handB = P(41f, 60f),
                kneeA = P(50f, 72f), footA = P(50f, 92f), kneeB = P(51f, 72f), footB = P(41f, 62f),
            ),
            to = Pose(
                head = P(50f, 12f), neck = P(50f, 20f), hip = P(50f, 52f),
                elbowA = P(61f, 30f), handA = P(72f, 34f), elbowB = P(44f, 36f), handB = P(42f, 54f),
                kneeA = P(50f, 72f), footA = P(50f, 92f), kneeB = P(48f, 74f), footB = P(42f, 55f),
            ),
        ),
        Stretch(
            R.string.stretch_hamstring,
            R.string.stretch_hamstring_cue,
            30,
            true,
            Prop.NONE,
            from = Pose(
                head = P(63f, 23f), neck = P(58f, 30f), hip = P(44f, 56f),
                elbowA = P(60f, 45f), handA = P(63f, 62f), elbowB = P(58f, 46f), handB = P(61f, 63f),
                kneeA = P(60f, 73f), footA = P(76f, 90f), kneeB = P(40f, 74f), footB = P(38f, 92f),
            ),
            to = Pose(
                head = P(72f, 33f), neck = P(65f, 37f), hip = P(44f, 56f),
                elbowA = P(66f, 52f), handA = P(68f, 68f), elbowB = P(64f, 53f), handB = P(66f, 69f),
                kneeA = P(60f, 73f), footA = P(76f, 90f), kneeB = P(40f, 75f), footB = P(37f, 92f),
            ),
        ),
        Stretch(
            R.string.stretch_hip,
            R.string.stretch_hip_cue,
            30,
            true,
            Prop.NONE,
            from = Pose(
                head = P(48f, 30f), neck = P(48f, 38f), hip = P(46f, 66f),
                elbowA = P(54f, 50f), handA = P(50f, 64f), elbowB = P(41f, 50f), handB = P(45f, 64f),
                kneeA = P(64f, 70f), footA = P(66f, 92f), kneeB = P(32f, 90f), footB = P(16f, 92f),
            ),
            to = Pose(
                head = P(54f, 28f), neck = P(53f, 36f), hip = P(52f, 67f),
                elbowA = P(56f, 22f), handA = P(57f, 10f), elbowB = P(50f, 22f), handB = P(52f, 10f),
                kneeA = P(68f, 70f), footA = P(66f, 92f), kneeB = P(34f, 90f), footB = P(16f, 92f),
            ),
        ),
        Stretch(
            R.string.stretch_side,
            R.string.stretch_side_cue,
            20,
            true,
            Prop.NONE,
            from = Pose(
                head = P(50f, 14f), neck = P(50f, 22f), hip = P(50f, 54f),
                elbowA = P(45f, 10f), handA = P(48f, 0f), elbowB = P(55f, 10f), handB = P(52f, 0f),
                kneeA = P(44f, 73f), footA = P(40f, 92f), kneeB = P(56f, 73f), footB = P(60f, 92f),
            ),
            to = Pose(
                head = P(37f, 18f), neck = P(42f, 25f), hip = P(51f, 54f),
                elbowA = P(34f, 13f), handA = P(25f, 6f), elbowB = P(45f, 11f), handB = P(36f, 3f),
                kneeA = P(44f, 73f), footA = P(40f, 92f), kneeB = P(56f, 73f), footB = P(60f, 92f),
            ),
        ),
        Stretch(
            R.string.stretch_swings,
            R.string.stretch_swings_cue,
            20,
            true,
            Prop.POLE,
            from = Pose(
                head = P(50f, 12f), neck = P(50f, 20f), hip = P(50f, 52f),
                elbowA = P(40f, 34f), handA = P(31f, 40f), elbowB = P(55f, 36f), handB = P(57f, 50f),
                kneeA = P(50f, 72f), footA = P(50f, 92f), kneeB = P(63f, 67f), footB = P(75f, 78f),
            ),
            to = Pose(
                head = P(51f, 12f), neck = P(51f, 20f), hip = P(50f, 52f),
                elbowA = P(40f, 34f), handA = P(31f, 40f), elbowB = P(47f, 36f), handB = P(44f, 50f),
                kneeA = P(50f, 72f), footA = P(50f, 92f), kneeB = P(40f, 70f), footB = P(29f, 82f),
            ),
        ),
    )

    /** The stretch for the [breakNumber]-th break of a run, rotating through the list. */
    fun forBreak(breakNumber: Int): Stretch = all[breakNumber.mod(all.size)]
}
