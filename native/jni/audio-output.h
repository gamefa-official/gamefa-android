// SPDX-License-Identifier: LicenseRef-AGPL-3.0-only-OpenSSL
// Gamefa 0.5.3 (#180 #183 #194 #203 #250, 2026-12-05: "the game's sound goes off on the TV"): the PS5 sends its sound
// to the Remote Play device while one is connected and the TV goes quiet; so the phone plays it. AAudio (API 26, the
// app's minimum), not chiaki-ng's Oboe: the same interface as chiaki-ng's audio-output.h.

#ifndef CHIAKI_JNI_AUDIO_OUTPUT_H
#define CHIAKI_JNI_AUDIO_OUTPUT_H

#include <chiaki/log.h>
#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

void *android_chiaki_audio_output_new(ChiakiLog *log);
void android_chiaki_audio_output_free(void *audio_output);
void android_chiaki_audio_output_settings(uint32_t channels, uint32_t rate, void *audio_output);
void android_chiaki_audio_output_frame(int16_t *buf, size_t samples_count, void *audio_output);
/** The game's sound on (true) or silent (false), any time, for every session. */
void android_chiaki_audio_output_set_on(bool on);

/** 0.6.78: the last half minute of the game's sound kept for a clip (off: let go of). */
void android_chiaki_audio_output_clip(bool on);
/** That sound, oldest first, to be freed by the caller; NULL: none. [end_ns]: when its last sample came (CLOCK_MONOTONIC). */
int16_t *android_chiaki_audio_output_clip_copy(size_t *samples, uint32_t *channels, uint32_t *rate, int64_t *end_ns);

#endif
