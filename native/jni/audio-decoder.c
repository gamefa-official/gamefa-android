// SPDX-License-Identifier: LicenseRef-AGPL-3.0-only-OpenSSL

#include "audio-decoder.h"
#include "tv-pass.h"

#include <jni.h>

#include <media/NdkMediaCodec.h>
#include <media/NdkMediaFormat.h>

#include <chiaki/time.h>

#include <string.h>

#define INPUT_BUFFER_TIMEOUT_MS 10
// (gamefa 0.6.6, as the video decoder's)
#define OUTPUT_WAIT_US 50000
#define OUTPUT_FAILURES 8
#define RESTART_INTERVAL_MS 2000

static void *android_chiaki_audio_decoder_output_thread_func(void *user);
static void android_chiaki_audio_decoder_header(ChiakiAudioHeader *header, void *user);
static void android_chiaki_audio_decoder_frame(uint8_t *buf, size_t buf_size, void *user);
static void sink_header(ChiakiAudioHeader *header, void *user);
static void sink_frame(uint8_t *buf, size_t buf_size, void *user);

ChiakiErrorCode android_chiaki_audio_decoder_init(AndroidChiakiAudioDecoder *decoder, ChiakiLog *log)
{
	decoder->log = log;
	memset(&decoder->audio_header, 0, sizeof(decoder->audio_header));
	decoder->codec = NULL;
	decoder->timestamp_cur = 0;
	decoder->shutdown_output = false;
	decoder->failed = false;
	decoder->restart_ms = 0;

	decoder->cb_user = NULL;
	decoder->settings_cb = NULL;
	decoder->frame_cb = NULL;

	return chiaki_mutex_init(&decoder->codec_mutex, true);
}

/**
 * gamefa 0.6.6: the output thread ends first, then the codec goes (as the video decoder's). A codec that had failed never
 * gave its end-of-stream, so waiting for it here never ended.
 */
void android_chiaki_audio_decoder_shutdown_codec(AndroidChiakiAudioDecoder *decoder)
{
	chiaki_mutex_lock(&decoder->codec_mutex);
	__atomic_store_n(&decoder->shutdown_output, true, __ATOMIC_RELEASE);
	chiaki_thread_join(&decoder->output_thread, NULL); // (it never takes codec_mutex, and looks at the flag every OUTPUT_WAIT_US)
	AMediaCodec_stop(decoder->codec);
	AMediaCodec_delete(decoder->codec);
	decoder->codec = NULL;
	__atomic_store_n(&decoder->shutdown_output, false, __ATOMIC_RELEASE);
	chiaki_mutex_unlock(&decoder->codec_mutex);
}

void android_chiaki_audio_decoder_fini(AndroidChiakiAudioDecoder *decoder)
{
	if(decoder->codec)
		android_chiaki_audio_decoder_shutdown_codec(decoder);
	chiaki_mutex_fini(&decoder->codec_mutex);
}

void android_chiaki_audio_decoder_get_sink(AndroidChiakiAudioDecoder *decoder, ChiakiAudioSink *sink)
{
	sink->user = decoder;
	sink->header_cb = sink_header;
	sink->frame_cb = sink_frame;
}

// Gamefa: a TV's browser that shows the game from here (VIDAA) plays its sound as well; the phone is silent meanwhile
static void sink_header(ChiakiAudioHeader *header, void *user)
{
	tv_pass_sound_is(header->channels, header->rate, header->frame_size);
	android_chiaki_audio_decoder_header(header, user);
}

static void sink_frame(uint8_t *buf, size_t buf_size, void *user)
{
	if(!tv_pass_sound(buf, buf_size))
		android_chiaki_audio_decoder_frame(buf, buf_size, user);
}

