// SPDX-License-Identifier: LicenseRef-AGPL-3.0-only-OpenSSL

#include "tv-pass.h"

#include <dlfcn.h>
#include <pthread.h>

static void (*core_begin)(uint32_t, uint32_t, bool);
static void (*core_end)(void);
static bool (*core_picture)(const uint8_t *, size_t);
static void (*core_sound_is)(uint8_t, uint32_t, uint32_t);
static bool (*core_sound)(const uint8_t *, size_t);

static void find(void)
{
	// (the app has loaded it long before a stream starts: this is the same copy)
	void *core = dlopen("libvi_translator_ffi.so", RTLD_NOW);
	if(!core)
		return;
	core_begin = (void (*)(uint32_t, uint32_t, bool))dlsym(core, "gamefa_tv_begin");
	core_end = (void (*)(void))dlsym(core, "gamefa_tv_end");
	core_picture = (bool (*)(const uint8_t *, size_t))dlsym(core, "gamefa_tv_picture");
	core_sound_is = (void (*)(uint8_t, uint32_t, uint32_t))dlsym(core, "gamefa_tv_sound_is");
	core_sound = (bool (*)(const uint8_t *, size_t))dlsym(core, "gamefa_tv_sound");
}

static void ready(void)
{
	static pthread_once_t once = PTHREAD_ONCE_INIT;
	pthread_once(&once, find);
}

static const void *current; // (atomic)

void tv_pass_begin(const void *stream, uint32_t width, uint32_t height, bool h265)
{
	ready();
	__atomic_store_n(&current, stream, __ATOMIC_RELEASE);
	if(core_begin)
		core_begin(width, height, h265);
}

void tv_pass_end(const void *stream)
{
	ready();
	if(core_end && __atomic_load_n(&current, __ATOMIC_ACQUIRE) == stream)
		core_end();
}

bool tv_pass_picture(const uint8_t *buf, size_t buf_size)
{
	return core_picture && core_picture(buf, buf_size);
}

void tv_pass_sound_is(uint8_t channels, uint32_t rate, uint32_t frame_size)
{
	ready();
	if(core_sound_is)
		core_sound_is(channels, rate, frame_size);
}

bool tv_pass_sound(const uint8_t *buf, size_t buf_size)
{
	return core_sound && core_sound(buf, buf_size);
}
