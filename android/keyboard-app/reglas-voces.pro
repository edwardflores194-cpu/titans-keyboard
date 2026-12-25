# 1.6.0 · libtitansneutts.so las busca por su nombre (hoy la APK no usa R8; quedan puestas por si algún día sí).
-keep class titans.voz.Neutts { native <methods>; }
-keep interface titans.voz.Oido { *; }
-keepclassmembers class * implements titans.voz.Oido { boolean llega(float[]); }
