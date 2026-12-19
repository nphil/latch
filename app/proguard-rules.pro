-keepattributes *Annotation*, InnerClasses
-keep,includedescriptorclasses class net.nateshome.rootmanager.**$$serializer { *; }
# The Hardware bridge's system_server hooks: loaded by name from META-INF/xposed/java_init.list, and the
# framework supplies the Xposed API classes at run time.
-keep class net.nateshome.rootmanager.feature.bridge.hook.** { *; }
# Whatever implements the framework's Hooker keeps its intercept method, and the module keeps its entry points.
# R8 does not know these interfaces (they come from the framework at run time), so without these lines it removed
# the method from a lambda Hooker in release 0.1.8. `tools/check-hooks.py` fails the build if that happens again.
-keep class * implements io.github.libxposed.api.XposedInterface$Hooker { *; }
-keep class * extends io.github.libxposed.api.XposedModule { *; }
-dontwarn io.github.libxposed.api.**
