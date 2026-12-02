package com.mohuan.app.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.KeyboardOptions
import com.mohuan.app.ui.theme.*
import com.mohuan.app.ui.vm.MainViewModel

/**
 * 云同步登录页：手机号 + 短信验证码登录
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LoginScreen(
    vm: MainViewModel,
    onBack: () -> Unit,
    onLoginSuccess: () -> Unit
) {
    var phone by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var verificationId by remember { mutableStateOf<String?>(null) }
    var sending by remember { mutableStateOf(false) }
    var loggingIn by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var countdown by remember { mutableStateOf(0) }

    // 倒计时
    LaunchedEffect(countdown) {
        if (countdown > 0) {
            kotlinx.coroutines.delay(1000)
            countdown--
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("登录云同步", fontWeight = FontWeight.Bold) },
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
                .padding(horizontal = 24.dp)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Spacer(Modifier.height(24.dp))

            // 图标
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .background(
                        Brush.linearGradient(listOf(GradientTop, GradientBottom)),
                        RoundedCornerShape(20.dp)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Filled.CloudUpload, contentDescription = null, tint = Color.White, modifier = Modifier.size(36.dp))
            }

            Spacer(Modifier.height(16.dp))
            Text("登录后可手动同步衣物到云端", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = TextPrimary)
            Text("在衣橱页点「本地→云端」或「云端→本地」", fontSize = 13.sp, color = TextSecondary)
            Spacer(Modifier.height(8.dp))
            Text("未登录也能正常使用，数据仅存本机", fontSize = 12.sp, color = TextSecondary.copy(alpha = 0.8f))

            Spacer(Modifier.height(28.dp))

            // 手机号
            OutlinedTextField(
                value = phone,
                onValueChange = { phone = it.filter { c -> c.isDigit() }.take(11) },
                label = { Text("手机号") },
                placeholder = { Text("请输入 11 位手机号") },
                modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                singleLine = true,
                shape = RoundedCornerShape(14.dp)
            )

            Spacer(Modifier.height(14.dp))

            // 验证码 + 发送按钮
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it.filter { c -> c.isDigit() }.take(6) },
                    label = { Text("验证码") },
                    placeholder = { Text("6 位验证码") },
                    modifier = Modifier.weight(1f),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp)
                )
                Spacer(Modifier.width(10.dp))
                Button(
                    onClick = {
                        if (phone.length != 11) {
                            message = "请输入正确的 11 位手机号"
                            return@Button
                        }
                        sending = true
                        message = null
                        vm.sendOtp(phone) { vid, err ->
                            sending = false
                            if (vid != null) {
                                verificationId = vid
                                countdown = 60
                                message = "验证码已发送，请查收短信"
                            } else {
                                message = err
                            }
                        }
                    },
                    enabled = !sending && countdown == 0,
                    colors = ButtonDefaults.buttonColors(containerColor = AccentSage),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.height(52.dp)
                ) {
                    Text(
                        if (countdown > 0) "${countdown}s" else if (sending) "发送中" else "获取验证码",
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            // 提示信息
            if (message != null) {
                Text(message!!, color = TextSecondary, fontSize = 12.sp)
            }

            Spacer(Modifier.height(20.dp))

            // 登录按钮
            Button(
                onClick = {
                    val vid = verificationId
                    if (vid == null) {
                        message = "请先获取验证码"
                        return@Button
                    }
                    if (code.length != 6) {
                        message = "请输入 6 位验证码"
                        return@Button
                    }
                    loggingIn = true
                    vm.login(phone, vid, code) { ok, err ->
                        loggingIn = false
                        if (ok) {
                            onLoginSuccess()
                        } else {
                            message = err
                        }
                    }
                },
                enabled = !loggingIn,
                colors = ButtonDefaults.buttonColors(containerColor = AccentOrange),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth().height(52.dp)
            ) {
                if (loggingIn) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = Color.White)
                } else {
                    Text("登录", fontWeight = FontWeight.Bold, fontSize = 16.sp)
                }
            }

            Spacer(Modifier.height(24.dp))
        }
    }
}
