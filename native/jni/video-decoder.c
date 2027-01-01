// SPDX-License-Identifier: LicenseRef-AGPL-3.0-only-OpenSSL

#include "video-decoder.h"
#include "tv-pass.h"

#include <jni.h>

#include <media/NdkMediaCodec.h>
#include <media/NdkMediaFormat.h>
#include <android/native_window_jni.h>

#include <chiaki/session.h>
#include <chiaki/time.h>

#include <dlfcn.h>
#include <stdio.h>
#include <string.h>
#include <time.h>

#define INPUT_BUFFER_TIMEOUT_MS 10
// (fast recovery: a keyframe asked for at most this often; the PS5 sends it within a few frames)
#define IDR_REQUEST_INTERVAL_MS 250
// how long the output thread waits for a picture before it looks whether it should end
#define OUTPUT_WAIT_US 50000
// this many failures in a row mean the codec is gone (one alone can be a surface just swapped)
#define OUTPUT_FAILURES 8
// a codec that died is started again at most this often
#define RESTART_INTERVAL_MS 2000

#define STAT_ADD(decoder, field, n) __atomic_fetch_add(&(decoder)->stats.field, (uint64_t)(n), __ATOMIC_RELAXED)

static void *android_chiaki_video_decoder_output_thread_func(void *user);

ChiakiErrorCode android_chiaki_video_decoder_init(AndroidChiakiVideoDecoder *decoder, ChiakiLog *log, int32_t target_width, int32_t target_height, ChiakiCodec codec)
{
	decoder->log = log;
	decoder->codec = NULL;
	decoder->window = NULL;
	decoder->failed = false;
	decoder->restart_ms = 0;
	decoder->header_size = 0;
	decoder->timestamp_cur = 0;
	decoder->target_width = target_width;
	decoder->target_height = target_height;
	decoder->target_codec = codec;
	decoder->shutdown_output = false;
	decoder->software = false;
	decoder->low_latency = false;
	decoder->fast_recovery = false;
	decoder->session = NULL;
	decoder->idr_last_ms = 0;
	decoder->name[0] = '\0';
	memset(&decoder->stats, 0, sizeof(decoder->stats));
	memset(decoder->queued_ns, 0, sizeof(decoder->queued_ns));
	return chiaki_mutex_init(&decoder->codec_mutex, false);
}

/**
 * Stops the codec. With codec_mutex held (the output thread never takes it). gamefa 0.6.6 (crashes "Exit: reason=5" in
 * MediaCodec, RefBase::incStrong and a destroyed mutex): the output thread ends first, always, and only then is the codec
 * stopped and deleted; before, when the codec had no free input buffer, it was deleted while the thread still used it.
 */
static void kill_decoder(AndroidChiakiVideoDecoder *decoder)
{
	__atomic_store_n(&decoder->shutdown_output, true, __ATOMIC_RELEASE);
	chiaki_thread_join(&decoder->output_thread, NULL); // (it looks at the flag every OUTPUT_WAIT_US)
	AMediaCodec_stop(decoder->codec);
	AMediaCodec_delete(decoder->codec);
	decoder->codec = NULL;
	__atomic_store_n(&decoder->shutdown_output, false, __ATOMIC_RELEASE);
}

static void release_window(AndroidChiakiVideoDecoder *decoder)
{
	if(decoder->window)
		ANativeWindow_release(decoder->window);
	decoder->window = NULL;
}

void android_chiaki_video_decoder_fini(AndroidChiakiVideoDecoder *decoder)
{
	chiaki_mutex_lock(&decoder->codec_mutex);
	if(decoder->codec)
		kill_decoder(decoder);
	release_window(decoder);
	chiaki_mutex_unlock(&decoder->codec_mutex);
	chiaki_mutex_fini(&decoder->codec_mutex);
}

static uint64_t now_ns(void)
{
	struct timespec ts;
	clock_gettime(CLOCK_MONOTONIC, &ts);
	return (uint64_t)ts.tv_sec * 1000000000ull + (uint64_t)ts.tv_nsec;
}

