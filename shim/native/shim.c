// Isola shim (ADR-0004): a Zygisk library that acts in system_server only, on Android 17.
//
// Storage Isolation's server asks its own Zygisk module, through the private `activity`
// transaction 0x5F5F5352 action 7, for the installed packages. On Android 17 that answer
// is empty. This library wraps the CallBooleanMethodV slot of the VM's JNI function table,
// which JavaBBinder::onTransact uses (through jni.h's inline CallBooleanMethod) to enter
// Binder.execTransact. For execTransact with code 0x5F5F5352 it asks the Java side
// (shim.dex, io.github.nongfsq.isola.shim.Shim.handle) whether to answer. Everything else,
// and every error, goes on to the previous slot value untouched. With SI's own module on,
// that previous value is SI's handler: the shim sits in front of it.
//
// Crash breaker: the root companion refuses to arm when system_server starts a second time
// in one boot, or when the previous armed boot never settled (service.sh clears `armed`
// 60 s after boot_completed). A trip writes shim/off in Isola's data folder: it turns off
// the shim only, never the module.
//
// Sources: jni.h, the public Zygisk module ABI, AOSP behaviour. No Storage Isolation code.
#include <dlfcn.h>
#include <errno.h>
#include <fcntl.h>
#include <jni.h>
#include <pthread.h>
#include <stdarg.h>
#include <stdatomic.h>
#include <stdbool.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <sys/system_properties.h>
#include <time.h>
#include <unistd.h>
#include <android/log.h>

#include "companion.h"
#include "policy.h"

#define TAG "IsolaShim"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

#define STATEDIR "/data/adb/storage_isolation_rule_manager/shim"
#define SHIM_CLASS "io.github.nongfsq.isola.shim.Shim"

// ---- Zygisk module ABI (API v5, arm64) ----
struct api_table;
struct module_abi {
  long api_version;
  void *impl;
  void (*preAppSpecialize)(void *, void *);
  void (*postAppSpecialize)(void *, const void *);
  void (*preServerSpecialize)(void *, void *);
  void (*postServerSpecialize)(void *, const void *);
};
struct api_table {
  void *impl;
  bool (*registerModule)(struct api_table *, struct module_abi *);
  void *hookJniNativeMethods;
  void *pltHookRegister;
  void *exemptFd;
  void *pltHookCommit;
  int (*connectCompanion)(void *);
  void (*setOption)(void *, int);
  int (*getModuleDir)(void *);
  void *getFlags;
};
enum { OPT_FORCE_DENYLIST_UNMOUNT = 0, OPT_DLCLOSE_MODULE_LIBRARY = 1 };

static struct api_table *g_api;
static JNIEnv *g_env;
static struct module_abi g_abi;

// ---- state ----
typedef jboolean (*cbmv_fn)(JNIEnv *, jobject, jmethodID, va_list);
static JavaVM *g_vm;
static void *g_dex;
static size_t g_dex_len;
static bool g_armed;
static jmethodID g_exec_mid;                          // Binder.execTransact(IJJI)Z
static jclass g_shim_cls;                             // Shim (global ref)
static jmethodID g_handle_mid;                        // Shim.handle(JJI)Z
static _Atomic(cbmv_fn) g_next;                       // what we call for everything we don't answer
static cbmv_fn g_first;                               // the slot value we saw first (below everyone)
static _Atomic(struct JNINativeInterface *) g_table;  // the last table we wrote into
static atomic_int g_hits, g_answered;

// Re-entry guard for the case another hook wraps us after we wrapped it: it calls its
// saved pointer (us) with the same receiver and the same va_list save area.
static __thread jobject t_obj;
static __thread void *t_stack;

