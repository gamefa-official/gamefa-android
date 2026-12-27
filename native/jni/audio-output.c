// SPDX-License-Identifier: LicenseRef-AGPL-3.0-only-OpenSSL
// Gamefa 0.5.3: the game's sound on the phone (see audio-output.h). A ring of samples filled by the decoder's thread
// and emptied by AAudio's callback; at most ~120 ms kept (older samples dropped), so the sound stays with the picture.

#include "audio-output.h"

#include <aaudio/AAudio.h>
#include <pthread.h>
#include <stdatomic.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>

// a stream the phone took away (or refused) is opened again at most this often
#define REOPEN_INTERVAL_MS 500

static atomic_bool sound_on = true;

void android_chiaki_audio_output_set_on(bool on)
{
	atomic_store(&sound_on, on);
}

// the clip's sound (0.6.78): one ring for whichever session runs, only while the player has the clip on
#define CLIP_SECONDS 34
#define CLIP_GAP_NS 150000000LL

static struct
{
	pthread_mutex_t mutex;
	bool on;
	int16_t *ring;
	size_t cap;
	size_t head;
	size_t count;
	uint32_t channels;
	uint32_t rate;
	int64_t end_ns;
} clip = { .mutex = PTHREAD_MUTEX_INITIALIZER };

/** With clip.mutex held. */
static void gf_clip_clear(void)
{
	free(clip.ring);
	clip.ring = NULL;
	clip.cap = clip.head = clip.count = 0;
	clip.end_ns = 0;
}

void android_chiaki_audio_output_clip(bool on)
{
	pthread_mutex_lock(&clip.mutex);
	clip.on = on;
	if(!on)
		gf_clip_clear();
	pthread_mutex_unlock(&clip.mutex);
}

/** With clip.mutex held; [buf] NULL: silence. */
static void gf_clip_put(const int16_t *buf, size_t n)
{
	if(n > clip.cap)
	{
		if(buf)
			buf += n - clip.cap;
		n = clip.cap;
	}
	size_t tail = (clip.head + clip.count) % clip.cap;
	size_t run = clip.cap - tail < n ? clip.cap - tail : n;
	if(buf)
	{
		memcpy(clip.ring + tail, buf, run * sizeof(int16_t));
		memcpy(clip.ring, buf + run, (n - run) * sizeof(int16_t));
	}
	else
	{
		memset(clip.ring + tail, 0, run * sizeof(int16_t));
		memset(clip.ring, 0, (n - run) * sizeof(int16_t));
	}
	clip.count += n;
	if(clip.count > clip.cap)
	{
		clip.head = (clip.head + clip.count - clip.cap) % clip.cap;
		clip.count = clip.cap;
	}
}

static void gf_clip_frame(const int16_t *buf, size_t n, uint32_t channels, uint32_t rate)
{
	pthread_mutex_lock(&clip.mutex);
	if(!clip.on || !channels || !rate)
	{
		pthread_mutex_unlock(&clip.mutex);
		return;
	}
	if(!clip.ring || clip.channels != channels || clip.rate != rate)
	{
		gf_clip_clear();
		clip.channels = channels;
		clip.rate = rate;
		clip.cap = (size_t)rate * channels * CLIP_SECONDS;
		clip.ring = malloc(clip.cap * sizeof(int16_t));
		if(!clip.ring)
		{
			clip.cap = 0;
			pthread_mutex_unlock(&clip.mutex);
			return;
		}
	}
	struct timespec ts;
	clock_gettime(CLOCK_MONOTONIC, &ts);
	int64_t now = (int64_t)ts.tv_sec * 1000000000LL + ts.tv_nsec;
	int64_t lasts = (int64_t)(n / channels) * 1000000000LL / rate;
	// (sound that did not come, the Wi-Fi's: silence for it, so the rest stays with the picture)
	int64_t gap = clip.end_ns ? now - lasts - clip.end_ns : 0;
	if(gap > CLIP_GAP_NS)
	{
		int64_t most = (int64_t)CLIP_SECONDS * 1000000000LL;
		gf_clip_put(NULL, (size_t)((gap < most ? gap : most) / 1000000 * rate / 1000) * channels);
		clip.end_ns = now - lasts;
	}
	gf_clip_put(buf, n);
	// (by the samples themselves: the packets' own unevenness is not the sound's)
	clip.end_ns = clip.end_ns ? clip.end_ns + lasts : now;
	if(clip.end_ns > now)
		clip.end_ns = now;
	pthread_mutex_unlock(&clip.mutex);
}

int16_t *android_chiaki_audio_output_clip_copy(size_t *samples, uint32_t *channels, uint32_t *rate, int64_t *end_ns)
{
	int16_t *out = NULL;
	pthread_mutex_lock(&clip.mutex);
	if(clip.ring && clip.count && (out = malloc(clip.count * sizeof(int16_t))))
	{
		size_t run = clip.cap - clip.head < clip.count ? clip.cap - clip.head : clip.count;
		memcpy(out, clip.ring + clip.head, run * sizeof(int16_t));
		memcpy(out + run, clip.ring, (clip.count - run) * sizeof(int16_t));
		*samples = clip.count;
		*channels = clip.channels;
		*rate = clip.rate;
		*end_ns = clip.end_ns;
	}
	pthread_mutex_unlock(&clip.mutex);
	return out;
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
	uint32_t rate;
	pthread_mutex_t stream_mutex; // the stream opened and closed by one thread at a time (never taken by the callback)
	atomic_bool lost; // headphones plugged in or out, Bluetooth on or off: Android ended the stream
	uint64_t opened_ms;
} GfAudio;

