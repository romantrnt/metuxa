// SPDX-License-Identifier: MIT
#include "xr_companion.hpp"

#include <cerrno>
#include <cstdlib>
#include <fcntl.h>
#include <filesystem>
#include <future>
#include <spawn.h>
#include <string>
#include <string_view>
#include <sys/stat.h>
#include <sys/wait.h>
#include <thread>
#include <unistd.h>
#include <vector>

#if defined(__GLIBC__) && defined(__GLIBC_PREREQ)
#if __GLIBC_PREREQ(2, 34)
#define METUXA_XR_SAFE_SPAWN 1
#endif
#endif

namespace metuxa::control::xr {
namespace {
using Path = std::filesystem::path;
constexpr auto wivrn_id = "io.github.wivrn.wivrn";

#ifdef METUXA_XR_TESTING
Path root;
#else
const Path root{"/"};
#endif

Path env_path(const char* key, Path fallback = {}) {
    const char* p = std::getenv(key);
    return p && p[0] == '/' ? Path(p) : fallback;
}

bool regular(const Path& path) {
    struct stat st{};
    return ::stat(path.c_str(), &st) == 0 && S_ISREG(st.st_mode);
}

// No PATH search, desktop-file Exec parsing, downloaded launchers or shell.
// Resolve system symlinks first and execute only the checked canonical target.
Path binary(const char* name) {
    for (const char* bin : {"usr/bin", "usr/local/bin"}) {
        std::error_code ec;
        const auto path = std::filesystem::canonical(root / bin / name, ec);
        if (ec || !regular(path) || ::access(path.c_str(), X_OK) != 0) continue;
        const auto rel = path.lexically_relative(root);
        if (rel.empty() || *rel.begin() == "..") continue;
        auto part = path;
        bool safe = true;
        while (part != root) {
            struct stat st{};
#ifdef METUXA_XR_TESTING
            const auto owner = ::geteuid();
#else
            constexpr uid_t owner = 0;
#endif
            if (::lstat(part.c_str(), &st) != 0 || st.st_uid != owner ||
                (st.st_mode & (S_IWGRP | S_IWOTH | S_ISUID | S_ISGID)) || S_ISLNK(st.st_mode)) {
                safe = false;
                break;
            }
            part = part.parent_path();
        }
        if (safe) return path;
    }
    return {};
}

struct Inventory {
    Host host;
    Path alvr, wivrn, flatpak;
};

Inventory inspect() {
    Inventory inv;
    auto& h = inv.host;
    if (root.empty()) return inv;
    struct stat marker{};
    h.sandboxed = ::lstat((root / ".flatpak-info").c_str(), &marker) == 0 ||
                  std::getenv("FLATPAK_ID") ||
                  std::getenv("SNAP") || std::getenv("SNAP_INSTANCE_NAME");
    if (h.sandboxed) return inv;
#ifndef METUXA_XR_TESTING
    if (::geteuid() == 0 || ::getuid() != ::geteuid() || ::getgid() != ::getegid()) return inv;
#endif
#ifdef METUXA_XR_SAFE_SPAWN
    h.launch_supported = true;
#endif
    const auto* session = std::getenv("XDG_SESSION_TYPE");
    const auto* desktop = std::getenv("XDG_CURRENT_DESKTOP");
    h.gnome_wayland = session && std::string_view(session) == "wayland" && desktop &&
                       std::string_view(desktop).find("GNOME") != std::string_view::npos;
    inv.alvr = binary("alvr_dashboard");
    inv.wivrn = binary("wivrn-dashboard");
    inv.flatpak = binary("flatpak");
    h.alvr = !inv.alvr.empty();
    h.wivrn = !inv.wivrn.empty();
    h.steam = !binary("steam").empty() || !binary("steam-launcher").empty();

    const auto home = env_path("HOME");
    const auto data = env_path("XDG_DATA_HOME", home.empty() ? Path{} : home / ".local/share");
    const auto deployed = [&](const char* id) {
        const Path meta = Path("flatpak/app") / id / "current/active/metadata";
        return regular(root / "var/lib" / meta) || (!data.empty() && regular(data / meta));
    };
    h.steam_flatpak = deployed("com.valvesoftware.Steam");
    h.wivrn_flatpak = !inv.flatpak.empty() && deployed(wivrn_id);
    const auto steamvr = [](const Path& library) {
        return regular(library / "steamapps/common/SteamVR/bin/vrmonitor.sh");
    };
    h.steamvr_default_library = (!data.empty() && steamvr(data / "Steam")) ||
        (!home.empty() && (steamvr(home / ".steam/steam") ||
                           steamvr(home / ".var/app/com.valvesoftware.Steam/data/Steam")));
    return inv;
}

#ifdef METUXA_XR_SAFE_SPAWN
// Never leak AppRun's bundled libraries, plugins, server pipes, inherited
// credentials or arbitrary launch variables into a normal host application.
std::vector<std::string> environment() {
    std::vector<std::string> vars{"PATH=/usr/bin:/usr/local/bin:/bin",
                                  "XDG_DATA_DIRS=/usr/local/share:/usr/share"};
    for (const char* key : {"HOME", "USER", "LOGNAME", "LANG", "LANGUAGE", "LC_ALL",
             "LC_CTYPE", "LC_MESSAGES", "DISPLAY", "WAYLAND_DISPLAY", "XAUTHORITY",
             "DBUS_SESSION_BUS_ADDRESS", "XDG_RUNTIME_DIR", "XDG_SESSION_TYPE",
             "XDG_SESSION_DESKTOP", "XDG_CURRENT_DESKTOP", "XDG_CONFIG_HOME",
             "XDG_DATA_HOME", "XDG_CACHE_HOME", "XDG_STATE_HOME"}) {
        if (const char* v = std::getenv(key); v && *v) vars.emplace_back(std::string(key) + "=" + v);
    }
    return vars;
}

bool spawn(const Path& exe, bool flatpak) {
    std::vector<std::string> args{exe.string()};
    if (flatpak) args.insert(args.end(), {"run", wivrn_id});
    auto env = environment();
    std::vector<char*> argv, envp;
    for (auto& a : args) argv.push_back(a.data());
    for (auto& e : env) envp.push_back(e.data());
    argv.push_back(nullptr);
    envp.push_back(nullptr);

    posix_spawn_file_actions_t files;
    if (::posix_spawn_file_actions_init(&files)) return false;
    const bool ok = !::posix_spawn_file_actions_addchdir_np(&files, "/") &&
        !::posix_spawn_file_actions_addopen(&files, 0, "/dev/null", O_RDONLY, 0) &&
        !::posix_spawn_file_actions_addopen(&files, 1, "/dev/null", O_WRONLY, 0) &&
        !::posix_spawn_file_actions_adddup2(&files, 1, 2) &&
        !::posix_spawn_file_actions_addclosefrom_np(&files, 3);
    bool started = false;
    if (ok) {
        // Allocate the reaper before spawn, so failure to start a thread
        // can't strand an unreaped child. Never wait on dashboard lifetime.
        std::promise<bool> result;
        auto ready = result.get_future();
        try {
            std::thread([&files, &argv, &envp, r = std::move(result)]() mutable {
                pid_t pid{};
                const bool done = ::posix_spawn(&pid, argv[0], &files, nullptr,
                                                 argv.data(), envp.data()) == 0;
                r.set_value(done);
                if (done) while (::waitpid(pid, nullptr, 0) < 0 && errno == EINTR) {}
            }).detach();
            started = ready.get();
        } catch (const std::system_error&) {}
    }
    ::posix_spawn_file_actions_destroy(&files);
    return started;
}
#endif
} // namespace

#ifdef METUXA_XR_TESTING
void use_test_root(const char* path) { root = std::filesystem::canonical(path); }
#endif

Host probe() { return inspect().host; }

bool Host::available(Route route) const {
    if (sandboxed || !launch_supported) return false;
    switch (route) {
    case Route::alvr: return alvr;
    case Route::wivrn: return wivrn;
    case Route::wivrn_flatpak: return wivrn_flatpak;
    }
    return false;
}

const char* status(const Host& h, Route route) {
    if (h.sandboxed) return "Sandboxed. Open the dashboard on the host.";
    if (!h.launch_supported) return "Open the dashboard as a normal user on the host.";
    if (!h.available(route)) return "Not found in standard locations. Custom install? Open it manually.";
    if (route == Route::alvr) {
        if (h.steam_flatpak && !h.steam) return "ALVR found. Valve does not support SteamVR in Flatpak Steam.";
        if (!h.steam) return "ALVR found. Check Steam and SteamVR in your library.";
        if (!h.steamvr_default_library) return "ALVR and Steam found. Check your SteamVR install location.";
        if (h.gnome_wayland) return "ALVR and SteamVR files found. Verify SteamVR on GNOME Wayland.";
        return "ALVR and SteamVR files found. Check the driver and headset in ALVR.";
    }
    if (route == Route::wivrn && h.steam_flatpak && !h.steam)
        return "Native WiVRn found. Flatpak Steam needs Flatpak WiVRn.";
    if (route == Route::wivrn_flatpak && h.steam_flatpak)
        return "WiVRn Flatpak found. Check Steam Flatpak permissions.";
    return "WiVRn found. Check the headset and game launch options in WiVRn.";
}

const char* disclosure(Route route) {
    if (route == Route::alvr)
        return "ALVR runs separately and may start a network service. Starting SteamVR through ALVR "
               "can disable other VR drivers. Pair only your own headset in ALVR. Quit ALVR separately.";
    return "WiVRn runs separately and may start a network service. Connecting can switch OpenXR "
           "and OpenVR runtimes and create audio devices. Pair only your own headset in WiVRn. Quit WiVRn separately.";
}

const char* quest_store(Route route) {
    return route == Route::alvr ? "https://www.meta.com/experiences/alvr/7674846229245715/"
                               : "https://www.meta.com/experiences/wivrn/7959676140827574/";
}

const char* setup_guide(Route route) {
    return route == Route::alvr ? "https://github.com/alvr-org/ALVR/wiki/Installation-guide"
                               : "https://wivrn.github.io/";
}

Result launch(Route route, Consent consent, bool desktop_sharing) {
    if (consent != Consent::confirmed) return Result::denied;
    if (desktop_sharing) return Result::sharing;
    const auto inv = inspect();
    if (inv.host.sandboxed || !inv.host.launch_supported) return Result::restricted;
    if (!inv.host.available(route)) return Result::unavailable;
#ifdef METUXA_XR_SAFE_SPAWN
    const auto& path = route == Route::alvr ? inv.alvr : route == Route::wivrn ? inv.wivrn : inv.flatpak;
    return spawn(path, route == Route::wivrn_flatpak) ? Result::requested : Result::failed;
#else
    return Result::restricted;
#endif
}

const char* message(Result result) {
    switch (result) {
    case Result::denied: return "Cancelled. Nothing launched.";
    case Result::sharing: return "Stop desktop sharing before opening a VR dashboard.";
    case Result::restricted: return "Open the dashboard manually as a normal user on the host.";
    case Result::unavailable: return "Dashboard not found. Check installation and refresh.";
    case Result::failed: return "Launch failed. Open the dashboard manually to diagnose.";
    case Result::requested: return "Launch requested. Check the headset in the dashboard before starting a VR game.";
    }
    return "Nothing launched.";
}

} // namespace metuxa::control::xr
