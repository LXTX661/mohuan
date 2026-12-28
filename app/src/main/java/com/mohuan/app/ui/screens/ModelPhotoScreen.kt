package com.mohuan.app.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.mohuan.app.ai.ModelPhotoStore
import com.mohuan.app.ui.theme.*
import com.mohuan.app.ui.vm.MainViewModel

/**
 * 模特底图设置页：专门用来设置/更换「模特全身照」。
 *
 * - 显示当前底图（有则展示缩略图；无则提示上传）
 * - 「更换/上传模特底图」按钮：从相册选一张全身照（保留原背景）
 * - 显示云端同步状态（已同步 / 上传中 / 未登录提示），并可手动重试上传
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ModelPhotoScreen(vm: MainViewModel, onBack: () -> Unit) {
    val hasModel by vm.hasModelPhoto.collectAsState()
    val cloudSynced by vm.modelCloudSynced.collectAsState()
    val uploading by vm.modelUploading.collectAsState()
    val syncMessage by vm.modelSyncMessage.collectAsState()
    val bgError by vm.modelBgError.collectAsState()
    val isLoggedIn by vm.isLoggedIn.collectAsState()
    val ctx = LocalContext.current
    // 本地当前底图路径（用于预览；状态变化时重新读取）
    var modelPath by remember { mutableStateOf(ModelPhotoStore.getPath(ctx)) }
    var showPreview by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            vm.setModelPhotoFromUri(uri)
            modelPath = ModelPhotoStore.getPath(ctx)
            android.widget.Toast.makeText(ctx, "模特底图已更新", android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    LaunchedEffect(hasModel, cloudSynced, uploading) {
        modelPath = ModelPhotoStore.getPath(ctx)
    }

    // 预览大图
    modelPath?.let { p ->
        if (showPreview) {
            FullScreenImageViewer(path = p, onDismiss = { showPreview = false })
        }
    }

    Scaffold(
        containerColor = WarmBeige,
        topBar = {
            TopAppBar(
                title = { Text("模特底图设置", fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = WarmBeige)
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp)
        ) {
            // 当前底图预览
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = WarmCard),
                shape = RoundedCornerShape(20.dp)
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text("当前模特底图", fontWeight = FontWeight.Bold, fontSize = 15.sp, color = TextPrimary)
                    Spacer(Modifier.height(10.dp))
                    if (modelPath != null) {
                        AsyncImage(
                            model = modelPath,
                            contentDescription = "模特底图",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(320.dp)
                                .clip(RoundedCornerShape(16.dp))
                                .clickable { showPreview = true }
                        )
                        Spacer(Modifier.height(6.dp))
                        Text("点击图片可放大查看", fontSize = 11.sp, color = TextSecondary)
                        Spacer(Modifier.height(10.dp))
                        // 云端同步状态
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            when {
                                uploading -> {
                                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = AccentTerracotta)
                                    Spacer(Modifier.width(6.dp))
                                    Text(syncMessage ?: "正在同步到云端…", fontSize = 12.sp, color = TextSecondary)
                                }
                                cloudSynced -> {
                                    Icon(Icons.Filled.CloudDone, contentDescription = null, tint = AccentSage, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(syncMessage ?: "已同步到云端（换手机登录同一账号会自动恢复）", fontSize = 12.sp, color = AccentSage)
                                }
                                else -> {
                                    Icon(Icons.Filled.CloudOff, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        syncMessage ?: if (isLoggedIn) "尚未同步到云端，点下方「重新同步」" else "未登录云同步，暂时只保存在本机",
                                        fontSize = 12.sp,
                                        color = TextSecondary
                                    )
                                }
                            }
                        }
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(180.dp)
                                .background(WarmBeige, RoundedCornerShape(16.dp)),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(Icons.Filled.Checkroom, contentDescription = null, tint = TextSecondary.copy(alpha = 0.6f), modifier = Modifier.size(48.dp))
                                Spacer(Modifier.height(8.dp))
                                Text("还没有设置模特底图", fontSize = 13.sp, color = TextSecondary)
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            // 更换/上传按钮
            Button(
                onClick = {
                    picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                },
                colors = ButtonDefaults.buttonColors(containerColor = AccentTerracotta),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().height(48.dp)
            ) {
                Icon(Icons.Filled.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (hasModel) "更换模特底图" else "上传模特底图", fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }

            Spacer(Modifier.height(10.dp))

            // 「上传原图」开关：决定同步到云端时传原图（清晰）还是压缩图（省流量）
            var uploadOriginal by remember { mutableStateOf(ModelPhotoStore.isUploadOriginal(ctx)) }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(WarmCard, RoundedCornerShape(14.dp))
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("上传原图", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = TextPrimary)
                    Text(
                        if (uploadOriginal) "原图上传，画质最好（推荐）" else "压缩后上传，省流量但清晰度略降",
                        fontSize = 11.sp,
                        color = TextSecondary
                    )
                }
                Switch(
                    checked = uploadOriginal,
                    onCheckedChange = { checked ->
                        uploadOriginal = checked
                        ModelPhotoStore.setUploadOriginal(ctx, checked)
                        if (hasModel && isLoggedIn) vm.syncModelPhotoToCloud()
                    }
                )
            }

            Spacer(Modifier.height(10.dp))

            // 手动重新同步按钮（已登录且有底图）
            if (hasModel && isLoggedIn) {
                OutlinedButton(
                    onClick = { vm.syncModelPhotoToCloud() },
                    enabled = !uploading,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().height(44.dp)
                ) {
                    Icon(Icons.Filled.CloudUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(if (cloudSynced) "已同步，可重新上传" else "重新同步到云端", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = AccentTerracotta)
                }
                Spacer(Modifier.height(10.dp))
            }

            // 错误提示
            bgError?.let {
                Text(it, fontSize = 12.sp, color = AccentTerracotta)
                Spacer(Modifier.height(8.dp))
            }

            // 使用建议
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = AccentSage.copy(alpha = 0.08f)),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(Modifier.padding(14.dp)) {
                    Text("拍摄建议", fontWeight = FontWeight.Bold, fontSize = 13.sp, color = TextPrimary)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "· 拍全身正面站姿，光线均匀\n" +
                            "· 背景尽量简洁（一面干净的墙效果最好）\n" +
                            "· 人像居中、头顶和脚下留一点空间\n" +
                            "· 底图会自动同步到云端，换手机登录同一账号后自动恢复",
                        fontSize = 12.sp,
                        color = TextSecondary,
                        lineHeight = 18.sp
                    )
                }
            }
        }
    }
}
