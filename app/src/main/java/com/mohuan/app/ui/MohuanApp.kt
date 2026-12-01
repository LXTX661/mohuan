package com.mohuan.app.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Checkroom
import androidx.compose.material.icons.filled.Style
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mohuan.app.ui.screens.AddClothingScreen
import com.mohuan.app.ui.screens.GapScreen
import com.mohuan.app.ui.screens.OutfitScreen
import com.mohuan.app.ui.screens.WardrobeScreen
import com.mohuan.app.ui.theme.*
import com.mohuan.app.ui.vm.MainViewModel

sealed class Screen(val route: String, val title: String, val icon: ImageVector) {
    object Outfit : Screen("outfit", "穿搭", Icons.Filled.Style)
    object Wardrobe : Screen("wardrobe", "衣橱", Icons.Filled.Checkroom)
    object Gap : Screen("gap", "缺口", Icons.Filled.ShoppingBag)
    object Add : Screen("add", "添加", Icons.Filled.Style)
}

private val bottomItems = listOf(Screen.Outfit, Screen.Wardrobe, Screen.Gap)

@Composable
fun MohuanApp(
    vm: MainViewModel = viewModel(),
    onRequestLocation: (afterGrant: () -> Unit) -> Unit = { it() },
    onRequestCamera: (afterGrant: () -> Unit) -> Unit = { it() }
) {
    val navController = rememberNavController()

    // App 启动后后台静默刷新定位（发现位置变化自动更新天气，不打断用户）
    LaunchedEffect(Unit) {
        vm.silentRefreshLocation()
    }

    Scaffold(
        containerColor = WarmBeige,
        bottomBar = {
            BottomBar(navController)
        }
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = Screen.Outfit.route,
            modifier = Modifier.padding(padding)
        ) {
            composable(Screen.Outfit.route) {
                OutfitScreen(
                    vm,
                    onAdd = { navController.navigate(Screen.Add.route) },
                    onRequestLocation = onRequestLocation
                )
            }
            composable(Screen.Wardrobe.route) {
                WardrobeScreen(vm, onAdd = { navController.navigate(Screen.Add.route) })
            }
            composable(Screen.Gap.route) {
                GapScreen(vm)
            }
            composable(Screen.Add.route) {
                AddClothingScreen(
                    vm,
                    onBack = { navController.popBackStack() },
                    onRequestCamera = onRequestCamera
                )
            }
        }
    }
}

@Composable
private fun BottomBar(navController: NavHostController) {
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    NavigationBar(containerColor = WarmCard) {
        bottomItems.forEach { screen ->
            NavigationBarItem(
                selected = currentRoute == screen.route,
                onClick = {
                    navController.navigate(screen.route) {
                        popUpTo(Screen.Outfit.route) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                },
                icon = { Icon(screen.icon, contentDescription = screen.title) },
                label = { Text(screen.title) },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = AccentTerracotta,
                    selectedTextColor = AccentTerracotta,
                    indicatorColor = AccentTerracotta.copy(alpha = 0.15f)
                )
            )
        }
    }
}
