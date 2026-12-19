-keepattributes *Annotation*, InnerClasses
-keep,includedescriptorclasses class net.nateshome.rootmanager.**$$serializer { *; }
# The Hardware bridge's system_server hooks: loaded by name from META-INF/xposed/java_init.list, and the
# framework supplies the Xposed API classes at run time.
-keep class net.nateshome.rootmanager.feature.bridge.hook.** { *; }
-dontwarn io.github.libxposed.api.**
