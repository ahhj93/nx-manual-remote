# The library of Kotlin is much larger than the app: only what is used of it stays. The screens stay as they are.
-dontobfuscate
-dontnote
-ignorewarnings
-keepattributes *
-keep class io.github.ahhj93.nxmanualremote.* { *; }
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# Kotlin gives each enum a list of its values that nothing here asks for. It would bring in code that needs
# Android 8, so it is taken out. This is the only change that is made to the code.
-optimizations field/removal/writeonly
-optimizationpasses 2
-assumenosideeffects class kotlin.enums.EnumEntriesKt {
    static *** enumEntries(...);
}