/** The codec's own name (Android 9+'s AMediaCodec_getName, looked up: the library is built for Android 8). */
static void codec_name(AndroidChiakiVideoDecoder *decoder, const char *fallback)
{
	typedef media_status_t (*get_name_fn)(AMediaCodec *, char **);
	typedef void (*release_name_fn)(AMediaCodec *, char *);
	get_name_fn get_name = (get_name_fn)dlsym(RTLD_DEFAULT, "AMediaCodec_getName");
	release_name_fn release_name = (release_name_fn)dlsym(RTLD_DEFAULT, "AMediaCodec_releaseName");
	char *name = NULL;
	if(get_name && get_name(decoder->codec, &name) == AMEDIA_OK && name)
	{
		snprintf(decoder->name, sizeof(decoder->name), "%s", name);
		if(release_name)
			release_name(decoder->codec, name);
		return;
	}
	snprintf(decoder->name, sizeof(decoder->name), "%s", fallback);
}

/** MediaCodec's own software decoder for the codec (Codec2's, else the older OMX one), or NULL. */
static AMediaCodec *create_software_codec(AndroidChiakiVideoDecoder *decoder, bool h265)
{
	static const char *const avc[] = { "c2.android.avc.decoder", "OMX.google.h264.decoder" };
	static const char *const hevc[] = { "c2.android.hevc.decoder", "OMX.google.hevc.decoder" };
	const char *const *names = h265 ? hevc : avc;
	for(size_t i = 0; i < 2; i++)
	{
		AMediaCodec *codec = AMediaCodec_createCodecByName(names[i]);
		if(codec)
		{
			CHIAKI_LOGI(decoder->log, "Software decoder %s", names[i]);
			return codec;
		}
	}
	CHIAKI_LOGW(decoder->log, "No software decoder for %s on this phone: the default decoder instead", h265 ? "H.265" : "H.264");
	return NULL;
}

static AMediaFormat *decoder_format(AndroidChiakiVideoDecoder *decoder, const char *mime, bool low_latency)
{
	AMediaFormat *format = AMediaFormat_new();
	AMediaFormat_setString(format, AMEDIAFORMAT_KEY_MIME, mime);
	AMediaFormat_setInt32(format, AMEDIAFORMAT_KEY_WIDTH, decoder->target_width);
	AMediaFormat_setInt32(format, AMEDIAFORMAT_KEY_HEIGHT, decoder->target_height);
	if(low_latency)
	{
		// Android 11's KEY_LOW_LATENCY, then the vendors' own keys (as Moonlight sets them); a decoder
		// ignores the keys it doesn't know. (Strings: the NDK's key constants are newer than Android 8.)
		AMediaFormat_setInt32(format, "low-latency", 1);
		AMediaFormat_setInt32(format, "vendor.qti-ext-dec-low-latency.enable", 1); // Qualcomm
		AMediaFormat_setInt32(format, "vendor.qti-ext-dec-picture-order.enable", 1);
		AMediaFormat_setInt32(format, "vendor.rtc-ext-dec-low-latency.enable", 1); // Samsung Exynos
		AMediaFormat_setInt32(format, "vendor.low-latency.enable", 1); // MediaTek
		AMediaFormat_setInt32(format, "vendor.hisi-ext-low-latency-video-dec.video-scene-for-low-latency-req", 1); // HiSilicon
		AMediaFormat_setInt32(format, "vendor.hisi-ext-low-latency-video-dec.video-scene-for-low-latency-rdy", -1);
		AMediaFormat_setInt32(format, "priority", 0); // realtime
	}
	return format;
}

