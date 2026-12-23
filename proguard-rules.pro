# Keep useful source locations in local crash diagnostics without embedding absolute paths.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
-keepnames class app.dnsnobeti.**
-keep class app.dnsnobeti.DnsGrantService { *; }
