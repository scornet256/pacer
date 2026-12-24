# Keep rules are added per library when needed.

# Google's code scanner finds these by name and makes them without arguments; without this it crashes when it opens.
-keep class * implements com.google.firebase.components.ComponentRegistrar { <init>(); }
