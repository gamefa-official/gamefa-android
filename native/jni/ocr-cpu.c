/*
 * F235 (a MiTV-AFMU0, Allwinner, Android 12, 32-bit): the app closed with SIGILL as soon as the game's text was read.
 * Google's text library (ML Kit) looks at /proc/cpuinfo and takes every Cortex-A55 from r1 on for one with the
 * dot product instructions (ARMv8.2, optional there); this one has none, and the first vsdot.s8 ends the app.
 *
 * So the instruction is tried here first. Only where it does not work, that one library (its own import of open(),
 * nothing else in the app) reads a /proc/cpuinfo that says Cortex-A53, the same instructions without the optional
 * ones, and it picks its ordinary NEON code. Everywhere else nothing is touched.
 */
#ifndef _GNU_SOURCE
#define _GNU_SOURCE /* (sched.h: one core at a time) */
#endif
#include <jni.h>

#if defined(__arm__)

#include <errno.h>
#include <fcntl.h>
#include <link.h>
#include <sched.h>
#include <setjmp.h>
#include <signal.h>
#include <stdarg.h>
#include <stdint.h>
#include <string.h>
#include <sys/mman.h>
#include <unistd.h>

#define LIB "libmlkit_google_ocr_pipeline.so"

static sigjmp_buf back;

static void ill(int s)
{
	(void)s;
	siglongjmp(back, 1);
}

/* 1: this core runs vsdot.s8, 0: it does not */
static int dot_here(void)
{
	struct sigaction sa, old;
	memset(&sa, 0, sizeof(sa));
	sa.sa_handler = ill;
	sigemptyset(&sa.sa_mask);
	if(sigaction(SIGILL, &sa, &old) != 0)
		return 1;
	volatile int ok = 0;
	if(sigsetjmp(back, 1) == 0)
	{
		/* vsdot.s8 q8, q2, d0[0]: the very instruction it stopped at (the same in ARM and Thumb) */
#if defined(__thumb__)
		__asm__ volatile(".inst.w 0xfe640d40" ::: "q8");
#else
		__asm__ volatile(".inst 0xfe640d40" ::: "q8");
#endif
		ok = 1;
	}
	sigaction(SIGILL, &old, NULL);
	return ok;
}

/*
 * 1: every core runs it, 0: one does not. (0.6.65: a TCL TV, Android 11: tried once it worked, and the library's own thread
 * stopped at the same instruction seconds later: its cores are not all alike.) A core that is asleep cannot be tried:
 * OcrCpu.kt keeps to the plain code once the app was closed this way.
 */
int gf_dot_works(void)
{
	cpu_set_t all, one;
	int ok = dot_here();
	if(!ok || sched_getaffinity(0, sizeof(all), &all) != 0)
		return ok;
	for(int i = 0; ok && i < CPU_SETSIZE; i++)
	{
		if(!CPU_ISSET(i, &all))
			continue;
		CPU_ZERO(&one);
		CPU_SET(i, &one);
		if(sched_setaffinity(0, sizeof(one), &one) == 0)
			ok = dot_here();
	}
	sched_setaffinity(0, sizeof(all), &all);
	return ok;
}

/* the ARM parts the library gives the optional instructions to by name alone: Cortex-A55, and A75 and later */
static int trusted(const char *p)
{
	if(p[0] == '0')
		return p[1] == '5' || (p[1] >= 'a' && p[1] <= 'e');
	return p[0] == '4' || p[0] == '8';
}

/* "CPU part : 0xd05" and the others of trusted() -> 0xd03 (Cortex-A53), in place; how many */
int gf_plain_cpu(char *t, size_t n)
{
	int changed = 0;
	for(size_t i = 0; i + 8 < n; i++)
	{
		if((i && t[i - 1] != '\n') || memcmp(t + i, "CPU part", 8) != 0)
			continue;
		size_t j = i + 8;
		while(j < n && t[j] != '\n' && t[j] != 'x')
			j++;
		if(j + 3 < n && t[j] == 'x' && (t[j + 1] == 'd' || t[j + 1] == 'D') && trusted(t + j + 2))
		{
			t[j + 2] = '0';
			t[j + 3] = '3';
			changed++;
		}
	}
	return changed;
}

const char *gf_cpuinfo = "/proc/cpuinfo"; /* (the test's own file) */

