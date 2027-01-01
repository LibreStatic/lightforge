package com.librestatic.lightforge.feature.settings

// Servers, memories, editors and the viewer.

internal fun Demo.server() {
    repeat(3) { box(68f, 35f + 36 * it, 62f, 30f, .2f); dot(80f, 50f + 36 * it, 4f, .6f) }
    repeat(6) {
        val arrived = step(it * .1f, .5f)
        box(mix(100f, 174f + 28 * (it % 3), arrived), mix(86f, 58f + 28 * (it / 3), arrived), 24f, 24f, .6f * arrived)
    }
}

internal fun Demo.backup() {
    phone(72f, 32f)
    repeat(3) { box(82f, 46f + 30 * it, 38f, 22f, .25f) }
    repeat(3) { box(198f, 46f + 30 * it, 50f, 24f, .2f) }
    val sent = step(0f, .7f)
    box(mix(82f, 204f, sent), 76f, 38f, 22f, .7f)
    ring(164f, 86f, 20f, step(.7f, .3f))
    check(164f, 86f, step(.7f, .3f))
}

internal fun Demo.memories() {
    box(68f, 25f, 184f, 84f, .16f)
    box(mix(164f, 68f), mix(123f, 25f), mix(44f, 184f), mix(26f, 84f), .5f)
    repeat(4) { box(68f + 48 * it, 123f, 40f, 26f, if (it == 2) .15f else .4f) }
    box(82f, 92f, 92f * t, 7f)
}

internal fun Demo.memorycards() {
    repeat(3) {
        val x = 72f + 62 * it + mix(60f, 0f)
        box(x.coerceAtMost(210f), 30f, 50f, 72f, .55f - .12f * it)
    }
    row(72f, 114f, 5, 32f)
}

internal fun Demo.draw() {
    box(68f, 25f, 184f, 100f, .16f)
    val xs = floatArrayOf(86f, 112f, 138f, 164f, 188f)
    val ys = floatArrayOf(104f, 58f, 92f, 48f, 78f)
    for (i in 0 until xs.size - 1) {
        val part = (t * 1.6f * (xs.size - 1) - i).coerceIn(0f, 1f)
        if (part > 0f) line(xs[i], ys[i], mix(xs[i], xs[i + 1], part), mix(ys[i], ys[i + 1], part), 1f, 5f)
    }
    box(200f, 88f, 40f, 26f, .6f * step(.6f))
    repeat(4) { box(96f + 36 * it, 136f, 20f, 14f, if (it == 2) .9f else .35f) }
}

internal fun Demo.split() {
    val bar = mix(84f, 120f)
    box(68f, 25f, 184f, bar - 25, .25f)
    dot(202f, 46f, 11f, .6f)
    repeat(4) { box(96f + 36 * it, bar + 11, 20f, 18f, .45f) }
    box(135f, bar - 3, 50f, 6f, 1f)
    dot(160f, bar, 15f, .23f)
}

internal fun Demo.background() {
    box(72f, 34f, 82f, 62f, .45f)
    ring(113f, 65f, 17f, .25f)
    arc(113f, 65f, 17f, -90f, 360f * t)
    repeat(2) { row(170f, 34f + 34 * it, 2, 30f) }
    box(72f, 114f, 176f, 30f, .2f * step(.6f))
    check(94f, 129f, step(.6f))
    box(116f, 126f, 96f, 7f, step(.6f))
}

internal fun Demo.saveframe() {
    box(86f, 24f, 148f, 78f, .25f)
    play(150f, 63f, 14f, .7f)
    repeat(5) { box(70f + 36 * it, 120f, 32f, 26f, if (it == 2) .8f else .3f, 3f) }
    val out = step(.4f)
    if (out > 0f) frame(mix(142f, 204f, out), mix(120f, 60f, out), 44f, 34f, out)
}

internal fun Demo.cast() {
    frame(70f, 52f, 44f, 84f)
    box(78f, 74f, 28f, 30f, .4f)
    frame(160f, 36f, 92f, 72f)
    line(188f, 122f, 224f, 122f)
    repeat(3) { arc(116f, 72f, 10f + 10 * it, -40f, 80f, ((t * 2 - it * .3f) / .4f).coerceIn(0f, 1f)) }
    box(168f, 44f, 76f, 56f, .45f * step(.5f, .5f))
}

