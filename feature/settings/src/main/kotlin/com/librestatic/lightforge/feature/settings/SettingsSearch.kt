package com.librestatic.lightforge.feature.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import com.librestatic.lightforge.core.designsystem.GalleryEmptyState
import com.librestatic.lightforge.core.designsystem.GalleryIcons
import com.librestatic.lightforge.core.designsystem.GallerySpacing
import java.text.Normalizer
import java.util.Locale

/**
 * One setting the search can find. [title] is the label its row shows, which is also how the row
 * recognises itself in the results. [keywords] are other words people use for it, in the app's
 * languages; they are matched but never shown.
 */
internal data class SettingsSearchEntry(
    val page: SettingsPage,
    @StringRes val title: Int,
    val keywords: String,
    @StringRes val summary: Int? = null,
    /** False for rows that only make sense inside their page: the result opens the page instead of showing the control. */
    val inPlace: Boolean = true,
)

internal object SettingsSearchCatalog {
    private fun ai(@StringRes title: Int, keywords: String, @StringRes summary: Int? = null) =
        SettingsSearchEntry(SettingsPage.AiAnalysis, title, keywords, summary, inPlace = false)

    private fun storage(@StringRes title: Int, keywords: String, @StringRes summary: Int? = null) =
        SettingsSearchEntry(SettingsPage.StorageAccess, title, keywords, summary, inPlace = false)

