package com.librestatic.lightforge.feature.settings

// The library, search, upkeep and the rest of the phone.

/** The floating panel shows its names, folds and steps aside while the photos scroll. */
internal fun Demo.panel() {
    phone(104f, 20f, 112f, 132f)
    val scroll = step(.55f, .45f)
    // Rows leave through the edges of the screen, never past the drawn phone.
    repeat(4) { r ->
        val y = 30f + 31 * r - 28f * scroll
        val top = maxOf(y, 24f)
        val high = minOf(y + 28f, 148f) - top
        if (high > 0f) repeat(3) { box(112f + 33 * it, top, 30f, high, .2f) }
    }
    val names = 1f - step(.25f, .25f)
    val x = 190f + 40f * step(.65f, .35f)
    val shown = 1f - step(.65f, .35f)
    box(x - 40f * names, 66f, 20f + 40f * names, 52f, .85f * shown, 10f)
    repeat(3) { dot(x + 10f, 76f + 16 * it, 3.5f, .25f * shown) }
    repeat(3) { line(x - 34f * names, 76f + 16f * it, x - 6f * names, 76f + 16f * it, .3f * shown * names, 3f) }
    dot(x + 10f, 134f, 10f, .85f * shown)
}

internal fun Demo.days() {
    box(72f, 28f, 66f, 9f, 1f)
    row(72f, 44f, 4, 40f)
    box(72f, 96f, 46f, 9f, 1f)
    row(72f, 112f, 4, 40f, alpha = .25f)
    box(194f, 28f, 54f, 66f * step(.4f), .75f)
}

internal fun Demo.grid() {
    val gap = mix(2f, 10f)
    val wide = floatArrayOf(40f, 22f, 40f, 30f, 40f, 40f)
    val high = floatArrayOf(40f, 40f, 24f, 40f, 30f, 40f)
    repeat(6) {
        box(mix(96f, 88f) + (40 + gap) * (it % 3), 38f + (40 + gap) * (it / 3), mix(40f, wide[it]), mix(40f, high[it]), .45f, 5f)
    }
    line(240f, 36f, 240f, 136f, .25f)
    box(235f, mix(36f, 104f), 10f, 30f, 1f)
}

internal fun Demo.bursts() {
    repeat(4) {
        val offset = (3 - it) * mix(42f, 7f)
        box(86f + offset, 32f + (3 - it) * 4f, 52f, 70f, .2f + .15f * it)
    }
    row(92f, 118f, 4, 30f)
    ring(107f, 133f, 20f, t)
}

internal fun Demo.folders() {
    box(140f, 70f, 104f, 70f, .35f)
    box(140f, 60f, 44f, 20f, .35f)
    repeat(3) {
        val moved = step(it * .15f, .55f)
        box(mix(72f, 152f + 28 * it, moved), mix(30f + 40 * it, 96f, moved), mix(34f, 24f, moved), mix(34f, 24f, moved), .7f)
    }
}

internal fun Demo.home() {
    repeat(3) {
        val y = 28f + 42 * it
        box(72f, y, 52f, 7f, 1f)
        row(mix(100f, 72f), y + 12, 5, 24f, alpha = .25f + .25f * step(it * .2f))
        dot(236f, y + 4, 4f + 3 * step(.7f, .3f))
    }
}

internal fun Demo.drag() {
    frame(70f, 30f, 82f, 112f)
    frame(168f, 30f, 82f, 112f, .5f)
    row(80f, 42f, 2, 28f)
    row(80f, 76f, 2, 28f)
    val x = mix(84f, 190f)
    box(x, mix(46f, 84f), 34f, 34f, .8f)
    dot(x + 34, mix(46f, 84f), 8f)
}

internal fun Demo.dates() {
    frame(72f, 28f, 176f, 30f, 1f, 15f)
    ring(90f, 43f, 6f)
    box(106f, 39f, 96f * step(0f, .5f), 8f, 1f)
    repeat(2) { r ->
        repeat(5) { c ->
            val hit = r == 1 && c in 1..3
            box(74f + 35 * c, 76f + 36 * r, 31f, 31f, if (hit) .25f + .55f * step(.5f) else .2f, 5f)
        }
    }
}

internal fun Demo.suggest() {
    frame(72f, 28f, 176f, 30f, 1f, 15f)
    ring(90f, 43f, 6f)
    repeat(3) {
        val shown = step(it * .2f)
        dot(86f, 80f + 28 * it, 9f, .6f * shown)
        box(104f, 75f + 28 * it, (132f - 26 * it) * shown, 10f, .45f)
    }
}

internal fun Demo.tags() {
    box(72f, 28f, 80f, 114f, .3f)
    repeat(5) { dot(170f + 16 * it, 46f, 6f, if (t * 5 >= it + .5f) 1f else .25f) }
    box(164f, 66f, 44f * step(.1f), 18f, .6f, 9f)
    box(212f, 66f, 30f * step(.3f), 18f, .6f, 9f)
    box(164f, 90f, 58f * step(.5f), 18f, .6f, 9f)
    box(164f, 122f, 84f * step(.6f), 7f, .35f)
}

internal fun Demo.qr() {
    frame(88f, 30f, 72f, 72f, 1f, 6f)
    listOf(96f to 38f, 134f to 38f, 96f to 76f).forEach { (x, y) -> box(x, y, 18f, 18f, .8f, 3f) }
    box(126f, 70f, 10f, 10f, .8f, 2f)
    box(140f, 84f, 10f, 10f, .8f, 2f)
    line(82f, mix(34f, 98f), 166f, mix(34f, 98f), 1f - step(.8f, .2f))
    box(mix(248f, 172f, step(.5f)), 116f, 76f, 28f, .65f, 14f)
}

