package com.librestatic.lightforge.feature.widget

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.librestatic.lightforge.core.database.WidgetPersonChoiceRow
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import com.librestatic.lightforge.core.ml.PersonClusteringMlEngine
import com.librestatic.lightforge.core.preferences.AppearanceSettings
import com.librestatic.lightforge.core.preferences.GallerySettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/** Required configuration: the user picks whose photos the widget shows. */
class PersonWidgetConfigActivity : ComponentActivity() {
    private var widgetId = AppWidgetManager.INVALID_APPWIDGET_ID

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        widgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        // Back (or any dismissal) must leave the widget unplaced.
        setResult(RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId))
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) {
            finish()
            return
        }
        setContent {
            val appearance by produceState(AppearanceSettings()) {
                GallerySettingsRepository(applicationContext).settings.map { it.appearance }.collect { value = it }
            }
            LightforgeTheme(appearance) {
                var attempt by remember { mutableIntStateOf(0) }
                val state by produceState<PersonPickerState>(PersonPickerState.Loading, attempt) {
                    value = PersonPickerState.Loading
                    value = withContext(Dispatchers.IO) {
                        runCatching {
                            MemoryWidgetProvider.database(applicationContext).personDao()
                                .widgetPeople(PersonClusteringMlEngine.AlgorithmVersion, MAX_PEOPLE)
                        }.onFailure { Log.w(TAG, "People query failed", it) }
                            .fold(PersonPickerState::People) { PersonPickerState.Failed }
                    }
                }
                val portraits = remember { PersonPortraitLoader(applicationContext) }
                PersonPickerScreen(
                    state = state,
                    loadPortrait = portraits::load,
                    onPick = ::pick,
                    onClose = ::finish,
                    onRetry = { attempt++ },
                    onOpenPeople = {
                        startActivity(WidgetAppIntents.people(this))
                        finish()
                    },
                )
            }
        }
    }

    private fun pick(person: WidgetPersonChoiceRow) {
        PersonWidgetStore(this).choose(widgetId, person.clusterId)
        sendBroadcast(
            Intent(AppWidgetManager.ACTION_APPWIDGET_UPDATE)
                .setComponent(ComponentName(this, PersonWidgetProvider::class.java))
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, intArrayOf(widgetId)),
        )
        setResult(Activity.RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId))
        finish()
    }

    private companion object {
        const val TAG = "PersonWidgetConfig"
        const val MAX_PEOPLE = 200
    }
}
