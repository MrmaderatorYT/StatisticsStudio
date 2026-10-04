# Statistics Studio — release shrinking and obfuscation.

# The native engines are linked by name: libstatengine.so exports symbols of the form
# Java_com_ccs_statisticstudio_engine_NativeStatEngine_nativeComputeOls. Renaming either
# the class or the method breaks that lookup at run time, and only at the moment the user
# runs a regression — so these stay as written.
-keep class com.ccs.statisticstudio.engine.NativeStatEngine { native <methods>; }
-keep class com.ccs.statisticstudio.engine.NativeAccelerator { native <methods>; }
-keepclasseswithmembernames class * { native <methods>; }

# Views inflated from XML are constructed reflectively by LayoutInflater.
-keep public class * extends android.view.View {
    public <init>(android.content.Context);
    public <init>(android.content.Context, android.util.AttributeSet);
    public <init>(android.content.Context, android.util.AttributeSet, int);
}

# Line numbers make a Play Console crash report readable; the source file name itself
# carries no information once the class is renamed.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