    /** Every searchable setting. A row added to a settings page needs its entry here to be found. */
    val entries: List<SettingsSearchEntry> = listOf(
        SettingsSearchEntry(SettingsPage.Library, R.string.settings_library_sort, "sort order date name size orden ordenar fecha nombre tamaño tri trier ordre ordine ordinare data nome ordenação ordem Sortierung sortieren Datum"),
        SettingsSearchEntry(SettingsPage.Library, R.string.settings_sort_ascending, "sort order oldest newest reverse orden ascendente antiguas recientes ordre croissant ordine crescente ordem Reihenfolge älteste neueste"),
        SettingsSearchEntry(SettingsPage.Library, R.string.settings_library_filter, "filter images videos raw gif animated filtro fotos imágenes filtre filtrer Filter Bilder"),
        SettingsSearchEntry(SettingsPage.Library, R.string.settings_library_group, "group day month year agrupar día mes año grouper jour mois année raggruppare giorno mese anno mês ano gruppieren Tag Monat Jahr"),
        SettingsSearchEntry(SettingsPage.Library, R.string.settings_folder_mode, "folders include exclude hide carpetas incluir excluir ocultar dossiers inclure exclure cartelle includere escludere pastas Ordner einschließen ausschließen"),
        SettingsSearchEntry(SettingsPage.Library, R.string.settings_folders, "folders choose hide whatsapp screenshots carpetas elegir ocultar capturas dossiers choisir cartelle scegliere pastas escolher Ordner wählen"),
        SettingsSearchEntry(SettingsPage.Library, R.string.settings_import_offer_on_connect, "camera card usb sd import cámara tarjeta importar appareil photo carte importer fotocamera scheda importare câmera cartão Kamera Karte importieren", R.string.settings_import_offer_on_connect_supporting),
        SettingsSearchEntry(SettingsPage.Library, R.string.portable_audio_kinds, "music recordings voice notes podcasts ringtones sounds música grabaciones notas de voz tonos musique enregistrements notes vocales sonneries gravações notas toques musica registrazioni note vocali suonerie Musik Aufnahmen Sprachnachrichten Klingeltöne"),
        SettingsSearchEntry(SettingsPage.Library, R.string.portable_audio_mixed, "audio music mix timeline songs mezclar música canciones mélanger musique misturar mescolare musica mischen Musik", R.string.settings_audio_mixed_summary),
        SettingsSearchEntry(SettingsPage.Library, R.string.portable_audio_queue_folder, "audio music queue next song playlist cola siguiente canción file suivant chanson fila próxima música coda successivo brano Warteschlange nächstes Lied", R.string.settings_audio_queue_folder_summary),

        SettingsSearchEntry(SettingsPage.Playback, R.string.settings_video_scrubbing_mode, "video seek bar timeline filmstrip barra progreso avance barre défilement barra avanzamento progresso Leiste spulen"),
        SettingsSearchEntry(SettingsPage.Playback, R.string.settings_frame_interpolation, "slow motion smooth fps frames gpu cámara lenta fluida cuadros ralenti fluide rallentatore fluido câmera Zeitlupe flüssig"),
        SettingsSearchEntry(SettingsPage.Playback, R.string.settings_preferred_audio_language, "audio track dub language idioma pista doblaje langue piste lingua traccia faixa Sprache Tonspur"),
        SettingsSearchEntry(SettingsPage.Playback, R.string.settings_preferred_subtitle_language, "subtitles captions cc language subtítulos idioma sous-titres langue sottotitoli lingua legendas Untertitel Sprache"),
        SettingsSearchEntry(SettingsPage.Playback, R.string.settings_autoplay_videos, "autoplay start automatic reproducir automático lecture automatique riproduzione automatica reprodução automática Wiedergabe automatisch"),
        SettingsSearchEntry(SettingsPage.Playback, R.string.settings_start_muted, "mute sound silent audio volume silencio silenciar sonido muet son silenzioso audio mudo som stumm Ton"),
        SettingsSearchEntry(SettingsPage.Playback, R.string.settings_loop_videos, "loop repeat bucle repetir boucle répéter ciclo ripetere loop Schleife wiederholen"),
        SettingsSearchEntry(SettingsPage.Playback, R.string.settings_remember_video, "resume position continue reanudar posición continuar reprendre riprendere posizione retomar posição fortsetzen Position"),
        SettingsSearchEntry(SettingsPage.Playback, R.string.settings_auto_pip, "pip picture in picture floating window ventana flotante image dans l'image fenêtre finestra janela flutuante Bild im Bild Fenster"),
        SettingsSearchEntry(SettingsPage.Playback, R.string.settings_background_audio, "background audio screen off segundo plano pantalla apagada arrière-plan sfondo segundo plano Hintergrund", R.string.settings_background_audio_summary),
        SettingsSearchEntry(SettingsPage.Playback, R.string.settings_cast_to_tv, "chromecast cast tv television dlna transmitir televisor diffuser télé trasmettere streamen Fernseher", R.string.settings_cast_to_tv_summary),

        SettingsSearchEntry(SettingsPage.Gestures, R.string.settings_max_brightness, "brightness screen brillo pantalla luminosité écran luminosità schermo brilho tela Helligkeit Bildschirm"),
        SettingsSearchEntry(SettingsPage.Gestures, R.string.settings_viewer_hdr_photos, "hdr ultra bright brillo luminosité luminosità brilho hell", R.string.settings_viewer_hdr_photos_summary),
        SettingsSearchEntry(SettingsPage.Gestures, R.string.settings_slideshow_hdr_photos, "hdr slideshow presentación diapositivas diaporama presentazione apresentação Diashow", R.string.settings_slideshow_hdr_photos_summary),
        SettingsSearchEntry(SettingsPage.Gestures, R.string.settings_slideshow_mirror, "slideshow second outer screen shared fold presentación segunda pantalla exterior diaporama écran presentazione schermo apresentação tela Diashow Bildschirm", R.string.settings_slideshow_mirror_summary),
        SettingsSearchEntry(SettingsPage.Gestures, R.string.settings_double_tap_zoom, "double tap zoom enlarge doble toque ampliar double appui agrandir doppio tocco ingrandire duplo toque doppelt tippen vergrößern"),
        SettingsSearchEntry(SettingsPage.Gestures, R.string.settings_pinch_zoom, "pinch zoom fingers pellizcar dedos pincer doigts pizzicare dita pinçar Finger"),
        SettingsSearchEntry(SettingsPage.Gestures, R.string.settings_swipe_down, "swipe close deslizar cerrar glisser fermer scorrere chiudere fechar wischen schließen"),
        SettingsSearchEntry(SettingsPage.Gestures, R.string.settings_swipe_up_details, "swipe info details exif deslizar detalles glisser détails scorrere dettagli detalhes wischen Details"),
        SettingsSearchEntry(SettingsPage.Gestures, R.string.settings_photo_brightness, "brightness swipe edge brillo borde luminosité bord luminosità bordo brilho borda Helligkeit Rand"),
        SettingsSearchEntry(SettingsPage.Gestures, R.string.settings_rotate_photos, "rotate turn fingers girar rotar tourner pivoter ruotare rodar drehen"),
        SettingsSearchEntry(SettingsPage.Gestures, R.string.settings_panoramas_fill_screen, "panorama wide 360 panorámica panoramique panoramica panorâmica", R.string.settings_panoramas_fill_screen_summary),
        SettingsSearchEntry(SettingsPage.Gestures, R.string.settings_move_photo_past_edges, "editor edit move drag pan edge corner draw editar mover arrastrar borde esquina dibujar modifier déplacer glisser bord coin dessiner modificare spostare trascinare bordo angolo disegnare borda canto desenhar bearbeiten verschieben Rand Ecke zeichnen", R.string.settings_move_photo_past_edges_summary),
        SettingsSearchEntry(SettingsPage.Gestures, R.string.settings_photo_zoom_limit, "maximum zoom enlarge máximo ampliar maximum agrandir massimo ingrandire Vergrößerung"),
        SettingsSearchEntry(SettingsPage.Gestures, R.string.settings_video_brightness, "video vídeo vidéo brightness swipe edge brillo borde luminosité bord luminosità bordo brilho borda Helligkeit Rand"),
        SettingsSearchEntry(SettingsPage.Gestures, R.string.settings_video_volume, "video vídeo vidéo volume sound swipe volumen sonido son suono som Lautstärke Ton"),
        SettingsSearchEntry(SettingsPage.Gestures, R.string.settings_video_zoom_limit, "video vídeo vidéo maximum zoom enlarge máximo ampliar maximum agrandir massimo ingrandire Vergrößerung"),
        SettingsSearchEntry(SettingsPage.Gestures, R.string.settings_video_hold_left, "video vídeo vidéo hold press left slow fast mantener pulsar izquierda maintenir gauche tenere premuto sinistra segurar esquerda halten links"),
        SettingsSearchEntry(SettingsPage.Gestures, R.string.settings_video_hold_center, "video vídeo vidéo hold press middle slow fast mantener pulsar centro maintenir centre tenere premuto centro segurar halten Mitte"),
        SettingsSearchEntry(SettingsPage.Gestures, R.string.settings_video_hold_right, "video vídeo vidéo hold press right slow fast mantener pulsar derecha maintenir droite tenere premuto destra segurar direita halten rechts"),
        SettingsSearchEntry(SettingsPage.Gestures, R.string.settings_video_fast_speed, "video vídeo vidéo fast forward speed 2x velocidad rápido vitesse rapide velocità veloce velocidade Geschwindigkeit schnell"),
        SettingsSearchEntry(SettingsPage.Gestures, R.string.settings_slow_motion_drag, "video vídeo vidéo slow motion drag slide cámara lenta arrastrar ralenti glisser rallentatore trascinare câmera lenta Zeitlupe ziehen"),
        SettingsSearchEntry(SettingsPage.Gestures, R.string.settings_video_fast_forward_audio, "video vídeo vidéo fast forward sound audio adelantar sonido avance rapide son avanti veloce suono avançar som vorspulen Ton"),
        SettingsSearchEntry(SettingsPage.Gestures, R.string.settings_video_hold_live_speed, "video vídeo vidéo hold slide speed mantener velocidad maintenir vitesse tenere velocità segurar velocidade halten Geschwindigkeit", R.string.settings_video_hold_live_speed_hint),
        SettingsSearchEntry(SettingsPage.Gestures, R.string.settings_video_double_tap_left, "video vídeo vidéo double tap skip back doble toque izquierda retroceder double appui gauche reculer doppio tocco sinistra indietro duplo toque esquerda voltar doppelt tippen links zurück"),
        SettingsSearchEntry(SettingsPage.Gestures, R.string.settings_video_double_tap_center, "video vídeo vidéo double tap pause zoom doble toque centro pausa double appui centre doppio tocco duplo toque doppelt tippen Mitte"),
        SettingsSearchEntry(SettingsPage.Gestures, R.string.settings_video_double_tap_right, "video vídeo vidéo double tap skip forward doble toque derecha adelantar double appui droite avancer doppio tocco destra avanti duplo toque direita avançar doppelt tippen rechts vor"),
        SettingsSearchEntry(SettingsPage.Gestures, R.string.settings_skip_seconds, "video vídeo vidéo skip jump seconds 10 saltar segundos sauter secondes saltare secondi pular überspringen Sekunden"),
        SettingsSearchEntry(SettingsPage.Gestures, R.string.settings_video_two_finger_play_pause, "video vídeo vidéo two fingers tap play pause dos dedos pausar deux doigts due dita dois zwei Finger Pause"),
        SettingsSearchEntry(SettingsPage.Gestures, R.string.settings_tap_sides, "tap side edge next previous change tocar costado lado siguiente anterior toucher côté suivant précédent toccare lato successivo precedente tocar lado próximo anterior tippen Seite nächstes vorheriges", R.string.settings_tap_sides_summary),
        SettingsSearchEntry(SettingsPage.Gestures, R.string.settings_one_to_one_zoom, "double tap zoom 1:1 real size pixels doble toque tamaño real double appui taille réelle doppio tocco dimensioni reali duplo toque tamanho real doppelt tippen Originalgröße", R.string.settings_one_to_one_zoom_summary),
        SettingsSearchEntry(SettingsPage.Gestures, R.string.settings_one_finger_zoom, "one finger zoom drag un dedo ampliar un doigt agrandir un dito ingrandire um dedo ein Finger vergrößern", R.string.settings_one_finger_zoom_summary),
        SettingsSearchEntry(SettingsPage.Gestures, R.string.settings_video_tap_times, "video vídeo vidéo tap time skip seconds tocar tiempo saltar segundos toucher temps sauter toccare tempo saltare tocar tempo pular tippen Zeit springen", R.string.settings_video_tap_times_summary),
        SettingsSearchEntry(SettingsPage.Gestures, R.string.settings_video_drag_seek, "video vídeo vidéo drag swipe seek sideways arrastrar deslizar adelantar glisser avancer trascinare scorrere avanti arrastar avançar ziehen wischen spulen", R.string.settings_video_drag_seek_summary),

        SettingsSearchEntry(SettingsPage.Thumbnails, R.string.settings_feature_photos, "big large highlight mosaic grande destacadas mosaico grandes mosaïque evidenza destaque groß Mosaik", R.string.settings_feature_photos_summary),
        SettingsSearchEntry(SettingsPage.Thumbnails, R.string.settings_show_memories, "memories years ago cards highlights selfies recuerdos hace años tarjetas destacados souvenirs il y a ans cartes ricordi anni fa schede lembranças anos atrás cartões Erinnerungen Jahre Karten", R.string.settings_show_memories_summary),
        SettingsSearchEntry(SettingsPage.Thumbnails, R.string.settings_whole_photos, "crop square whole full fit fill thumbnail uncropped aspect shape recortar cortar cuadrado entera completa miniatura forma recadrer couper carré entière complète miniature ritagliare tagliare quadrato intera completa miniatura quadrado inteira zuschneiden abschneiden quadratisch vollständig Vorschaubild"),
        SettingsSearchEntry(SettingsPage.Thumbnails, R.string.settings_grid_spacing, "gap space margin border between espacio margen separación espace marge écart spazio margine spaziatura espaço margem Abstand Rand Lücke"),
        SettingsSearchEntry(SettingsPage.Thumbnails, R.string.settings_rounded_corners, "round corner square shape redondeadas esquinas forma arrondis coins forme arrotondati angoli cantos arredondados abgerundet Ecken Form", R.string.settings_rounded_corners_summary),
        SettingsSearchEntry(SettingsPage.Thumbnails, R.string.settings_animate_media, "gif animation preview move animar vista previa animer aperçu animare anteprima prévia Vorschau"),
        SettingsSearchEntry(SettingsPage.Thumbnails, R.string.settings_show_duration, "length time video duración tiempo durée durata duração Dauer Länge"),
        SettingsSearchEntry(SettingsPage.Thumbnails, R.string.settings_show_file_type, "raw gif badge format icon formato insignia icono badge icône formato icona ícone Dateityp Symbol"),
        SettingsSearchEntry(SettingsPage.Thumbnails, R.string.settings_mark_favorites, "favorite heart star favoritos corazón favoris cœur preferiti cuore coração Favoriten Herz"),
        SettingsSearchEntry(SettingsPage.Thumbnails, R.string.settings_tile_details, "name size info nombre tamaño nom taille nome dimensione tamanho Name Größe", R.string.settings_tile_details_summary),
        SettingsSearchEntry(SettingsPage.Thumbnails, R.string.settings_grid_columns, "grid columns size cuadrícula columnas grille colonnes griglia colonne grade colunas Raster Spalten"),
        SettingsSearchEntry(SettingsPage.Thumbnails, R.string.settings_grid_columns_this_screen, "grid columns size cuadrícula columnas grille colonnes griglia colonne grade colunas Raster Spalten"),
        SettingsSearchEntry(SettingsPage.Thumbnails, R.string.settings_grid_columns_per_screen, "grid columns size fold foldable unfold screen cuadrícula columnas tamaño plegable plegar pantalla grille colonnes pliable écran griglia colonne pieghevole schermo grade colunas dobrável tela Raster Spalten faltbar Bildschirm", R.string.settings_grid_columns_per_screen_summary),

        SettingsSearchEntry(SettingsPage.Operations, R.string.settings_start_screen, "home launch open first inicio abrir pantalla inicial accueil démarrage avvio iniziale início Start öffnen"),
        SettingsSearchEntry(SettingsPage.Operations, R.string.settings_share_sanitized, "gps location privacy share metadata ubicación privacidad compartir localisation confidentialité partager posizione condividere localização compartilhar Standort teilen Datenschutz"),
        SettingsSearchEntry(SettingsPage.Operations, R.string.settings_keep_modified, "date modified keep original fecha modificación conservar date conserver data modifica mantenere manter Datum behalten"),
        SettingsSearchEntry(SettingsPage.Operations, R.string.settings_save_edits_in_background, "save export edit wait guardar edición segundo plano enregistrer modification arrière-plan salvare modifica sfondo salvar edição speichern Bearbeitung Hintergrund", R.string.settings_save_edits_in_background_summary),
        SettingsSearchEntry(SettingsPage.Operations, R.string.settings_skip_confirmation, "delete ask confirm trash borrar eliminar confirmar papelera supprimer confirmer corbeille eliminare confermare cestino excluir lixeira löschen bestätigen Papierkorb"),

        SettingsSearchEntry(SettingsPage.Security, R.string.settings_app_lock, "lock fingerprint face pin password bloqueo huella contraseña cara verrouillage empreinte visage blocco impronta volto bloqueio digital senha Sperre Fingerabdruck Passwort"),
        SettingsSearchEntry(SettingsPage.Security, R.string.settings_destructive_lock, "lock delete fingerprint pin borrar bloqueo huella supprimer empreinte eliminare impronta excluir digital löschen Fingerabdruck"),
        SettingsSearchEntry(SettingsPage.Security, R.string.settings_protect_hidden_items, "hidden lock private ocultos privado masqués privé nascosti privato versteckt privat", R.string.settings_protect_hidden_items_supporting),
        SettingsSearchEntry(SettingsPage.Security, R.string.settings_save_search_history, "search history recent clear historial búsqueda reciente historique recherche cronologia ricerca histórico busca Suchverlauf", R.string.settings_save_search_history_supporting),
        SettingsSearchEntry(SettingsPage.Security, R.string.settings_private_album_shortcut, "private vault secret locked folder privado secreto caja fuerte privé secret coffre privato segreto cofre Tresor geheim", R.string.settings_private_album_shortcut_supporting),
        SettingsSearchEntry(SettingsPage.Security, R.string.settings_relock_timeout, "lock time minutes bloqueo tiempo minutos verrouillage délai blocco tempo minuti bloqueio Sperre Zeit Minuten"),

        SettingsSearchEntry(SettingsPage.Warnings, R.string.settings_warning_virtual_crop, "warning notice crop share aviso recorte compartir avertissement recadrage avviso ritaglio corte Warnung Zuschnitt", R.string.settings_warning_virtual_crop_supporting),
        SettingsSearchEntry(SettingsPage.Warnings, R.string.settings_warning_virtual_crop_portable, "warning notice crop export aviso recorte exportar avertissement recadrage avviso ritaglio corte Warnung Zuschnitt", R.string.settings_warning_virtual_crop_portable_supporting),

        SettingsSearchEntry(SettingsPage.Backup, R.string.local_sharing_entry, "nearby send phone wifi share quick enviar teléfono cercano envoyer téléphone proche inviare telefono vicino telefone próximo senden Handy", R.string.backup_summary_local_sharing),
        SettingsSearchEntry(SettingsPage.Backup, R.string.own_sync_entry, "sync server cloud nas nextcloud webdav sincronizar servidor nube synchroniser serveur sincronizzare nuvem synchronisieren", R.string.backup_summary_own_sync),
        SettingsSearchEntry(SettingsPage.Backup, R.string.offline_places_entry, "map places gps location mapa lugares carte lieux mappa luoghi Karte Orte", R.string.backup_summary_offline_places),
        SettingsSearchEntry(SettingsPage.Backup, R.string.remote_backup_entry, "backup server nas cloud sftp smb copia de seguridad servidor nube sauvegarde serveur nuvem Sicherung", R.string.backup_summary_remote_backup),
        SettingsSearchEntry(SettingsPage.Backup, R.string.remote_albums_entry, "server albums remote nas sftp ftp smb webdav thumbnails network mobile data servidor álbumes remotos miniaturas red datos serveur distants miniatures réseau server remoti miniature rete servidor remotos miniaturas rede Server entfernt Vorschaubilder Netz empty hidden folders carpetas vacías ocultas dossiers vides masqués pastas vazias cartelle vuote leere Ordner", R.string.backup_summary_remote_albums),
        SettingsSearchEntry(SettingsPage.Backup, R.string.local_backup_title, "backup restore usb drive zip copia de seguridad restaurar sauvegarde restaurer ripristinare Sicherung wiederherstellen", R.string.backup_summary_local_backup),
        SettingsSearchEntry(SettingsPage.Backup, R.string.settings_export, "export save settings file exportar guardar exporter enregistrer esportare salvare exportieren", R.string.backup_summary_export),
        SettingsSearchEntry(SettingsPage.Backup, R.string.settings_import, "import load settings file importar cargar importer charger importare caricare carregar importieren laden", R.string.backup_summary_import),
        SettingsSearchEntry(SettingsPage.Backup, R.string.settings_reset, "reset default factory restablecer predeterminado réinitialiser défaut ripristinare predefinito redefinir padrão zurücksetzen Standard", R.string.backup_summary_reset),

        storage(R.string.storage_access_media_title, "permission delete ask confirm permiso borrar autorisation supprimer permesso eliminare permissão excluir Berechtigung löschen", R.string.storage_access_media_body),
        storage(R.string.storage_access_advanced_switch, "all files permission manage todos los archivos permiso tous les fichiers tutti i file todos os arquivos alle Dateien", R.string.storage_access_advanced_summary),
        storage(R.string.storage_access_show_hidden, "hidden nomedia folders ocultos carpetas masqués dossiers nascosti cartelle pastas versteckt Ordner", R.string.storage_access_show_hidden_supporting),
        storage(R.string.storage_access_delete_empty, "empty folders clean vacías carpetas vides dossiers vuote cartelle vazias pastas leere Ordner", R.string.storage_access_delete_empty_supporting),
        storage(R.string.storage_access_included_title, "add scan missing folder agregar carpeta faltan ajouter dossier aggiungere cartella adicionar pasta Ordner hinzufügen", R.string.storage_access_included_body),
        storage(R.string.storage_access_hidden_title, "hidden unhide ocultos mostrar masqués afficher nascosti mostrare versteckt anzeigen", R.string.storage_access_hidden_body),

        SettingsSearchEntry(SettingsPage.NavigationPanel, R.string.navigation_panel_side, "navigation panel bar menu buttons names side left right fade hide scroll barra panel navegación botones nombres lado izquierda derecha atenuar ocultar panneau barre navigation côté gauche droite estomper masquer leiste navigation seite links rechts ausblenden pannello barra navigazione lato sinistra destra nascondi painel navegação esquerda direita ocultar"),
        SettingsSearchEntry(SettingsPage.NavigationPanel, R.string.navigation_panel_names_start, "navigation panel bar menu buttons names side left right fade hide scroll barra panel navegación botones nombres lado izquierda derecha atenuar ocultar panneau barre navigation côté gauche droite estomper masquer leiste navigation seite links rechts ausblenden pannello barra navigazione lato sinistra destra nascondi painel navegação esquerda direita ocultar"),
        SettingsSearchEntry(SettingsPage.NavigationPanel, R.string.navigation_panel_names_change, "navigation panel bar menu buttons names side left right fade hide scroll barra panel navegación botones nombres lado izquierda derecha atenuar ocultar panneau barre navigation côté gauche droite estomper masquer leiste navigation seite links rechts ausblenden pannello barra navigazione lato sinistra destra nascondi painel navegação esquerda direita ocultar"),
        SettingsSearchEntry(SettingsPage.NavigationPanel, R.string.navigation_panel_scroll, "navigation panel bar menu buttons names side left right fade hide scroll barra panel navegación botones nombres lado izquierda derecha atenuar ocultar panneau barre navigation côté gauche droite estomper masquer leiste navigation seite links rechts ausblenden pannello barra navigazione lato sinistra destra nascondi painel navegação esquerda direita ocultar"),
        SettingsSearchEntry(SettingsPage.NavigationPanel, R.string.navigation_panel_idle, "navigation panel bar menu buttons names side left right fade hide scroll barra panel navegación botones nombres lado izquierda derecha atenuar ocultar panneau barre navigation côté gauche droite estomper masquer leiste navigation seite links rechts ausblenden pannello barra navigazione lato sinistra destra nascondi painel navegação esquerda direita ocultar"),
        SettingsSearchEntry(SettingsPage.NavigationPanel, R.string.navigation_panel_idle_after, "navigation panel bar menu buttons names side left right fade hide scroll barra panel navegación botones nombres lado izquierda derecha atenuar ocultar panneau barre navigation côté gauche droite estomper masquer leiste navigation seite links rechts ausblenden pannello barra navigazione lato sinistra destra nascondi painel navegação esquerda direita ocultar"),
        SettingsSearchEntry(SettingsPage.Appearance, R.string.settings_theme, "theme color palette material you dynamic tema colores paleta thème couleur palette colore cores Farbe Design"),
        SettingsSearchEntry(SettingsPage.Appearance, R.string.settings_theme_mode, "dark light night system oscuro claro noche sombre clair nuit scuro chiaro notte escuro noite dunkel hell Nacht"),
        SettingsSearchEntry(SettingsPage.Appearance, R.string.settings_theme_pure_black, "amoled oled dark battery negro oscuro batería noir sombre nero scuro preto escuro schwarz dunkel", R.string.settings_theme_pure_black_summary),

        SettingsSearchEntry(SettingsPage.Root, R.string.settings_language, "language translate english español français português italiano deutsch idioma lingua langue Sprache locale"),

        SettingsSearchEntry(SettingsPage.AiAnalysis, R.string.local_analysis_minimum_battery, "battery charge percent batería carga porcentaje batterie charge batteria carica bateria Akku laden", R.string.local_analysis_minimum_battery_summary),
        SettingsSearchEntry(SettingsPage.AiAnalysis, R.string.model_downloads_mobile_data, "mobile data cellular wifi download datos móviles descarga données mobiles téléchargement dati mobili scaricare dados móveis baixar mobile Daten herunterladen", R.string.model_downloads_mobile_data_summary),
        SettingsSearchEntry(SettingsPage.AiAnalysis, R.string.show_library_status, "progress status scan progreso estado progression état avanzamento stato progresso Fortschritt", R.string.show_library_status_summary),
        SettingsSearchEntry(SettingsPage.AiAnalysis, R.string.local_analysis_master, "ai ml smart on device ia inteligencia intelligence intelligenza inteligência ki künstliche Intelligenz", R.string.local_analysis_master_summary),
        SettingsSearchEntry(SettingsPage.AiAnalysis, R.string.local_analysis_people, "face people group cara personas rostro visage personnes volto persone rosto pessoas Gesicht Personen", R.string.local_analysis_people_summary),
        SettingsSearchEntry(SettingsPage.AiAnalysis, R.string.local_analysis_content, "ocr text objects labels texto objetos etiquetas texte objets testo oggetti Text Objekte", R.string.local_analysis_content_summary),
        SettingsSearchEntry(SettingsPage.AiAnalysis, R.string.local_analysis_cleanup, "duplicates blurry free space duplicados borrosas liberar espacio doublons floues espace doppioni sfocate spazio desfocadas espaço Duplikate unscharf Speicherplatz", R.string.local_analysis_cleanup_summary),
        SettingsSearchEntry(SettingsPage.AiAnalysis, R.string.local_analysis_qr, "qr barcode link código barras enlace code-barres lien codice a barre link Strichcode", R.string.local_analysis_qr_summary),
        SettingsSearchEntry(SettingsPage.AiAnalysis, R.string.pet_collections_enable, "pets dog cat mascotas perro gato animaux chien chat animali cane gatto animais cachorro Haustiere Hund Katze", R.string.pet_collections_no_identity),
        ai(R.string.semantic_settings_enabled, "search describe ai download búsqueda describir recherche décrire ricerca descrivere busca descrever Suche beschreiben", R.string.semantic_settings_privacy),
        ai(R.string.face_analysis_all, "analyze everything scan faces analizar todo analyser tout analizzare tutto analisar tudo alles analysieren"),
        ai(R.string.face_analysis_delete, "delete faces data privacy borrar caras datos supprimer visages données eliminare volti dati excluir rostos dados löschen Gesichter Daten", R.string.face_analysis_delete_summary),
        ai(R.string.pet_identity_entry, "pets dog cat name mascotas perro gato nombre animaux chien chat animali cane gatto animais cachorro Haustiere Hund Katze"),
        ai(R.string.pet_hide_dog, "dog pets perro mascotas chien cane cachorro Hund", R.string.pet_hide_dog_summary),
        ai(R.string.pet_hide_cat, "cat pets gato mascotas chat gatto Katze", R.string.pet_hide_cat_summary),
        ai(R.string.pet_restore, "pets labels undo mascotas etiquetas animaux étiquettes animali etichette animais Haustiere", R.string.pet_restore_summary),

        SettingsSearchEntry(SettingsPage.Root, R.string.settings_about, "version license open source versión licencia código abierto licence licenza versione licença versão Lizenz", R.string.settings_about_summary),
    )

