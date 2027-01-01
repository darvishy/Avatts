package com.example

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.AvazTab
import com.example.ui.AvazViewModel
import com.example.ui.EngineScreen
import com.example.ui.LibraryScreen
import com.example.ui.StudioScreen
import com.example.ui.UiEvent
import com.example.ui.theme.AvazTheme

class MainActivity : ComponentActivity() {

    private val viewModel: AvazViewModel by viewModels {
        val app = application as AvazApplication
        AvazViewModel.Factory(app.container.repository, app.container.audioPlayer)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            AvazTheme {
                AvazApp(viewModel = viewModel)
            }
        }
    }
}

@Composable
fun AvazApp(viewModel: AvazViewModel) {
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    val selectedTab by viewModel.selectedTab.collectAsStateWithLifecycle()
    val inputText by viewModel.inputText.collectAsStateWithLifecycle()
    val liveG2P by viewModel.liveG2P.collectAsStateWithLifecycle()
    val preparedPreview by viewModel.preparedPreview.collectAsStateWithLifecycle()
    val config by viewModel.config.collectAsStateWithLifecycle()
    val audioState by viewModel.audioState.collectAsStateWithLifecycle()
    val showPhonemes by viewModel.showPhonemeInspector.collectAsStateWithLifecycle()
    val showControls by viewModel.showAudioControls.collectAsStateWithLifecycle()
    val libraryFilter by viewModel.libraryFilter.collectAsStateWithLifecycle()
    val filteredPhrases by viewModel.filteredPhrases.collectAsStateWithLifecycle()
    val lexiconEntries by viewModel.lexiconEntries.collectAsStateWithLifecycle()
    val isBenchmarking by viewModel.isBenchmarking.collectAsStateWithLifecycle()
    val benchmarkResult by viewModel.benchmarkResult.collectAsStateWithLifecycle()

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is UiEvent.ShowMessage -> snackbarHostState.showSnackbar(event.message)
                is UiEvent.ShareWav -> {
                    val shareIntent = Intent(Intent.ACTION_SEND).apply {
                        type = "audio/wav"
                        putExtra(Intent.EXTRA_STREAM, event.uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    context.startActivity(Intent.createChooser(shareIntent, event.fileName))
                }
            }
        }
    }

    BackHandler(enabled = selectedTab != AvazTab.STUDIO) {
        viewModel.selectTab(AvazTab.STUDIO)
    }

    val navItems = listOf(
        Triple(AvazTab.STUDIO, R.string.nav_studio, Icons.Rounded.GraphicEq to Icons.Outlined.GraphicEq),
        Triple(AvazTab.LIBRARY, R.string.nav_library, Icons.Rounded.Bookmarks to Icons.Outlined.Bookmarks),
        Triple(AvazTab.ENGINE, R.string.nav_engine, Icons.Rounded.Tune to Icons.Outlined.Tune)
    )

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (!useRail) {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                        navItems.forEach { (tab, labelRes, icons) ->
                            val selected = selectedTab == tab
                            NavigationBarItem(
                                selected = selected,
                                onClick = { viewModel.selectTab(tab) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) icons.first else icons.second,
                                        contentDescription = stringResource(labelRes)
                                    )
                                },
                                label = { Text(stringResource(labelRes)) },
                                modifier = Modifier.testTag("nav_${tab.name.lowercase()}")
                            )
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useRail) {
                    NavigationRail(
                        modifier = Modifier.fillMaxHeight(),
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    ) {
                        Spacer(Modifier.weight(1f))
                        navItems.forEach { (tab, labelRes, icons) ->
                            val selected = selectedTab == tab
                            NavigationRailItem(
                                selected = selected,
                                onClick = { viewModel.selectTab(tab) },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) icons.first else icons.second,
                                        contentDescription = stringResource(labelRes)
                                    )
                                },
                                label = { Text(stringResource(labelRes)) },
                                modifier = Modifier.testTag("nav_rail_${tab.name.lowercase()}")
                            )
                        }
                        Spacer(Modifier.weight(1f))
                    }
                }

                Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                    when (selectedTab) {
                        AvazTab.STUDIO -> StudioScreen(
                            inputText = inputText,
                            g2p = liveG2P,
                            preparedPreview = preparedPreview,
                            config = config,
                            audioState = audioState,
                            showPhonemes = showPhonemes,
                            showControls = showControls,
                            onInputChange = viewModel::updateInputText,
                            onClear = viewModel::clearInput,
                            onSpeakOrStop = viewModel::toggleSpeakOrStop,
                            onSavePhrase = viewModel::saveCurrentPhrase,
                            onExportWav = { viewModel.exportWav(context) },
                            onTogglePhonemes = viewModel::togglePhonemeInspector,
                            onToggleControls = viewModel::toggleAudioControls,
                            onSelectVoice = viewModel::updateVoice,
                            onSpeedChange = viewModel::updateSpeed,
                            onPitchChange = viewModel::updatePitch,
                            onIntonationChange = viewModel::updateIntonation,
                            onPauseChange = viewModel::updatePauseScale
                        )

                        AvazTab.LIBRARY -> LibraryScreen(
                            phrases = filteredPhrases,
                            activeFilter = libraryFilter,
                            onSelectFilter = viewModel::selectLibraryFilter,
                            onPlayPhrase = { phrase ->
                                viewModel.speakText(phrase.text, saveToHistory = true)
                            },
                            onLoadPhrase = viewModel::loadPhraseIntoStudio,
                            onToggleFavorite = viewModel::toggleFavorite,
                            onDeletePhrase = viewModel::deletePhrase
                        )

                        AvazTab.ENGINE -> EngineScreen(
                            config = config,
                            builtInLexiconSize = viewModel.builtInLexiconSize,
                            lexiconEntries = lexiconEntries,
                            isBenchmarking = isBenchmarking,
                            benchmarkResult = benchmarkResult,
                            onSelectSampleRate = viewModel::updateSampleRate,
                            onToggleLowLatency = viewModel::updateLowLatency,
                            onToggleNaturalEnhancement = viewModel::updateNaturalEnhancement,
                            onRunBenchmark = viewModel::runBenchmark,
                            onPreviewVoice = viewModel::previewVoice,
                            onAddLexicon = viewModel::addLexiconEntry,
                            onDeleteLexicon = viewModel::deleteLexiconEntry,
                            onTestLexicon = viewModel::testLexiconEntry
                        )
                    }
                }
            }
        }
    }
}
