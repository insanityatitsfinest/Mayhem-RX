// SPDX-License-Identifier: GPL-2.0-or-later
#include <jni.h>
#include "decoder.h"
#include "rtl_433_devices.h"

static r_device const *lookup(int id)
{
    switch (id) {
    case 391: return &power_smart;
    case 399: return &baylan_um1;
    case 401: return &malibu_surfband;
    case 402: return &vion_c6500;
    case 405: return &tpms_schrader_fsk;
    case 406: return &firstalert_onelink;
    case 407: return &tpms_valvecap_solar;
    case 408: return &thermomaven_wtp;
    case 409: return &davis_vantage;
    case 410: return &davis_vp1;
    case 412: return &nexus_ts808x;
    case 421: return &tfa_303252;
    case 423: return &tpms_careud;
    case 425: return &telco_remote;
    default: return NULL;
    }
}

#define RX(name) Java_com_rocketgod_mayhem_core_r433_RxSensors_##name
JNIEXPORT jstring JNICALL RX(describe)(JNIEnv *e, jclass cls, jint id, jdoubleArray timing)
{
    r_device const *d = lookup(id);
    if (!d || d->disabled || !timing || (*e)->GetArrayLength(e, timing) < 7) return NULL;
    jdouble spec[] = {d->modulation, d->short_width, d->long_width, d->reset_limit,
                      d->gap_limit, d->sync_width, d->tolerance};
    (*e)->SetDoubleArrayRegion(e, timing, 0, 7, spec);
    return (*e)->NewStringUTF(e, d->name);
}

typedef struct { JNIEnv *env; jobject obj; } sink_t;
static void quiet(r_device *d, int level, data_t *data) { data_free(data); }
static void emit(r_device *d, data_t *head)
{
    sink_t *sink = d->output_ctx;
    JNIEnv *e = sink->env;
    if ((*e)->ExceptionCheck(e)) goto end;
    jclass cls = (*e)->GetObjectClass(e, sink->obj);
    if (!cls) goto end;
    jmethodID field = (*e)->GetMethodID(e, cls, "field", "(Ljava/lang/String;Ljava/lang/String;IDI)V");
    (*e)->DeleteLocalRef(e, cls);
    if (!field) goto end;
    for (data_t *p = head; p; p = p->next) {
        jint kind = 0, number = 0;
        jdouble decimal = 0;
        jstring text = NULL;
        if (p->type == DATA_INT) { kind = 1; number = p->value.v_int; }
        else if (p->type == DATA_DOUBLE) { kind = 2; decimal = p->value.v_dbl; }
        else if (p->type == DATA_STRING && p->value.v_ptr) {
            text = (*e)->NewStringUTF(e, p->value.v_ptr);
            if (!text) goto end;
        } else continue;
        jstring key = (*e)->NewStringUTF(e, p->key);
        if (!key) goto end;
        (*e)->CallVoidMethod(e, sink->obj, field, key, text, number, decimal, kind);
        (*e)->DeleteLocalRef(e, key);
        if (text) (*e)->DeleteLocalRef(e, text);
        if ((*e)->ExceptionCheck(e)) goto end;
    }
    (*e)->CallVoidMethod(e, sink->obj, field, NULL, NULL, 0, 0.0, 0);
end:
    data_free(head);
}

JNIEXPORT jint JNICALL RX(read)(JNIEnv *e, jobject obj, jint id, jint count,
                                jintArray lengths, jintArray syncs, jbyteArray bytes)
{
    r_device const *src = lookup(id);
    if (!src || src->disabled || !lengths || !syncs || !bytes || count < 1 || count > BITBUF_ROWS ||
        (*e)->GetArrayLength(e, lengths) < count || (*e)->GetArrayLength(e, syncs) < count)
        return DECODE_ABORT_LENGTH;
    jint sizes[BITBUF_ROWS], marks[BITBUF_ROWS];
    (*e)->GetIntArrayRegion(e, lengths, 0, count, sizes);
    (*e)->GetIntArrayRegion(e, syncs, 0, count, marks);
    bitbuffer_t input = {0};
    input.num_rows = input.free_row = count;
    int used = 0;
    for (int i = 0; i < count; i++) {
        // These sensor formats fit in one physical row per repeat.
        if (sizes[i] < 0 || sizes[i] > 8 * BITBUF_COLS || marks[i] < 0 || marks[i] > 65535)
            return DECODE_ABORT_LENGTH;
        input.bits_per_row[i] = sizes[i];
        input.syncs_before_row[i] = marks[i];
        used = i * BITBUF_COLS + (sizes[i] + 7) / 8;
    }
    if (used > (*e)->GetArrayLength(e, bytes)) return DECODE_ABORT_LENGTH;
    (*e)->GetByteArrayRegion(e, bytes, 0, used, (jbyte *)input.bb);
    if ((*e)->ExceptionCheck(e)) return DECODE_ABORT_LENGTH;
    sink_t sink = {e, obj};
    r_device d = *src;
    d.protocol_num = id;
    d.log_fn = quiet;
    d.output_ctx = &sink;
    d.output_fn = emit;
    return d.decode_fn(&d, &input);
}