    /**
     * The entries matching every word of [query], by page; pages where a setting's own name matches come first.
     * [unavailable] names the settings this device or build does not show right now.
     */
    fun search(query: String, unavailable: Set<Int>, label: (Int) -> String): Map<SettingsPage, List<SettingsSearchEntry>> {
        val words = normalize(query).split(NonWord).filter(String::isNotEmpty)
        if (words.isEmpty()) return emptyMap()
        val found = entries.filter { entry ->
            entry.title !in unavailable && words.allIn(
                listOfNotNull(label(entry.title), label(entry.page.title), entry.summary?.let(label), entry.keywords).joinToString(" "),
            )
        }.groupBy { it.page }
        return found.entries
            .sortedByDescending { (_, matches) -> matches.any { words.allIn(label(it.title)) } }
            .associate { it.key to it.value }
    }

    private fun List<String>.allIn(text: String): Boolean {
        val normalized = normalize(text)
        val tokens by lazy { normalized.split(NonWord) }
        return all { word -> if (word.length <= ShortWord) tokens.any { it.startsWith(word) } else word in normalized }
    }

    /** A word this short must start a word: as a loose substring "raw" would also find "drawing". */
    private const val ShortWord = 3
    private val NonWord = Regex("[^\\p{L}\\p{N}]+")
    private val Accents = Regex("\\p{M}+")

