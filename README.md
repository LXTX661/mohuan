# 魔换（Mohuan）· 智能衣橱穿搭 App

一款安卓原生 App：把衣橱里的衣服拍照存进去，按季节分类，根据**实时天气**智能推荐每日穿搭，并分析衣橱**缺什么该买什么**。

## 功能

- 📸 **拍照/相册录入衣物**：拍照或从相册导入，按「上装/外套/下装/连衣裙/鞋子/配饰」分类，标注季节、颜色、厚度、保暖/防水等属性。
- 🤖 **AI 自动识别**：拍照后调用云端视觉模型（智谱 GLM-4V-Flash，免费）自动识别类别/颜色/季节/厚度，识别有误可手动修改。
- 🌤️ **实时天气**：自动定位 + 免 Key 天气接口（Open-Meteo），可手动切换城市。
- 👗 **智能穿搭推荐**：根据「季节 + 实时温度 + 天气状况 + 衣橱衣物」推荐 2-3 套完整穿搭（上装/下装/鞋/外套/配饰），附理由与提示。
- 🛍️ **衣橱缺口分析**：诊断缺失单品（保暖外套、轻薄上装、鞋子等），按优先级给出购买建议。

## 技术栈

- 语言：Kotlin
- UI：Jetpack Compose + Material 3（暖色系「魔换」专属主题）
- 数据：Room（本地数据库，仅本地存储）
- 图片：Coil
- 网络：OkHttp + Open-Meteo（免 Key 天气）+ 智谱/通义视觉 API
- 定位：Android 原生 LocationManager（兼容国产手机，无需 Google 服务）
- 相机：CameraX + FileProvider

## 版本号管理规范

每次调整内容都要更新版本号，规则如下：

- **大改（加新功能、改架构）**：主版本号 +1，如 `1.0.0 → 2.0.0`
- **小改（修 bug、调 UI、微调功能）**：次版本号 +1，如 `1.0.0 → 1.1.0`
- **版本号位置**：`app/build.gradle.kts` 里的 `versionName`（显示版本）和 `versionCode`（每次 +1，用于系统判断是否覆盖安装）

| 版本 | versionCode | versionName | 说明 |
|---|---|---|---|
| 1.0.0 | 1 | 初始版 | 穿搭推荐 + 缺口分析 + 暖色主题 |
| 1.1.0 | 2 | 修复版 | 定位改原生、蓝色主题、新图标、修云端识别、加权限引导 |
| 2.0.0 | 3 | UI大改版 | UI全面重构美化、CameraX内置取景拍照、权限按需申请 |
| 2.1.0 | 4 | 功能增强版 | 修复天气异步、相机前后翻转、风格自动识别+预设多选 |

---

# 📥 如何拿到 .apk 安装包（两种方式，任选其一）

## 方式一：云端编译（推荐，电脑不用装任何开发环境）

用 GitHub Actions 在云端服务器编译出 .apk，你只需注册一个免费 GitHub 账号，全程不装 Java/SDK/Android Studio。

### 第 1 步：注册 GitHub（免费，5 分钟）
1. 打开 https://github.com/signup
2. 用邮箱注册，验证邮箱后登录。
3. 无需付费、无需实名、无需绑卡。

### 第 2 步：新建仓库并上传代码
1. 登录后点右上角 **+** → **New repository**。
2. 仓库名填 `mohuan`，选 **Public**（公开，免费账户也能跑 Actions），点 **Create repository**。
3. 创建后页面会显示上传方式。最省事的是「上传文件」：
   - 点页面上的 **uploading an existing file** 链接（或 **Add file → Upload files**）。
   - 把本目录 `mohuan/` 下的**所有文件和文件夹**拖进去（包括隐藏的 `.github` 文件夹）。
   - 点 **Commit changes**。
4. 注意：`.github` 是隐藏文件夹，拖拽上传时确保它被包含（Windows 资源管理器里先「显示隐藏项目」）。

### 第 3 步：触发云端编译
1. 仓库里点顶部 **Actions** 标签页。
2. 左侧找到 **Build APK**，点 **Run workflow** → **Run workflow**（绿色按钮）。
3. 等待 3-8 分钟，编译完成后该 workflow 会变绿 ✅。

### 第 4 步：下载 .apk
1. 进入那个成功的 workflow 运行记录。
2. 底部 **Artifacts** 区域，点 **mohuan-debug-apk** 下载（一个 zip 包）。
3. 解压得到 `app-debug.apk`。

### 第 5 步：安装到手机
1. 把 `.apk` 传到手机（微信/QQ/数据线均可）。
2. 手机上点击该文件，允许「安装未知来源应用」。
3. 安装完成，打开「魔换」即可使用。

> ⚠️ 这是 **debug 版**（调试签名），仅供自己使用。若要上架应用商店，需要配置正式签名，可后续再处理。

---

## 方式二：本地安装 Android Studio（想自己改代码时用）

适合想长期自己改功能、调 UI、真机调试的情况。

1. 下载安装 Android Studio：https://developer.android.com/studio（会自带 JDK + SDK）。
2. Android Studio 打开本目录 `mohuan/`，等待 Gradle 同步。
3. 连接手机或模拟器，点 **Run ▶**。

---

## 目录结构

```
app/src/main/java/com/mohuan/app/
├── MohuanApp.kt            # Application 入口
├── MainActivity.kt         # Activity 入口
├── data/                   # 数据层：实体、枚举、Room、仓储、照片存储
├── weather/                # 天气：模型、定位、Open-Meteo 服务
├── vision/                 # 视觉识别：云端 GLM-4V-Flash / Qwen-VL
├── recommend/              # 穿搭推荐引擎
├── gap/                    # 衣橱缺口分析引擎
└── ui/                     # Compose UI：主题、导航、四个屏幕、ViewModel
```

## AI 识别方案说明

- **主方案：智谱 GLM-4V-Flash**（完全免费、国内直连、OpenAI 兼容接口）。申请：https://open.bigmodel.cn/
- **备选：阿里云通义 Qwen-VL**（新用户送 100 万 tokens）。申请：https://bailian.console.aliyun.com/

代码里两个都支持，填哪个 Key 就用哪个（优先智谱）。

### 如何填入 AI Key（让拍照自动识别生效）

1. 注册智谱开放平台（免费）：https://open.bigmodel.cn/
2. 登录后进入控制台 → **API Keys** → 创建，复制得到的 Key（形如 `xxxxxxxx.yyyyyyyy`）。
3. 打开工程文件：`app/src/main/java/com/mohuan/app/vision/CloudVisionRecognizer.kt`
4. 找到这行，把 Key 填进双引号里：
   ```kotlin
   private const val ZHIPU_API_KEY = ""   // ← 把 Key 填这里
   ```
5. 保存后重新编译即可生效。

> 不填 Key 也能用 App，只是拍照后需手动选分类。**建议填**，体验会好很多。
> 注意：走「云端编译」方式时，填好 Key 后需**重新推送代码**到 GitHub 并再次编译，新 Key 才会打进 .apk。

## 权限说明

- 相机：拍照录入衣物
- 相册（READ_MEDIA_IMAGES）：从相册选图
- 定位：自动定位获取本地天气
- 网络：获取天气数据 + AI 识别

所有衣物照片与数据**仅存储在手机本地**；AI 识别时会临时上传照片到识别服务，仅用于返回识别结果，不存储。
