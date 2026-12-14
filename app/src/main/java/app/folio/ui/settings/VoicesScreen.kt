package app.folio.ui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.folio.reader.ReadAloudVoices
import app.folio.reader.VoiceChoice
import app.folio.reader.VoiceLibrary
import app.folio.reader.voiceChoices
import app.folio.reader.voiceLanguages
import app.folio.ui.Navigator
import app.folio.ui.appContainer
import app.folio.ui.theme.Folio
import java.util.Locale

/**
 * Settings → Read Aloud → Voice: the phone's text-to-speech voices for one language at a time.
 * Choosing one plays a short sample. Voices are downloaded in the engine's own screen (Android
 * doesn't let apps download them), and the list is read again on coming back.
 */
@Composable
fun VoicesScreen(navigator: Navigator) {
    val container = appContainer()
    val prefs = container.readerPrefs
    val context = LocalContext.current
    val library = remember { VoiceLibrary(context) }
    DisposableEffect(library) { onDispose { library.close() } }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { library.refresh() }
    val voices by library.voices.collectAsStateWithLifecycle()
    val display = remember { Locale.getDefault() }

    val languages = remember(voices) { voiceLanguages(voices.orEmpty(), display) }
    var language by rememberSaveable { mutableStateOf(display.language) }
    val shown = if (language in languages || languages.isEmpty()) language else languages.first()
    val choices = remember(voices, shown) { voiceChoices(voices.orEmpty(), shown, display) }
    var chosen by remember(shown) { mutableStateOf(ReadAloudVoices.chosen(prefs, shown)) }
    val speed = prefs.getFloat("ttsSpeed", 1f)

    fun choose(choice: VoiceChoice?) {
        ReadAloudVoices.choose(prefs, shown, choice)
        chosen = choice?.name
        library.preview(choice?.name, shown, speed)
    }
    fun download() {
        VoiceLibrary.downloadIntents(library.engine).firstNotNullOfOrNull { intent -> runCatching { context.startActivity(intent) }.getOrNull() }
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Folio.colors.background)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(bottom = 40.dp),
    ) {
        Icon(
            Icons.AutoMirrored.Filled.ArrowBack,
            contentDescription = "Back",
            tint = Folio.colors.accent,
            modifier = Modifier.padding(start = 8.dp, top = 8.dp).size(44.dp).clickable(role = Role.Button) { navigator.back() }.padding(10.dp),
        )
        Text("Voice", style = Folio.type.largeTitle, color = Folio.colors.label, modifier = Modifier.padding(horizontal = 20.dp).semantics { heading() })

        val list = voices
        when {
            list == null -> Box(Modifier.fillMaxWidth().padding(top = 48.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Folio.colors.accent, strokeWidth = 2.dp, modifier = Modifier.size(24.dp))
            }
            list.isEmpty() -> {
                SectionTitle("No Voices")
                Group { ActionRow("Open Text-to-Speech Settings…", color = Folio.colors.accent, onClick = ::download) }
                Footnote("Your phone has no text-to-speech voices yet, or no text-to-speech engine. Install one, such as Speech Services by Google, then come back here.")
            }
            else -> {
                if (languages.size > 1) {
                    SectionTitle("Language")
                    Group { LanguageRow(shown, languages, display) { language = it } }
                    Footnote("Each language keeps its own voice. Books are read in the voice chosen for their language.")
                }

                Group {
                    VoiceRow("Automatic", "The phone's default ${Locale(shown).getDisplayLanguage(display)} voice", selected = chosen == null) { choose(null) }
                }
                Footnote("Tap a voice to hear it. Voices that use the internet may pause on a slow connection and use mobile data.")
                // One section per region with voices on the phone, then the rest as one row per region.
                val (onPhone, notDownloaded) = choices.partition { it.installed }
                onPhone.groupBy { it.region }.forEach { (region, inRegion) ->
                    SectionTitle(region)
                    Group {
                        Column(Modifier.selectableGroup()) {
                            inRegion.forEachIndexed { i, choice ->
                                if (i > 0) Divider()
                                VoiceRow(
                                    choice.label,
                                    if (choice.needsInternet) "Uses the internet" else null,
                                    selected = chosen == choice.name,
                                ) { choose(choice) }
                            }
                        }
                    }
                }
                if (notDownloaded.isNotEmpty()) {
                    SectionTitle("Not Downloaded")
                    Group {
                        notDownloaded.groupBy { it.region }.entries.forEachIndexed { i, (region, inRegion) ->
                            if (i > 0) Divider()
                            DownloadRow(region, if (inRegion.size == 1) "1 voice" else "${inRegion.size} voices", onClick = ::download)
                        }
                    }
                }

                SectionTitle("More Voices")
                Group { ActionRow("Download Voices…", color = Folio.colors.accent, onClick = ::download) }
                Footnote("Opens your phone's text-to-speech app, where voices and languages are downloaded. New voices appear here when you come back.")
            }
        }
    }
}

@Composable
private fun VoiceRow(title: String, subtitle: String?, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = Folio.type.body, color = Folio.colors.label)
            if (subtitle != null) Text(subtitle, style = Folio.type.footnote, color = Folio.colors.secondaryLabel)
        }
        if (selected) Icon(Icons.Filled.Check, contentDescription = null, tint = Folio.colors.accent, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun DownloadRow(title: String, subtitle: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clickable(onClickLabel = "Download", role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = Folio.type.body, color = Folio.colors.label)
            Text(subtitle, style = Folio.type.footnote, color = Folio.colors.secondaryLabel)
        }
        Text("Download", style = Folio.type.subheadline, color = Folio.colors.accent)
    }
}

@Composable
private fun LanguageRow(current: String, languages: List<String>, display: Locale, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        NavRow("Language", Locale(current).getDisplayLanguage(display)) { open = true }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }, modifier = Modifier.heightIn(max = 420.dp)) {
            languages.forEach { code ->
                DropdownMenuItem(
                    text = { Text(Locale(code).getDisplayLanguage(display)) },
                    trailingIcon = if (code == current) ({ Icon(Icons.Filled.Check, contentDescription = "Selected", tint = Folio.colors.accent) }) else null,
                    onClick = {
                        open = false
                        onPick(code)
                    },
                )
            }
        }
    }
}
