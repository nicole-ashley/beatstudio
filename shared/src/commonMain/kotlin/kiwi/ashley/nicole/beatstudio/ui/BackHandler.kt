package kiwi.ashley.nicole.beatstudio.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.ExperimentalComposeUiApi

/** Runs [onBack] instead of leaving when the user goes back, while this is shown. */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun BackHandler(onBack: () -> Unit) = androidx.compose.ui.backhandler.BackHandler(onBack = onBack)
