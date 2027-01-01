// SPDX-License-Identifier: LicenseRef-AGPL-3.0-only-OpenSSL

#ifndef CHIAKI_JNI_TV_PASS_H
#define CHIAKI_JNI_TV_PASS_H

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

// Gamefa (owner 2027-01-01, VIDAA): the console's picture and sound, as they come, to the shared core (tv_video.rs), which
// hands them to a TV's browser that can show no HDMI input. Nothing happens when the core is not there.

/** `stream`: whose it is. The end of an older one (freed after the next began) ends nothing. */
void tv_pass_begin(const void *stream, uint32_t width, uint32_t height, bool h265);
void tv_pass_end(const void *stream);
/** True: a TV waits for a whole picture. */
bool tv_pass_picture(const uint8_t *buf, size_t buf_size);
void tv_pass_sound_is(uint8_t channels, uint32_t rate, uint32_t frame_size);
/** True: a TV plays the sound, the phone stays silent. */
bool tv_pass_sound(const uint8_t *buf, size_t buf_size);

#endif