static jboolean hook_cbmv(JNIEnv *env, jobject obj, jmethodID mid, va_list args) {
  if (t_obj != NULL && t_obj == obj && t_stack == args.__stack) {
    return g_first(env, obj, mid, args);
  }
  cbmv_fn next = atomic_load(&g_next);
  if (mid == g_exec_mid && g_shim_cls != NULL) {
    va_list c;
    va_copy(c, args);
    jint code = va_arg(c, jint);
    jlong data = va_arg(c, jlong);
    jlong reply = va_arg(c, jlong);
    jint flags = va_arg(c, jint);
    va_end(c);
    if (shim_filter(code, SHIM_ANY, SHIM_ANY)) {
      atomic_fetch_add(&g_hits, 1);
      jboolean ok = (*env)->CallStaticBooleanMethod(env, g_shim_cls, g_handle_mid, data, reply, flags);
      if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionClear(env);
        ok = JNI_FALSE;
      }
      if (ok) {
        atomic_fetch_add(&g_answered, 1);
        return JNI_TRUE;
      }
    }
  }
  jobject saved_obj = t_obj;
  void *saved_stack = t_stack;
  t_obj = obj;
  t_stack = args.__stack;
  jboolean r = next(env, obj, mid, args);
  t_obj = saved_obj;
  t_stack = saved_stack;
  return r;
}

// Shim.accept(int action, int uid): the Java side asks the same filter table.
static jboolean native_accept(JNIEnv *env, jclass cls, jint action, jint uid) {
  (void)env; (void)cls;
  return shim_filter(SHIM_SI_CODE, action, uid) ? JNI_TRUE : JNI_FALSE;
}

static const char *where(const void *p) {
  static __thread char buf[256];
  Dl_info info;
  if (p != NULL && dladdr(p, &info) && info.dli_fname != NULL) {
    snprintf(buf, sizeof buf, "%s+0x%lx", info.dli_fname,
             (unsigned long)((uintptr_t)p - (uintptr_t)info.dli_fbase));
  } else {
    snprintf(buf, sizeof buf, "%p", p);
  }
  return buf;
}

// The protection of the mapping that holds `addr`, from /proc/self/maps; -1 if not found.
// A table may live in libart's RELRO (r--) or, if another module copied it, on the heap
// (rw-): we put back exactly what was there.
static int prot_of(uintptr_t addr) {
  FILE *f = fopen("/proc/self/maps", "re");
  if (f == NULL) return -1;
  char line[512];
  int prot = -1;
  while (fgets(line, sizeof line, f) != NULL) {
    unsigned long lo, hi;
    char perms[8];
    if (sscanf(line, "%lx-%lx %7s", &lo, &hi, perms) != 3) continue;
    if (addr >= lo && addr < hi) {
      prot = (perms[0] == 'r' ? PROT_READ : 0) | (perms[1] == 'w' ? PROT_WRITE : 0) |
             (perms[2] == 'x' ? PROT_EXEC : 0);
      break;
    }
  }
  fclose(f);
  return prot;
}

static bool set_slot(struct JNINativeInterface *tbl, cbmv_fn fn) {
  uintptr_t slot = (uintptr_t)&tbl->CallBooleanMethodV;
  // Heap pointers carry a top-byte tag on Android (0xb4...); /proc/self/maps and mprotect
  // use the untagged address. The store itself goes through the tagged pointer.
  uintptr_t raw = slot & (((uintptr_t)1 << 56) - 1);
  uintptr_t page = raw & ~(uintptr_t)(getpagesize() - 1);
  size_t len = (size_t)getpagesize();  // an aligned pointer never spans two pages
  int prot = prot_of(raw);
  if (prot < 0) {
    LOGE("slot %p is in no mapping; not touching it", (void *)slot);
    return false;
  }
  if (!(prot & PROT_WRITE) && mprotect((void *)page, len, prot | PROT_WRITE) != 0) {
    LOGE("mprotect +w failed: %s", strerror(errno));
    return false;
  }
  __atomic_store_n((cbmv_fn *)slot, fn, __ATOMIC_SEQ_CST);
  if (!(prot & PROT_WRITE)) mprotect((void *)page, len, prot);
  return true;
}

// Puts us in front of whatever sits in the slot of the table `env` uses now.
static void wrap(JNIEnv *env, const char *why) {
  struct JNINativeInterface *tbl = (struct JNINativeInterface *)(*env);
  cbmv_fn cur = (cbmv_fn)tbl->CallBooleanMethodV;
  if (cur == hook_cbmv) return;
  if (g_first == NULL) g_first = cur;
  atomic_store(&g_next, cur);
  if (set_slot(tbl, hook_cbmv)) {
    atomic_store(&g_table, tbl);
    LOGI("%s: wrapped; next=%s", why, where((void *)cur));
  }
}

