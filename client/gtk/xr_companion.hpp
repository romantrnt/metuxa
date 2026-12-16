// SPDX-License-Identifier: MIT
#pragma once

namespace metuxa::control::xr {

enum class Route { alvr, wivrn, wivrn_flatpak };
enum class Consent { denied, confirmed };
enum class Result { denied, sharing, restricted, unavailable, failed, requested };

// Host file hints only. No network, device, process or active runtime probes.
struct Host {
    bool sandboxed = false;
    bool launch_supported = false;
    bool gnome_wayland = false;
    bool steam = false, steam_flatpak = false, steamvr_default_library = false;
    bool alvr = false, wivrn = false, wivrn_flatpak = false;
    [[nodiscard]] bool available(Route) const;
};

[[nodiscard]] Host probe();
[[nodiscard]] const char* status(const Host&, Route);
[[nodiscard]] const char* disclosure(Route);
[[nodiscard]] const char* quest_store(Route);
[[nodiscard]] const char* setup_guide(Route);

// Confirm once, explicitly for this route, after showing disclosure(). Supply
// the current server state, including startup/shutdown, not a cached UI flag.
// "requested" only confirms exec; the external app owns its session and exit.
[[nodiscard]] Result launch(Route, Consent, bool desktop_sharing);
[[nodiscard]] const char* message(Result);

#ifdef METUXA_XR_TESTING
void use_test_root(const char*);
#endif
} // namespace metuxa::control::xr