static void *android_chiaki_audio_decoder_output_thread_func(void *user)
{
	AndroidChiakiAudioDecoder *decoder = user;
	int failures = 0; // in a row

	while(!__atomic_load_n(&decoder->shutdown_output, __ATOMIC_ACQUIRE))
	{
		AMediaCodecBufferInfo info;
		ssize_t codec_buf_index = AMediaCodec_dequeueOutputBuffer(decoder->codec, &info, OUTPUT_WAIT_US);
		if(codec_buf_index >= 0)
		{
			if(decoder->frame_cb)
			{
				size_t codec_buf_size = 0;
				uint8_t *codec_buf = AMediaCodec_getOutputBuffer(decoder->codec, (size_t)codec_buf_index, &codec_buf_size);
				size_t samples_count = info.size / sizeof(int16_t);
				//CHIAKI_LOGD(decoder->log, "Got %llu samples => %f ms of audio", (unsigned long long)samples_count, 1000.0f * (float)(samples_count / 2) / (float)decoder->audio_header.rate);
				if(codec_buf && info.size > 0 && (size_t)info.offset + (size_t)info.size <= codec_buf_size)
					decoder->frame_cb((int16_t *)(codec_buf + info.offset), samples_count, decoder->cb_user);
			}
			if(AMediaCodec_releaseOutputBuffer(decoder->codec, (size_t)codec_buf_index, false) == AMEDIA_OK)
				failures = 0;
			else
				failures++;
			if(info.flags & AMEDIACODEC_BUFFER_FLAG_END_OF_STREAM)
			{
				CHIAKI_LOGI(decoder->log, "AMediaCodec for Audio Decoder reported EOS");
				break;
			}
		}
		else if(codec_buf_index != AMEDIACODEC_INFO_TRY_AGAIN_LATER && codec_buf_index != AMEDIACODEC_INFO_OUTPUT_FORMAT_CHANGED && codec_buf_index != AMEDIACODEC_INFO_OUTPUT_BUFFERS_CHANGED)
			failures++;
		if(failures >= OUTPUT_FAILURES)
		{
			CHIAKI_LOGE(decoder->log, "The audio decoder gives only errors: it is gone");
			__atomic_store_n(&decoder->failed, true, __ATOMIC_RELEASE);
			break;
		}
	}

	CHIAKI_LOGI(decoder->log, "Audio Decoder Output Thread exiting");

	return NULL;
}

static void android_chiaki_audio_decoder_header(ChiakiAudioHeader *header, void *user)
{
	AndroidChiakiAudioDecoder *decoder = user;
	chiaki_mutex_lock(&decoder->codec_mutex);
	if(header != &decoder->audio_header)
		memcpy(&decoder->audio_header, header, sizeof(decoder->audio_header));
	__atomic_store_n(&decoder->failed, false, __ATOMIC_RELEASE);

	if(decoder->codec)
	{
		CHIAKI_LOGI(decoder->log, "Audio decoder already initialized, shutting down the old one");
		android_chiaki_audio_decoder_shutdown_codec(decoder);
	}

	const char *mime = "audio/opus";
	decoder->codec = AMediaCodec_createDecoderByType(mime);
	if(!decoder->codec)
	{
		CHIAKI_LOGE(decoder->log, "Failed to create AMediaCodec for mime type %s", mime);
		goto beach;
	}

	AMediaFormat *format = AMediaFormat_new();
	AMediaFormat_setString(format, AMEDIAFORMAT_KEY_MIME, mime);
	AMediaFormat_setInt32(format, AMEDIAFORMAT_KEY_CHANNEL_COUNT, header->channels);
	AMediaFormat_setInt32(format, AMEDIAFORMAT_KEY_SAMPLE_RATE, header->rate);
	// AMediaFormat_setInt32(format, AMEDIAFORMAT_KEY_PCM_ENCODING)

	AMediaCodec_configure(decoder->codec, format, NULL, NULL, 0); // TODO: check result
	AMediaCodec_start(decoder->codec); // TODO: check result

	AMediaFormat_delete(format);

	ChiakiErrorCode err = chiaki_thread_create(&decoder->output_thread, android_chiaki_audio_decoder_output_thread_func, decoder);
	if(err != CHIAKI_ERR_SUCCESS)
	{
		CHIAKI_LOGE(decoder->log, "Failed to create output thread for AMediaCodec");
		AMediaCodec_delete(decoder->codec);
		decoder->codec = NULL;
		goto beach;
	}

	uint8_t opus_id_head[0x13];
	memcpy(opus_id_head, "OpusHead", 8);
	opus_id_head[0x8] = 1; // version
	opus_id_head[0x9] = header->channels;
	uint16_t pre_skip = 3840;
	opus_id_head[0xa] = (uint8_t)(pre_skip & 0xff);
	opus_id_head[0xb] = (uint8_t)(pre_skip >> 8);
	opus_id_head[0xc] = (uint8_t)(header->rate & 0xff);
	opus_id_head[0xd] = (uint8_t)((header->rate >> 0x8) & 0xff);
	opus_id_head[0xe] = (uint8_t)((header->rate >> 0x10) & 0xff);
	opus_id_head[0xf] = (uint8_t)(header->rate >> 0x18);
	uint16_t output_gain = 0;
	opus_id_head[0x10] = (uint8_t)(output_gain & 0xff);
	opus_id_head[0x11] = (uint8_t)(output_gain >> 8);
	opus_id_head[0x12] = 0; // channel map
	//AMediaFormat_setBuffer(format, AMEDIAFORMAT_KEY_CSD_0, opus_id_head, sizeof(opus_id_head));
	android_chiaki_audio_decoder_frame(opus_id_head, sizeof(opus_id_head), decoder);

	uint64_t pre_skip_ns = 0;
	uint8_t csd1[8] = { (uint8_t)(pre_skip_ns & 0xff), (uint8_t)((pre_skip_ns >> 0x8) & 0xff), (uint8_t)((pre_skip_ns >> 0x10) & 0xff), (uint8_t)((pre_skip_ns >> 0x18) & 0xff),
						(uint8_t)((pre_skip_ns >> 0x20) & 0xff), (uint8_t)((pre_skip_ns >> 0x28) & 0xff), (uint8_t)((pre_skip_ns >> 0x30) & 0xff), (uint8_t)(pre_skip_ns >> 0x38)};
	android_chiaki_audio_decoder_frame(csd1, sizeof(csd1), decoder);

	uint64_t pre_roll_ns = 0;
	uint8_t csd2[8] = { (uint8_t)(pre_roll_ns & 0xff), (uint8_t)((pre_roll_ns >> 0x8) & 0xff), (uint8_t)((pre_roll_ns >> 0x10) & 0xff), (uint8_t)((pre_roll_ns >> 0x18) & 0xff),
						(uint8_t)((pre_roll_ns >> 0x20) & 0xff), (uint8_t)((pre_roll_ns >> 0x28) & 0xff), (uint8_t)((pre_roll_ns >> 0x30) & 0xff), (uint8_t)(pre_roll_ns >> 0x38)};
	android_chiaki_audio_decoder_frame(csd2, sizeof(csd2), decoder);

	if(decoder->settings_cb)
		decoder->settings_cb(header->channels, header->rate, decoder->cb_user);

beach:
	chiaki_mutex_unlock(&decoder->codec_mutex);
}

