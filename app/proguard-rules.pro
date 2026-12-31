-repackageclasses ''
-allowaccessmodification
-assumenosideeffects class kotlin.jvm.internal.Intrinsics {
    static void checkNotNull(...); static void checkNotNullParameter(...); static void checkNotNullExpressionValue(...); static void checkExpressionValueIsNotNull(...); static void checkParameterIsNotNull(...);
}
-assumenosideeffects class android.util.Log { static int v(...); static int d(...); static int i(...); }
