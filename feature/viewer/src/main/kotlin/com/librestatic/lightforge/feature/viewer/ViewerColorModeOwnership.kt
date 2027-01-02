package com.librestatic.lightforge.feature.viewer

/** The part of a window the colour mode owner drives; equal instances mean the same window. */
internal interface ColorModeWindow {
    var colorMode: Int

    fun clearHdrHeadroom()
}

/**
 * Lets exactly one photo surface drive the window colour mode. The viewer stays composed under the
 * slideshow, so without this both would write the same window. The owner is the claim with the
 * highest priority (the latest one on a tie); every other claimed window is put back as it was.
 */
internal class ViewerColorModeOwnership(private val platformValue: (ViewerColorMode) -> Int) {
    class Claim(
        val window: ColorModeWindow,
        val priority: Int,
        val onOwnerChanged: (Boolean) -> Unit,
    ) {
        var mode = ViewerColorMode.None
        var isOwner = false
    }

    private val claims = mutableListOf<Claim>()

    /** Colour mode each written window had before; absent while it is untouched. */
    private val original = mutableMapOf<ColorModeWindow, Int>()
    private val applied = mutableMapOf<ColorModeWindow, ViewerColorMode>()

    val isEmpty: Boolean get() = claims.isEmpty()

    fun add(claim: Claim, mode: ViewerColorMode) {
        claim.mode = mode
        claims += claim
        apply(claim.window)
    }

    fun update(claim: Claim, mode: ViewerColorMode) {
        if (claim !in claims || claim.mode == mode) return
        claim.mode = mode
        apply(claim.window)
    }

    fun remove(claim: Claim) {
        if (!claims.remove(claim)) return
        claim.isOwner = false
        apply(claim.window)
    }

    private fun apply(changed: ColorModeWindow) {
        // maxByOrNull keeps the first of equals, so search from the newest.
        val owner = claims.asReversed().maxByOrNull { it.priority }
        (claims.map { it.window } + original.keys + changed).distinct().forEach { window ->
            write(window, if (owner?.window == window) resolve(owner) else ViewerColorMode.None)
        }
        claims.forEach { claim ->
            val owns = claim === owner
            if (claim.isOwner != owns) {
                claim.isOwner = owns
                claim.onOwnerChanged(owns)
            }
        }
    }

    /** An owner without a mode of its own keeps a covered viewer's wide gamut, but never its HDR. */
    private fun resolve(owner: Claim): ViewerColorMode = when {
        owner.mode != ViewerColorMode.None -> owner.mode
        claims.any { it.window == owner.window && it.mode != ViewerColorMode.None } -> ViewerColorMode.WideColorGamut
        else -> ViewerColorMode.None
    }

    private fun write(window: ColorModeWindow, mode: ViewerColorMode) {
        val current = applied[window] ?: ViewerColorMode.None
        if (current == mode) return
        if (current == ViewerColorMode.Hdr) window.clearHdrHeadroom()
        if (mode == ViewerColorMode.None) {
            applied.remove(window)
            original.remove(window)?.let { window.colorMode = it }
        } else {
            original.getOrPut(window) { window.colorMode }
            applied[window] = mode
            window.colorMode = platformValue(mode)
        }
    }
}