// Another module may copy the JNI table or hook the slot after us during boot; for ten
// minutes we put ourselves back in front.
static void *watchdog(void *unused) {
  (void)unused;
  JNIEnv *env = NULL;
  if ((*g_vm)->AttachCurrentThreadAsDaemon(g_vm, &env, NULL) != JNI_OK) {
    LOGE("watchdog: attach failed");
    return NULL;
  }
  for (int i = 0; i < 300; i++) {
    sleep(2);
    wrap(env, "watchdog");
  }
  LOGI("watchdog: done; hits=%d answered=%d", atomic_load(&g_hits), atomic_load(&g_answered));
  (*g_vm)->DetachCurrentThread(g_vm);
  return NULL;
}

static bool clear_exc(JNIEnv *env, const char *what) {
  if ((*env)->ExceptionCheck(env)) {
    LOGE("%s: Java exception", what);
    (*env)->ExceptionDescribe(env);
    (*env)->ExceptionClear(env);
    return true;
  }
  return false;
}

static void exempt_hidden_api(JNIEnv *env) {
  jclass vmr = (*env)->FindClass(env, "dalvik/system/VMRuntime");
  if (clear_exc(env, "VMRuntime") || vmr == NULL) return;
  jmethodID get = (*env)->GetStaticMethodID(env, vmr, "getRuntime", "()Ldalvik/system/VMRuntime;");
  jmethodID ex = (*env)->GetMethodID(env, vmr, "setHiddenApiExemptions", "([Ljava/lang/String;)V");
  if (clear_exc(env, "VMRuntime methods") || get == NULL || ex == NULL) return;
  jobject rt = (*env)->CallStaticObjectMethod(env, vmr, get);
  jclass str = (*env)->FindClass(env, "java/lang/String");
  jobjectArray arr = (*env)->NewObjectArray(env, 1, str, (*env)->NewStringUTF(env, "L"));
  (*env)->CallVoidMethod(env, rt, ex, arr);
  clear_exc(env, "setHiddenApiExemptions");
}

static bool load_shim(JNIEnv *env) {
  jclass cl_cls = (*env)->FindClass(env, "java/lang/ClassLoader");
  jmethodID sys = (*env)->GetStaticMethodID(env, cl_cls, "getSystemClassLoader", "()Ljava/lang/ClassLoader;");
  jobject parent = (*env)->CallStaticObjectMethod(env, cl_cls, sys);
  if (clear_exc(env, "getSystemClassLoader")) return false;
  jobject buf = (*env)->NewDirectByteBuffer(env, g_dex, (jlong)g_dex_len);
  jclass imcl = (*env)->FindClass(env, "dalvik/system/InMemoryDexClassLoader");
  jmethodID ctor = (*env)->GetMethodID(env, imcl, "<init>", "(Ljava/nio/ByteBuffer;Ljava/lang/ClassLoader;)V");
  jobject loader = (*env)->NewObject(env, imcl, ctor, buf, parent);
  if (clear_exc(env, "InMemoryDexClassLoader") || loader == NULL) return false;
  jmethodID load = (*env)->GetMethodID(env, cl_cls, "loadClass", "(Ljava/lang/String;)Ljava/lang/Class;");
  jstring name = (*env)->NewStringUTF(env, SHIM_CLASS);
  jclass cls = (jclass)(*env)->CallObjectMethod(env, loader, load, name);
  if (clear_exc(env, "loadClass") || cls == NULL) return false;
  static const JNINativeMethod natives[] = {
      {"accept", "(II)Z", (void *)native_accept},
  };
  if ((*env)->RegisterNatives(env, cls, natives, 1) != JNI_OK) {
    clear_exc(env, "RegisterNatives");
    return false;
  }
  jmethodID init = (*env)->GetStaticMethodID(env, cls, "init", "()Z");
  jmethodID handle = (*env)->GetStaticMethodID(env, cls, "handle", "(JJI)Z");
  if (clear_exc(env, "Shim methods") || init == NULL || handle == NULL) return false;
  jboolean ok = (*env)->CallStaticBooleanMethod(env, cls, init);
  if (clear_exc(env, "Shim.init") || !ok) {
    exempt_hidden_api(env);
    ok = (*env)->CallStaticBooleanMethod(env, cls, init);
    if (clear_exc(env, "Shim.init retry") || !ok) return false;
  }
  g_handle_mid = handle;
  g_shim_cls = (jclass)(*env)->NewGlobalRef(env, cls);
  return true;
}