static uint64_t gf_audio_now_ms(void)
{
	struct timespec ts;
	clock_gettime(CLOCK_MONOTONIC, &ts);
	return (uint64_t)ts.tv_sec * 1000 + (uint64_t)ts.tv_nsec / 1000000;
}

/** (AAudio's own thread: a stream may not be closed here, only noted) */
static void gf_audio_error_cb(AAudioStream *stream, void *user, aaudio_result_t error)
{
	atomic_store(&((GfAudio *)user)->lost, true);
}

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

/** With stream_mutex held. */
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
	pthread_mutex_init(&a->stream_mutex, NULL);
	return a;
}

void android_chiaki_audio_output_free(void *audio_output)
{
	GfAudio *a = audio_output;
	if(!a)
		return;
	gf_audio_close(a);
	pthread_mutex_destroy(&a->mutex);
	pthread_mutex_destroy(&a->stream_mutex);
	free(a->ring);
	free(a);
}

/** A stream for the sound's settings on whatever the phone plays on now. With stream_mutex held. */
static void gf_audio_open(GfAudio *a)
{
	a->opened_ms = gf_audio_now_ms();
	atomic_store(&a->lost, false);
	AAudioStreamBuilder *b = NULL;
	if(AAudio_createStreamBuilder(&b) != AAUDIO_OK)
	{
		CHIAKI_LOGE(a->log, "Gamefa audio: no AAudio builder");
		return;
	}
	AAudioStreamBuilder_setFormat(b, AAUDIO_FORMAT_PCM_I16);
	AAudioStreamBuilder_setChannelCount(b, (int32_t)a->channels);
	AAudioStreamBuilder_setSampleRate(b, (int32_t)a->rate);
	AAudioStreamBuilder_setPerformanceMode(b, AAUDIO_PERFORMANCE_MODE_LOW_LATENCY);
	AAudioStreamBuilder_setSharingMode(b, AAUDIO_SHARING_MODE_SHARED);
	AAudioStreamBuilder_setDataCallback(b, gf_audio_cb, a);
	AAudioStreamBuilder_setErrorCallback(b, gf_audio_error_cb, a);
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
	{
		CHIAKI_LOGE(a->log, "Gamefa audio: start failed: %s", AAudio_convertResultToText(r));
		gf_audio_close(a);
	}
	else
		CHIAKI_LOGI(a->log, "Gamefa audio: playing %u ch at %u Hz", a->channels, a->rate);
}

void android_chiaki_audio_output_settings(uint32_t channels, uint32_t rate, void *audio_output)
{
	GfAudio *a = audio_output;
	if(!a || !channels || !rate)
		return;
	pthread_mutex_lock(&a->stream_mutex);
	gf_audio_close(a);
	pthread_mutex_lock(&a->mutex);
	free(a->ring);
	a->channels = channels;
	a->rate = rate;
	a->cap = (size_t)rate * channels / 2; // half a second of room
	a->keep = (size_t)rate * channels * 120 / 1000;
	a->ring = calloc(a->cap, sizeof(int16_t));
	a->head = a->count = 0;
	bool ok = a->ring != NULL;
	pthread_mutex_unlock(&a->mutex);
	if(ok)
		gf_audio_open(a);
	pthread_mutex_unlock(&a->stream_mutex);
}

/**
 * 0.6.7 (support #1123: "the sound goes off when I plug headphones in"): Android ends the stream whenever the sound
 * moves to another device, and it never comes back by itself: opened again, there.
 */
static void gf_audio_keep_open(GfAudio *a)
{
	pthread_mutex_lock(&a->stream_mutex);
	bool gone = !a->stream || atomic_load(&a->lost)
		|| AAudioStream_getState(a->stream) == AAUDIO_STREAM_STATE_DISCONNECTED;
	if(gone && a->channels && gf_audio_now_ms() - a->opened_ms >= REOPEN_INTERVAL_MS)
	{
		CHIAKI_LOGI(a->log, "Gamefa audio: the sound moved to another device: opening it again");
		gf_audio_close(a);
		gf_audio_open(a);
	}
	pthread_mutex_unlock(&a->stream_mutex);
}

void android_chiaki_audio_output_frame(int16_t *buf, size_t samples_count, void *audio_output)
{
	GfAudio *a = audio_output;
	if(!a || !samples_count)
		return;
	gf_audio_keep_open(a);
	gf_clip_frame(buf, samples_count, a->channels, a->rate);
	pthread_mutex_lock(&a->mutex);
	if(!a->ring)
	{
		pthread_mutex_unlock(&a->mutex);
		return;
	}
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
