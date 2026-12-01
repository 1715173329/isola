// Isola shim: the pure decisions, with no Android or JNI dependency, so the host
// test (tests/shim/policy_test.c) runs them on the build machine (ADR-0004 §3-4).
#ifndef ISOLA_SHIM_POLICY_H
#define ISOLA_SHIM_POLICY_H

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

// Storage Isolation's private `activity` transaction, and the one action answered.
#define SHIM_SI_CODE 0x5F5F5352
#define SHIM_ACTION_PACKAGES 7
#define SHIM_CALLER_UID 0
#define SHIM_MIN_SDK 37

// A field the caller has not read yet. shim_filter() then rules only on the others.
#define SHIM_ANY INT32_MIN

// True when the transaction may be answered as far as the known fields go. Exact:
// code 0x5F5F5352, action 7, calling uid 0. Every other value passes through.
bool shim_filter(int32_t code, int32_t action, int32_t uid);

// What the root companion knows when system_server starts.
struct shim_boot_facts {
  bool module_off;   // the module has `disable` or `remove`
  bool breaker_off;  // shim/off exists (an earlier trip)
  bool same_boot;    // shim/last_boot holds this boot's id: system_server started again
  bool armed_left;   // shim/armed survived: the previous armed boot never settled
  int sdk;           // ro.build.version.sdk, 0 if unreadable
  bool si_installed; // /data/user_de/0/moe.shizuku.redirectstorage exists
};

enum shim_verdict {
  SHIM_ARM,           // load the dex and hook
  SHIM_IDLE_NO_STATE, // the breaker's state could not be saved, so arming would fail open
  SHIM_IDLE_DISABLED, // the module is being turned off or removed
  SHIM_IDLE_OFF,      // tripped earlier; stays off until shim/off is removed
  SHIM_IDLE_SDK,      // below SDK 37
  SHIM_IDLE_NO_SI,    // SI's app is not installed
  SHIM_TRIP_RESTART,  // second armed system_server start in one boot: write shim/off
  SHIM_TRIP_UNSETTLED // the previous armed boot never settled: write shim/off
};

// The crash breaker and arming rules, in order: module off, breaker off, the two trips,
// then the idle reasons. Only an armed start leaves `armed` and `last_boot` behind, so an
// idle start can never trip the breaker.
enum shim_verdict shim_decide(const struct shim_boot_facts *f);

static inline bool shim_verdict_arms(enum shim_verdict v) { return v == SHIM_ARM; }
static inline bool shim_verdict_trips(enum shim_verdict v) {
  return v == SHIM_TRIP_RESTART || v == SHIM_TRIP_UNSETTLED;
}

// The status line the companion writes to shim/status after the boot id: a state word
// and a reason that service.sh turns into the module description. `sdk` fills "sdk N".
// Returns the number of bytes written, as snprintf does.
int shim_status_line(enum shim_verdict v, int sdk, char *out, size_t n);

// Re-entry guard (security review S1). Each thread records the receiver and method of the
// call the hook is passing on. If the hook is entered again for the same pair before that
// call returns, the hook chain has looped back to it (another hook saved the hook as its
// "next" and sits below it too). The hook then makes the call itself without any hook
// (shim.c's bottom()), which ends the loop. Keyed on (receiver, method), not on the
// va_list, so a hook that forwards a fresh va_list can't defeat it.
struct shim_guard {
  const void *obj;
  const void *mid;
};

static inline bool shim_guard_reentered(const struct shim_guard *g, const void *obj, const void *mid) {
  return obj != NULL && g->obj == obj && g->mid == mid;
}

// Marks (obj, mid) as passing on; returns the previous mark for shim_guard_leave().
static inline struct shim_guard shim_guard_enter(struct shim_guard *g, const void *obj, const void *mid) {
  struct shim_guard saved = *g;
  g->obj = obj;
  g->mid = mid;
  return saved;
}

static inline void shim_guard_leave(struct shim_guard *g, struct shim_guard saved) { *g = saved; }

#endif
