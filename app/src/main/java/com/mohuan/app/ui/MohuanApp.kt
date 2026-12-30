package com.mohuan.app.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Checkroom
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Style
import androidx.compose.material.icons.filled.ShoppingBag
import androidx.compose.material.icons.filled.Luggage
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.List
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mohuan.app.ui.screens.AddClothingScreen
import com.mohuan.app.ui.screens.ClothingDetailScreen
import com.mohuan.app.ui.screens.GapScreen
import com.mohuan.app.ui.screens.LoginScreen
import com.mohuan.app.ui.screens.OutfitScreen
import com.mohuan.app.ui.screens.WardrobeScreen
import com.mohuan.app.ui.theme.*
import com.mohuan.app.ui.vm.MainViewModel

sealed class Screen(val route: String, val title: String, val icon: ImageVector) {
    object Outfit : Screen("outfit", "穿搭", Icons.Filled.Style)
    object Wardrobe : Screen("wardrobe", "衣橱", Icons.Filled.Checkroom)
    object Gap : Screen("gap", "缺口", Icons.Filled.ShoppingBag)
    object Add : Screen("add", "添加", Icons.Filled.Style)
    object Detail : Screen("detail/{itemId}/{index}", "详情", Icons.Filled.Checkroom)
    object Login : Screen("login", "登录", Icons.Filled.Cloud)
    object ModelPhoto : Screen("model_photo", "模特底图", Icons.Filled.Checkroom)
    object WishList : Screen("wish_list", "计划购买清单", Icons.Filled.ShoppingBag)
    object TravelPlan : Screen("travel_plan", "出行规划", Icons.Filled.Luggage)
    object IdleStats : Screen("idle_stats", "闲置率统计", Icons.Filled.ShoppingBag)
    object Profile : Screen("profile", "个人形象诊断", Icons.Filled.Person)
    object Calendar : Screen("calendar", "穿着日历", Icons.Filled.List)
}

private val bottomItems = listOf(Screen.Outfit, Screen.Wardrobe, Screen.Gap)

