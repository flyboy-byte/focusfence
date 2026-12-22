# R8 is on for release builds. TensorFlow Lite's native library finds its Java classes by name, and the three
# screen-check models run through it, so none of its classes may be renamed or removed.
-keep class org.tensorflow.lite.** { *; }
