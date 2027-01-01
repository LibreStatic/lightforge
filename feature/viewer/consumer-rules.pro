# The viewer's screen takes its many inputs in one object. If R8 merged it back into ViewerContent, the method
# would need more than 256 registers again, and R8 has generated code for it that Android refuses to run
# (VerifyError as soon as the viewer opened). Without "allowoptimization" the method is never inlined.
-keepclassmembers,allowobfuscation,allowshrinking class com.librestatic.lightforge.feature.viewer.ViewerContentKt {
    *** ViewerScreen(...);
}
