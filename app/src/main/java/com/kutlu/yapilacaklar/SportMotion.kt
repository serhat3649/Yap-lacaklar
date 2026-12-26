package com.kutlu.yapilacaklar

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

/** 100x100'lük sahnede nokta; y aşağı doğru artar. */
data class Pt(val x: Float, val y: Float) {
    operator fun plus(o: Pt) = Pt(x + o.x, y + o.y)
    fun mirrored() = Pt(100 - x, y)
}

private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
private fun lerp(a: Pt, b: Pt, t: Float) = Pt(lerp(a.x, b.x, t), lerp(a.y, b.y, t))

/** Açı: 0 = sağ, 90 = aşağı. */
private fun polar(length: Float, degrees: Float) = Math.toRadians(degrees.toDouble()).let {
    Pt((length * cos(it)).toFloat(), (length * sin(it)).toFloat())
}

/** Kol veya bacağın bir duruşu. */
private sealed interface Limb

/** El/ayak verilen noktaya uzanır; dirsek/diz [bend] yönüne bükülür. */
private data class Reach(val x: Float, val y: Float, val bend: Int) : Limb

/** Üst ve alt parçanın açıları. */
private data class Turn(val upper: Float, val lower: Float) : Limb

/** Önden bakışta derinlik kısalması olan duruş: dirsek/diz ve el/ayak noktaları. */
private data class Joints(val mid: Pt, val end: Pt) : Limb

private data class Pose(val hip: Pt, val torso: Float, val arm: Limb, val leg: Limb)

private enum class Part { ARM, FOREARM, TORSO, THIGH, SHIN }

private enum class Load { HAND, FOOT, KNEE, HIP }