    private fun normalize(value: String): String =
        Normalizer.normalize(value, Normalizer.Form.NFD).replace(Accents, "").lowercase(Locale.ROOT)
}

/** The name the settings list gives to each page. */
@get:StringRes
internal val SettingsPage.title: Int
    get() = when (this) {
        SettingsPage.Root -> R.string.settings_title
        SettingsPage.Library -> R.string.settings_library
        SettingsPage.LibraryFolders -> R.string.settings_folders
        SettingsPage.Playback -> R.string.settings_playback
        SettingsPage.Gestures -> R.string.settings_viewer
        SettingsPage.Thumbnails -> R.string.settings_thumbnails
        SettingsPage.Appearance -> R.string.settings_appearance
        SettingsPage.NavigationPanel -> R.string.navigation_panel_title
        SettingsPage.Operations -> R.string.settings_operations
        SettingsPage.Security -> R.string.settings_security
        SettingsPage.Backup -> R.string.settings_backup
        SettingsPage.AiAnalysis -> R.string.settings_page_ai
        SettingsPage.Warnings -> R.string.settings_warnings
        SettingsPage.StorageAccess -> R.string.settings_storage_access
    }

/** Storage access rows [storage] does not show right now, to keep them out of the search. */
internal fun unavailableStorageSettings(storage: StorageAccessUiState?): Set<Int> = buildSet {
    if (storage?.manageMediaSupported != true) add(R.string.storage_access_media_title)
    if (storage?.advancedSupported != true) {
        add(R.string.storage_access_advanced_switch)
        add(R.string.storage_access_show_hidden)
        add(R.string.storage_access_delete_empty)
    }
    if (storage?.advancedActive != true) add(R.string.storage_access_included_title)
    if (storage?.hidden.isNullOrEmpty()) add(R.string.storage_access_hidden_title)
}

