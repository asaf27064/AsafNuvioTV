package com.nuvio.tv.asafnuvio.design

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.nuvio.tv.R
import com.nuvio.tv.ui.screens.settings.V2ChoiceRow

/**
 * Settings > Appearance: the design of the app and of the player, each on its own, so the two designs can be mixed
 * and compared. Shown only on devices the site lets see the designs; elsewhere nothing here is drawn.
 */
@Composable
internal fun DesignChoiceRows() {
    val context = LocalContext.current
    val typePages by com.nuvio.tv.asafnuvio.TypePages.chosen(context).collectAsState()
    com.nuvio.tv.ui.screens.settings.SettingsToggleRow(
        title = stringResource(R.string.asafnuvio_type_pages),
        subtitle = stringResource(R.string.asafnuvio_type_pages_sub),
        checked = typePages != false,
        onToggle = { com.nuvio.tv.asafnuvio.TypePages.set(context, typePages == false) }
    )
    val live by com.nuvio.tv.asafnuvio.livetv.LiveTv.chosen(context).collectAsState()
    com.nuvio.tv.ui.screens.settings.SettingsToggleRow(
        title = stringResource(R.string.asafnuvio_live_page),
        subtitle = stringResource(R.string.asafnuvio_live_page_sub),
        checked = live != false,
        onToggle = { com.nuvio.tv.asafnuvio.livetv.LiveTv.set(context, live == false) }
    )
    val available by Designs.available.collectAsState()
    if (!available) return
    val app by Designs.chosenAppDesign.collectAsState()
    val player by Designs.chosenPlayerDesign.collectAsState()
    val options = listOf(
        AppDesign.STANDARD to stringResource(R.string.asafnuvio_design_standard),
        AppDesign.CINEMA to stringResource(R.string.asafnuvio_design_cinema),
        AppDesign.AURA to stringResource(R.string.asafnuvio_design_aura)
    )
    V2ChoiceRow(
        title = stringResource(R.string.asafnuvio_design_app),
        subtitle = stringResource(R.string.asafnuvio_design_title),
        selected = app,
        options = options,
        onSelect = { Designs.setApp(context, it) }
    )
    V2ChoiceRow(
        title = stringResource(R.string.asafnuvio_design_player),
        selected = player,
        options = options,
        onSelect = { Designs.setPlayer(context, it) }
    )
    if (player == AppDesign.STANDARD) {
        val titleRight by Designs.regularTitleRight.collectAsState()
        val hebrew = rememberHebrewUi()
        V2ChoiceRow(
            title = stringResource(R.string.asafnuvio_cinema_title_place),
            selected = titleRight ?: hebrew,
            options = listOf(
                false to stringResource(R.string.asafnuvio_regular_title_left),
                true to stringResource(R.string.asafnuvio_regular_title_right)
            ),
            onSelect = { Designs.setRegularTitleRight(context, it) }
        )
    }
    if (player == AppDesign.CINEMA) {
        val titleTop by Designs.cinemaTitleTop.collectAsState()
        V2ChoiceRow(
            title = stringResource(R.string.asafnuvio_cinema_title_place),
            selected = titleTop,
            options = listOf(
                false to stringResource(R.string.asafnuvio_cinema_title_side),
                true to stringResource(R.string.asafnuvio_cinema_title_top)
            ),
            onSelect = { Designs.setCinemaTitleTop(context, it) }
        )
    }
}
