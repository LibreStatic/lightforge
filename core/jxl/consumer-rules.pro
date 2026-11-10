# liblightforge_jxl registers its JNI entry points by name (Java_..._JxlNative_nativeX), so R8
# must neither rename the bridge class nor its native methods.
-keep class com.librestatic.lightforge.core.jxl.JxlNative {
    native <methods>;
}
