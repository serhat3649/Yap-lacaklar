package com.kutlu.yapilacaklar

import java.time.LocalDate

private val WEEK = listOf(
    SportKind.WALK, SportKind.GYM, SportKind.REST, SportKind.GYM, SportKind.WALK, SportKind.REST, SportKind.GYM,
)

private fun month(
    from: LocalDate, name: String, note: String, gymA: List<Move>, gymB: List<Move>, sets: String, cardio: String, walk: String,
) = Program(from, from, WEEK, gymA, gymB, sets, cardio, walk, name, note)

private const val PLANK = "3x40 sn / 3x45 sn / 3x50 sn / 2x40 sn"
private const val SIDE_PLANK = "3x20 sn her taraf / 3x25 sn her taraf / 3x30 sn her taraf / 2x25 sn her taraf"
private const val DEAD_BUG = "3x8 her taraf / 3x10 her taraf / 3x12 her taraf / 2x10 her taraf"
private const val WALK_LOADED = "3x30 m / 3x30 m / 3x40 m / 2x30 m"
private const val PUSH_UP = "3x6 / 3x8 / 3x10 / 2x8"

/** 26 haftalık hazır plan: önce yağ kaybı ve temel güç, sonra atletik performans. 2. aydan itibaren her 4. hafta hafiftir. */
val SPORT_PROGRAMS: List<Program> = listOf(
    month(
        LocalDate.of(2026, 12, 27), "1. ay: Temel", "Aletlerle hareketleri öğren, düzeni oturt. Formun ağırlıktan önce gelir.",
        gymA = listOf(
            Move("Leg press"), Move("Chest press"), Move("Seated row"), Move("Leg curl"), Move("Triceps pushdown"),
            Move("Plank", "2x20 sn / 3x20 sn / 3x30 sn / 3x40 sn"),
        ),
        gymB = listOf(
            Move("Leg extension"), Move("Lat pulldown"), Move("Shoulder press"), Move("Hip abduction"), Move("Biceps curl"), Move("Ab crunch"),
        ),
        sets = "2x12 / 3x10 / 3x12", cardio = "15 / 20 / 25 / 30", walk = "40 / 45 / 50 / 60",
    ),
    month(
        LocalDate.of(2027, 1, 24), "2. ay: Serbest ağırlığa geçiş", "Dambıl hareketlerine hafif başla. Haftanın son salon gününde kardiyoyu interval yap: 1 dk hızlı, 2 dk yavaş.",
        gymA = listOf(
            Move("Goblet squat"), Move("Chest press"), Move("Seated row"), Move("Leg curl"), Move("Shoulder press"), Move("Plank", PLANK),
        ),
        gymB = listOf(
            Move("Hip thrust"), Move("Lat pulldown"), Move("Dumbbell bench press"), Move("Leg press"), Move("Face pull"), Move("Dead bug", DEAD_BUG),
        ),
        sets = "3x10 / 3x12 / 3x12 / 2x12", cardio = "24 / 24 / 27 / 20", walk = "50 / 55 / 60 / 45",
    ),
    month(
        LocalDate.of(2027, 2, 21), "3. ay: Güç", "Ağırlığı artırırken formu bozma. Romanian deadlift'te sırtın düz kalsın. Haftanın son salon günü interval.",
        gymA = listOf(
            Move("Goblet squat"), Move("Dumbbell bench press"), Move("Seated row"), Move("Romanian deadlift"), Move("Face pull"),
            Move("Side plank", SIDE_PLANK),
        ),
        gymB = listOf(
            Move("Lunge"), Move("Lat pulldown"), Move("Shoulder press"), Move("Hip thrust"), Move("Push up", PUSH_UP), Move("Dead bug", DEAD_BUG),
        ),
        sets = "3x10 / 3x10 / 3x12 / 2x10", cardio = "24 / 24 / 27 / 20", walk = "50 / 55 / 60 / 45",
    ),
    month(
        LocalDate.of(2027, 3, 21), "4. ay: Ağır ve az tekrar", "Kalori açığındayken kası bu dönem korur. Setler arası 90-120 sn dinlen. Haftanın son salon günü interval.",
        gymA = listOf(
            Move("Leg press"), Move("Dumbbell bench press"), Move("Seated row"), Move("Romanian deadlift"), Move("Plank", PLANK),
        ),
        gymB = listOf(
            Move("Lunge"), Move("Lat pulldown"), Move("Shoulder press"), Move("Hip thrust"), Move("Side plank", SIDE_PLANK),
        ),
        sets = "4x8 / 4x8 / 4x8 / 2x8", cardio = "18 / 21 / 24 / 15", walk = "50 / 55 / 60 / 45",
    ),
    month(
        LocalDate.of(2027, 4, 18), "5. ay: Atletik", "Patlayıcı güç ve kondisyon. Kettlebell swing'i ilk seferde hocaya göster. Hedef kilona indiysen kaloriyi 2300'e çıkar.",
        gymA = listOf(
            Move("Kettlebell swing", "3x10 / 3x12 / 3x15 / 2x12"), Move("Goblet squat"), Move("Dumbbell bench press"), Move("Seated row"),
            Move("Face pull"), Move("Farmer walk", WALK_LOADED),
        ),
        gymB = listOf(
            Move("Lunge"), Move("Lat pulldown"), Move("Shoulder press"), Move("Romanian deadlift"), Move("Push up", "3x10 / 3x12 / 3x15 / 2x12"),
            Move("Side plank", SIDE_PLANK),
        ),
        sets = "3x10 / 3x10 / 3x10 / 2x10", cardio = "21 / 24 / 27 / 18", walk = "45 / 50 / 55 / 45",
    ),
    month(
        LocalDate.of(2027, 5, 16), "6. ay: Atletik performans", "Hacim değil güç, çeviklik ve kondisyon. Haftanın son iki salon günü interval. Hedef kilona indiysen kaloriyi 2400'de tutup kilonu koru.",
        gymA = listOf(
            Move("Kettlebell swing", "3x12 / 3x15 / 3x15 / 2x12 / 4x15"), Move("Goblet squat"), Move("Dumbbell bench press"), Move("Seated row"),
            Move("Farmer walk", "$WALK_LOADED / 3x40 m"),
        ),
        gymB = listOf(
            Move("Lunge"), Move("Lat pulldown"), Move("Romanian deadlift"), Move("Push up", "3x12 / 3x15 / 3x15 / 2x12 / 3x20"),
            Move("Side plank", "$SIDE_PLANK / 3x30 sn her taraf"),
        ),
        sets = "4x6 / 4x8 / 4x8 / 2x8 / 4x6 / 4x8", cardio = "24 / 24 / 27 / 18 / 27", walk = "45 / 50 / 55 / 45 / 55",
    ),
)
