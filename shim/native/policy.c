// Isola shim: the pure decisions (see policy.h).
#include "policy.h"

#include <stdio.h>

bool shim_filter(int32_t code, int32_t action, int32_t uid) {
  if (code != SHIM_SI_CODE) return false;
  if (action != SHIM_ANY && action != SHIM_ACTION_PACKAGES) return false;
  if (uid != SHIM_ANY && uid != SHIM_CALLER_UID) return false;
  return true;
}

enum shim_verdict shim_decide(const struct shim_boot_facts *f) {
  if (f->module_off) return SHIM_IDLE_DISABLED;
  if (f->breaker_off) return SHIM_IDLE_OFF;
  if (f->same_boot) return SHIM_TRIP_RESTART;
  if (f->armed_left) return SHIM_TRIP_UNSETTLED;
  if (f->sdk < SHIM_MIN_SDK) return SHIM_IDLE_SDK;
  if (!f->si_installed) return SHIM_IDLE_NO_SI;
  return SHIM_ARM;
}

int shim_status_line(enum shim_verdict v, int sdk, char *out, size_t n) {
  switch (v) {
    case SHIM_ARM: return snprintf(out, n, "active");
    case SHIM_IDLE_NO_STATE: return snprintf(out, n, "idle no-state");
    case SHIM_IDLE_DISABLED: return snprintf(out, n, "idle disabled");
    case SHIM_IDLE_OFF: return snprintf(out, n, "off breaker");
    case SHIM_IDLE_SDK: return snprintf(out, n, "idle sdk %d", sdk);
    case SHIM_IDLE_NO_SI: return snprintf(out, n, "idle no-si");
    case SHIM_TRIP_RESTART: return snprintf(out, n, "off restart");
    case SHIM_TRIP_UNSETTLED: return snprintf(out, n, "off unsettled");
  }
  return snprintf(out, n, "idle unknown");
}
