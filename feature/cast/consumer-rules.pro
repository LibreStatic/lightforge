# jUPnP is used as a control point only. It resolves some classes and enum constants by name (service
# types, datatypes, error codes), so enum members and the model/types packages are kept; the optional
# Jetty/servlet/OSGi transports it never loads are not on the classpath.
-keepclassmembers enum org.jupnp.** { *; }
-keep class org.jupnp.model.types.** { *; }

# UpnpHeader.newInstance builds each SSDP/HTTP header class with getDeclaredConstructor().newInstance() from the
# class named in UpnpHeader.Type and silently drops the header when that fails. Without these constructors
# a release build loses LOCATION/USN/NT/ST and never finds a renderer (R8 full mode removes them otherwise).
-keep class org.jupnp.model.message.header.** { <init>(); }
-keep class org.jupnp.support.model.dlna.message.header.** { <init>(); }
-keepclassmembers class * extends org.jupnp.support.model.dlna.DLNAAttribute { <init>(); }

# AbstractDatatype.getValueType reads the generic superclass of every datatype.
-keepattributes Signature

-dontwarn javax.servlet.**
-dontwarn org.eclipse.jetty.**
-dontwarn org.osgi.**
-dontwarn com.sun.net.httpserver.**
-dontwarn javax.annotation.**
-dontwarn org.slf4j.impl.**
