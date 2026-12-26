// SPDX-License-Identifier: GPL-3.0-or-later
package com.rocketgod.mayhem.core;

/** One instance per DSP worker. Input is channelized complex baseband. */
public final class ExtraRx {
    public enum Kind {
        CW(220, "CW · Morse tone · 440 Hz channel"),
        CWR(220, "CWR · Reverse pitch direction · 440 Hz channel"),
        SAM(5000, "Synchronous AM · Fine-tune close to the carrier"),
        DSB(3200, "Double sideband · Suppressed carrier · Center carefully"),
        AMN(2600, "Narrow AM · 5.2 kHz channel"),
        PM(5500, "Phase modulation · Center on the carrier"),
        FMN(4000, "Very narrow FM · ±1.25 kHz deviation"),
        AMW(9000, "Wide AM · 18 kHz channel"),
        ASK(6000, "ASK / OOK · Listen to amplitude changes"),
        FSK(6000, "FSK · Listen to frequency shifts");
        public final int cutHz;
        public final String description;
        Kind(int cutHz, String description) {
            this.cutHz = cutHz;
            this.description = description;
        }
    }

    /** Two seconds of synthetic channel samples. Never connects to USB. */
    public static short[] preview(Kind k, int pitch) {
        final int rate = 48000;
        ExtraRx rx = new ExtraRx(k, rate, pitch);
        short[] out = new short[2*rate];
        boolean keyed = k == Kind.CW || k == Kind.CWR;
        double a = 0, b = 0;
        for (int n=0; n<out.length; n++) {
            double t = n/(double)rate;
            double f = t < 1 ? 440 : 660;
            double signal = Math.sin(2*Math.PI*f*t);
            double target = keyed ? ((n/6000)%3==2 ? 0 : 24) : k==Kind.DSB ? 22*signal : 24+12*signal;
            if (k == Kind.ASK) target = signal > 0 ? 24 : 0;
            if (k == Kind.PM || k == Kind.FMN || k == Kind.FSK) target = 24;
            a += (keyed ? 0.01 : 1)*(target-a);
            b += 2*Math.PI*(keyed ? 80 : 15)/rate;
            if (k == Kind.FMN) b += 2*Math.PI*1250*signal/rate;
            if (k == Kind.FSK) b += 2*Math.PI*(signal > 0 ? 1500 : -1500)/rate;
            double theta = b + (k == Kind.PM ? 0.7*signal : 0);
            double v = rx.next((float)(a*Math.cos(theta)), (float)(a*Math.sin(theta)));
            double fade = Math.min(1, Math.min(n, out.length-1-n)/1200.0);
            out[n] = (short)(fade*Math.max(-5000, Math.min(5000, v))*0.55);
        }
        return out;
    }
    private final Kind kind;
    private final double step, smoothing, alpha, beta, limit;
    private double prevI, prevQ;
    private final double hzScale;
    private double phase, speed, dc, level;
    public ExtraRx(Kind kind, int rate, int pitch) {
        this.kind = kind;
        double rad = 2 * Math.PI / rate;
        hzScale = 1 / rad;
        step = rad * pitch * (kind == Kind.CWR ? -1 : 1);
        smoothing = 1 - Math.exp(-rad * 16);
        double loop = rad * 35;
        alpha = 1.414 * loop;
        beta = loop * loop;
        limit = rad * 200;
    }
    // Returns PCM in signed 16-bit units. Output clipping stays in the shared audio path.
    public float next(float i, float q) {
        double y;
        if (kind == Kind.CW || kind == Kind.CWR) {
            y = i * Math.cos(phase) - q * Math.sin(phase);
            phase += step;
        } else if (kind == Kind.FMN || kind == Kind.FSK) {
            // Successive IQ phase changes give instantaneous frequency.
            y = Math.atan2(q*prevI - i*prevQ, i*prevI + q*prevQ) * hzScale * 0.01;
            prevI = i;
            prevQ = q;
            if (i*i + q*q < 1e-8) y = 0;
        } else if (kind == Kind.AMN || kind == Kind.AMW || kind == Kind.ASK) {
            y = Math.sqrt(i*i + q*q);
        } else {
            double c = Math.cos(phase), s = Math.sin(phase);
            y = i*c + q*s;
            double quad = q*c - i*s;
            // Costas phase detector removes sign reversals for suppressed carriers.
            double err = Math.atan2(quad, y);
            if (kind == Kind.PM) y = 20 * err;
            if (kind == Kind.DSB) {
                if (err > Math.PI/2) err -= Math.PI;
                if (err < -Math.PI/2) err += Math.PI;
            }
            if (i*i + q*q > 1e-8) {
                speed = Math.max(-limit, Math.min(limit, speed + beta*err));
                phase += alpha*err;
            }
            phase += speed;
        }
        if (phase > Math.PI) phase -= 2*Math.PI;
        if (phase < -Math.PI) phase += 2*Math.PI;
        dc += smoothing*(y-dc);
        double ac = y-dc;
        level += smoothing*(Math.abs(ac)-level);
        return (float)(ac * Math.min(500, 3600 / Math.max(level, 0.001)));
    }
}