internal fun Demo.text() {
    box(76f, 28f, 168f, 90f, .15f)
    repeat(3) {
        box(94f, 44f + 24 * it, (132f - 30 * it) * step(it * .2f), 14f, .3f, 3f)
        box(98f, 49f + 24 * it, 124f - 30 * it, 5f, .8f, 2f)
    }
    box(124f, 132f, 72f, 18f, .65f * step(.6f), 9f)
}

internal fun Demo.batch() {
    repeat(3) {
        box(74f, 28f + 40 * it, 34f, 34f, .45f)
        check(91f, 45f + 40 * it, step(it * .15f, .3f))
    }
    frame(138f, 34f, 52f, 46f)
    line(138f, 48f, 190f, 48f)
    ring(220f, mix(76f, 108f), 16f)
    line(220f, mix(92f, 124f), 220f, mix(108f, 140f))
    dot(220f, mix(76f, 108f), 4f)
}

internal fun Demo.rename() {
    repeat(3) {
        val done = step(it * .2f, .5f)
        box(74f, 30f + 40 * it, 32f, 32f, .45f)
        box(120f, 42f + 40 * it, (70f + 17 * it) * (1 - done), 8f, .3f, 3f)
        box(120f, 42f + 40 * it, 92f * done, 8f, .9f, 3f)
        dot(228f, 46f + 40 * it, 6f, done)
    }
}

internal fun Demo.trash() {
    frame(182f, 70f, 54f, 68f, 1f, 6f)
    line(174f, 60f, 244f, 60f)
    line(198f, 50f, 220f, 50f)
    box(mix(194f, 78f), mix(86f, 54f), mix(30f, 64f), mix(30f, 64f), .6f)
    arc(160f, 72f, 30f, 200f, 140f * t)
}

internal fun Demo.storage() {
    val sizes = floatArrayOf(74f, 46f, 30f)
    var x = 72f
    sizes.forEachIndexed { index, size ->
        box(x, 34f, size * step(index * .2f), 22f, .85f - .25f * index, 4f)
        x += size + 6
    }
    repeat(3) {
        box(72f, 72f + 28 * it, 22f, 22f, .4f, 4f)
        box(102f, 79f + 28 * it, (132f - 36 * it) * step(.2f + it * .15f), 8f, .35f, 3f)
    }
}

internal fun Demo.smart() {
    repeat(3) {
        box(74f, 28f + 40 * it, 74f, 32f, if (it == (t * 2.9f).toInt()) .8f else .25f, 16f)
    }
    line(156f, 86f, 176f, 86f, .5f)
    repeat(2) { row(182f, 52f + 36 * it, 2, 30f, alpha = .25f + .35f * t) }
}

internal fun Demo.import() {
    box(66f, 62f, 74f, 48f, .25f)
    box(76f, 54f, 24f, 10f, .25f)
    ring(103f, 86f, 15f)
    phone(194f, 30f)
    repeat(3) {
        val move = step(it * .2f, .6f)
        box(mix(126f, 204f, move), mix(76f, 44f + 30 * it, move), 38f, 24f, .6f * move)
    }
}

internal fun Demo.maps() {
    box(68f, 26f, 184f, 120f, .15f)
    line(68f, 104f, 252f, 60f, .25f)
    line(126f, 26f, 160f, 146f, .25f)
    dot(132f, 96f, 10f + 20 * t, .25f)
    dot(132f, 96f, 7f, .9f)
    dot(204f, 70f, 6f + 10 * t, .3f)
    ring(178f, mix(40f, 58f), 12f)
    line(178f, mix(52f, 70f), 178f, mix(68f, 86f))
}

internal fun Demo.wide() {
    val w = mix(90f, 186f)
    frame(160f - w / 2, 30f, w, 110f)
    repeat(3) { box(170f - w / 2, 42f + 30 * it, 62f, 24f, .4f) }
    if (t > .5f) {
        line(242f - w / 2, 30f, 242f - w / 2, 140f, .4f)
        repeat(3) { row(250f - w / 2, 42f + 30 * it, 3, 24f, alpha = .5f * step(.5f, .5f)) }
    }
}

internal fun Demo.widgets() {
    phone(112f, 20f, 96f, 132f)
    box(124f, 34f, 72f, 54f * step(0f, .6f), .6f)
    repeat(2) { r -> repeat(3) { dot(136f + 24 * it, 108f + 24 * r, 8f, .3f) } }
    dot(148f, 52f, 7f * step(.5f), .9f)
}

internal fun Demo.shortcuts() {
    box(134f, 100f, 52f, 48f, .65f, 14f)
    repeat(3) {
        val out = step(it * .2f, .6f)
        box(mix(134f, 76f + 60 * it, out), mix(100f, if (it == 1) 30f else 48f, out), 48f, 40f, .45f * out, 12f)
    }
    ring(156f, 120f, 9f)
    line(162f, 127f, 171f, 136f)
}

internal fun Demo.recovery() {
    box(122f, 78f, 76f, 62f, .55f)
    arc(160f, mix(70f, 78f), 26f, 180f, 180f)
    dot(160f, 106f, 9f)
    repeat(4) { box(100f + 32 * it, 148f, 24f, 8f, if (t * 4 >= it + .5f) 1f else .2f, 3f) }
}

internal fun Demo.settings() {
    box(68f, 25f, 184f, 35f, .16f)
    ring(86f, 41f, 6f)
    line(90f, 45f, 96f, 51f)
    box(107f, 39f, 4 + 88 * (t * 2).coerceAtMost(1f), 6f, 1f)
    box(68f, 70f, 184f, 34f, .25f * t)
    box(81f, 84f, 92f, 6f, 1f)
    box(81f, 123f, 118f, 6f, .45f * (1 - t))
    dot(220f, mix(130f, 87f), 15f, .38f)
}
