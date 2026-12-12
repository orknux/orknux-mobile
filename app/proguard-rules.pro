# Keep rules beyond what the libraries bring themselves.
#
# Stack traces from the store stay readable with the mapping file R8 writes next
# to the build (app/build/outputs/mapping/release/mapping.txt), which CI keeps
# with each release; line numbers are kept so the mapping can place them.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# The document editor's page calls these by name (docs/DocumentEditor.kt).
-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
