/*
 * A small streaming Ogg Vorbis encoder for LibVorbisEncoder.kt: create, write PCM in chunks, finish.
 * Each call returns the Ogg bytes produced so far.
 */
#include <jni.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <vorbis/vorbisenc.h>

typedef struct {
    ogg_stream_state os;
    vorbis_info vi;
    vorbis_comment vc;
    vorbis_dsp_state vd;
    vorbis_block vb;
    int channels;
    unsigned char *out;
    size_t len, cap;
    int failed;
} Encoder;

static void append(Encoder *e, const unsigned char *p, long n) {
    if (n <= 0 || e->failed) return;
    if (e->len + (size_t) n > e->cap) {
        size_t cap = e->cap ? e->cap : 65536;
        while (cap < e->len + (size_t) n) cap *= 2;
        unsigned char *grown = realloc(e->out, cap);
        if (!grown) { e->failed = 1; return; }
        e->out = grown;
        e->cap = cap;
    }
    memcpy(e->out + e->len, p, (size_t) n);
    e->len += (size_t) n;
}

static void pages(Encoder *e, int flush) {
    ogg_page og;
    while (flush ? ogg_stream_flush(&e->os, &og) : ogg_stream_pageout(&e->os, &og)) {
        append(e, og.header, og.header_len);
        append(e, og.body, og.body_len);
    }
}

static void drain(Encoder *e) {
    ogg_packet op;
    while (vorbis_analysis_blockout(&e->vd, &e->vb) == 1) {
        vorbis_analysis(&e->vb, NULL);
        vorbis_bitrate_addblock(&e->vb);
        while (vorbis_bitrate_flushpacket(&e->vd, &op)) {
            ogg_stream_packetin(&e->os, &op);
            pages(e, 0);
        }
    }
}

static jbyteArray take(JNIEnv *env, Encoder *e) {
    if (e->failed) return NULL;
    jbyteArray a = (*env)->NewByteArray(env, (jsize) e->len);
    if (a && e->len) (*env)->SetByteArrayRegion(env, a, 0, (jsize) e->len, (const jbyte *) e->out);
    e->len = 0;
    return a;
}

static void release(Encoder *e) {
    ogg_stream_clear(&e->os);
    vorbis_block_clear(&e->vb);
    vorbis_dsp_clear(&e->vd);
    vorbis_comment_clear(&e->vc);
    vorbis_info_clear(&e->vi);
    free(e->out);
    free(e);
}

JNIEXPORT jlong JNICALL
Java_kiwi_ashley_nicole_beatstudio_platform_LibVorbisEncoder_nativeCreate(JNIEnv *env, jclass cls, jint channels, jint rate, jfloat quality) {
    Encoder *e = calloc(1, sizeof(Encoder));
    if (!e) return 0;
    vorbis_info_init(&e->vi);
    if (vorbis_encode_init_vbr(&e->vi, channels, rate, quality) != 0) {
        vorbis_info_clear(&e->vi);
        free(e);
        return 0;
    }
    e->channels = channels;
    vorbis_comment_init(&e->vc);
    vorbis_analysis_init(&e->vd, &e->vi);
    vorbis_block_init(&e->vd, &e->vb);
    ogg_stream_init(&e->os, 1);
    ogg_packet id, comment, codebooks;
    vorbis_analysis_headerout(&e->vd, &e->vc, &id, &comment, &codebooks);
    ogg_stream_packetin(&e->os, &id);
    ogg_stream_packetin(&e->os, &comment);
    ogg_stream_packetin(&e->os, &codebooks);
    pages(e, 1);
    return (jlong) (intptr_t) e;
}

/* pcm: interleaved signed 16-bit samples, frames * channels of them. */
JNIEXPORT jbyteArray JNICALL
Java_kiwi_ashley_nicole_beatstudio_platform_LibVorbisEncoder_nativeWrite(JNIEnv *env, jclass cls, jlong handle, jshortArray pcm, jint frames) {
    Encoder *e = (Encoder *) (intptr_t) handle;
    if (frames > 0) {
        if (!pcm || (jlong) frames * e->channels > (*env)->GetArrayLength(env, pcm)) {
            jclass ex = (*env)->FindClass(env, "java/lang/IllegalArgumentException");
            if (ex) (*env)->ThrowNew(env, ex, "pcm is shorter than frames * channels");
            return NULL;
        }
        jshort *s = (*env)->GetShortArrayElements(env, pcm, NULL);
        if (!s) return NULL;
        float **buf = vorbis_analysis_buffer(&e->vd, frames);
        int ch = e->channels;
        for (int i = 0; i < frames; i++)
            for (int c = 0; c < ch; c++) buf[c][i] = s[i * ch + c] / 32768.0f;
        (*env)->ReleaseShortArrayElements(env, pcm, s, JNI_ABORT);
        vorbis_analysis_wrote(&e->vd, frames);
        drain(e);
    }
    return take(env, e);
}

/* Ends the stream, returns the last bytes and frees the encoder. */
JNIEXPORT jbyteArray JNICALL
Java_kiwi_ashley_nicole_beatstudio_platform_LibVorbisEncoder_nativeFinish(JNIEnv *env, jclass cls, jlong handle) {
    Encoder *e = (Encoder *) (intptr_t) handle;
    vorbis_analysis_wrote(&e->vd, 0);
    drain(e);
    pages(e, 1);
    jbyteArray a = take(env, e);
    release(e);
    return a;
}

/* Frees the encoder without finishing it (the export failed or was cancelled). */
JNIEXPORT void JNICALL
Java_kiwi_ashley_nicole_beatstudio_platform_LibVorbisEncoder_nativeRelease(JNIEnv *env, jclass cls, jlong handle) {
    release((Encoder *) (intptr_t) handle);
}