/** The codec for the stream on decoder->window, with its output thread. With codec_mutex held; false: no codec. */
static bool start_codec(AndroidChiakiVideoDecoder *decoder)
{
	bool h265 = chiaki_codec_is_h265(decoder->target_codec);
	const char *mime = h265 ? "video/hevc" : "video/avc";
	CHIAKI_LOGI(decoder->log, "Initializing decoder with mime %s", mime);

	decoder->codec = decoder->software ? create_software_codec(decoder, h265) : NULL;
	bool software = decoder->codec != NULL;
	if(!decoder->codec)
		decoder->codec = AMediaCodec_createDecoderByType(mime);
	if(!decoder->codec)
	{
		CHIAKI_LOGE(decoder->log, "Failed to create AMediaCodec for mime type %s", mime);
		return false;
	}

	bool low_latency = decoder->low_latency && !software;
	AMediaFormat *format = decoder_format(decoder, mime, low_latency);
	media_status_t r = AMediaCodec_configure(decoder->codec, format, decoder->window, NULL, 0);
	AMediaFormat_delete(format);
	if(r != AMEDIA_OK && low_latency)
	{
		// (a decoder that refuses the low-latency keys: as without them)
		CHIAKI_LOGW(decoder->log, "AMediaCodec_configure() with the low-latency keys failed: %d, trying without", (int)r);
		low_latency = false;
		format = decoder_format(decoder, mime, false);
		r = AMediaCodec_configure(decoder->codec, format, decoder->window, NULL, 0);
		AMediaFormat_delete(format);
	}
	if(r != AMEDIA_OK)
	{
		CHIAKI_LOGE(decoder->log, "AMediaCodec_configure() failed: %d", (int)r);
		goto error_codec;
	}

	r = AMediaCodec_start(decoder->codec);
	if(r != AMEDIA_OK)
	{
		CHIAKI_LOGE(decoder->log, "AMediaCodec_start() failed: %d", (int)r);
		goto error_codec;
	}
	codec_name(decoder, mime);
	CHIAKI_LOGI(decoder->log, "Decoder %s%s", decoder->name, low_latency ? " (low latency)" : "");

	ChiakiErrorCode err = chiaki_thread_create(&decoder->output_thread, android_chiaki_video_decoder_output_thread_func, decoder);
	if(err != CHIAKI_ERR_SUCCESS)
	{
		CHIAKI_LOGE(decoder->log, "Failed to create output thread for AMediaCodec");
		goto error_codec;
	}

	__atomic_store_n(&decoder->failed, false, __ATOMIC_RELEASE);
	return true;

error_codec:
	AMediaCodec_delete(decoder->codec);
	decoder->codec = NULL;
	return false;
}

void android_chiaki_video_decoder_set_surface(AndroidChiakiVideoDecoder *decoder, JNIEnv *env, jobject surface)
{
	chiaki_mutex_lock(&decoder->codec_mutex);

	if(!surface)
	{
		if(decoder->codec)
		{
			kill_decoder(decoder);
			CHIAKI_LOGI(decoder->log, "Decoder shut down after surface was removed");
		}
		release_window(decoder);
		goto beach;
	}

	if(decoder->codec)
	{
		CHIAKI_LOGI(decoder->log, "Video decoder already initialized, swapping surface");
		ANativeWindow *new_window = ANativeWindow_fromSurface(env, surface);
		AMediaCodec_setOutputSurface(decoder->codec, new_window);
		release_window(decoder);
		decoder->window = new_window;
		goto beach;
	}

	release_window(decoder);
	decoder->window = ANativeWindow_fromSurface(env, surface);
	if(!start_codec(decoder))
		release_window(decoder);

beach:
	chiaki_mutex_unlock(&decoder->codec_mutex);
}

/** Fast recovery: a keyframe from the PS5 at once (not more often than IDR_REQUEST_INTERVAL_MS). On chiaki's video thread. */
static void request_keyframe(AndroidChiakiVideoDecoder *decoder, const char *why)
{
	if(!decoder->fast_recovery || !decoder->session)
		return;
	uint64_t now = chiaki_time_now_monotonic_ms();
	if(decoder->idr_last_ms && now - decoder->idr_last_ms < IDR_REQUEST_INTERVAL_MS)
		return;
	decoder->idr_last_ms = now;
	ChiakiErrorCode err = chiaki_session_request_idr(decoder->session);
	if(err == CHIAKI_ERR_SUCCESS)
	{
		STAT_ADD(decoder, idr_requests, 1);
		CHIAKI_LOGI(decoder->log, "Fast recovery: keyframe requested (%s)", why);
	}
	else
		CHIAKI_LOGW(decoder->log, "Fast recovery: the keyframe request failed: %s", chiaki_error_string(err));
}

/** Keeps the stream's parameter sets (chiaki gives them as a sample of their own, before the first frame). */
static void keep_header(AndroidChiakiVideoDecoder *decoder, const uint8_t *buf, size_t size)
{
	if(size < 5 || size > sizeof(decoder->header) || buf[0] || buf[1])
		return;
	size_t at = buf[2] == 1 ? 3 : (buf[2] == 0 && buf[3] == 1 ? 4 : 0);
	if(!at || at >= size)
		return;
	bool sets = chiaki_codec_is_h265(decoder->target_codec)
		? ((buf[at] >> 1) & 0x3f) >= 32 && ((buf[at] >> 1) & 0x3f) <= 34 // VPS, SPS, PPS
		: (buf[at] & 0x1f) == 7; // SPS (with the PPS after it)
	if(!sets)
		return;
	memcpy(decoder->header, buf, size);
	decoder->header_size = size;
}

