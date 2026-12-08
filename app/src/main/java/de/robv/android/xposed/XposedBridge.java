package de.robv.android.xposed;

import android.util.Log;

public class XposedBridge {
    public static void log(String text) {
        Log.i("RootMacChanger-Xposed", text);
    }
}
