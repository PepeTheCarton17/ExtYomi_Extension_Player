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
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import tachiyomi.i18n.MR
import tachiyomi.i18n.aniyomi.AYMR
import tachiyomi.presentation.core.components.material.NavigationRail
import tachiyomi.presentation.core.i18n.stringResource

@Composable
internal fun CarouselBottomNav(
    destination: CarouselDestination,
    onSelect: (CarouselDestination) -> Unit,
    modifier: Modifier = Modifier,
    overVideo: Boolean = false,
    rail: Boolean = false,
) {
    val items = listOf(
        CarouselNavItem(
            destination = CarouselDestination.Feed,
            icon = Icons.Default.Home,
            label = stringResource(MR.strings.label_home),
        ),
        CarouselNavItem(
            destination = CarouselDestination.Search,
            icon = Icons.Default.Search,
            label = stringResource(MR.strings.action_search),
        ),
        CarouselNavItem(
            destination = CarouselDestination.Profile,
            icon = Icons.Default.Person,
            label = stringResource(AYMR.strings.carousel_nav_profile),
        ),
    )
    if (rail) {
        NavigationRail(
            modifier = modifier,
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            items.forEach { item ->
                NavigationRailItem(
                    selected = destination == item.destination,
                    onClick = { onSelect(item.destination) },
                    icon = {
                        Icon(
                            imageVector = item.icon,
                            contentDescription = item.label,
                        )
                    },
                    label = {
                        Text(
                            text = item.label,
                            maxLines = 1,
                        )
                    },
                    alwaysShowLabel = true,
                )
            }
        }
        return
    }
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
        items.forEach { item ->
            NavigationBarItem(
                selected = destination == item.destination,
                onClick = { onSelect(item.destination) },
                icon = {
                    Icon(
                        imageVector = item.icon,
                        contentDescription = item.label,
                    )
                },
                label = { Text(text = item.label) },
                colors = itemColors,
            )
        }
    }
}

private data class CarouselNavItem(
    val destination: CarouselDestination,
    val icon: ImageVector,
    val label: String,
)
