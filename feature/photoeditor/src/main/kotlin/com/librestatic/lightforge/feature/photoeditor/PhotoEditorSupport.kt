package com.librestatic.lightforge.feature.photoeditor

import java.util.Locale

/** Vector files have no pixels for the photo editor to decode, so the viewer must not offer Edit for them. */
private val UneditableImageExtensions = setOf("svg", "svgz")

/** Whether the photo editor can open an image called [displayName] of type [mimeType]; unknown ones are assumed to be photos. */
fun canOpenInPhotoEditor(displayName: String?, mimeType: String? = null): Boolean {
    if (mimeType?.trim()?.startsWith("image/svg", ignoreCase = true) == true) return false
    val extension = displayName?.substringAfterLast('.', "")?.lowercase(Locale.ROOT).orEmpty()
    return extension !in UneditableImageExtensions
}
