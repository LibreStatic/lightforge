package com.librestatic.lightforge.feature.widget

import android.app.Activity
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.librestatic.lightforge.core.database.WidgetPersonRow
import com.librestatic.lightforge.core.designsystem.LightforgeTheme
import com.librestatic.lightforge.core.ml.PersonClusteringMlEngine
import com.librestatic.lightforge.core.preferences.AppearanceSettings
import com.librestatic.lightforge.core.preferences.GallerySettingsRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/** Required configuration: the user picks which named person the widget shows. */
class PersonWidgetConfigActivity : ComponentActivity() {
    private var widgetId = AppWidgetManager.INVALID_APPWIDGET_ID

    override fun onCreate(savedInstanceState: Bundle?) {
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
                val people by produceState<List<WidgetPersonRow>?>(null) {
                    value = withContext(Dispatchers.IO) {
                        runCatching {
                            MemoryWidgetProvider.database(applicationContext).personDao()
                                .widgetPeople(PersonClusteringMlEngine.AlgorithmVersion, MAX_PEOPLE)
                        }.getOrDefault(emptyList())
                    }
                }
                PersonPickerScreen(people = people, onPick = ::pick)
            }
        }
    }

    private fun pick(person: WidgetPersonRow) {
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
        const val MAX_PEOPLE = 200
    }
}

/** Stateless so it can be previewed; null [people] means still loading. */
@Composable
internal fun PersonPickerScreen(people: List<WidgetPersonRow>?, onPick: (WidgetPersonRow) -> Unit) {
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surface,
        contentColor = MaterialTheme.colorScheme.onSurface) {
        Column(Modifier.safeDrawingPadding().padding(horizontal = 24.dp, vertical = 16.dp)) {
            Text(androidx.compose.ui.res.stringResource(R.string.widget_person_config_title),
                style = MaterialTheme.typography.headlineSmall)
            when {
                people == null -> Unit
                people.isEmpty() -> Column(Modifier.padding(top = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(androidx.compose.ui.res.stringResource(R.string.widget_person_config_empty_title),
                        style = MaterialTheme.typography.titleMedium)
                    Text(androidx.compose.ui.res.stringResource(R.string.widget_person_config_empty_body),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                else -> LazyColumn(contentPadding = PaddingValues(top = 16.dp)) {
                    items(people, key = { it.clusterId }) { person ->
                        Text(person.displayName, style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.fillMaxWidth().clickable { onPick(person) }.padding(vertical = 16.dp))
                    }
                }
            }
        }
    }
}
