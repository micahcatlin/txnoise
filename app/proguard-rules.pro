# R8 rules for TX-NOISE release builds.
#
# None are needed today: the AndroidX libraries (Compose, DataStore, media, lifecycle) ship
# their own consumer rules, and the app has no reflection, serialization or JNI. Components
# named in the manifest (MainActivity, AudioService) are kept automatically.
#
# Release builds are exercised by ReleaseSmokeTest in :baselineprofile, which drives the minified app
# (see design/release_build.md). Add rules here only alongside a failure that run exposes.

# Keep file and line numbers in stack traces; Play maps the obfuscated names back.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
