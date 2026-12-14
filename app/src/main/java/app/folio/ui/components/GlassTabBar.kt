package app.folio.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import app.folio.ui.icons.FolioIcons
import app.folio.ui.theme.Folio
import dev.chrisbanes.haze.HazeState

enum class Tab(val label: String, val icon: ImageVector) {
    Home("Home", Icons.Filled.Home),
    Library("Library", FolioIcons.Library),
    Search("Search", Icons.Filled.Search),
}

/**
 * A floating capsule tab bar over blurred content, with Search as its own round button,
 * after the current iPhone layout. On Android 11 and older Haze falls back to a tinted scrim.
 */
@Composable
fun GlassTabBar(
    selected: Tab,
    onSelect: (Tab) -> Unit,
    hazeState: HazeState,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier
                .weight(1f)
                .glass(hazeState, RoundedCornerShape(50))
                .padding(4.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            TabItem(Tab.Home, selected == Tab.Home, onSelect, Modifier.weight(1f))
            TabItem(Tab.Library, selected == Tab.Library, onSelect, Modifier.weight(1f))
        }
        Spacer(Modifier.width(12.dp))
        Box(
            Modifier
                .size(62.dp)
                .glass(hazeState, CircleShape)
                .clickable(role = Role.Tab) { onSelect(Tab.Search) }
                .semantics { this.selected = selected == Tab.Search },
            contentAlignment = Alignment.Center,
        ) {
            val tint by animateColorAsState(if (selected == Tab.Search) Folio.colors.accent else Folio.colors.label)
            Icon(Tab.Search.icon, contentDescription = Tab.Search.label, tint = tint, modifier = Modifier.size(26.dp))
        }
    }
}

@Composable
private fun TabItem(tab: Tab, isSelected: Boolean, onSelect: (Tab) -> Unit, modifier: Modifier) {
    val tint by animateColorAsState(if (isSelected) Folio.colors.accent else Folio.colors.label)
    val pill by animateColorAsState(if (isSelected) Folio.colors.label.copy(alpha = 0.06f) else Color.Transparent)
    Column(
        modifier
            .clip(RoundedCornerShape(50))
            .background(pill)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Tab,
            ) { onSelect(tab) }
            .semantics { selected = isSelected }
            .padding(vertical = 7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(tab.icon, contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
        Spacer(Modifier.height(2.dp))
        Text(tab.label, style = Folio.type.badge.copy(letterSpacing = Folio.type.caption.letterSpacing), color = tint)
    }
}
