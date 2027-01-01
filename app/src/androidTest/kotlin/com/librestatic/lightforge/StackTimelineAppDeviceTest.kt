package com.librestatic.lightforge

import android.content.ContentUris
import android.content.ContentValues
import android.graphics.Bitmap
import android.net.Uri
import android.provider.MediaStore
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.*
import com.librestatic.lightforge.core.data.GalleryPhotoStackRepository
import com.librestatic.lightforge.core.database.GalleryDatabaseFactory
import java.io.File
import java.util.UUID
import java.util.regex.Pattern
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

/**
 * Actual native Photos -> saved stack -> cover/compare -> separation in the isolated acceptance
 * app.
 */
class StackTimelineAppDeviceTest {
    @Test
    fun collapsedTimelineOpensStackSelectsAllVisibleMembersAndExpandsForIndividualActions(): Unit =
        runBlocking {
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            val context = instrumentation.targetContext
            check(context.packageName == "com.librestatic.lightforge.pdfacceptance")
            val device = UiDevice.getInstance(instrumentation)
            val gallery = GalleryDatabaseFactory.open(context)
            val label = "Lightforge-StackTimeline-${UUID.randomUUID()}"
            val evidence =
                File(context.filesDir, "stack-timeline-screen-${UUID.randomUUID()}").apply {
                    mkdirs()
                }
            val sources = mutableListOf<Uri>()
            val repository = GalleryPhotoStackRepository(gallery)
            var ownedStack: String? = null
            fun hash(uri: Uri) =
                context.contentResolver.openInputStream(uri)!!.use {
                    java.security.MessageDigest.getInstance("SHA-256")
                        .digest(it.readBytes())
                        .toList()
                }
            fun clickTag(tag: String) {
                repeat(16) {
                    try {
                        val node = device.findObject(By.res(tag))
                        if (node != null && !node.visibleBounds.isEmpty) {
                            node.click()
                            device.waitForIdle()
                            return
                        }
                    } catch (_: StaleObjectException) {}
                    device.findObject(By.res("photo-stacks-list"))?.scroll(Direction.DOWN, 0.65f)
                    device.waitForIdle()
                }
                error("Missing stack control: $tag")
            }
            fun capture(name: String) {
                device.takeScreenshot(File(evidence, "$name.png"))
                device.dumpWindowHierarchy(File(evidence, "$name.xml"))
            }
            fun click(text: String) {
                val deadline = android.os.SystemClock.elapsedRealtime() + 15_000
                var clicked = false
                while (!clicked && android.os.SystemClock.elapsedRealtime() < deadline) {
                    try {
                        device.findObject(By.text(text))?.let { node ->
                            if (!node.visibleBounds.isEmpty) {
                                node.click()
                                clicked = true
                            }
                        }
                    } catch (_: StaleObjectException) {
                        // Android 15 may invalidate the label node during the document transition.
                        // Refetch before input; never reuse the stale UiObject2 instance.
                    }
                    if (!clicked) {
                        device.waitForIdle()
                        android.os.SystemClock.sleep(50)
                    }
                }
                assertTrue("Missing stable control: $text", clicked)
                device.waitForIdle()
            }
            /** Holds the photo until [count] are selected. The grid can still be moving as the library updates. */
            fun holdToSelect(photo: androidx.test.uiautomator.BySelector, count: Int) {
                val selected = By.text(context.getString(R.string.selection_count, count))
                repeat(3) {
                    var place = device.findObject(photo)?.visibleCenter
                    for (attempt in 1..20) {
                        android.os.SystemClock.sleep(500)
                        val next = try { device.findObject(photo)?.visibleCenter } catch (_: StaleObjectException) { null }
                        if (next != null && next == place) break
                        place = next
                    }
                    val held = checkNotNull(place) { "Photo not on screen" }
                    device.executeShellCommand(
                        "input swipe ${held.x} ${held.y} ${held.x} ${held.y} ${android.view.ViewConfiguration.getLongPressTimeout() + 800}"
                    )
                    if (device.wait(Until.hasObject(selected), 10_000)) return
                }
                capture("not-selected")
                error("Holding the photo did not select $count")
            }
            fun scrollTo(text: String) {
                repeat(12) {
                    val node = device.findObject(By.text(text))
                    if (node != null && !node.visibleBounds.isEmpty) {
                        node.click()
                        device.waitForIdle()
                        return
                    }
                    device.findObject(By.scrollable(true))?.scroll(Direction.DOWN, 0.7f)
                    device.waitForIdle()
                }
                error("Missing scrollable action $text")
            }
            try {
                repeat(2) { index ->
                    val uri =
                        context.contentResolver.insert(
                            MediaStore.Images.Media.getContentUri(
                                MediaStore.VOLUME_EXTERNAL_PRIMARY
                            ),
                            ContentValues().apply {
                                put(MediaStore.MediaColumns.DISPLAY_NAME, "$label-$index.png")
                                put(MediaStore.MediaColumns.MIME_TYPE, "image/png")
                                put(MediaStore.MediaColumns.RELATIVE_PATH, "Pictures/$label/")
                                put(
                                    MediaStore.Images.ImageColumns.DATE_TAKEN,
                                    System.currentTimeMillis() + index,
                                )
                                put(MediaStore.MediaColumns.IS_PENDING, 1)
                            },
                        )!!
                    sources.add(uri)
                    val bitmap = Bitmap.createBitmap(80, 60, Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(android.graphics.Color.rgb(30 + index * 70, 100, 170))
                    try {
                        context.contentResolver.openOutputStream(uri, "w")!!.use {
                            bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)
                        }
                    } finally {
                        bitmap.recycle()
                    }
                    context.contentResolver.update(
                        uri,
                        ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) },
                        null,
                        null,
                    )
                }
                device.executeShellCommand(
                    "am start -W -n ${context.packageName}/${MainActivity::class.java.name}"
                )
                val grant =
                    context.getString(com.librestatic.lightforge.feature.photos.R.string.grant_access_action)
                if (device.wait(Until.hasObject(By.text(grant)), 1500)) {
                    click(grant)
                    val allow =
                        By.res(
                            Pattern.compile(
                                ".*permissioncontroller:id/permission_allow(?:_all)?_button"
                            )
                        )
                    assertTrue(device.wait(Until.hasObject(allow), 10_000))
                    device.findObject(allow).click()
                }
                val decline =
                    context.getString(
                        com.librestatic.lightforge.feature.settings.R.string.local_analysis_opt_out_decline
                    )
                if (device.wait(Until.hasObject(By.text(decline)), 1500)) click(decline)
                val photos = context.getString(R.string.nav_photos)
                if (!device.hasObject(By.res("timeline_grid")) && device.hasObject(By.text(photos)))
                    click(photos)
                val tags = sources.map { "media_external_primary_${ContentUris.parseId(it)}" }
                for (tag in tags) assertTrue(
                    "Fixture not indexed $tag",
                    device.wait(Until.hasObject(By.res(tag)), 30_000),
                )
                holdToSelect(By.res(tags[0]), 1)
                device.findObject(By.res(tags[1])).click()
                assertTrue(
                    device.wait(
                        Until.hasObject(By.text(context.getString(R.string.selection_count, 2))),
                        10_000,
                    )
                )
                // The Photos header has its own "More options"; this is the one of the selection.
                device.findObject(By.res("gallery_selection_more")).click()
                val originalHashes = sources.map(::hash)
                click(context.getString(com.librestatic.lightforge.feature.collections.R.string.stacks_create))
                val id =
                    withTimeout(15_000) {
                        while (true) {
                            val membership =
                                gallery
                                    .photoStackDao()
                                    .membership("external_primary", ContentUris.parseId(sources[0]))
                            if (membership != null) return@withTimeout membership.stackId
                            delay(50)
                        }
                        error("unreachable")
                    }
                ownedStack = id
                assertEquals(2, gallery.photoStackDao().rawMembers(id).size)
                val previous = gallery.photoStackDao().get(id)!!
                fun cell(photoId: Long) = By.res("media_external_primary_$photoId")
                val description =
                    context.getString(
                        com.librestatic.lightforge.feature.photos.R.string.timeline_stack_description,
                        2,
                    )
                /** The menu of the stack in the viewer. */
                fun stackOption(tag: String) {
                    val options = By.desc(context.getString(com.librestatic.lightforge.feature.viewer.R.string.photo_stack_options))
                    assertTrue(device.wait(Until.hasObject(options), 15_000))
                    device.findObject(options).click()
                    assertTrue("Missing $tag", device.wait(Until.hasObject(By.res(tag)), 10_000))
                    clickTag(tag)
                }
                /** Shows the other photo of the open stack and makes it the main one, from the strip of the viewer. */
                fun makeOtherPhotoMain() {
                    val other = (1..2).joinToString("|") { Pattern.quote(context.getString(com.librestatic.lightforge.feature.viewer.R.string.photo_stack_position, it, 2)) }
                    val photo = By.desc(Pattern.compile(other))
                    assertTrue(device.wait(Until.hasObject(photo), 15_000))
                    device.findObject(photo).click()
                    device.waitForIdle()
                    stackOption("photo-stack-set-main")
                }
                // Creating a stack stays in Photos.
                assertTrue(device.wait(Until.hasObject(By.desc(description)), 15000))
                val hidden =
                    sources.map(ContentUris::parseId).first { it != previous.coverMediaStoreId }
                assertFalse(
                    "Non-cover is still a duplicate timeline cell",
                    device.hasObject(cell(hidden)),
                )
                capture("collapsed")
                val centerCover = device.findObject(cell(previous.coverMediaStoreId)).visibleCenter
                holdToSelect(cell(previous.coverMediaStoreId), 2)
                // The short hint about stacks is checked in StackTimelineContentDeviceTest: here a busy host can miss it.
                // The stack stays one tile in its place: nothing on screen moves.
                assertFalse("Selecting opened the stack", device.hasObject(cell(hidden)))
                assertEquals(centerCover, device.findObject(cell(previous.coverMediaStoreId)).visibleCenter)
                capture("folded-selected")
                // Letting go of the tile lets go of every photo in it.
                device.findObject(cell(previous.coverMediaStoreId)).click()
                assertTrue(
                    device.wait(
                        Until.gone(By.text(context.getString(R.string.selection_count, 2))),
                        10000,
                    )
                )
                assertTrue(device.wait(Until.hasObject(By.desc(description)), 15000))
                device.findObject(cell(previous.coverMediaStoreId)).click()
                makeOtherPhotoMain()
                withTimeout(10000) {
                    while (gallery.photoStackDao().get(id)?.coverMediaStoreId != hidden) delay(50)
                }
                device.pressBack()
                assertTrue(device.wait(Until.hasObject(By.res("timeline_grid")), 15000))
                assertTrue(device.wait(Until.hasObject(By.desc(description)), 15000))
                assertTrue(device.hasObject(cell(hidden)))
                assertFalse(device.hasObject(cell(previous.coverMediaStoreId)))
                capture("changed-cover")
                repository.dissolve(id, gallery.photoStackDao().get(id)!!.revision)
                for (tag in tags) assertTrue(device.wait(Until.hasObject(By.res(tag)), 15000))
                assertTrue(device.wait(Until.gone(By.desc(description)), 15000))
                capture("unstacked")
                assertEquals(originalHashes, sources.map(::hash))
                assertTrue(
                    sources.all {
                        gallery
                            .photoStackDao()
                            .membership("external_primary", ContentUris.parseId(it)) == null
                    }
                )
                capture("sources-preserved")
                File(evidence, "result.json")
                    .writeText(
                        """{"status":"PASS","collapsed":true,"opensStack":true,"selectedVisibleMembers":2,"foldedWhileSelecting":true,"deselectedAll":true,"newCoverInTimeline":true,"unstackInvalidates":true,"sourceHashes":true}"""
                    )
            } catch (e: Throwable) {
                capture("failure")
                throw e
            } finally {
                ownedStack?.let { id ->
                    gallery.photoStackDao().get(id)?.let { repository.dissolve(id, it.revision) }
                }
                for (uri in sources) {
                    context.contentResolver.delete(uri, null, null)
                    gallery.libraryDao().deleteMedia("external_primary", ContentUris.parseId(uri))
                }
            }
        }
}
