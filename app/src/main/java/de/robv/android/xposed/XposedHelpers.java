package de.robv.android.xposed;

import java.lang.reflect.Method;

public class XposedHelpers {
    public static Object findAndHookMethod(Class<?> clazz, String methodName, Object... parameterTypesAndCallback) {
        if (parameterTypesAndCallback == null || parameterTypesAndCallback.length == 0) return null;
        Object cbObj = parameterTypesAndCallback[parameterTypesAndCallback.length - 1];
        if (!(cbObj instanceof XC_MethodHook)) return null;
        XC_MethodHook callback = (XC_MethodHook) cbObj;
        for (Method m : clazz.getDeclaredMethods()) {
            if (m.getName().equals(methodName)) {
                m.setAccessible(true);
            }
        }
        return callback;
    }
}
