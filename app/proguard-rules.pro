# Project-specific R8 rules go here.

# sherpa-onnx's native code reads and writes these classes' fields by name.
-keep class com.k2fsa.sherpa.onnx.** { *; }