/** Bir hareketin başlangıç ve bitiş duruşu ile çevresindeki alet. */
class Motion private constructor(
    private val from: Pose,
    private val to: Pose,
    private val work: Set<Part>,
    /** Aletin sabit çizgileri. */
    private val frame: List<List<Pt>>,
    private val front: Boolean,
    private val load: Load?,
    /** Kablonun geldiği nokta. */
    private val cable: Pt?,
    /** Ayağın bastığı hareketli platform var mı? */
    private val platform: Boolean,
    /** Ağırlık bloğunun yeri. */
    private val stack: Float?,
    /** Parmak ucu sabitse yeri. */
    private val toe: Pt?,
    /** Hareket etmeyen diğer kol ve bacak. */
    private val still: Pair<Limb, Limb>?,
) {
    enum class Kind { FRAME, STILL, BODY, WORK, LOAD }

    data class Line(val kind: Kind, val points: List<Pt>)
    data class Dot(val kind: Kind, val center: Pt, val radius: Float)
    data class Scene(val lines: List<Line>, val dots: List<Dot>)

    /** [t] = 0 başlangıç, 1 bitiş. */
    fun scene(t: Float): Scene {
        val lines = ArrayList<Line>()
        val dots = ArrayList<Dot>()
        fun kind(part: Part) = if (part in work) Kind.WORK else Kind.BODY

        frame.forEach { lines += Line(Kind.FRAME, it) }
        stack?.let { x ->
            lines += Line(Kind.FRAME, listOf(Pt(x, 40f), Pt(x, GROUND)))
            for (i in 0..2) {
                val y = 86f - i * 5 - t * 22
                lines += Line(Kind.LOAD, listOf(Pt(x - 5, y), Pt(x + 5, y)))
            }
        }

        val hip = lerp(from.hip, to.hip, t)
        val up = lerp(from.torso, to.torso, t) - 90
        val shoulder = hip + polar(TORSO, up)
        val shoulderSide = shoulder + Pt(if (front) 9f else 0f, 0f)
        val hipSide = hip + Pt(if (front) 5f else 0f, 0f)

        still?.let { (arm, leg) ->
            solve(arm, arm, shoulder, UPPER_ARM, FOREARM, 0f).let { lines += Line(Kind.STILL, listOf(shoulder, it.first, it.second)) }
            solve(leg, leg, hip, THIGH, SHIN, 0f).let { lines += Line(Kind.STILL, listOf(hip, it.first, it.second)) }
        }

        val (elbow, hand) = solve(from.arm, to.arm, shoulderSide, UPPER_ARM, FOREARM, t)
        val (knee, foot) = solve(from.leg, to.leg, hipSide, THIGH, SHIN, t)

        cable?.let { lines += Line(Kind.FRAME, listOf(it, if (front) Pt(50f, hand.y) else hand)) }
        if (platform) {
            val dx = foot.x - hip.x
            val dy = foot.y - hip.y
            val d = hypot(dx, dy)
            val c = Pt(foot.x + dx / d * 2.5f, foot.y + dy / d * 2.5f)
            lines += Line(Kind.LOAD, listOf(Pt(c.x - dy / d * 9, c.y + dx / d * 9), Pt(c.x + dy / d * 9, c.y - dx / d * 9)))
        }

        fun limbs(m: (Pt) -> Pt) {
            lines += Line(kind(Part.THIGH), listOf(m(hipSide), m(knee)))
            lines += Line(kind(Part.SHIN), listOf(m(knee), m(foot)))
            lines += Line(kind(Part.ARM), listOf(m(shoulderSide), m(elbow)))
            lines += Line(kind(Part.FOREARM), listOf(m(elbow), m(hand)))
            when (load) {
                Load.HAND -> dots += Dot(Kind.LOAD, m(hand), 3f)
                Load.FOOT -> dots += Dot(Kind.LOAD, m(foot), 3f)
                Load.KNEE -> dots += Dot(Kind.LOAD, m(knee), 3.5f)
                Load.HIP -> dots += Dot(Kind.LOAD, m(hip) + Pt(0f, -5f), 4f)
                null -> Unit
            }
        }
        if (front) {
            lines += Line(kind(Part.TORSO), listOf(shoulderSide.mirrored(), shoulderSide, hipSide, hipSide.mirrored(), shoulderSide.mirrored()))
            limbs { it.mirrored() }
            if (cable != null) lines += Line(Kind.LOAD, listOf(hand.mirrored(), hand))
        } else {
            lines += Line(kind(Part.TORSO), listOf(hip, shoulder))
            // Yere basan ayak düz durur, havadaki ayak kaval kemiğine diktir
            val shin = Math.toDegrees(atan2(foot.y - knee.y, foot.x - knee.x).toDouble()).toFloat()
            val flat = from.leg is Reach && !platform
            lines += Line(Kind.BODY, listOf(foot, toe ?: (foot + polar(6f, if (flat) 0f else shin - 90))))
        }
        limbs { it }
        dots += Dot(Kind.BODY, shoulder + polar(10f, up), 5.5f)
        return Scene(lines, dots)
    }

    /** (dirsek/diz, el/ayak) */
    private fun solve(a: Limb, b: Limb, start: Pt, l1: Float, l2: Float, t: Float): Pair<Pt, Pt> = when {
        a is Turn && b is Turn -> {
            val mid = start + polar(l1, lerp(a.upper, b.upper, t))
            mid to mid + polar(l2, lerp(a.lower, b.lower, t))
        }
        a is Joints && b is Joints -> lerp(a.mid, b.mid, t) to lerp(a.end, b.end, t)
        a is Reach && b is Reach -> {
            val target = Pt(lerp(a.x, b.x, t), lerp(a.y, b.y, t))
            val dx = target.x - start.x
            val dy = target.y - start.y
            val d = hypot(dx, dy)
            val reach = d.coerceAtMost(l1 + l2)
            val along = (l1 * l1 - l2 * l2 + reach * reach) / (2 * reach)
            val side = sqrt((l1 * l1 - along * along).coerceAtLeast(0f)) * a.bend
            val ux = dx / d
            val uy = dy / d
            Pt(start.x + ux * along - uy * side, start.y + uy * along + ux * side) to Pt(start.x + ux * reach, start.y + uy * reach)
        }
        else -> error("Başlangıç ve bitiş aynı türde olmalı")
    }

    companion object {
        private const val TORSO = 28f
        private const val UPPER_ARM = 14f
        private const val FOREARM = 13f
        private const val THIGH = 20f
        private const val SHIN = 20f
        private const val GROUND = 92f

        private fun line(vararg v: Float) = List(v.size / 2) { Pt(v[it * 2], v[it * 2 + 1]) }

        private fun motion(
            from: Pose, to: Pose, vararg work: Part, frame: List<List<Pt>> = emptyList(), front: Boolean = false, load: Load? = null,
            cable: Pt? = null, platform: Boolean = false, stack: Float? = null, toe: Pt? = null, still: Pair<Limb, Limb>? = null,
        ) = Motion(from, to, work.toSet(), frame + listOf(line(4f, GROUND, 96f, GROUND)), front, load, cable, platform, stack, toe, still)

        /** Yandan bakışta dik koltuk: oturak, ayak ve sırtlık. */
        private val SEAT = listOf(line(28f, 71f, 48f, 71f), line(38f, 71f, 38f, 92f), line(29f, 71f, 24f, 34f))
        private val HIGH_SEAT = listOf(line(28f, 64f, 52f, 64f), line(38f, 64f, 38f, 92f), line(29f, 64f, 24f, 28f))
        private val FRONT_SEAT = listOf(line(38f, 70f, 62f, 70f), line(50f, 70f, 50f, 92f))
        private val SIT = Reach(57f, 90f, -1)
        private val FRONT_SIT = Joints(Pt(61f, 73f), Pt(60f, 90f))
        private val HOLD_SEAT = Reach(40f, 60f, 1)

        /** Hareket adı → animasyon; adlar SPORT_GUIDES ile aynıdır. */
        val ALL: Map<String, Motion> = mapOf(
            "Leg press" to motion(
                Pose(Pt(34f, 74f), -40f, Reach(38f, 76f, 1), Reach(54f, 59f, -1)),
                Pose(Pt(34f, 74f), -40f, Reach(38f, 76f, 1), Reach(65.5f, 51f, -1)),
                Part.THIGH, frame = listOf(line(42f, 80f, 31f, 80f, 11f, 56f), line(33f, 80f, 33f, 92f), line(50f, 80f, 84f, 56f)), platform = true, stack = 90f,
            ),
            "Chest press" to motion(
                Pose(Pt(36f, 66f), -6f, Reach(44f, 44f, 1), SIT), Pose(Pt(36f, 66f), -6f, Reach(58f, 42f, 1), SIT),
                Part.ARM, Part.TORSO, frame = SEAT, load = Load.HAND, stack = 86f,
            ),
            "Seated row" to motion(
                Pose(Pt(34f, 68f), 10f, Reach(63f, 50f, 1), Reach(72f, 72f, -1)), Pose(Pt(34f, 68f), -4f, Reach(44f, 53f, 1), Reach(72f, 72f, -1)),
                Part.TORSO, Part.ARM, frame = listOf(line(24f, 73f, 46f, 73f), line(35f, 73f, 35f, 92f), line(76f, 62f, 76f, 82f)),
                load = Load.HAND, cable = Pt(88f, 52f), stack = 89f, toe = Pt(74f, 65f),
            ),
            "Leg curl" to motion(
                Pose(Pt(36f, 59f), -8f, HOLD_SEAT, Turn(0f, 8f)), Pose(Pt(36f, 59f), -8f, HOLD_SEAT, Turn(0f, 105f)),
                Part.THIGH, frame = HIGH_SEAT, load = Load.FOOT, stack = 88f,
            ),
            "Leg extension" to motion(
                Pose(Pt(36f, 59f), -8f, HOLD_SEAT, Turn(0f, 100f)), Pose(Pt(36f, 59f), -8f, HOLD_SEAT, Turn(0f, 6f)),
                Part.THIGH, frame = HIGH_SEAT, load = Load.FOOT, stack = 88f,
            ),
            "Triceps pushdown" to motion(
                Pose(Pt(40f, 53f), 7f, Turn(92f, -25f), Reach(42f, 91f, -1)), Pose(Pt(40f, 53f), 7f, Turn(92f, 78f), Reach(42f, 91f, -1)),
                Part.ARM, frame = listOf(line(62f, 6f, 86f, 6f, 86f, 40f)), load = Load.HAND, cable = Pt(62f, 6f), stack = 86f,
            ),
            "Plank" to motion(
                Pose(Pt(48f, 78f), 85f, Turn(90f, 0f), Turn(171f, 171f)), Pose(Pt(48f, 77f), 86f, Turn(90f, 0f), Turn(170f, 170f)),
                Part.TORSO,
            ),
            "Lat pulldown" to motion(
                Pose(Pt(50f, 65f), 0f, Reach(74f, 15f, 1), FRONT_SIT), Pose(Pt(50f, 65f), 0f, Reach(72f, 36f, 1), FRONT_SIT),
                Part.TORSO, Part.ARM, frame = FRONT_SEAT, front = true, cable = Pt(50f, 3f), stack = 90f,
            ),
            "Shoulder press" to motion(
                Pose(Pt(50f, 65f), 0f, Reach(69f, 32f, 1), FRONT_SIT), Pose(Pt(50f, 65f), 0f, Reach(64f, 11f, 1), FRONT_SIT),
                Part.ARM, frame = FRONT_SEAT, front = true, load = Load.HAND, stack = 90f,
            ),
            "Hip abduction" to motion(
                Pose(Pt(50f, 65f), 0f, Reach(64f, 62f, -1), Joints(Pt(56f, 73f), Pt(56f, 90f))),
                Pose(Pt(50f, 65f), 0f, Reach(64f, 62f, -1), Joints(Pt(73f, 71f), Pt(74f, 88f))),
                Part.THIGH, frame = FRONT_SEAT, front = true, load = Load.KNEE, stack = 90f,
            ),
            "Hip adduction" to motion(
                Pose(Pt(50f, 65f), 0f, Reach(64f, 62f, -1), Joints(Pt(73f, 71f), Pt(74f, 88f))),
                Pose(Pt(50f, 65f), 0f, Reach(64f, 62f, -1), Joints(Pt(56f, 73f), Pt(56f, 90f))),
                Part.THIGH, frame = FRONT_SEAT, front = true, load = Load.KNEE, stack = 90f,
            ),
            "Biceps curl" to motion(
                Pose(Pt(34f, 66f), 10f, Turn(42f, 35f), SIT), Pose(Pt(34f, 66f), 10f, Turn(42f, -100f), SIT),
                Part.ARM, frame = listOf(line(26f, 71f, 46f, 71f), line(36f, 71f, 36f, 92f), line(43f, 47f, 58f, 60f, 58f, 92f)), load = Load.HAND, stack = 86f,
            ),
            "Ab crunch" to motion(
                Pose(Pt(36f, 66f), -6f, Turn(30f, -110f), SIT), Pose(Pt(36f, 66f), 38f, Turn(75f, -65f), SIT),
                Part.TORSO, frame = SEAT, load = Load.HAND, stack = 86f,
            ),
            "Pec deck" to motion(
                Pose(Pt(50f, 65f), 0f, Joints(Pt(73f, 40f), Pt(77f, 28f)), FRONT_SIT), Pose(Pt(50f, 65f), 0f, Joints(Pt(57f, 45f), Pt(53f, 34f)), FRONT_SIT),
                Part.TORSO, Part.ARM, frame = FRONT_SEAT, front = true, load = Load.HAND, stack = 90f,
            ),
            "Back extension" to motion(
                Pose(Pt(36f, 66f), 32f, Turn(100f, -40f), SIT), Pose(Pt(36f, 66f), -10f, Turn(60f, -80f), SIT),
                Part.TORSO, frame = listOf(line(28f, 71f, 48f, 71f), line(38f, 71f, 38f, 92f)), stack = 86f,
            ),
            "Calf raise" to motion(
                Pose(Pt(44f, 49f), 0f, Reach(58f, 32f, 1), Reach(43f, 89f, -1)), Pose(Pt(46f, 41.6f), 0f, Reach(60f, 24.6f, 1), Reach(46f, 81.5f, -1)),
                Part.SHIN, frame = listOf(line(46f, 87f, 60f, 87f, 60f, 92f), line(46f, 87f, 46f, 92f)), load = Load.HAND, stack = 86f, toe = Pt(50f, 86f),
            ),
            "Goblet squat" to motion(
                Pose(Pt(46f, 52f), 3f, Reach(56f, 35f, 1), Reach(46f, 91f, -1)), Pose(Pt(34f, 72f), 32f, Reach(58f, 59f, 1), Reach(46f, 91f, -1)),
                Part.THIGH, load = Load.HAND,
            ),
            "Hip thrust" to motion(
                Pose(Pt(47f, 80f), -55f, Reach(46f, 73f, 1), Reach(70f, 91f, -1)), Pose(Pt(52f, 65f), -88f, Reach(49f, 60f, 1), Reach(70f, 91f, -1)),
                Part.THIGH, Part.TORSO, frame = listOf(line(14f, 69f, 30f, 69f, 30f, 92f), line(14f, 69f, 14f, 92f)), load = Load.HIP,
            ),
            "Dead bug" to motion(
                Pose(Pt(52f, 87f), -90f, Turn(-90f, -90f), Turn(-90f, 0f)), Pose(Pt(52f, 87f), -90f, Turn(-172f, -172f), Turn(-12f, -8f)),
                Part.TORSO, still = Turn(-90f, -90f) to Turn(-90f, 0f),
            ),
        )
    }
}
