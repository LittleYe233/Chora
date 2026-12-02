package com.craftworks.music.ui.elements.dialogs

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.craftworks.music.R
import com.craftworks.music.managers.settings.PlaybackSettingsManager
import com.craftworks.music.ui.elements.bounceClick
import kotlinx.coroutines.runBlocking


//region PREVIEWS
@Preview(showBackground = true)
@Composable
fun PreviewTranscodingDialog(){
    TranscodingBitrateDialog(setShowDialog = { })
}
@Preview(showBackground = true)
@Composable
fun PreviewTranscodingFormatDialog(){
    TranscodingFormatDialog(setShowDialog = { })
}
//endregion

@OptIn(ExperimentalComposeUiApi::class, ExperimentalFoundationApi::class)
@Composable
fun TranscodingBitrateDialog(
    setShowDialog: (Boolean) -> Unit,
    isWifiDialog: Boolean = true
) {
    val context = LocalContext.current

    val transcodingBitrateWifi by PlaybackSettingsManager(context).wifiTranscodingBitrateFlow.collectAsState("")
    val transcodingBitrateData by PlaybackSettingsManager(context).mobileDataTranscodingBitrateFlow.collectAsState("")

    val transcodingBitrateList = listOf(
        "1",
        "96",
        "128",
        "192",
        "256",
        "320",
        "No Transcoding"
    )

    Dialog(onDismissRequest = { setShowDialog(false) }) {
        Column(
            modifier = Modifier
                .shadow(12.dp, RoundedCornerShape(24.dp))
                .clip(RoundedCornerShape(24.dp))
                .background(MaterialTheme.colorScheme.surface)
                .padding(24.dp)
                .dialogFocusable()
                .selectableGroup()
        ) {
            Text(
                text = stringResource(R.string.playback_max_bitrate),
                fontWeight = FontWeight.SemiBold,
                fontSize = MaterialTheme.typography.headlineSmall.fontSize,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(bottom = 24.dp)
            )
            for (bitrate in transcodingBitrateList) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .selectable(
                            selected = if (isWifiDialog)
                                bitrate == transcodingBitrateWifi
                            else
                                bitrate == transcodingBitrateData,
                            onClick = {
                                runBlocking {
                                    if (isWifiDialog)
                                        PlaybackSettingsManager(context).setWifiTranscodingBitrate(bitrate)
                                    else
                                        PlaybackSettingsManager(context).setMobileDataTranscodingBitrate(bitrate)
                                }
                                setShowDialog(false)
                            },
                            role = Role.RadioButton
                        ),
                ) {
                    RadioButton(
                        selected = if (isWifiDialog)
                            bitrate == transcodingBitrateWifi
                        else
                            bitrate == transcodingBitrateData,
                        onClick = {
                            runBlocking {
                                if (isWifiDialog)
                                    PlaybackSettingsManager(context).setWifiTranscodingBitrate(bitrate)
                                else
                                    PlaybackSettingsManager(context).setMobileDataTranscodingBitrate(bitrate)
                            }
                            setShowDialog(false)
                        },
                        modifier = Modifier.bounceClick()
                    )
                    Text(
                        text = if (bitrate != "No Transcoding") "$bitrate Kbps" else stringResource(R.string.playback_no_transcoding),
                        fontWeight = FontWeight.Normal,
                        fontSize = MaterialTheme.typography.titleMedium.fontSize,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class, ExperimentalFoundationApi::class)
@Composable
fun TranscodingFormatDialog(
    setShowDialog: (Boolean) -> Unit
) {
    val context = LocalContext.current

    val transcodingFormat by PlaybackSettingsManager(context).transcodingFormatFlow.collectAsState("")

    val transcodingFormats = listOf(
        "mp3",
        "aac",
        "opus"
    )

    Dialog(onDismissRequest = { setShowDialog(false) }) {
        Column(
            modifier = Modifier
                .shadow(12.dp, RoundedCornerShape(24.dp))
                .clip(RoundedCornerShape(24.dp))
                .background(MaterialTheme.colorScheme.surface)
                .padding(24.dp)
                .dialogFocusable()
                .selectableGroup()
        ) {
            Text(
                text = stringResource(R.string.playback_transcoding_format),
                fontWeight = FontWeight.SemiBold,
                fontSize = MaterialTheme.typography.headlineSmall.fontSize,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(bottom = 24.dp)
            )
            for (format in transcodingFormats) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .selectable(
                            selected = format == transcodingFormat,
                            onClick = {
                                runBlocking {
                                    PlaybackSettingsManager(context).setTranscodingFormat(format)
                                }
                                setShowDialog(false)
                            },
                            role = Role.RadioButton
                        ),
                ) {
                    RadioButton(
                        selected = format == transcodingFormat,
                        onClick = {
                            runBlocking {
                                PlaybackSettingsManager(context).setTranscodingFormat(format)
                            }
                            setShowDialog(false)
                        },
                        modifier = Modifier.bounceClick()
                    )
                    Text(
                        text = format,
                        fontWeight = FontWeight.Normal,
                        fontSize = MaterialTheme.typography.titleMedium.fontSize,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

/**
 * Dialog editing how many pages the all-songs preloader keeps ahead of the
 * viewport. Only a valid value within MIN_PRELOAD_PAGES..MAX_PRELOAD_PAGES is
 * persisted on confirm; anything else keeps the previous setting.
 */
@OptIn(ExperimentalComposeUiApi::class, ExperimentalFoundationApi::class)
@Composable
fun SongsPreloadPagesDialog(setShowDialog: (Boolean) -> Unit) {
    val context = LocalContext.current

    val preloadPages by PlaybackSettingsManager(context).songsPreloadPages.collectAsState(10)
    var pagesInput by remember(preloadPages) { mutableStateOf(preloadPages.toString()) }

    AlertDialog(
        onDismissRequest = { setShowDialog(false) },
        title = { Text(stringResource(R.string.Settings_Songs_Preload_Pages)) },
        text = {
            OutlinedTextField(
                value = pagesInput,
                onValueChange = { raw ->
                    pagesInput = raw.filter { it.isDigit() }.take(2)
                },
                label = { Text(stringResource(R.string.Settings_Songs_Preload_Pages)) },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true
            )
        },
        confirmButton = {
            Button(onClick = {
                pagesInput.toIntOrNull()?.let { pages ->
                    if (pages in PlaybackSettingsManager.MIN_PRELOAD_PAGES..PlaybackSettingsManager.MAX_PRELOAD_PAGES)
                        runBlocking {
                            PlaybackSettingsManager(context).setSongsPreloadPages(pages)
                        }
                }
                setShowDialog(false)
            }) {
                Text(stringResource(R.string.action_done))
            }
        }
    )
}