static void android_chiaki_audio_decoder_frame(uint8_t *buf, size_t buf_size, void *user)
{
	AndroidChiakiAudioDecoder *decoder = user;
	chiaki_mutex_lock(&decoder->codec_mutex);

	if(__atomic_load_n(&decoder->failed, __ATOMIC_ACQUIRE))
	{
		uint64_t now = chiaki_time_now_monotonic_ms();
		if(decoder->restart_ms && now - decoder->restart_ms < RESTART_INTERVAL_MS)
			goto beach;
		decoder->restart_ms = now;
		CHIAKI_LOGW(decoder->log, "The audio decoder stopped working: starting it again");
		android_chiaki_audio_decoder_header(&decoder->audio_header, decoder); // (clears `failed`; the mutex is recursive)
		if(__atomic_load_n(&decoder->failed, __ATOMIC_ACQUIRE))
			goto beach;
	}

	if(!decoder->codec)
	{
		CHIAKI_LOGE(decoder->log, "Received audio data, but decoder is not initialized!");
		goto beach;
	}

	while(buf_size > 0)
	{
		ssize_t codec_buf_index = AMediaCodec_dequeueInputBuffer(decoder->codec, INPUT_BUFFER_TIMEOUT_MS * 1000);
		if(codec_buf_index < 0)
		{
			CHIAKI_LOGE(decoder->log, "Failed to get input audio buffer");
			if(codec_buf_index != AMEDIACODEC_INFO_TRY_AGAIN_LATER)
				__atomic_store_n(&decoder->failed, true, __ATOMIC_RELEASE);
			goto beach; // (was: return, with the mutex still held)
		}

		size_t codec_buf_size = 0;
		uint8_t *codec_buf = AMediaCodec_getInputBuffer(decoder->codec, (size_t)codec_buf_index, &codec_buf_size);
		// gamefa 0.6.6 (crash "Exit: reason=5", memcpy to a null pointer): the codec was taken from us, or failed
		if(!codec_buf || !codec_buf_size)
		{
			CHIAKI_LOGE(decoder->log, "The audio decoder has no input buffer: it is gone");
			__atomic_store_n(&decoder->failed, true, __ATOMIC_RELEASE);
			goto beach;
		}
		size_t codec_sample_size = buf_size;
		if(codec_sample_size > codec_buf_size)
		{
			CHIAKI_LOGD(decoder->log, "Sample is bigger than audio buffer, splitting");
			codec_sample_size = codec_buf_size;
		}
		memcpy(codec_buf, buf, codec_sample_size);
		AMediaCodec_queueInputBuffer(decoder->codec, (size_t)codec_buf_index, 0, codec_sample_size, decoder->timestamp_cur++, 0); // timestamp just raised by 1 for maximum realtime
		buf += codec_sample_size;
		buf_size -= codec_sample_size;
	}

beach:
	chiaki_mutex_unlock(&decoder->codec_mutex);
}