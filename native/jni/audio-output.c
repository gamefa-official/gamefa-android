// SPDX-License-Identifier: LicenseRef-AGPL-3.0-only-OpenSSL
// Gamefa 0.5.3: the game's sound on the phone (see audio-output.h). A ring of samples filled by the decoder's thread
// and emptied by AAudio's callback; at most ~120 ms kept (older samples dropped), so the sound stays with the picture.

#include "audio-output.h"

#include <aaudio/AAudio.h>
#include <pthread.h>
#include <stdatomic.h>
#include <stdlib.h>
#include <string.h>

static atomic_bool sound_on = true;

void android_chiaki_audio_output_set_on(bool on)
{
	atomic_store(&sound_on, on);
}

typedef struct
{
	ChiakiLog *log;
	pthread_mutex_t mutex;
	AAudioStream *stream;
	int16_t *ring;
	size_t cap;   // samples
	size_t head;  // read
	size_t count; // samples in the ring
	size_t keep;  // the most kept (~120 ms)
	uint32_t channels;
} GfAudio;

static aaudio_data_callback_result_t gf_audio_cb(AAudioStream *stream, void *user, void *data, int32_t frames)
{
	GfAudio *a = user;
	int16_t *out = data;
	size_t want = (size_t)frames * a->channels;
	size_t got = 0;
	pthread_mutex_lock(&a->mutex);
	while(got < want && a->count > 0)
	{
		size_t run = a->cap - a->head;
		if(run > a->count)
			run = a->count;
		if(run > want - got)
			run = want - got;
		memcpy(out + got, a->ring + a->head, run * sizeof(int16_t));
		a->head = (a->head + run) % a->cap;
		a->count -= run;
		got += run;
	}
	pthread_mutex_unlock(&a->mutex);
	if(got < want)
		memset(out + got, 0, (want - got) * sizeof(int16_t));
	if(!atomic_load(&sound_on))
		memset(out, 0, want * sizeof(int16_t));
	return AAUDIO_CALLBACK_RESULT_CONTINUE;
}

static void gf_audio_close(GfAudio *a)
{
	if(a->stream)
	{
		AAudioStream_requestStop(a->stream);
		AAudioStream_close(a->stream);
		a->stream = NULL;
	}
}

void *android_chiaki_audio_output_new(ChiakiLog *log)
{
	GfAudio *a = calloc(1, sizeof(GfAudio));
	if(!a)
		return NULL;
	a->log = log;
	pthread_mutex_init(&a->mutex, NULL);
	return a;
}

void android_chiaki_audio_output_free(void *audio_output)
{
	GfAudio *a = audio_output;
	if(!a)
		return;
	gf_audio_close(a);
	pthread_mutex_destroy(&a->mutex);
	free(a->ring);
	free(a);
}

void android_chiaki_audio_output_settings(uint32_t channels, uint32_t rate, void *audio_output)
{
	GfAudio *a = audio_output;
	if(!a || !channels || !rate)
		return;
	gf_audio_close(a);
	pthread_mutex_lock(&a->mutex);
	free(a->ring);
	a->channels = channels;
	a->cap = (size_t)rate * channels / 2; // half a second of room
	a->keep = (size_t)rate * channels * 120 / 1000;
	a->ring = calloc(a->cap, sizeof(int16_t));
	a->head = a->count = 0;
	pthread_mutex_unlock(&a->mutex);
	if(!a->ring)
		return;

	AAudioStreamBuilder *b = NULL;
	if(AAudio_createStreamBuilder(&b) != AAUDIO_OK)
	{
		CHIAKI_LOGE(a->log, "Gamefa audio: no AAudio builder");
		return;
	}
	AAudioStreamBuilder_setFormat(b, AAUDIO_FORMAT_PCM_I16);
	AAudioStreamBuilder_setChannelCount(b, (int32_t)channels);
	AAudioStreamBuilder_setSampleRate(b, (int32_t)rate);
	AAudioStreamBuilder_setPerformanceMode(b, AAUDIO_PERFORMANCE_MODE_LOW_LATENCY);
	AAudioStreamBuilder_setSharingMode(b, AAUDIO_SHARING_MODE_SHARED);
	AAudioStreamBuilder_setDataCallback(b, gf_audio_cb, a);
	aaudio_result_t r = AAudioStreamBuilder_openStream(b, &a->stream);
	AAudioStreamBuilder_delete(b);
	if(r != AAUDIO_OK)
	{
		CHIAKI_LOGE(a->log, "Gamefa audio: open failed: %s", AAudio_convertResultToText(r));
		a->stream = NULL;
		return;
	}
	r = AAudioStream_requestStart(a->stream);
	if(r != AAUDIO_OK)
		CHIAKI_LOGE(a->log, "Gamefa audio: start failed: %s", AAudio_convertResultToText(r));
	else
		CHIAKI_LOGI(a->log, "Gamefa audio: playing %u ch at %u Hz", channels, rate);
}

void android_chiaki_audio_output_frame(int16_t *buf, size_t samples_count, void *audio_output)
{
	GfAudio *a = audio_output;
	if(!a || !a->ring || !samples_count)
		return;
	pthread_mutex_lock(&a->mutex);
	if(samples_count > a->cap)
	{
		buf += samples_count - a->cap;
		samples_count = a->cap;
	}
	// (behind the picture: the oldest samples go, so the ring never holds more than `keep` plus this frame)
	size_t limit = a->keep > samples_count ? a->keep : samples_count;
	if(a->count + samples_count > limit)
	{
		size_t drop = a->count + samples_count - limit;
		if(drop > a->count)
			drop = a->count;
		a->head = (a->head + drop) % a->cap;
		a->count -= drop;
	}
	size_t tail = (a->head + a->count) % a->cap;
	size_t left = samples_count;
	while(left > 0)
	{
		size_t run = a->cap - tail;
		if(run > left)
			run = left;
		memcpy(a->ring + tail, buf, run * sizeof(int16_t));
		tail = (tail + run) % a->cap;
		buf += run;
		left -= run;
	}
	a->count += samples_count;
	pthread_mutex_unlock(&a->mutex);
}