/** Grid size rows the thumbnails page does not show right now: a device with one screen has nothing to tell apart. */
internal fun unavailableGridSettings(severalScreens: Boolean, perScreen: Boolean): Set<Int> = buildSet {
    if (!severalScreens) add(R.string.settings_grid_columns_per_screen)
    add(if (severalScreens && perScreen) R.string.settings_grid_columns else R.string.settings_grid_columns_this_screen)
}

/** The row labels to show while a page is drawn as search results; null draws the whole page. */
internal val LocalSettingsFilter = compositionLocalOf<Set<String>?> { null }

/** Label of the row a search result opened its page for; that row scrolls itself into view. */
internal val LocalSettingsTarget = compositionLocalOf<String?> { null }

@Composable
internal fun settingsRowVisible(label: String): Boolean = LocalSettingsFilter.current?.contains(label) ?: true

@Composable
internal fun Modifier.settingsSearchTarget(label: String): Modifier {
    if (LocalSettingsTarget.current != label) return this
    val requester = remember { BringIntoViewRequester() }
    LaunchedEffect(requester) {
        // The page has to be laid out before its scroll container can move.
        repeat(2) { withFrameNanos { } }
        requester.bringIntoView()
    }
    return bringIntoViewRequester(requester)
}

@Composable
internal fun rememberSettingsMatches(query: String, unavailable: Set<Int>): Map<SettingsPage, List<SettingsSearchEntry>> {
    val resources = LocalResources.current
    return remember(query, unavailable, resources, resources.configuration.locales) {
        SettingsSearchCatalog.search(query, unavailable, resources::getString)
    }
}

