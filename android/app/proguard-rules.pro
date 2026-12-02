# Keep libbox JNI entry points when the tunnel module is added.
# Native bindings will be supplied by the pinned libbox AAR consumer rules.

# ML Kit's barcode internals break under R8 full mode: the static holder that
# BarcodeScanning.getClient() reads is stripped, so composing the scanner
# crashes with a NullPointerException (zzgc.a read on a null reference, seen
# as "lu1.<init>" in the obfuscated trace). Keep the whole ML Kit stack.
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_barcode.** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_common.** { *; }
