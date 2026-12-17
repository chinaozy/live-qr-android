# Keep Xposed entrypoints and self-hook status methods
-keep class io.github.chinaozy.liveqr.xposed.XposedLegacyEntry { *; }
-keep class io.github.chinaozy.liveqr.xposed.XposedApi101Entry { *; }
-keep class io.github.chinaozy.liveqr.xposed.VirtualCamHookMain { *; }
-keep class io.github.chinaozy.liveqr.core.ModuleStatus { *; }

-dontwarn de.robv.android.xposed.**
-dontwarn io.github.libxposed.**
