# Keep JNI class and native method names for liblocalbeat_tunnel.so
-keep class com.jimboyo.localbeat.server.NativeTunnel {
    native <methods>;
}

# Keep JNI class and native method names for liblocalbeat_ambient.so
-keep class com.jimboyo.localbeat.ambient.AmbientNative {
    native <methods>;
}

# Room 2.6's consumer rule doesn't keep <init>() under R8 full mode, which
# breaks WorkManager's reflective WorkDatabase_Impl instantiation on startup.
-keep class * extends androidx.room.RoomDatabase {
    <init>();
}
