package com.thelightphone.gospellibrary.ui

import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import com.thelightphone.gospellibrary.data.GospelRepository
import com.thelightphone.gospellibrary.data.WifiGospelStudioServer
import com.thelightphone.gospellibrary.db.GospelDatabase
import com.thelightphone.sdk.LightScreen
import com.thelightphone.sdk.LightViewModel
import com.thelightphone.sdk.SealedLightActivity
import com.thelightphone.sdk.SimpleLightScreen
import com.thelightphone.sdk.buildDatabase
import com.thelightphone.sdk.ui.LightBarButton
import com.thelightphone.sdk.ui.LightIcons
import com.thelightphone.sdk.ui.LightScrollView
import com.thelightphone.sdk.ui.LightText
import com.thelightphone.sdk.ui.LightTextVariant
import com.thelightphone.sdk.ui.LightTheme
import com.thelightphone.sdk.ui.LightThemeController
import com.thelightphone.sdk.ui.LightThemeTokens
import com.thelightphone.sdk.ui.LightTopBar
import com.thelightphone.sdk.ui.LightTopBarCenter
import com.thelightphone.sdk.ui.gridUnitsAsDp
import com.thelightphone.sdk.ui.lightClickable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File

class DesktopStudioViewModel(
    private val repository: GospelRepository,
    private val filesDir: File,
) : LightViewModel<Unit>() {

    private val _serverUrl = MutableStateFlow<String?>(null)
    val serverUrl: StateFlow<String?> = _serverUrl.asStateFlow()

    private val _errorText = MutableStateFlow<String?>(null)
    val errorText: StateFlow<String?> = _errorText.asStateFlow()

    private val _activityLog = MutableStateFlow<List<String>>(emptyList())
    val activityLog: StateFlow<List<String>> = _activityLog.asStateFlow()

    private val _autoStopped = MutableStateFlow(false)
    val autoStopped: StateFlow<Boolean> = _autoStopped.asStateFlow()

    private var server: WifiGospelStudioServer? = null
    private var hasAutoStarted: Boolean = false

    override fun onScreenShow(screen: SimpleLightScreen<Unit>) {
        super.onScreenShow(screen)
        server?.markPhoneForeground(true)
        if (!hasAutoStarted && _serverUrl.value == null) {
            hasAutoStarted = true
            startServer()
        }
    }

    override fun onScreenHide(screen: SimpleLightScreen<Unit>) {
        stopServer()
        super.onScreenHide(screen)
    }

    override fun onAppPause() {
        // Keep the studio running when the phone screen turns off; auto-stops after 5 min idle.
        server?.markPhoneForeground(false)
        super.onAppPause()
    }

    fun startServer() {
        viewModelScope.launch(Dispatchers.IO) {
            _errorText.value = null
            _autoStopped.value = false
            server?.stop()
            val candidate = WifiGospelStudioServer(
                repository = repository,
                filesDir = filesDir,
                onActivity = { msg ->
                    _activityLog.value = (listOf(msg) + _activityLog.value).take(10)
                },
                onIdleTimeout = {
                    server = null
                    _serverUrl.value = null
                    _autoStopped.value = true
                },
            )
            val result = candidate.start()
            result.onSuccess { url ->
                server = candidate
                _serverUrl.value = url
            }.onFailure { err ->
                candidate.stop()
                _serverUrl.value = null
                _errorText.value = err.message ?: "Connect your Light Phone to Wi-Fi and try again."
            }
        }
    }

    fun stopServer() {
        server?.stop()
        server = null
        _serverUrl.value = null
        _autoStopped.value = false
    }

    override fun onCleared() {
        stopServer()
        super.onCleared()
    }
}

