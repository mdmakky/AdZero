# jni.c looks these up by name: keep them through R8 in the app's release build.
-keepclasseswithmembernames class app.adzero.firewall.NativeEngine { native <methods>; }
-keepclasseswithmembernames class app.adzero.firewall.FirewallSupport { native <methods>; }
-keep class app.adzero.firewall.NativeEngine$Bridge {
    void onNewFlow(long, int, byte[], int, byte[], int, int);
    void onDns(byte[]);
    void onFlowClosed(long, long, long);
    void onFlowBytes(long[]);
}
