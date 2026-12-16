// SPDX-License-Identifier: MIT
#ifndef METUXA_XR_TESTING
#error "Compile the separate synthetic XR target with METUXA_XR_TESTING"
#endif
#include "xr_companion.hpp"

#include <cerrno>
#include <chrono>
#include <cstdlib>
#include <fcntl.h>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <stdexcept>
#include <string>
#include <sys/stat.h>
#include <thread>
#include <unistd.h>

namespace fs = std::filesystem;
using namespace metuxa::control::xr;
using namespace std::chrono_literals;

namespace {
int checks = 0;
void check(bool ok, const char* what) {
    if (!ok) throw std::runtime_error(what);
    ++checks;
}

struct Fixture {
    fs::path root, home, bin;
    Fixture() {
        ::umask(0077);
        auto name = (fs::temp_directory_path() / "metuxa-xr-test.XXXXXX").string();
        if (!::mkdtemp(name.data())) throw std::runtime_error("mkdtemp");
        root = fs::canonical(name);
        home = root / "home/space ; $(not-a-command)";
        bin = root / "usr/bin";
        fs::create_directories(home);
        fs::create_directories(bin);
        // Explicitly remove the developer's session and build environment.
        ::clearenv();
        ::setenv("HOME", home.c_str(), 1);
        ::setenv("XDG_DATA_HOME", (home / "data").c_str(), 1);
        ::setenv("WAYLAND_DISPLAY", "wayland-test", 1);
        ::setenv("PATH", home.c_str(), 1);
        for (auto key : {"APPIMAGE", "APPDIR", "GIO_MODULE_DIR", "LD_LIBRARY_PATH",
                         "FONTCONFIG_PATH", "GTK_PATH", "METUXA_TEST_SECRET", "XDG_DATA_DIRS"})
            ::setenv(key, "synthetic", 1);
        use_test_root(root.c_str()); // test-only symbol; cannot link to production
    }
    ~Fixture() { std::error_code ec; fs::remove_all(root, ec); }
    void touch(const fs::path& p) {
        fs::create_directories(p.parent_path());
        std::ofstream(p) << "fixture";
    }
    void stub(const fs::path& p) {
        fs::create_directories(p.parent_path());
        fs::copy_file("/proc/self/exe", p);
        fs::permissions(p, fs::perms::owner_all);
    }
    std::string receipt() {
        const auto p = home / "receipt";
        for (int i = 0; i < 250 && !fs::exists(p); ++i) std::this_thread::sleep_for(10ms);
        std::ifstream file(p);
        std::string line;
        std::getline(file, line);
        fs::remove(p);
        return line;
    }
};

// The fake dashboard is this same test executable, never a shell or a host app.
int fake(const std::string& name, int argc, char** argv) {
    const char* h = std::getenv("HOME");
    if (!h || fs::path(h).filename() != "space ; $(not-a-command)") return 17;
    const fs::path home(h);
    bool ok = ::fcntl(99, F_GETFD) < 0 && errno == EBADF && fs::current_path() == "/";
    for (auto key : {"APPIMAGE", "APPDIR", "GIO_MODULE_DIR", "LD_LIBRARY_PATH",
                     "FONTCONFIG_PATH", "GTK_PATH", "METUXA_TEST_SECRET"})
        ok = ok && !std::getenv(key);
    const auto env_is = [](const char* key, const char* value) {
        return std::getenv(key) && std::string(std::getenv(key)) == value;
    };
    ok = ok && env_is("PATH", "/usr/bin:/usr/local/bin:/bin") &&
         env_is("XDG_DATA_DIRS", "/usr/local/share:/usr/share") &&
         env_is("WAYLAND_DISPLAY", "wayland-test") &&
         env_is("XDG_DATA_HOME", (home / "data").c_str());
    {
        std::ofstream out(home / "pending");
        out << (ok ? name : "leak-or-bad-env");
        for (int i = 1; i < argc; ++i) out << "|" << argv[i];
    }
    fs::rename(home / "pending", home / "receipt");
    return ok ? 0 : 14;
}

void run() {
    Fixture f;
    const auto a = Route::alvr, w = Route::wivrn, p = Route::wivrn_flatpak;
    const auto yes = Consent::confirmed;
    auto h = probe();
    check(!h.sandboxed && !h.steam && !h.steam_flatpak && !h.steamvr_default_library, "empty host");
    check(!h.available(a) && !h.available(w) && !h.available(p), "no launchable route");
    check(launch(a, Consent::denied, false) == Result::denied, "no consent");
    check(launch(w, yes, true) == Result::sharing, "active desktop sharing");
    check(std::string(quest_store(a)) == "https://www.meta.com/experiences/alvr/7674846229245715/", "ALVR store");
    check(std::string(quest_store(w)) == "https://www.meta.com/experiences/wivrn/7959676140827574/" &&
          std::string(quest_store(p)) == quest_store(w), "WiVRn store");
    check(std::string(disclosure(a)).find("drivers") != std::string::npos, "driver notice");
    check(std::string(disclosure(p)).find("OpenXR") != std::string::npos, "runtime notice");
    check(std::string(message(Result::requested)).find("requested") != std::string::npos, "not ready");

    f.stub(f.home / "alvr_dashboard"); // untrusted PATH bait
    const auto alvr = f.bin / "alvr_dashboard";
    const auto wivrn = f.root / "usr/local/bin/wivrn-dashboard";
    check(!probe().alvr, "ignore PATH");
    f.touch(alvr);
    check(!probe().alvr, "non-executable");
    fs::permissions(alvr, fs::perms::all);
    check(!probe().alvr, "world writable");
    fs::remove(alvr);
    f.stub(alvr);
    f.stub(wivrn);
    f.touch(f.home / "data/flatpak/app/io.github.wivrn.wivrn/current/active/metadata");
    check(!probe().wivrn_flatpak, "flatpak CLI absent");
    f.stub(f.bin / "flatpak");
    f.touch(f.root / "var/lib/flatpak/app/com.valvesoftware.Steam/current/active/metadata");
    h = probe();
    check(h.steam_flatpak && !h.steam && h.alvr && h.wivrn && h.wivrn_flatpak, "separate installations");
    check(!h.steamvr_default_library, "Steam does not mean SteamVR");
    ::setenv("XDG_DATA_HOME", "relative", 1);
    check(!probe().wivrn_flatpak && probe().steam_flatpak, "ignore relative XDG path");
    ::setenv("XDG_DATA_HOME", (f.home / "data").c_str(), 1);
    if (!h.launch_supported) {
        check(launch(a, yes, false) == Result::restricted, "older libc fails closed");
        return;
    }
    check(std::string(status(h, w)).find("Flatpak Steam") != std::string::npos, "sandbox mismatch");
    check(h.available(a) && h.available(w) && h.available(p), "all dashboards present");
    f.stub(f.bin / "steam");
    f.touch(f.home / "data/Steam/steamapps/common/SteamVR/bin/vrmonitor.sh");
    check(probe().steam && probe().steamvr_default_library, "native file hints");
    ::setenv("XDG_SESSION_TYPE", "wayland", 1);
    ::setenv("XDG_CURRENT_DESKTOP", "ubuntu:GNOME", 1);
    check(probe().gnome_wayland && std::string(status(probe(), a)).find("GNOME") != std::string::npos,
          "caution for GNOME Wayland");
    ::setenv("XDG_SESSION_TYPE", "x11", 1);
    check(!probe().gnome_wayland, "not all GNOME sessions are Wayland");
    check(launch(p, Consent::denied, false) == Result::denied, "denied with dashboard present");
    check(launch(a, yes, true) == Result::sharing, "sharing with dashboard present");
    check(launch(a, static_cast<Consent>(77), false) == Result::denied, "reject unknown consent");
    check(launch(static_cast<Route>(77), yes, false) == Result::unavailable, "reject unknown route");
    f.touch(f.root / ".flatpak-info");
    check(probe().sandboxed && !probe().available(w) && launch(w, yes, false) == Result::restricted,
          "flatpak marker");
    fs::remove(f.root / ".flatpak-info");
    for (auto key : {"FLATPAK_ID", "SNAP", "SNAP_INSTANCE_NAME"}) {
        ::setenv(key, "synthetic", 1);
        check(probe().sandboxed && launch(p, yes, false) == Result::restricted, key);
        ::unsetenv(key);
    }
    check(!fs::exists(f.home / "receipt"), "no spawn on discovery, denial or block");
    // Exercise a descriptor without CLOEXEC; dashboard must not inherit it.
    const int fd = ::open("/dev/null", O_RDONLY);
    check(fd >= 0 && ::dup2(fd, 99) == 99, "synthetic inherited descriptor");
    if (fd != 99) ::close(fd);
    check(launch(a, yes, false) == Result::requested && f.receipt() == "alvr_dashboard", "native ALVR");
    check(launch(w, yes, false) == Result::requested && f.receipt() == "wivrn-dashboard", "native WiVRn");
    check(launch(p, yes, false) == Result::requested && f.receipt() == "flatpak|run|io.github.wivrn.wivrn",
          "Flatpak fixed argv");
    ::close(99);
    fs::remove(alvr);
    check(h.available(a) && launch(a, yes, false) == Result::unavailable, "recheck at click");
    f.touch(alvr);
    fs::permissions(alvr, fs::perms::owner_all);
    check(launch(a, yes, false) == Result::failed, "no shell fallback on invalid executable");
    fs::remove(alvr);
    fs::create_symlink("missing", alvr);
    check(!probe().alvr, "broken link");
    fs::remove(alvr);
    fs::permissions(f.bin, fs::perms::all);
    check(!probe().wivrn_flatpak && !probe().steam, "reject writable program directory");
}
} // namespace

int main(int argc, char** argv) {
    const auto name = fs::path(argv[0]).filename().string();
    if (name == "alvr_dashboard" || name == "wivrn-dashboard" || name == "flatpak")
        return fake(name, argc, argv);
    try {
        run();
        std::cout << checks << " XR companion checks passed\n";
        return 0;
    } catch (const std::exception& e) {
        std::cerr << "XR companion test failed: " << e.what() << '\n';
        return 1;
    }
}
