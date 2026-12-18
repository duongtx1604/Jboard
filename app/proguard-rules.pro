# ProGuard / R8 rules for iOS Keyboard

# Input method service, activities, receivers and job services are kept through the
# manifest. Keep the data models that are (de)serialised or compared by field.
-keepclassmembers class org.iosclone.keyboard.emoji.** { *; }
-keepclassmembers class org.iosclone.keyboard.layout.** { *; }
-keepclassmembers class org.iosclone.keyboard.clipboard.** { *; }
-keepclassmembers enum org.iosclone.keyboard.** { *; }

# Coroutines debug metadata is not needed at runtime.
-dontwarn kotlinx.coroutines.debug.**

# Keep Rust JNI bridge class and all native entry points for libjboard_core.so.
-keep class org.iosclone.keyboard.core.JboardCore { native <methods>; }