/* the library's open(): /proc/cpuinfo rewritten, through a pipe; anything else as it was */
int gf_open(const char *path, int flags, ...)
{
	mode_t mode = 0;
	if(flags & O_CREAT)
	{
		va_list a;
		va_start(a, flags);
		mode = (mode_t)va_arg(a, int);
		va_end(a);
	}
	if(!path || strcmp(path, "/proc/cpuinfo") != 0)
		return open(path, flags, mode);
	int in = open(gf_cpuinfo, O_RDONLY | O_CLOEXEC);
	if(in < 0)
		return in;
	static const size_t MAX = 32768; /* (a pipe holds 64 KB: written whole without a reader) */
	char *t = mmap(NULL, MAX, PROT_READ | PROT_WRITE, MAP_PRIVATE | MAP_ANONYMOUS, -1, 0);
	int p[2];
	if(t == MAP_FAILED || pipe(p) != 0)
	{
		if(t != MAP_FAILED)
			munmap(t, MAX);
		return in;
	}
	size_t n = 0;
	for(;;)
	{
		ssize_t r = n < MAX ? read(in, t + n, MAX - n) : 0;
		if(r < 0 && errno == EINTR)
			continue;
		if(r <= 0)
			break;
		n += (size_t)r;
	}
	close(in);
	gf_plain_cpu(t, n);
	for(size_t w = 0; w < n;)
	{
		ssize_t r = write(p[1], t + w, n - w);
		if(r < 0 && errno == EINTR)
			continue;
		if(r <= 0)
			break;
		w += (size_t)r;
	}
	close(p[1]);
	munmap(t, MAX);
	return p[0];
}

static int patch(struct dl_phdr_info *in, size_t size, void *out)
{
	(void)size;
	size_t len = in->dlpi_name ? strlen(in->dlpi_name) : 0, want = strlen(LIB);
	if(len < want || strcmp(in->dlpi_name + len - want, LIB) != 0)
		return 0;
	const Elf32_Dyn *d = NULL;
	for(int i = 0; i < in->dlpi_phnum; i++)
		if(in->dlpi_phdr[i].p_type == PT_DYNAMIC)
			d = (const Elf32_Dyn *)(in->dlpi_addr + in->dlpi_phdr[i].p_vaddr);
	const Elf32_Sym *sym = NULL;
	const char *str = NULL;
	const Elf32_Rel *rel = NULL;
	size_t rels = 0;
	for(; d && d->d_tag != DT_NULL; d++)
	{
		if(d->d_tag == DT_SYMTAB)
			sym = (const Elf32_Sym *)(in->dlpi_addr + d->d_un.d_ptr);
		else if(d->d_tag == DT_STRTAB)
			str = (const char *)(in->dlpi_addr + d->d_un.d_ptr);
		else if(d->d_tag == DT_JMPREL)
			rel = (const Elf32_Rel *)(in->dlpi_addr + d->d_un.d_ptr);
		else if(d->d_tag == DT_PLTRELSZ)
			rels = d->d_un.d_val / sizeof(Elf32_Rel);
	}
	*(int *)out = -2;
	if(!sym || !str || !rel)
		return 1;
	for(size_t i = 0; i < rels; i++)
	{
		if(strcmp(str + sym[ELF32_R_SYM(rel[i].r_info)].st_name, "open") != 0)
			continue;
		uintptr_t at = in->dlpi_addr + rel[i].r_offset, page = at & ~(uintptr_t)(getpagesize() - 1);
		/* (read-only after the library was loaded: RELRO) */
		if(mprotect((void *)page, (size_t)getpagesize(), PROT_READ | PROT_WRITE) != 0)
			return 1;
		*(void **)at = (void *)gf_open;
		mprotect((void *)page, (size_t)getpagesize(), PROT_READ);
		*(int *)out = 1;
		return 1;
	}
	return 1;
}

/* 1: the library now reads the plain processor; -1: it is not loaded, -2: its open() was not found */
int gf_ocr_plain(void)
{
	int r = -1;
	dl_iterate_phdr(patch, &r);
	return r;
}

#endif

/* 0: nothing to do here; 1: done; less than 0: not done (see gf_ocr_plain). The library is loaded already. */
JNIEXPORT jint JNICALL Java_app_vitranslator_phone_read_OcrCpu_plain(JNIEnv *env, jobject obj)
{
	(void)env;
	(void)obj;
#if defined(__arm__)
	return gf_ocr_plain();
#else
	return 0;
#endif
}

/* whether the processor itself has the instruction (tried, not looked up) */
JNIEXPORT jboolean JNICALL Java_app_vitranslator_phone_read_OcrCpu_dotWorks(JNIEnv *env, jobject obj)
{
	(void)env;
	(void)obj;
#if defined(__arm__)
	return gf_dot_works() ? JNI_TRUE : JNI_FALSE;
#else
	return JNI_TRUE;
#endif
}