class DesktopStudioScreen(
    sealedActivity: SealedLightActivity,
) : LightScreen<Unit, DesktopStudioViewModel>(sealedActivity) {

    private val repository = GospelRepository.getInstance(
        dbProvider = {
            lightContext.buildDatabase(
                GospelDatabase::class.java,
                GospelRepository.DATABASE_NAME,
            ) {
                addMigrations(
                    GospelDatabase.MIGRATION_2_3,
                    GospelDatabase.MIGRATION_3_4,
                    GospelDatabase.MIGRATION_4_5,
                    GospelDatabase.MIGRATION_5_6,
                    GospelDatabase.MIGRATION_6_7,
                )
                fallbackToDestructiveMigration(true)
            }
        },
        assetStreamProvider = { path ->
            try {
                lightContext.readAsset(path).inputStream()
            } catch (_: Throwable) {
                null
            }
        },
        filesDir = lightContext.filesDir,
    )

    override val viewModelClass: Class<DesktopStudioViewModel>
        get() = DesktopStudioViewModel::class.java

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean =
        if (isWheelButtonKey(keyCode)) true else super.onKeyDown(keyCode, event)

    override fun onKeyMultiple(keyCode: Int, repeatCount: Int, event: KeyEvent): Boolean =
        if (isWheelButtonKey(keyCode)) true else super.onKeyMultiple(keyCode, repeatCount, event)

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean =
        if (isWheelButtonKey(keyCode)) true else super.onKeyUp(keyCode, event)

    override fun createViewModel() = DesktopStudioViewModel(repository, lightContext.filesDir)

    @Composable
    override fun Content() {
        val themeColors by LightThemeController.colors.collectAsState()
        val serverUrl by viewModel.serverUrl.collectAsState()
        val errorText by viewModel.errorText.collectAsState()
        val activityLog by viewModel.activityLog.collectAsState()
        val autoStopped by viewModel.autoStopped.collectAsState()
        val scrollState = rememberScrollState()

        LightTheme(colors = themeColors) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(LightThemeTokens.colors.background)
                    .swipeToBack {
                        viewModel.stopServer()
                        goBack()
                    },
            ) {
                Column(modifier = Modifier.fillMaxSize()) {
                    LightTopBar(
                        leftButton = LightBarButton.LightIcon(
                            icon = LightIcons.BACK,
                            onClick = {
                                viewModel.stopServer()
                                goBack()
                            },
                        ),
                        center = LightTopBarCenter.Text("Desktop Studio"),
                        modifier = Modifier.padding(bottom = 0.5f.gridUnitsAsDp()),
                    )

                    LightScrollView(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(start = 1f.gridUnitsAsDp(), end = 0.25f.gridUnitsAsDp()),
                        scrollState = scrollState,
                    ) {
                        val rightPad = 0.75f.gridUnitsAsDp()
                        LightText(
                            text = "STUDY SCRIPTURES FROM YOUR COMPUTER",
                            variant = LightTextVariant.Detail,
                            lighten = true,
                            modifier = Modifier.padding(end = rightPad, bottom = 8.dp),
                        )

                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(end = rightPad, bottom = 14.dp)
                                .border(
                                    width = 1.5.dp,
                                    color = LightThemeTokens.colors.content,
                                    shape = RoundedCornerShape(4.dp),
                                )
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                        ) {
                            if (serverUrl != null) {
                                LightText(
                                    text = "DESKTOP STUDY STUDIO ACTIVE",
                                    variant = LightTextVariant.Detail,
                                    lighten = true,
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                LightText(
                                    text = serverUrl ?: "",
                                    variant = LightTextVariant.Heading,
                                )
                                Spacer(modifier = Modifier.height(8.dp))
                                LightText(
                                    text = "1. Connect your computer to the same Wi-Fi.\n2. Open the address above in Chrome, Safari, or any browser.\n3. Read scriptures, compare all downloaded Bible translations side by side, define words with your offline dictionaries, underline, and write notes — synced live to your Light Phone.\n4. Keeps running if you lock the screen (auto-stops after 5 min idle). Keep the screen on for fastest Wi-Fi speed.",
                                    variant = LightTextVariant.Detail,
                                    lighten = true,
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                StudioPill("Stop Studio", highlighted = false) {
                                    viewModel.stopServer()
                                }
                            } else {
                                LightText(
                                    text = if (autoStopped) "Studio Auto-Stopped" else "Studio Paused",
                                    variant = LightTextVariant.Subheading,
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                LightText(
                                    text = errorText ?: if (autoStopped) {
                                        "Turned off automatically after 5 minutes of inactivity to save battery."
                                    } else {
                                        "Start the local Wi-Fi server to study scriptures and write notes from your computer browser."
                                    },
                                    variant = LightTextVariant.Detail,
                                    lighten = true,
                                )
                                Spacer(modifier = Modifier.height(10.dp))
                                StudioPill("Start Studio", highlighted = true) {
                                    viewModel.startServer()
                                }
                            }
                        }

                        if (activityLog.isNotEmpty()) {
                            LightText(
                                text = "LIVE ACTIVITY",
                                variant = LightTextVariant.Detail,
                                lighten = true,
                                modifier = Modifier.padding(end = rightPad, bottom = 6.dp),
                            )
                            activityLog.forEach { entry ->
                                LightText(
                                    text = "• $entry",
                                    variant = LightTextVariant.Detail,
                                    modifier = Modifier.padding(end = rightPad, bottom = 4.dp),
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(20.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun StudioPill(
    label: String,
    highlighted: Boolean,
    onClick: () -> Unit,
) {
    val content = LightThemeTokens.colors.content
    val bg = if (highlighted) content else LightThemeTokens.colors.background
    val fg = if (highlighted) LightThemeTokens.colors.background else content
    Row(
        modifier = Modifier
            .background(bg, RoundedCornerShape(4.dp))
            .border(1.dp, content.copy(alpha = 0.85f), RoundedCornerShape(4.dp))
            .lightClickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LightText(text = label, variant = LightTextVariant.Detail, color = fg)
    }
}