/** One sample into the codec, in as many buffers as it needs. With codec_mutex held. */
static bool queue_sample(AndroidChiakiVideoDecoder *decoder, const uint8_t *buf, size_t buf_size)
{
	while(buf_size > 0)
	{
		ssize_t codec_buf_index = AMediaCodec_dequeueInputBuffer(decoder->codec, INPUT_BUFFER_TIMEOUT_MS * 1000);
		if(codec_buf_index < 0)
		{
			CHIAKI_LOGE(decoder->log, "Failed to get input buffer");
			if(codec_buf_index != AMEDIACODEC_INFO_TRY_AGAIN_LATER)
				__atomic_store_n(&decoder->failed, true, __ATOMIC_RELEASE);
			return false;
		}

		size_t codec_buf_size = 0;
		uint8_t *codec_buf = AMediaCodec_getInputBuffer(decoder->codec, (size_t)codec_buf_index, &codec_buf_size);
		// gamefa 0.6.6 (crash "Exit: reason=5", memcpy to a null pointer, 14 players in two days): no buffer behind the
		// index: Android took the codec from us (another app's video, the screen off) or it failed
		if(!codec_buf || !codec_buf_size)
		{
			CHIAKI_LOGE(decoder->log, "The decoder has no input buffer: it is gone");
			__atomic_store_n(&decoder->failed, true, __ATOMIC_RELEASE);
			return false;
		}
		size_t codec_sample_size = buf_size > codec_buf_size ? codec_buf_size : buf_size;
		memcpy(codec_buf, buf, codec_sample_size);
		uint64_t ts = decoder->timestamp_cur++;
		__atomic_store_n(&decoder->queued_ns[ts % VIDEO_DECODER_QUEUED_RING], now_ns(), __ATOMIC_RELAXED);
		media_status_t r = AMediaCodec_queueInputBuffer(decoder->codec, (size_t)codec_buf_index, 0, codec_sample_size, ts, 0); // timestamp just raised by 1 for maximum realtime
		if(r != AMEDIA_OK)
		{
			CHIAKI_LOGE(decoder->log, "AMediaCodec_queueInputBuffer() failed: %d", (int)r);
			STAT_ADD(decoder, bad, 1);
		}
		buf += codec_sample_size;
		buf_size -= codec_sample_size;
	}
	return true;
}

/** The codec that died, started again on the same surface (its parameter sets first). With codec_mutex held. */
static bool restart_codec(AndroidChiakiVideoDecoder *decoder)
{
	uint64_t now = chiaki_time_now_monotonic_ms();
	if(!decoder->window || (decoder->restart_ms && now - decoder->restart_ms < RESTART_INTERVAL_MS))
		return false;
	decoder->restart_ms = now;
	CHIAKI_LOGW(decoder->log, "The video decoder stopped working: starting it again");
	if(decoder->codec)
		kill_decoder(decoder);
	if(!start_codec(decoder))
		return false;
	if(decoder->header_size)
		queue_sample(decoder, decoder->header, decoder->header_size);
	return true;
}

bool android_chiaki_video_decoder_video_sample(uint8_t *buf, size_t buf_size, int32_t frames_lost, bool frame_recovered, void *user)
{
	bool r = true;
	bool restarted = false;
	AndroidChiakiVideoDecoder *decoder = user;
	STAT_ADD(decoder, samples, 1);
	STAT_ADD(decoder, bytes, buf_size);
	if(frames_lost > 0)
	{
		STAT_ADD(decoder, frames_lost, frames_lost);
		request_keyframe(decoder, frame_recovered ? "frames lost, reference replaced" : "frames lost");
	}
	// Gamefa: a TV's browser that shows the game from here (VIDAA): what comes goes on to it too; it can begin only with a whole picture
	if(tv_pass_picture(buf, buf_size) && decoder->session)
	{
		decoder->idr_last_ms = chiaki_time_now_monotonic_ms();
		if(chiaki_session_request_idr(decoder->session) == CHIAKI_ERR_SUCCESS)
			STAT_ADD(decoder, idr_requests, 1);
	}
	chiaki_mutex_lock(&decoder->codec_mutex);
	keep_header(decoder, buf, buf_size);

	if(__atomic_load_n(&decoder->failed, __ATOMIC_ACQUIRE))
	{
		restarted = restart_codec(decoder);
		if(!restarted)
		{
			STAT_ADD(decoder, bad, 1);
			r = false;
			goto beach;
		}
	}

	if(!decoder->codec)
	{
		CHIAKI_LOGE(decoder->log, "Received video data, but decoder is not initialized!");
		goto beach;
	}

	if(!queue_sample(decoder, buf, buf_size))
	{
		STAT_ADD(decoder, bad, 1);
		r = false;
	}

beach:
	chiaki_mutex_unlock(&decoder->codec_mutex);
	// (a new codec shows nothing until a keyframe: asked for whatever the fast recovery setting says)
	if(restarted && decoder->session)
	{
		decoder->idr_last_ms = chiaki_time_now_monotonic_ms();
		if(chiaki_session_request_idr(decoder->session) == CHIAKI_ERR_SUCCESS)
			STAT_ADD(decoder, idr_requests, 1);
	}
	// (a frame the decoder couldn't take: what follows can't be decoded right until a keyframe)
	else if(!r)
		request_keyframe(decoder, "a frame the decoder couldn't take");
	return r;
}