// ---- Zygisk callbacks ----
static void pre_app(void *self, void *args) {
  (void)self; (void)args;
  // Not system_server: unload the library after this callback.
  g_api->setOption(g_api->impl, OPT_DLCLOSE_MODULE_LIBRARY);
}
static void post_app(void *self, const void *args) { (void)self; (void)args; }

static void pre_server(void *self, void *args) {
  (void)self; (void)args;
  char verdict = 0;
  int fd = g_api->connectCompanion(g_api->impl);
  if (fd >= 0) {
    char req = 'S';
    if (write(fd, &req, 1) != 1 || read(fd, &verdict, 1) != 1) verdict = 0;
    close(fd);
  } else {
    LOGE("no companion; staying idle");
  }
  if (verdict != 1) {
    LOGI("not armed this start (see " STATEDIR "/status)");
    return;
  }
  int dir = g_api->getModuleDir(g_api->impl);
  int dfd = dir >= 0 ? openat(dir, "shim.dex", O_RDONLY | O_CLOEXEC) : -1;
  struct stat st;
  if (dfd >= 0 && fstat(dfd, &st) == 0 && st.st_size > 0 && st.st_size < (8 << 20)) {
    g_dex = malloc((size_t)st.st_size);
    size_t got = 0;
    while (g_dex != NULL && got < (size_t)st.st_size) {
      ssize_t n = read(dfd, (char *)g_dex + got, (size_t)st.st_size - got);
      if (n <= 0) break;
      got += (size_t)n;
    }
    if (got == (size_t)st.st_size) {
      g_dex_len = got;
      g_armed = true;
    }
  }
  if (dfd >= 0) close(dfd);
  if (!g_armed) LOGE("could not read shim.dex; staying idle");
}

static void post_server(void *self, const void *args) {
  (void)self; (void)args;
  if (!g_armed) return;
  JNIEnv *env = g_env;
  struct timespec t0, t1;
  clock_gettime(CLOCK_MONOTONIC, &t0);
  (*env)->GetJavaVM(env, &g_vm);
  jclass binder = (*env)->FindClass(env, "android/os/Binder");
  g_exec_mid = binder ? (*env)->GetMethodID(env, binder, "execTransact", "(IJJI)Z") : NULL;
  if (clear_exc(env, "Binder.execTransact") || g_exec_mid == NULL) {
    LOGE("Binder.execTransact(IJJI)Z not found; staying idle");
    return;
  }
  if (!load_shim(env)) {
    LOGE("shim.dex did not load; staying idle");
    return;
  }
  wrap(env, "postServerSpecialize");
  pthread_t th;
  if (pthread_create(&th, NULL, watchdog, NULL) == 0) pthread_detach(th);
  clock_gettime(CLOCK_MONOTONIC, &t1);
  LOGI("armed in %ld us", (long)((t1.tv_sec - t0.tv_sec) * 1000000L + (t1.tv_nsec - t0.tv_nsec) / 1000));
}

__attribute__((visibility("default"))) void zygisk_module_entry(struct api_table *api, JNIEnv *env) {
  g_api = api;
  g_env = env;
  g_abi.api_version = 5;
  g_abi.impl = &g_abi;
  g_abi.preAppSpecialize = pre_app;
  g_abi.postAppSpecialize = post_app;
  g_abi.preServerSpecialize = pre_server;
  g_abi.postServerSpecialize = post_server;
  if (!api->registerModule(api, &g_abi)) g_api = NULL;
}

// ---- companion (root, in zygiskd) ----
__attribute__((visibility("default"))) void zygisk_companion_entry(int fd) {
  char req = 0;
  if (read(fd, &req, 1) != 1 || req != 'S') return;
  char sdk[PROP_VALUE_MAX] = {0};
  __system_property_get("ro.build.version.sdk", sdk);
  enum shim_verdict v = shim_companion_run("", atoi(sdk));
  char out = shim_verdict_arms(v) ? 1 : 0;
  if (write(fd, &out, 1) != 1) LOGW("companion: reply not sent");
}
