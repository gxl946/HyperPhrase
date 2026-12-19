# LSPosed loads the entry class by name from META-INF/xposed/java_init.list.
-keep class com.doubao.xiaoai.inputcode.Hook { *; }

# ContentProvider is declared in AndroidManifest.xml and accessed from the IME process.
-keep class com.doubao.xiaoai.inputcode.PhraseProvider { *; }

# The libxposed API is supplied by the Xposed framework at runtime.
-dontwarn io.github.libxposed.**

-keepclassmembers class * extends io.github.libxposed.api.XposedModule {
    protected *;
    public *;
}