@Composable
internal fun SettingsSearchField(query: String, onQueryChange: (String) -> Unit, modifier: Modifier = Modifier) {
    val focus = LocalFocusManager.current
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        placeholder = { Text(stringResource(R.string.settings_search), maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = { Icon(GalleryIcons.Search, contentDescription = null) },
        trailingIcon = if (query.isEmpty()) null else {
            {
                IconButton(onClick = { onQueryChange("") }, modifier = Modifier.testTag("settings_search_clear")) {
                    Icon(GalleryIcons.Close, contentDescription = stringResource(R.string.settings_search_clear))
                }
            }
        },
        singleLine = true,
        shape = MaterialTheme.shapes.extraLarge,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
        modifier = modifier.fillMaxWidth().testTag("settings_search"),
    )
}

/**
 * The settings that match a search, under the name of their page. [page] draws a settings page; here
 * it keeps only the matching rows, so a setting can be changed without leaving the results.
 */
@Composable
internal fun SettingsSearchResults(
    matches: Map<SettingsPage, List<SettingsSearchEntry>>,
    onOpen: (SettingsSearchEntry) -> Unit,
    onOpenAbout: () -> Unit,
    page: @Composable (SettingsPage) -> Unit,
) {
    if (matches.isEmpty()) {
        GalleryEmptyState(
            title = stringResource(R.string.settings_search_empty),
            body = stringResource(R.string.settings_search_empty_body),
            icon = GalleryIcons.Search,
            modifier = Modifier.fillMaxSize().imePadding().testTag("settings_search_empty"),
        )
        return
    }
    Column(
        Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(GallerySpacing.Xl)
            .testTag("settings_search_results"),
        verticalArrangement = Arrangement.spacedBy(GallerySpacing.Xl),
    ) {
        matches.forEach { (target, entries) ->
            // Keyed by page, so an open dialog or a row keeps its state while the results change around it.
            key(target) {
                if (target == SettingsPage.Root) {
                    entries.forEach { entry ->
                        when (entry.title) {
                            R.string.settings_language -> AppLanguageGroup()
                            R.string.settings_about -> SettingsAboutGroup(chevron = true, onOpenAbout)
                        }
                    }
                } else {
                    SettingsCategoryGroup(stringResource(target.title)) {
                        val (inPlace, links) = entries.partition { it.inPlace }
                        if (inPlace.isNotEmpty()) {
                            val labels = inPlace.map { stringResource(it.title) }.toSet()
                            CompositionLocalProvider(LocalSettingsFilter provides labels) { page(target) }
                        }
                        links.forEach { entry ->
                            SettingsActionRow(
                                icon = if (target == SettingsPage.StorageAccess) GalleryIcons.Folder else GalleryIcons.AutoAwesome,
                                label = stringResource(entry.title),
                                summary = entry.summary?.let { stringResource(it) },
                                onClick = { onOpen(entry) },
                            )
                        }
                    }
                }
            }
        }
        SettingsListEnd()
    }
}
