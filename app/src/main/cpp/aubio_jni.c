/*
 * Beat tracking for AubioBeats.kt: runs aubio's tempo object over a whole song (mono 16-bit
 * samples) and returns the song time of every beat it finds.
 */
#include <jni.h>
#include <stdlib.h>
#include <aubio.h>

/* About 11.6 ms per step at 22.05 kHz, the rate of the app's ScrubAudio copy. */
#define WIN 1024
#define HOP 256

/*
 * The beats of samples[0..size) at sampleRate, in seconds, written to *out (malloc'd, the
 * caller frees it). Returns how many, or -1 when aubio could not be set up.
 */
static int track_beats(const jshort *samples, jint size, jint sampleRate, double **out) {
    *out = NULL;
    aubio_tempo_t *tempo = new_aubio_tempo("default", WIN, HOP, (uint_t) sampleRate);
    fvec_t *in = new_fvec(HOP);
    fvec_t *beat = new_fvec(1);
    if (!tempo || !in || !beat) {
        if (tempo) del_aubio_tempo(tempo);
        if (in) del_fvec(in);
        if (beat) del_fvec(beat);
        return -1;
    }
    int count = 0, cap = 256;
    double *beats = malloc(sizeof(double) * cap);
    for (jint pos = 0; beats && pos < size; pos += HOP) {
        for (uint_t i = 0; i < HOP; i++) {
            jint k = pos + (jint) i;
            in->data[i] = k < size ? samples[k] / 32768.0f : 0.0f;
        }
        aubio_tempo_do(tempo, in, beat);
        if (beat->data[0] == 0) continue;
        if (count == cap) {
            cap *= 2;
            double *grown = realloc(beats, sizeof(double) * cap);
            if (!grown) { free(beats); beats = NULL; break; }
            beats = grown;
        }
        beats[count++] = aubio_tempo_get_last_s(tempo);
    }
    del_aubio_tempo(tempo);
    del_fvec(in);
    del_fvec(beat);
    aubio_cleanup();
    if (!beats) return -1;
    *out = beats;
    return count;
}

JNIEXPORT jdoubleArray JNICALL
Java_kiwi_ashley_nicole_beatstudio_player_AubioBeats_nativeBeats(JNIEnv *env, jclass cls, jshortArray samples, jint size, jint sampleRate) {
    (void) cls;
    jshort *pcm = (*env)->GetShortArrayElements(env, samples, NULL);
    if (!pcm) return NULL;
    double *beats;
    int count = track_beats(pcm, size, sampleRate, &beats);
    (*env)->ReleaseShortArrayElements(env, samples, pcm, JNI_ABORT);
    if (count < 0) return NULL;
    jdoubleArray result = (*env)->NewDoubleArray(env, count);
    if (result && count > 0) (*env)->SetDoubleArrayRegion(env, result, 0, count, beats);
    free(beats);
    return result;
}
