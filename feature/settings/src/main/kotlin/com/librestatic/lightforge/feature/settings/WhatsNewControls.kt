package com.librestatic.lightforge.feature.settings

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cast
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.ui.graphics.vector.ImageVector
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GalleryMenuIcons
import com.librestatic.lightforge.core.designsystem.R as DesignR

/**
 * The controls What's new can name, as `{key}` or `{key:Label}`. [icon] is the one the app draws on that control,
 * null when it has none. A control whose string this module can read has [label], and its markup carries no text.
 * The others have [source] ("module:string name"): the markup repeats that string in each language, and
 * WhatsNewMarkupTest fails when they differ.
 */
internal enum class NewsControl(
    val key: String,
    val icon: (() -> ImageVector)?,
    @StringRes val label: Int? = null,
    val source: String? = null,
) {
    Photos("photos", { GalleryIcons.Image }, source = "app:nav_photos"),
    Collections("collections", { GalleryIcons.Collections }, source = "app:nav_collections"),
    Create("create", { GalleryIcons.Plus }, source = "app:nav_create"),
    Search("search", { GalleryIcons.Search }, source = "app:nav_search"),
    Settings("settings", { GalleryIcons.Settings }, source = "app:nav_settings"),
    Trash("trash", { GalleryIcons.Trash }, source = "app:nav_trash"),
    Panel("panel", null, label = R.string.navigation_panel_title),
    Server("server", { GalleryIcons.Server }, source = "feature/collections:collections_remote_albums"),
    AddServer("add_server", { GalleryIcons.Plus }, source = "feature/collections:collections_remote_albums_add_server"),
    ServerBackup("server_backup", { GalleryIcons.Archive }, label = R.string.remote_backup_entry),
    AllMemories("all_memories", { GalleryIcons.History }, source = "feature/collections:memories_browser_open"),
    Edit("edit", { GalleryIcons.Edit }, source = "feature/viewer:viewer_edit"),
    Draw("draw", { GalleryIcons.Draw }, source = "feature/photoeditor:photo_editor_tab_draw"),
    Layout("layout", { GalleryIcons.SplitScreen }, label = DesignR.string.media_editor_change_layout),
    Updates("updates", { GalleryIcons.Notifications }, source = "feature/photos:photos_updates"),
    SaveFrame("save_frame", { GalleryIcons.Camera }, source = "feature/viewer:viewer_save_frame"),
    Cast("cast", { Icons.Outlined.Cast }, source = "feature/viewer:viewer_cast"),
    PhotoGestures("photo_gestures", null, label = R.string.settings_card_photo_gestures),
    More("more", { GalleryIcons.More }, source = "feature/viewer:viewer_more"),
    Tracks("tracks", { GalleryIcons.Subtitles }, source = "feature/viewer:viewer_tracks"),
    AddSubtitles("add_subtitles", { GalleryIcons.Plus }, source = "feature/viewer:viewer_tracks_add_file"),
    Speed("speed", { GalleryIcons.Speed }, source = "feature/viewer:viewer_playback_speed"),
    Pip("pip", { GalleryIcons.PictureInPicture }, source = "feature/viewer:viewer_enter_pip"),
    Loop("loop", null, source = "feature/viewer:viewer_ab_loop"),
    BackgroundAudio("background_audio", null, label = R.string.settings_background_audio),
    Slideshow("slideshow", { GalleryIcons.Play }, source = "feature/viewer:slideshow_menu"),
    Audio("audio", null, source = "feature/photos:photos_filter_audio"),
    RepairChoose("repair_choose", null, source = "feature/viewer:repair_choose"),
    RepairSave("repair_save", null, source = "feature/viewer:repair_save"),
    DaySelect("day_select", { GalleryIcons.CheckCircle }, source = "feature/photos:timeline_day_select"),
    DayShare("day_share", { GalleryIcons.Share }, source = "feature/photos:timeline_day_share"),
    DayMemory("day_memory", { GalleryIcons.AutoAwesome }, source = "feature/photos:timeline_day_create_memory"),
    GridSpacing("grid_spacing", null, label = R.string.settings_grid_spacing),
    PerScreen("per_screen", null, label = R.string.settings_grid_columns_per_screen),
    SeeAll("see_all", null, source = "feature/collections:collections_see_all"),
    MoveFolder("move_folder", { GalleryIcons.DriveFileMove }, source = "app:selection_move_to_folder"),
    Details("details", { GalleryIcons.Info }, source = "feature/viewer:viewer_details"),
    Text("text", { Icons.Outlined.TextFields }, source = "feature/viewer:viewer_detected_text_chip"),
    EditDate("edit_date", { GalleryMenuIcons.EditDate }, source = "feature/photos:date_edit_title"),
    EditLocation("edit_location", { GalleryMenuIcons.EditLocation }, source = "feature/photos:geo_edit_title"),
    Rename("rename", { GalleryIcons.Rename }, source = "app:batch_rename_menu"),
    Undo("undo", null, source = "app:trash_undo_action"),
    RestoreAll("restore_all", { GalleryIcons.RestoreFromTrash }, source = "feature/trash:trash_restore_all"),
    Cleanup("cleanup", { GalleryIcons.Cleanup }, source = "feature/collections:cleanup_title"),
    Smart("smart", { GalleryIcons.AutoAwesome }, source = "feature/collections:smart_title"),
    Qr("qr", { GalleryIcons.QrCode }, source = "feature/collections:qr_collection_title"),
    ImportDevice("import_device", { GalleryIcons.Download }, source = "feature/collections:collections_import_device"),
    Places("places", { GalleryIcons.Place }, source = "feature/collections:collections_places"),
    WidgetDay("widget_day", null, source = "feature/widget:widget_on_this_day_label"),
    WidgetPerson("widget_person", null, source = "feature/widget:widget_person_label"),
    Recovery("recovery", null, source = "feature/privatealbum:private_recovery_title"),
    ShowMemories("show_memories", null, label = R.string.settings_show_memories),
    ;

    companion object {
        val byKey: Map<String, NewsControl> = entries.associateBy { it.key }
    }
}
