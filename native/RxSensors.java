// SPDX-License-Identifier: GPL-2.0-or-later
package com.rocketgod.mayhem.core.r433;

import java.util.ArrayList;
import java.util.LinkedHashMap;

/** Instance per invocation. The native decoder never retains a Java reference. */
public final class RxSensors {
    static { System.loadLibrary("rxsensors"); }
    public static native String describe(int id, double[] timing);
    public native int read(int id, int rows, int[] lengths, int[] syncs, byte[] bytes);

    public final ArrayList<LinkedHashMap<String,Object>> frames = new ArrayList<>();
    private LinkedHashMap<String,Object> current;
    private void field(String name, String text, int number, double decimal, int kind) {
        if (name == null) {
            if (current != null && current.containsKey("model")) frames.add(current);
            current = null;
            return;
        }
        if (current == null) current = new LinkedHashMap<>();
        if (kind == 1) current.put(name, number);
        else if (kind == 2) current.put(name, decimal);
        else current.put(name, text);
    }
}
