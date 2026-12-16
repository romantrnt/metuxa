// UDP discovery responder. Listens on the default discovery port for client
// broadcast probes and replies with a unicast offer pointing at our signaling
// port — so the Quest client finds the host with zero configuration.

#pragma once

#include <atomic>
#include <cstdint>
#include <functional>
#include <optional>
#include <string>
#include <thread>

#include "protocol.hpp"

namespace metashare {

class DiscoveryResponder {
  public:
    DiscoveryResponder() = default;
    ~DiscoveryResponder();

    DiscoveryResponder(const DiscoveryResponder&) = delete;
    DiscoveryResponder& operator=(const DiscoveryResponder&) = delete;

    // Reads a non-blocking advisory snapshot; this callback cannot authorize
    // pairing and must not notify/modify the gate from the UDP thread.
    using WindowHint = std::function<std::optional<bool>()>;
    bool start(std::uint16_t signaling_port, std::uint16_t monitor_count,
               std::string& err, proto::DiscoveryAuthMode mode=proto::DiscoveryAuthMode::kUnknown,
               WindowHint window_hint={});
    void stop();

  private:
    void serve_loop();

    int fd_ = -1;
    std::uint16_t signaling_port_ = 0;
    std::uint16_t monitor_count_ = 1;
    proto::DiscoveryAuthMode auth_mode_ = proto::DiscoveryAuthMode::kUnknown;
    WindowHint window_hint_;
    std::atomic<bool> running_{false};
    std::thread thread_;
};

}  // namespace metashare
