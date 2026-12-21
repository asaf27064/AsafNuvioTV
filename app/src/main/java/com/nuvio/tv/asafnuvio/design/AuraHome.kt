package com.nuvio.tv.asafnuvio.design

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Icon
import androidx.tv.material3.Text
import com.nuvio.tv.R

/*
 * AsafNuvio Aura on Home (Asaf, 2026-12-21: "תוסיף כל מה שצריך"): the title's facts as small rounded chips, and a
 * quiet line that says what the remote does here.
 */

private val ChipShape = RoundedCornerShape(50)

/** The facts under the title as chips: kind and genre (in Aura's light blue), length, year, rating with a star. */
@Composable
fun AuraMetaChips(kindAndGenre: String?, runtime: String?, year: String?, rating: String?, modifier: Modifier = Modifier) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        kindAndGenre?.takeIf { it.isNotBlank() }?.let { AuraChip(it, accent = true) }
        runtime?.takeIf { it.isNotBlank() }?.let { AuraChip(it) }
        year?.takeIf { it.isNotBlank() }?.let { AuraChip(it) }
        rating?.takeIf { it.isNotBlank() }?.let { AuraChip(it, star = true) }
    }
}

@Composable
private fun AuraChip(text: String, accent: Boolean = false, star: Boolean = false) {
    Row(
        Modifier.background(if (accent) Color(0x2638A8FF) else Color(0x14FFFFFF), ChipShape)
            .border(1.dp, if (accent) Color(0x4D6FD3FF) else Color(0x1AFFFFFF), ChipShape)
            .padding(horizontal = 10.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (star) {
            Icon(Icons.Default.Star, null, Modifier.size(13.dp), tint = Color(0xFFFFD166))
            Spacer(Modifier.width(4.dp))
        }
        Text(text, fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1,
            color = if (accent) Color(0xFF9FE0FF) else Color(0xFFE9ECF2))
    }
}

/** What the remote does on Home: OK opens the title, Menu (or a long press) its options. */
@Composable
fun AuraRemoteHint() {
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
        AuraKey("OK", stringResource(R.string.asafnuvio_aura_hint_ok))
        AuraKey("☰", stringResource(R.string.asafnuvio_aura_hint_menu))
    }
}

@Composable
private fun AuraKey(key: String, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(key, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, color = Color(0xD9FFFFFF), maxLines = 1,
            modifier = Modifier.background(Color(0x1AFFFFFF), RoundedCornerShape(5.dp)).padding(horizontal = 6.dp, vertical = 1.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, fontSize = 12.sp, color = Color(0x80FFFFFF), maxLines = 1)
    }
}