internal fun Demo.gestures() {
    phone(122f, 22f, 76f, 128f)
    box(132f, 52f, 56f, 68f, .3f)
    ring(188f, 86f, 8f + 12 * t, 1f - .6f * t)
    dot(188f, 86f, 6f)
    line(82f, 86f, 106f, 86f, .5f)
    line(214f, 86f, 238f, 86f)
    line(228f, 76f, 238f, 86f)
    line(228f, 96f, 238f, 86f)
}

internal fun Demo.tracks() {
    box(68f, 28f, 184f, 100f, .2f)
    play(150f, 68f, 14f, .5f)
    box(100f, 100f, 120f * step(0f, .5f), 8f, 1f)
    box(122f, 112f, 76f * step(.4f, .5f), 8f, .7f)
    repeat(3) { dot(132f + 28 * it, 144f, 7f, if (it == 1) 1f else .3f) }
}

internal fun Demo.playback() {
    box(68f, 28f, 184f, 92f, .2f)
    box(mix(100f, 184f), mix(44f, 78f), 56f, 34f, .7f)
    line(76f, 140f, 244f, 140f, .3f)
    line(112f, 140f, mix(112f, 200f), 140f)
    dot(112f, 140f, 7f)
    dot(200f, 140f, 7f)
}

internal fun Demo.slideshow() {
    box(mix(74f, 40f), 38f, 60f, 82f, .2f * (1 - t))
    box(mix(144f, 92f), 28f, mix(60f, 136f), mix(82f, 102f), .5f)
    box(mix(214f, 240f), 38f, 24f, 82f, .25f)
    play(152f, 146f, 8f)
}

internal fun Demo.sphere() {
    ring(160f, 84f, 56f)
    line(104f, 84f, 216f, 84f, .35f, 3f)
    repeat(3) {
        val x = 160f + (((t + it / 3f) % 1f) - .5f) * 96f
        line(x, 40f, x, 128f, .45f, 3f)
    }
    arc(160f, 84f, 68f, 30f, 120f * t)
}

internal fun Demo.jxl() {
    box(92f, 24f, 136f, 100f, .2f)
    dot(mix(116f, 204f), 52f, 12f, .8f)
    line(100f, 116f, 138f, 76f)
    line(138f, 76f, 166f, 104f)
    line(166f, 104f, 190f, 86f)
    line(190f, 86f, 220f, 116f)
    repeat(3) { box(122f + 28 * it, 136f, 20f, 12f, if (step(it * .3f, .3f) > .5f) .9f else .25f) }
}

internal fun Demo.ultrahdr() {
    box(68f, 28f, 184f, 116f, .15f + .15f * t)
    dot(160f, 78f, 22f)
    repeat(8) {
        val angle = it * Math.PI / 4
        val cos = kotlin.math.cos(angle).toFloat()
        val sin = kotlin.math.sin(angle).toFloat()
        line(160f + 30 * cos, 78f + 30 * sin, 160f + (30 + 18 * t) * cos, 78f + (30 + 18 * t) * sin)
    }
}

internal fun Demo.repair() {
    box(72f, 38f, 176f, 70f, .2f)
    repeat(5) {
        val mended = step(it * .12f, .35f)
        box(80f + 33 * it, mix(if (it % 2 == 0) 44f else 70f, 56f, mended), 29f, 34f, .3f + .4f * mended, 3f)
    }
    ring(160f, 132f, 16f, step(.6f))
    check(160f, 132f, step(.6f))
}

internal fun Demo.audio() {
    repeat(9) {
        val height = 14f + ((it * 37 + (t * 40).toInt()) % 46)
        line(88f + 18 * it, 66f - height / 2, 88f + 18 * it, 66f + height / 2, .7f, 7f)
    }
    box(72f, 116f, 176f, 30f, .25f)
    play(90f, 131f, 7f)
    line(120f, 131f, 230f, 131f, .3f)
    line(120f, 131f, mix(120f, 230f), 131f)
}