@Composable
fun MohuanApp(
    vm: MainViewModel = viewModel(),
    onRequestLocation: (afterGrant: () -> Unit) -> Unit = { it() },
    onRequestCamera: (afterGrant: () -> Unit) -> Unit = { it() }
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val isDetail = currentRoute == Screen.Detail.route
    val isFullScreen = isDetail || currentRoute == Screen.Login.route ||
        currentRoute == Screen.ModelPhoto.route || currentRoute == Screen.WishList.route ||
        currentRoute == Screen.TravelPlan.route || currentRoute == Screen.IdleStats.route ||
        currentRoute == Screen.Profile.route || currentRoute == Screen.Calendar.route

    // App 启动后后台静默刷新定位（发现位置变化自动更新天气，不打断用户）
    LaunchedEffect(Unit) {
        vm.silentRefreshLocation()
    }

    // 启动时检查上次是否有崩溃日志：用于排查闪退，有则弹出（可长按复制）
    var crashLog by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        crashLog = com.mohuan.app.util.CrashLogger.readLast(vm.getApplication())
        if (crashLog != null) com.mohuan.app.util.CrashLogger.clear(vm.getApplication())
    }
    if (crashLog != null) {
        val ctx = androidx.compose.ui.platform.LocalContext.current
        AlertDialog(
            onDismissRequest = { crashLog = null },
            title = { Text("上次崩溃日志（长按可复制）") },
            text = {
                Column {
                    Text(
                        crashLog ?: "",
                        fontSize = 10.sp,
                        color = TextSecondary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 300.dp)
                            .verticalScroll(rememberScrollState())
                    )
                    Spacer(Modifier.height(8.dp))
                    TextButton(onClick = {
                        val cm = ctx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                        cm?.setPrimaryClip(android.content.ClipData.newPlainText("crash", crashLog ?: ""))
                        android.widget.Toast.makeText(ctx, "已复制，可以粘贴发给开发者", android.widget.Toast.LENGTH_SHORT).show()
                    }) { Text("复制日志", fontSize = 12.sp) }
                }
            },
            confirmButton = {
                TextButton(onClick = { crashLog = null }) { Text("关闭") }
            }
        )
    }

    Scaffold(
        containerColor = WarmBeige,
        bottomBar = {
            if (!isFullScreen) BottomBar(navController)
        }
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = Screen.Outfit.route,
            modifier = if (isFullScreen) Modifier.padding(0.dp) else Modifier.padding(padding)
        ) {
            composable(Screen.Outfit.route) {
                OutfitScreen(
                    vm,
                    onAdd = { navController.navigate(Screen.Add.route) },
                    onRequestLocation = onRequestLocation
                )
            }
            composable(Screen.Wardrobe.route) {
                val wardrobe by vm.wardrobe.collectAsState()
                val isLoggedIn by vm.isLoggedIn.collectAsState()
                val loginVerified by vm.loginVerified.collectAsState()
                WardrobeScreen(
                    vm,
                    onAdd = { navController.navigate(Screen.Add.route) },
                    onLogin = { navController.navigate(Screen.Login.route) },
                    isLoggedIn = isLoggedIn,
                    loginVerified = loginVerified,
                    onItemClick = { item ->
                        val idx = wardrobe.indexOfFirst { it.id == item.id }.coerceAtLeast(0)
                        navController.navigate("detail/${item.id}/$idx")
                    }
                )
            }
            composable(Screen.Gap.route) {
                GapScreen(
                    vm = vm,
                    onOpenModelSettings = { navController.navigate(Screen.ModelPhoto.route) },
                    onOpenWishList = { navController.navigate(Screen.WishList.route) },
                    onOpenTravelPlan = { navController.navigate(Screen.TravelPlan.route) },
                    onOpenIdleStats = { navController.navigate(Screen.IdleStats.route) },
                    onOpenProfile = { navController.navigate(Screen.Profile.route) }
                )
            }
            composable(Screen.WishList.route) {
                com.mohuan.app.ui.screens.WishListScreen(
                    vm = vm,
                    onBack = { navController.popBackStack() }
                )
            }
            composable(Screen.TravelPlan.route) {
                com.mohuan.app.ui.screens.TravelPlanScreen(
                    vm = vm,
                    onBack = { navController.popBackStack() }
                )
            }
            composable(Screen.IdleStats.route) {
                com.mohuan.app.ui.screens.IdleScreen(
                    vm = vm,
                    onBack = { navController.popBackStack() },
                    onOpenCalendar = { navController.navigate(Screen.Calendar.route) }
                )
            }
            composable(Screen.Profile.route) {
                com.mohuan.app.ui.screens.ProfileScreen(
                    vm = vm,
                    onBack = { navController.popBackStack() }
                )
            }
            composable(Screen.Calendar.route) {
                com.mohuan.app.ui.screens.CalendarScreen(
                    vm = vm,
                    onBack = { navController.popBackStack() }
                )
            }
            composable(Screen.Add.route) {
                AddClothingScreen(
                    vm,
                    onBack = { navController.popBackStack() },
                    onRequestCamera = onRequestCamera
                )
            }
            composable(Screen.ModelPhoto.route) {
                com.mohuan.app.ui.screens.ModelPhotoScreen(
                    vm = vm,
                    onBack = { navController.popBackStack() }
                )
            }
            composable(Screen.Login.route) {
                LoginScreen(
                    vm = vm,
                    onBack = { navController.popBackStack() },
                    onLoginSuccess = { navController.popBackStack() }
                )
            }
            composable(Screen.Detail.route) { backStackEntry ->
                val index = backStackEntry.arguments?.getString("index")?.toIntOrNull() ?: 0
                val wardrobe by vm.wardrobe.collectAsState()
                ClothingDetailScreen(
                    vm = vm,
                    items = wardrobe,
                    initialIndex = index.coerceIn(0, (wardrobe.size - 1).coerceAtLeast(0)),
                    onBack = { navController.popBackStack() }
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
