# The quick watch app (build type "fast") is slimmed down by R8. Everything the watch app uses is
# reached from its manifest or from code, so R8's own rules cover it; these only quiet warnings
# about annotation classes that libraries mention but never need at run time.
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**
-dontwarn org.checkerframework.**
-dontwarn com.google.j2objc.annotations.**