void android_chiaki_video_decoder_get_stats(AndroidChiakiVideoDecoder *decoder, AndroidChiakiVideoStats *out)
{
	out->samples = __atomic_load_n(&decoder->stats.samples, __ATOMIC_RELAXED);
	out->bytes = __atomic_load_n(&decoder->stats.bytes, __ATOMIC_RELAXED);
	out->frames_lost = __atomic_load_n(&decoder->stats.frames_lost, __ATOMIC_RELAXED);
	out->bad = __atomic_load_n(&decoder->stats.bad, __ATOMIC_RELAXED);
	out->decoded = __atomic_load_n(&decoder->stats.decoded, __ATOMIC_RELAXED);
	out->decode_us = __atomic_load_n(&decoder->stats.decode_us, __ATOMIC_RELAXED);
	out->decode_count = __atomic_load_n(&decoder->stats.decode_count, __ATOMIC_RELAXED);
	out->idr_requests = __atomic_load_n(&decoder->stats.idr_requests, __ATOMIC_RELAXED);
}

static void *android_chiaki_video_decoder_output_thread_func(void *user)
{
	AndroidChiakiVideoDecoder *decoder = user;
	int failures = 0; // in a row

	while(!__atomic_load_n(&decoder->shutdown_output, __ATOMIC_ACQUIRE))
	{
		AMediaCodecBufferInfo info;
		ssize_t status = AMediaCodec_dequeueOutputBuffer(decoder->codec, &info, OUTPUT_WAIT_US);
		if(status >= 0)
		{
			if(info.size != 0)
			{
				STAT_ADD(decoder, decoded, 1);
				uint64_t queued = __atomic_load_n(&decoder->queued_ns[(uint64_t)info.presentationTimeUs % VIDEO_DECODER_QUEUED_RING], __ATOMIC_RELAXED);
				uint64_t now = now_ns();
				// (a stamp already overwritten by a newer sample's is left out: it was over 60 frames late)
				if(queued && now > queued && now - queued < 2000000000ull)
				{
					STAT_ADD(decoder, decode_us, (now - queued) / 1000);
					STAT_ADD(decoder, decode_count, 1);
				}
			}
			if(AMediaCodec_releaseOutputBuffer(decoder->codec, (size_t)status, info.size != 0) == AMEDIA_OK)
				failures = 0;
			else
				failures++;
			if(info.flags & AMEDIACODEC_BUFFER_FLAG_END_OF_STREAM)
			{
				CHIAKI_LOGI(decoder->log, "AMediaCodec reported EOS");
				break;
			}
		}
		else if(status != AMEDIACODEC_INFO_TRY_AGAIN_LATER && status != AMEDIACODEC_INFO_OUTPUT_FORMAT_CHANGED && status != AMEDIACODEC_INFO_OUTPUT_BUFFERS_CHANGED)
			failures++;
		// gamefa 0.6.6: a codec Android took ("Released state") answers at once with an error, forever: this thread span on
		// it and filled the log, and the picture never came back
		if(failures >= OUTPUT_FAILURES)
		{
			CHIAKI_LOGE(decoder->log, "The video decoder gives only errors (%d): it is gone", (int)status);
			__atomic_store_n(&decoder->failed, true, __ATOMIC_RELEASE);
			break;
		}
	}

	CHIAKI_LOGI(decoder->log, "Video Decoder Output Thread exiting");

	return NULL;
}
