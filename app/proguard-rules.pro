# 魔换 App ProGuard 规则（当前 release 未开启混淆，预留）
-keepattributes *Annotation*
-keepclassmembers class * {
    @androidx.room.* <methods>;
}
