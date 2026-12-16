package eu.kanade.tachiyomi.ui.player.carousel

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import tachiyomi.i18n.MR
import tachiyomi.i18n.aniyomi.AYMR
import tachiyomi.presentation.core.i18n.stringResource

@Composable
internal fun CarouselBottomNav(
    destination: CarouselDestination,
    onSelect: (CarouselDestination) -> Unit,
    modifier: Modifier = Modifier,
    overVideo: Boolean = false,
) {
    val containerColor = if (overVideo) Color.Transparent else MaterialTheme.colorScheme.surface
    val selectedColor = if (overVideo) Color.White else MaterialTheme.colorScheme.primary
    val unselectedColor = if (overVideo) {
        Color.White.copy(alpha = 0.72f)
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }
    val indicatorColor = if (overVideo) {
        Color.White.copy(alpha = 0.16f)
    } else {
        MaterialTheme.colorScheme.secondaryContainer
    }
    val itemColors = NavigationBarItemDefaults.colors(
        selectedIconColor = selectedColor,
        selectedTextColor = selectedColor,
        indicatorColor = indicatorColor,
        unselectedIconColor = unselectedColor,
        unselectedTextColor = unselectedColor,
    )
    NavigationBar(
        modifier = modifier,
        containerColor = containerColor,
        tonalElevation = 0.dp,
    ) {
        NavigationBarItem(
            selected = destination == CarouselDestination.Feed,
            onClick = { onSelect(CarouselDestination.Feed) },
            icon = {
                Icon(
                    imageVector = Icons.Default.Home,
                    contentDescription = stringResource(MR.strings.label_home),
                )
            },
            label = { Text(text = stringResource(MR.strings.label_home)) },
            colors = itemColors,
        )
        NavigationBarItem(
            selected = destination == CarouselDestination.Search,
            onClick = { onSelect(CarouselDestination.Search) },
            icon = {
                Icon(
                    imageVector = Icons.Default.Search,
                    contentDescription = stringResource(MR.strings.action_search),
                )
            },
            label = { Text(text = stringResource(MR.strings.action_search)) },
            colors = itemColors,
        )
        NavigationBarItem(
            selected = destination == CarouselDestination.Profile,
            onClick = { onSelect(CarouselDestination.Profile) },
            icon = {
                Icon(
                    imageVector = Icons.Default.Person,
                    contentDescription = stringResource(AYMR.strings.carousel_nav_profile),
                )
            },
            label = { Text(text = stringResource(AYMR.strings.carousel_nav_profile)) },
            colors = itemColors,
        )
    }
}
